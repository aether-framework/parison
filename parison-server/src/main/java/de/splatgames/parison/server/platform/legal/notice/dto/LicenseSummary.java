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
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A distinct license text without the text itself, as the overview lists it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key             the key of the text
 * @param ids             the SPDX ids the text is the license of, empty for a text of bundled code
 * @param source          where the text comes from: shipped by a component, or the canonical text of the license
 * @param canonicalSource where a canonical text was taken from, else {@code null}
 * @param components      the ids of the components that carry the text
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LicenseText
 */
@Schema(description = "A distinct license text without the text; load it by its key.")
public record LicenseSummary(
        @Schema(description = "The key of the text.", example = "license-36382f506e9370d9")
        @NotNull String key,
        @Schema(description = "The SPDX ids this is the license text of; empty for a text of code a component "
                + "bundles.", example = "[\"Apache-2.0\"]")
        @NotNull List<String> ids,
        @Schema(description = "`component` or `canonical`.", allowableValues = {"component", "canonical"},
                example = "component")
        @NotNull String source,
        @Schema(description = "Where a canonical text was taken from.", nullable = true)
        @Nullable String canonicalSource,
        @Schema(description = "The ids of the components that carry the text.")
        @NotNull List<String> components) {

    /**
     * Validates the components and copies the lists.
     *
     * @throws NullPointerException if a required component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LicenseSummary {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(source, "source");
        ids = List.copyOf(ids);
        components = List.copyOf(components);
    }
}
