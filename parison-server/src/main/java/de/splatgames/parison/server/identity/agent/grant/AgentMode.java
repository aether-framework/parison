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

package de.splatgames.parison.server.identity.agent.grant;

/**
 * How freely an agent's edits are stored: the loosest it may act, never looser.
 *
 * <p>Whatever the mode, an agent may always ask for any edit to become a suggestion instead, and the project's agent
 * policy caps the mode: a connection in a looser mode than the project allows works in the project's. Deleting is a
 * suggestion in every mode but {@link #ACCEPT_ALL}, and there only once the grant allows deleting.
 *
 * <p>The constants are ordered from loosest to strictest.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.identity.agent.policy.AgentModes
 */
public enum AgentMode {

    /**
     * Every edit the grant allows is stored.
     */
    ACCEPT_ALL,

    /**
     * Each module of the grant says whether its edits are stored or suggested, by {@link ModuleGrant#suggest()}.
     */
    SUGGEST_PER_AREA,

    /**
     * Additions are stored; changes and deletions of what is there become suggestions.
     */
    SUGGEST_DELICATE,

    /**
     * Every edit becomes a suggestion.
     */
    SUGGEST_FIRST
}
