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
import org.jetbrains.annotations.Nullable;

/**
 * A third-party component a module bundles.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name    the component's name
 * @param version the component's version
 * @param license the component's license as an SPDX identifier or expression
 * @param textKey the key of the component's license text, or {@code null} if the module ships none
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "A third-party component a module bundles, as the module declares it.")
public record ModuleThirdParty(
        @Schema(description = "The component's name.", example = "Some Lib")
        String name,
        @Schema(description = "The component's version.", example = "1.4")
        String version,
        @Schema(description = "The component's license as an SPDX identifier or expression.", example = "MIT")
        String license,
        @Schema(description = "The key of the component's license text, to load it with; absent if the module "
                + "ships none.", example = "library-1", nullable = true)
        @Nullable String textKey) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component other than {@code textKey} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ModuleThirdParty {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(license, "license");
    }
}
