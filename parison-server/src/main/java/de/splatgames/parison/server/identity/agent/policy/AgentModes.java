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

import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import org.jetbrains.annotations.NotNull;

/**
 * Routes one edit of an agent to stored, suggested or refused.
 *
 * <h2>Modes</h2>
 * The connection's mode, capped by the project's {@linkplain AgentPolicy#loosestMode() loosest mode}, decides:
 * <ul>
 *   <li>{@link de.splatgames.parison.server.identity.agent.grant.AgentMode#ACCEPT_ALL} stores every edit the access
 *       allows; deleting is stored only where grant and policy allow deleting;</li>
 *   <li>{@link de.splatgames.parison.server.identity.agent.grant.AgentMode#SUGGEST_DELICATE} stores additions and
 *       suggests changes and deletions;</li>
 *   <li>{@link de.splatgames.parison.server.identity.agent.grant.AgentMode#SUGGEST_PER_AREA} follows each module
 *       grant's {@code suggest};</li>
 *   <li>{@link de.splatgames.parison.server.identity.agent.grant.AgentMode#SUGGEST_FIRST} suggests every edit.</li>
 * </ul>
 * An edit the access does not allow at all is refused; an agent that asks to suggest gets a suggestion wherever it
 * would otherwise be stored.
 *
 * <p>Implementations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Routing
 */
public interface AgentModes {

    /**
     * Routes one edit.
     *
     * @param access             the agent's access to the project
     * @param action             what the edit does
     * @param place              the document it touches
     * @param agentAsksToSuggest whether the agent asked for a suggestion instead
     * @return where the edit goes
     */
    @NotNull
    Routing route(@NotNull final EffectiveAccess access,
                  @NotNull final Action action,
                  @NotNull final DocumentPlace place,
                  final boolean agentAsksToSuggest);
}
