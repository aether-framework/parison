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

package de.splatgames.parison.server.workspace.project.permission.model;

import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.policy.AgentPolicy;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What narrows an agent on top of its person, as it is at the moment of a request.
 *
 * @param agent  the agent
 * @param usable whether the connection may act at all now: it exists, belongs to the person, is not revoked, the
 *               person's account is active and agents are switched on for the installation
 * @param mode   the connection's mode
 * @param grant  what the connection's grant allows in the project, or {@code null} if it does not reach the project
 * @param along  the folders holding the documents the grant lists by themselves, where any lie in a folder; empty
 *               without such a list
 * @param policy the project's agent policy, whose {@link AgentPolicy#agentsAllowed()} is the project's switch
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record AgentFacts(@NotNull AgentRef agent,
                         boolean usable,
                         @NotNull AgentMode mode,
                         @Nullable ProjectGrant grant,
                         @NotNull @Unmodifiable Set<UUID> along,
                         @NotNull AgentPolicy policy) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component other than {@code grant}, or a folder in {@code along}, is
     *                              {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AgentFacts {
        Objects.requireNonNull(agent, "agent");
        Objects.requireNonNull(mode, "mode");
        along = Set.copyOf(Objects.requireNonNull(along, "along"));
        Objects.requireNonNull(policy, "policy");
    }
}
