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

package de.splatgames.parison.server.common.actor;

import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads the actor from an explicit binding, or from the security context.
 *
 * <p>An actor bound with {@link ActingAs} wins. Otherwise the signed-in person is looked up by name, as for every
 * other request, and must be active; the agent comes from an {@link AgentCarrier} on the authentication if it names
 * that person.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class SecurityActors implements Actors {

    /**
     * Looks up the signed-in person.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Creates the accessor.
     *
     * @param users the accounts
     * @throws NullPointerException if {@code users} is {@code null}
     */
    public SecurityActors(@NotNull final UserRepository users) {
        this.users = Objects.requireNonNull(users, "users");
    }

    /**
     * {@inheritDoc}
     *
     * @return the actor
     * @throws IllegalStateException if no person is signed in on this thread
     */
    @NotNull
    @Override
    public Actor current() {
        return this.currentIfAny().orElseThrow(() -> new IllegalStateException("No person is signed in"));
    }

    /**
     * {@inheritDoc}
     *
     * @return the actor, or empty outside a signed-in request
     */
    @NotNull
    @Override
    @Transactional(readOnly = true)
    public Optional<Actor> currentIfAny() {
        final Optional<Actor> bound = ActingAs.bound();
        if (bound.isPresent()) {
            return bound;
        }
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || authentication instanceof AnonymousAuthenticationToken
                || !authentication.isAuthenticated()) {
            return Optional.empty();
        }
        final Optional<UserEntity> person = this.users.findByUsername(authentication.getName())
                .filter(UserEntity::active);
        return person.map(found -> new Actor(found, ActingAs.carried()
                .filter(carrier -> found.id().equals(carrier.personId())).map(AgentCarrier::agent).orElse(null)));
    }
}
