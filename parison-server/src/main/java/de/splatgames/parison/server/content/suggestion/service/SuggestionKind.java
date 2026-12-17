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
 * What a suggestion proposes to change; the package comment gives the JSON shape of each kind.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Suggestion
 */
public enum SuggestionKind {

    /**
     * A value of a whole document: target {@code {"path"}}, base and proposed the values before and after.
     */
    PATH,

    /**
     * An object of an object set: target {@code {"part", "layer", "id"}}, base the properties read, proposed
     * {@code {"kind", "data"}} as the live object operation.
     */
    OBJECT,

    /**
     * Painted cells of one chunk: target {@code {"part", "layer", "x", "y"}} in chunks, base and proposed
     * {@code [x, y, value, ...]} in chunk-local coordinates.
     */
    CELLS,

    /**
     * A document as a whole: target {@code {"action"}}, base {@code {"version"}}, proposed per action.
     */
    DOCUMENT
}
