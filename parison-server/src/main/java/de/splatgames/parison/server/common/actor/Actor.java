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
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Who acts: a person, or an agent acting for a person.
 *
 * <p>The person is always there. Their rights are the most an actor may ever have; an agent narrows them further by its
 * connection's grant and the project's agent policy, never widens them.
 *
 * @param person the person who acts, or for whom the agent acts
 * @param agent  the agent, or {@code null} when the person acts themselves
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Actors
 */
public record Actor(@NotNull UserEntity person, @Nullable AgentRef agent) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code person} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Actor {
        Objects.requireNonNull(person, "person");
    }

    /**
     * Returns a person acting themselves.
     *
     * @param person the person
     * @return the actor
     * @throws NullPointerException if {@code person} is {@code null}
     */
    @NotNull
    public static Actor of(@NotNull final UserEntity person) {
        return new Actor(person, null);
    }

    /**
     * Tells whether an agent acts.
     *
     * @return {@code true} if the actor has an agent
     */
    public boolean isAgent() {
        return this.agent != null;
    }

    /**
     * Returns the key that tells live participants apart: the person's id for the person, the connection's id for an
     * agent, so an agent never counts as its person's second tab and never suppresses a notice to its person.
     *
     * @return the participant key
     */
    @NotNull
    public UUID participant() {
        return this.agent == null ? this.person.id() : this.agent.connectionId();
    }
}
