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


package de.splatgames.parison.world.api.agent;

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * What {@link WorldAgents#DECLARATIONS_CHANGE} replaces: the declared flags, the declared variables or both.
 *
 * <p>Each list is given whole, as JSON text in the form {@link WorldAgents#STATE_READ} returns, together with the list
 * it replaces exactly as read. A flag or variable keeps its {@code id} across changes: conditions and maps refer to
 * it by id, so a renamed key keeps every use. A new one gets an id from Parison when its {@code id} is empty.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param flags             the new flag declarations as JSON text
 * @param replacesFlags     the flag declarations this replaces, exactly as read
 * @param variables         the new variable declarations as JSON text
 * @param replacesVariables the variable declarations this replaces, exactly as read
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ChangeDeclarations(
        @ToolField(value = "The new flags as a JSON array of {id, key, description, start}; an empty id adds a flag",
                maxLength = 100_000) @NotNull Optional<String> flags,
        @ToolField(value = "The flags this replaces, exactly as state_read returned them", maxLength = 100_000)
        @NotNull Optional<String> replacesFlags,
        @ToolField(value = "The new variables as a JSON array of {id, key, type, description, start}; an empty id "
                + "adds a variable", maxLength = 100_000) @NotNull Optional<String> variables,
        @ToolField(value = "The variables this replaces, exactly as state_read returned them", maxLength = 100_000)
        @NotNull Optional<String> replacesVariables) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ChangeDeclarations {
        Objects.requireNonNull(flags, "flags");
        Objects.requireNonNull(replacesFlags, "replacesFlags");
        Objects.requireNonNull(variables, "variables");
        Objects.requireNonNull(replacesVariables, "replacesVariables");
    }
}
