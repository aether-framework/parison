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

package de.splatgames.parison.server.workspace.project.permission.service;

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.Actors;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Tells whether the current request is an agent acting for a given person.
 *
 * <p>The role and folder chokepoints take a person; when the request on this thread is an agent's for that same
 * person, they answer for the agent instead, so every service that asks them obeys the agent's narrowing without
 * knowing agents exist. A question about anybody else, or on a thread without a request, is a person's question. The
 * component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ActingAgent {

    /**
     * Reads the actor of the current request; absent until the server has an implementation.
     */
    @NotNull
    private final ObjectProvider<Actors> actors;

    /**
     * Creates the component.
     *
     * @param actors reads the actor of the current request
     * @throws NullPointerException if {@code actors} is {@code null}
     */
    public ActingAgent(@NotNull final ObjectProvider<Actors> actors) {
        this.actors = Objects.requireNonNull(actors, "actors");
    }

    /**
     * Returns the current request's agent if it acts for a person.
     *
     * @param person the person a chokepoint was asked about
     * @return the actor with its agent, or empty if the request is the person's own, someone else's, or there is none
     * @throws NullPointerException if {@code person} is {@code null}
     */
    @NotNull
    public Optional<Actor> agentFor(@NotNull final UserEntity person) {
        Objects.requireNonNull(person, "person");
        final Actors current = this.actors.getIfAvailable();
        if (current == null) {
            return Optional.empty();
        }
        return current.currentIfAny().filter(actor -> actor.isAgent() && actor.person().id().equals(person.id()));
    }
}
