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

import de.splatgames.parison.module.api.tool.ToolIntent;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * A tool as agents see it in a list.
 *
 * @param name         the published name, {@code <module>.<name>} for a module's tool, at most 64 characters
 * @param title        the title people read
 * @param description  what the tool does, for the model; plain description, never instructions
 * @param inputSchema  the JSON Schema of the arguments
 * @param outputSchema the JSON Schema of the structured result, or {@code null} if the tool returns text only
 * @param intent       what the tool does to documents
 * @param idempotent   whether calling it twice with the same arguments does what calling it once does
 * @param moduleId     the module that declares it, or {@code null} for a core tool
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolRegistry
 */
public record RegisteredTool(@NotNull String name,
                             @NotNull String title,
                             @NotNull String description,
                             @NotNull JsonNode inputSchema,
                             @Nullable JsonNode outputSchema,
                             @NotNull ToolIntent intent,
                             boolean idempotent,
                             @Nullable String moduleId) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component that is not nullable is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public RegisteredTool {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(inputSchema, "inputSchema");
        Objects.requireNonNull(intent, "intent");
    }
}
