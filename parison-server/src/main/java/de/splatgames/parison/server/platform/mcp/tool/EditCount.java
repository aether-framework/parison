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

package de.splatgames.parison.server.platform.mcp.tool;

/**
 * How many edits of a call were stored, suggested and refused.
 *
 * @param stored    the edits stored
 * @param suggested the edits that became suggestions
 * @param refused   the edits refused
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolOutcome
 */
public record EditCount(int stored, int suggested, int refused) {

    /**
     * No edits.
     */
    public static final EditCount NONE = new EditCount(0, 0, 0);

    /**
     * Validates the counts.
     *
     * @throws IllegalArgumentException if a count is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public EditCount {
        if (stored < 0 || suggested < 0 || refused < 0) {
            throw new IllegalArgumentException("Counts are not negative");
        }
    }
}
