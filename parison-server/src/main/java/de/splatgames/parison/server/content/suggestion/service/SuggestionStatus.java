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
 * Where a suggestion stands.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Suggestion
 */
public enum SuggestionStatus {

    /**
     * Waiting for a person, and its base still matches.
     */
    OPEN,

    /**
     * Accepted and applied.
     */
    ACCEPTED,

    /**
     * Rejected; nothing was applied.
     */
    REJECTED,

    /**
     * Its base no longer matches; it can be read and rejected, never accepted.
     */
    STALE
}
