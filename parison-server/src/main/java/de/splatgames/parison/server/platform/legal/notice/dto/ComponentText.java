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
package de.splatgames.parison.server.platform.legal.notice.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One license text a component carries, by the key of the text and the file it came from.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key     the key of the text, to be loaded from {@code GET /api/v1/legal/notices/licenses/{key}}
 * @param file    the path of the file in the jar, package or asset directory, {@code null} for a canonical text
 * @param source  "component" when the component ships the text, "canonical" when it ships none and the
 *                canonical text of its license is shown
 * @param bundled whether the text belongs to code the component bundles rather than to the component itself
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "One license text a component carries.")
public record ComponentText(
        @Schema(description = "The key of the license text.",
                example = "license-36382f506e9370d9")
        @NotNull String key,
        @Schema(description = "The path of the file the text came from, inside the jar, the npm package or the "
                + "asset directory; absent for a canonical text.", example = "META-INF/LICENSE.txt",
                nullable = true)
        @Nullable String file,
        @Schema(description = "`component` when the component ships the text, `canonical` when it ships no license "
                + "text and the canonical text of its license from the SPDX License List is shown instead.",
                example = "component")
        @NotNull String source,
        @Schema(description = "Whether the text belongs to code the component bundles (for example a library "
                + "copied into its jar) rather than to the component itself; such a text is not filed under the "
                + "component's license.", example = "false")
        boolean bundled) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code key} or {@code source} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ComponentText {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(source, "source");
    }
}
