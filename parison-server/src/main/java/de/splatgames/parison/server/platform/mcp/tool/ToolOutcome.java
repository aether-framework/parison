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

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * The result of one tool call, before the protocol layer writes it.
 *
 * @param error      whether the call failed; a failure is a result the model can read and act on, not a protocol
 *                   error
 * @param structured the structured result, or {@code null} for none
 * @param text       the text the model reads: the structured result as JSON, or the failure's sentence
 * @param edits      what became of the call's edits
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolDispatcher
 */
public record ToolOutcome(boolean error,
                          @Nullable JsonNode structured,
                          @NotNull String text,
                          @NotNull EditCount edits) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code text} or {@code edits} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ToolOutcome {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(edits, "edits");
    }
}
