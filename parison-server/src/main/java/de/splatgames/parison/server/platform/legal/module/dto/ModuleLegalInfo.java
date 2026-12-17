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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * What one installed module declares about its license, copyright and third-party notices.
 *
 * <p>A module that declares nothing has {@code declared} {@code false} and no license: the page shows "not declared",
 * and nothing is assumed from the module's origin.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id                 the module id
 * @param name               the module's display name
 * @param version            the module version
 * @param declared           whether the module declares anything
 * @param license            the license as an SPDX identifier or expression, or {@code null} if not declared
 * @param textKey            the key of the module's own license text, or {@code null} if it ships none
 * @param copyright          the copyright line, or {@code null}
 * @param thirdParty         the bundled third-party components in declaration order
 * @param trademarks         the trademark lines in declaration order
 * @param notice             the notice in the module's own language, or {@code null}
 * @param noticeTranslations the notice in other languages by language tag
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "What an installed module declares about its license and notices.")
public record ModuleLegalInfo(
        @Schema(description = "The module id.", example = "parison.map")
        @NotNull String id,
        @Schema(description = "The module's display name.", example = "Maps")
        @NotNull String name,
        @Schema(description = "The module version.", example = "0.1.0")
        @NotNull String version,
        @Schema(description = "Whether the module declares anything; false means the license is not declared.")
        boolean declared,
        @Schema(description = "The license as an SPDX identifier or expression; absent if the module does not "
                + "declare one.", example = "Apache-2.0", nullable = true)
        @Nullable String license,
        @Schema(description = "The key of the module's own license text, to load it with; absent if the module "
                + "declares none.", example = "license", nullable = true)
        @Nullable String textKey,
        @Schema(description = "The copyright line; absent if not declared.",
                example = "2026 Splatgames.de Software and Contributors", nullable = true)
        @Nullable String copyright,
        @Schema(description = "The bundled third-party components in declaration order.")
        @NotNull List<ModuleThirdParty> thirdParty,
        @Schema(description = "The trademark lines in declaration order.")
        @NotNull List<String> trademarks,
        @Schema(description = "The notice in the module's own language; absent if not declared.", nullable = true)
        @Nullable String notice,
        @Schema(description = "The notice in other languages by language tag.")
        @NotNull Map<String, String> noticeTranslations) {

    /**
     * Validates the components and copies the collections.
     *
     * @throws NullPointerException if a required component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ModuleLegalInfo {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(version, "version");
        thirdParty = List.copyOf(thirdParty);
        trademarks = List.copyOf(trademarks);
        noticeTranslations = Map.copyOf(noticeTranslations);
    }
}
