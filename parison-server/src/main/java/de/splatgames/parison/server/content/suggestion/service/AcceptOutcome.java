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

package de.splatgames.parison.server.content.suggestion.service;

/**
 * What accepting a suggestion did; the agent and the person read the reason from it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AcceptResult
 */
public enum AcceptOutcome {

    /**
     * The proposal was applied exactly.
     */
    ACCEPTED,

    /**
     * The base no longer matches; nothing was applied and the suggestion is stale.
     */
    STALE,

    /**
     * The proposal could not be applied for another reason, such as the accepting person's access or the project's
     * policy; nothing was applied.
     */
    REFUSED
}
