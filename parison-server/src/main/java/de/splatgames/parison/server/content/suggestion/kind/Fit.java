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

package de.splatgames.parison.server.content.suggestion.kind;

/**
 * How what a document holds now fits a suggestion's base.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SuggestionFits
 */
public enum Fit {

    /**
     * Every place still holds what the agent read: accepting applies the proposal.
     */
    BASE,

    /**
     * Every place holds either what the agent read or already what it proposes, and at least one the proposal:
     * accepting applies the rest and ends exactly at the proposal.
     */
    ALREADY,

    /**
     * Some place holds something else, or the document or object is gone: the suggestion is stale.
     */
    CHANGED,

    /**
     * Not known: the document could not be read by whoever looked. The suggestion stays as it is.
     */
    UNKNOWN;

    /**
     * Tells whether the suggestion is stale by this fit.
     *
     * @return {@code true} for {@link #CHANGED}
     */
    public boolean stale() {
        return this == CHANGED;
    }
}
