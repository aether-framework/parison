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


package de.splatgames.parison.server.workspace.project.permission.dto;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The bodies of the listing of a project's scopes, which the rule pickers offer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScopeChoiceViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private ScopeChoiceViews() {
    }

    /**
     * A scope a module of the project declares, with the values the project offers for it.
     *
     * @param module the module id
     * @param scope  the scope id within the module
     * @param title  the scope's name people see
     * @param values the values, in the module's order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ScopeChoice", description = "A scope a module turned on in the project declares, such as the "
            + "languages of a translation module, with the values a rule can name.")
    public record ScopeChoiceView(
            @Schema(description = "The module id.", example = "core.translation",
                    requiredMode = Schema.RequiredMode.REQUIRED) @NotNull String module,
            @Schema(description = "The scope id within the module, as scope rules name it.", example = "language",
                    requiredMode = Schema.RequiredMode.REQUIRED) @NotNull String scope,
            @Schema(description = "The scope's name people see, as the module declares it.", example = "Language",
                    requiredMode = Schema.RequiredMode.REQUIRED) @NotNull String title,
            @ArraySchema(arraySchema = @Schema(description = "The values the project offers, in the module's order, "
                    + "each id once; empty when the module's listing fails.", requiredMode = Schema.RequiredMode
                    .REQUIRED)) @NotNull @Unmodifiable List<ScopeValueView> values) {
    }

    /**
     * One value of a scope.
     *
     * @param id          the value as rules store it
     * @param displayName the name people see
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ScopeValue", description = "One value of a scope, such as a language.")
    public record ScopeValueView(
            @Schema(description = "The value as scope rules store it.", example = "ja",
                    requiredMode = Schema.RequiredMode.REQUIRED) @NotNull String id,
            @Schema(description = "The name people see.", example = "Japanese",
                    requiredMode = Schema.RequiredMode.REQUIRED) @NotNull String displayName) {
    }
}
