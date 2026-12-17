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

package de.splatgames.parison.server.platform.settings.service;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lets a transaction run a check and a change alone, across every server process that shares the database.
 *
 * <p>Some rules are a check followed by a change: "no account exists, so create the first administrator", "another
 * active administrator remains, so this one may be disabled". Two requests at the same time could both pass the check.
 * {@link #lock} locks a row of {@code server_setting} with {@code SELECT ... FOR UPDATE}; a second transaction that
 * locks the same row waits until the first ends, and its check then sees the first one's change. Because the lock is
 * a database row, it also holds between the server and a command run on the host.
 *
 * <pre>{@code
 * @Transactional
 * public void disable(final UserEntity user) {
 *     locks.lock(ServerLocks.Lock.ADMINISTRATORS);
 *     // count the active administrators, then change
 * }
 * }</pre>
 *
 * <p>Take a lock first in the transaction, before reading what the check needs, and take at most one, so two
 * transactions never wait for each other. The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ServerLocks {

    /**
     * Runs the locking statement in the caller's transaction.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * Creates the component.
     *
     * @param jdbc runs the locking statement
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    public ServerLocks(@NotNull final JdbcClient jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Locks until the caller's transaction ends.
     *
     * @param lock what to lock
     * @throws org.springframework.transaction.IllegalTransactionStateException if no transaction is active
     * @throws IllegalStateException if the lock row is missing from the database
     * @throws NullPointerException  if {@code lock} is {@code null}
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(@NotNull final Lock lock) {
        final String name = Objects.requireNonNull(lock, "lock").row;
        if (this.jdbc.sql("SELECT name FROM server_setting WHERE name = ? FOR UPDATE").param(name).query(String.class)
                .optional().isEmpty()) {
            throw new IllegalStateException("The lock row " + name + " is missing from server_setting; the database "
                    + "was changed by hand");
        }
    }

    /**
     * What a transaction can lock.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Lock {

        /**
         * The setup of the first administrator.
         */
        SETUP("lock.setup"),

        /**
         * Who administers the server: every change that could leave it without an active administrator.
         */
        ADMINISTRATORS("lock.administrators");

        /**
         * The name of the locked row.
         */
        @NotNull
        private final String row;

        /**
         * Creates a lock.
         *
         * @param row the name of the locked row
         */
        Lock(@NotNull final String row) {
            this.row = row;
        }
    }
}
