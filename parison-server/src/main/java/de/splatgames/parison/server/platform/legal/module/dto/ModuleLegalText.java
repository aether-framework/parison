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

package de.splatgames.parison.server.platform.legal.module.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One license text a module ships: its own or that of a library it brings along.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param module  the module's display name
 * @param name    the name of what the text is the license of: the module's or the library's
 * @param version the version of the module or the library
 * @param license the license as an SPDX identifier or expression, or {@code null} if not declared
 * @param text    the full text
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "One license text a module ships: its own or that of a library it brings along.")
public record ModuleLegalText(
        @Schema(description = "The module's display name.", example = "Maps")
        @NotNull String module,
        @Schema(description = "The name of what the text is the license of: the module's or the library's.",
                example = "Some Lib")
        @NotNull String name,
        @Schema(description = "The version of the module or the library.", example = "1.4")
        @NotNull String version,
        @Schema(description = "The license as an SPDX identifier or expression; absent if not declared.",
                example = "MIT", nullable = true)
        @Nullable String license,
        @Schema(description = "The full text, lines separated by a line feed.")
        @NotNull String text) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component other than {@code license} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ModuleLegalText {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(text, "text");
    }
}
