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
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;

/**
 * Routes an edit by the effective access alone, which already holds the connection's mode, its grant and the
 * project's policy.
 *
 * <p>An edit the access does not allow is refused; one it allows only as a suggestion, or that the agent asked to
 * suggest, is suggested; any other is stored. Reading and commenting are never suggested. A person's edits are stored
 * whenever allowed. The component is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class PolicyAgentModes implements AgentModes {

    /**
     * Creates the component.
     */
    public PolicyAgentModes() {
        // Stateless.
    }

    /**
     * Routes one edit.
     *
     * @param access             the actor's access to the project
     * @param action             what the edit does
     * @param place              the document it touches
     * @param agentAsksToSuggest whether the agent asked for a suggestion instead; ignored for a person
     * @return {@link Routing#REFUSE} if not allowed, {@link Routing#SUGGEST} if it must or may wait, else
     *         {@link Routing#STORE}
     */
    @Override
    @NotNull
    public Routing route(@NotNull final EffectiveAccess access,
                         @NotNull final Action action,
                         @NotNull final DocumentPlace place,
                         final boolean agentAsksToSuggest) {
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(place, "place");
        if (!access.may(action, place)) {
            return Routing.REFUSE;
        }
        if (access.agent() == null || action == Action.READ || action == Action.COMMENT) {
            return Routing.STORE;
        }
        return agentAsksToSuggest || access.mustSuggest(action, place) ? Routing.SUGGEST : Routing.STORE;
    }
}
