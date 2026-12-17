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

package de.splatgames.parison.server.identity.agent.policy;

import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.workspace.project.permission.Action;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What a project allows agents, set by its owners; a connection can only be stricter.
 *
 * @param projectId     the project
 * @param agentsAllowed whether agents may work in the project at all
 * @param loosestMode   the loosest mode an agent may work in here; a looser connection works in this one
 * @param actions       the actions agents may take here
 * @param acceptByOther whether a suggestion must be accepted by someone other than the person behind the agent
 * @param newWriteTools whether writing tools that modules add later work at once for every connection here; when
 *                      {@code false}, such a tool waits until a connection's person allows it
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AgentModes
 */
public record AgentPolicy(@NotNull UUID projectId,
                          boolean agentsAllowed,
                          @NotNull AgentMode loosestMode,
                          @NotNull @Unmodifiable Set<Action> actions,
                          boolean acceptByOther,
                          boolean newWriteTools) {

    /**
     * Validates the components and copies the actions.
     *
     * @throws NullPointerException if a component or an action is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AgentPolicy {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(loosestMode, "loosestMode");
        actions = Set.copyOf(actions);
    }

    /**
     * Creates a policy under which writing tools that modules add later wait for each connection's person.
     *
     * @param projectId     the project
     * @param agentsAllowed whether agents may work in the project at all
     * @param loosestMode   the loosest mode an agent may work in here
     * @param actions       the actions agents may take here
     * @param acceptByOther whether a suggestion must be accepted by someone other than the person behind the agent
     * @throws NullPointerException if an argument or an action is {@code null}
     * @since 0.1.0
     */
    public AgentPolicy(@NotNull final UUID projectId,
                       final boolean agentsAllowed,
                       @NotNull final AgentMode loosestMode,
                       @NotNull final Set<Action> actions,
                       final boolean acceptByOther) {
        this(projectId, agentsAllowed, loosestMode, actions, acceptByOther, false);
    }

    /**
     * Returns the policy of a project whose owners set none: agents allowed in any mode, every action but deleting,
     * the person behind an agent may accept its suggestions, and writing tools that modules add later wait for each
     * connection's person.
     *
     * @param projectId the project
     * @return the policy
     * @throws NullPointerException if {@code projectId} is {@code null}
     */
    @NotNull
    public static AgentPolicy defaults(@NotNull final UUID projectId) {
        return new AgentPolicy(projectId, true, AgentMode.ACCEPT_ALL,
                EnumSet.of(Action.READ, Action.ADD, Action.CHANGE, Action.COMMENT), false);
    }
}
