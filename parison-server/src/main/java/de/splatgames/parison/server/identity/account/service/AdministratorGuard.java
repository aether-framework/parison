/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.parison.server.identity.account.service;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.settings.service.ServerLocks;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps the server from losing its last active administrator.
 *
 * <p>Every change that can take administration away from an account calls {@link #requireAnother} first, inside its
 * own transaction and before it reads anything it decides on: revoking administration, disabling an active
 * administrator, deleting one, or removing one from the server. It takes {@link ServerLocks.Lock#ADMINISTRATORS},
 * so two such changes at the same time run one after the other and the second sees the first; two administrators who
 * disable each other at the same moment cannot both succeed.
 *
 * <pre>{@code
 * @Transactional
 * public void disable(final UserEntity actor, final UserEntity user) {
 *     guard.requireAnother(actor, user, AdministratorGuard.Change.DISABLE);
 *     user.changeState(AccountState.DISABLED);
 * }
 * }</pre>
 *
 * <p>A refusal is written to the security log as {@link SecurityEventKind#LAST_ADMINISTRATOR_PROTECTED} and is kept
 * although the caller's transaction rolls back. The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class AdministratorGuard {

    /**
     * Counts the active administrators.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Runs the check alone.
     */
    @NotNull
    private final ServerLocks locks;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Creates the guard.
     *
     * @param users  counts the active administrators
     * @param locks  runs the check alone
     * @param events writes the security log
     * @throws NullPointerException if an argument is {@code null}
     */
    public AdministratorGuard(@NotNull final UserRepository users,
                              @NotNull final ServerLocks locks,
                              @NotNull final SecurityEvents events) {
        this.users = Objects.requireNonNull(users, "users");
        this.locks = Objects.requireNonNull(locks, "locks");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Refuses a change that would leave the server without an active administrator.
     *
     * <p>Nothing is checked if {@code user} is no active administrator now, since the change takes nothing away.
     *
     * @param actor  who makes the change, or {@code null} on the host
     * @param user   the account that would stop being an active administrator
     * @param change what would happen to it
     * @throws ApiException with status 409 if {@code user} is the last active administrator
     * @throws org.springframework.transaction.IllegalTransactionStateException if no transaction is active
     * @throws NullPointerException if {@code user} or {@code change} is {@code null}
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireAnother(@Nullable final UserEntity actor,
                               @NotNull final UserEntity user,
                               @NotNull final Change change) {
        Objects.requireNonNull(change, "change");
        if (!Objects.requireNonNull(user, "user").active() || !user.administrator()) {
            return;
        }
        this.locks.lock(ServerLocks.Lock.ADMINISTRATORS);
        if (this.users.countByStateAndAdministrator(AccountState.ACTIVE, true) > 1) {
            return;
        }
        this.events.event(SecurityEventKind.LAST_ADMINISTRATOR_PROTECTED).actor(actor).subject(user)
                .detail("change", change.word).recordAlone();
        throw ApiException.conflict(user.displayName() + " is the only active administrator of this server; make "
                + "somebody else an administrator first");
    }

    /**
     * What would take administration away from an account.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Change {

        /**
         * Revoking administration.
         */
        REVOKE("revoke"),

        /**
         * Disabling the account.
         */
        DISABLE("disable"),

        /**
         * Deleting the account.
         */
        DELETE("delete"),

        /**
         * Removing the person from the server.
         */
        REMOVE("remove");

        /**
         * The word written to the security log.
         */
        @NotNull
        private final String word;

        /**
         * Creates a constant.
         *
         * @param word the word written to the security log
         */
        Change(@NotNull final String word) {
            this.word = word;
        }
    }
}
