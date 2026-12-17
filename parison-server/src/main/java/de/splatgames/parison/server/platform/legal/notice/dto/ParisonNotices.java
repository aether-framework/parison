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

/**
 * Parison's own notices in one language, as returned by {@code GET /api/v1/legal/parison}: its license, its
 * {@code NOTICE} file, what the notices cover, its artwork and its trademarks.
 *
 * <p>The texts are fixed by the publisher and need nothing from the operator. Instances are immutable and
 * thread-safe.
 *
 * @param language   the language of the texts: {@code en}, {@code de} or {@code ja}
 * @param name       the product name, {@code Parison}
 * @param publisher  the publisher, {@code Splatgames.de Software}
 * @param version    the version of the running server
 * @param license    Parison's license as an SPDX id
 * @param copyright  Parison's copyright line
 * @param licenseKey the key of Parison's license text
 * @param licenseText the full text of Parison's license
 * @param notice     the full text of Parison's {@code NOTICE} file
 * @param about      who publishes Parison and under which license
 * @param scope      that the notices cover the original software and that a fork is responsible for its own
 * @param thirdParty what the list of third-party software holds
 * @param artwork    who made Parison's artwork and which fonts and icons it uses
 * @param trademarks the trademark statements
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "Parison's own notices in one language.")
public record ParisonNotices(
        @Schema(description = "The language of the texts.", allowableValues = {"en", "de", "ja"}, example = "en")
        @NotNull String language,
        @Schema(description = "The product name.", example = "Parison")
        @NotNull String name,
        @Schema(description = "The publisher.", example = "Splatgames.de Software")
        @NotNull String publisher,
        @Schema(description = "The version of the running server, or `unknown` without build information.",
                example = "0.1.0")
        @NotNull String version,
        @Schema(description = "Parison's license as an SPDX id.", example = "Apache-2.0")
        @NotNull String license,
        @Schema(description = "Parison's copyright line.",
                example = "Copyright 2026 Splatgames.de Software and Contributors")
        @NotNull String copyright,
        @Schema(description = "The key of Parison's license text.", example = "license-0ffddef9e48f8a09")
        @NotNull String licenseKey,
        @Schema(description = "The full text of Parison's license.")
        @NotNull String licenseText,
        @Schema(description = "The full text of Parison's NOTICE file.")
        @NotNull String notice,
        @Schema(description = "Who publishes Parison and under which license.")
        @NotNull String about,
        @Schema(description = "That these notices cover the original software as Splatgames.de Software "
                + "publishes it, and that whoever distributes a modified version is responsible for its notices.")
        @NotNull String scope,
        @Schema(description = "What the list of third-party software holds.")
        @NotNull String thirdParty,
        @Schema(description = "Who made Parison's artwork, and which fonts and icons it uses.")
        @NotNull String artwork,
        @Schema(description = "The trademark statements, one paragraph each.")
        @NotNull List<String> trademarks) {

    /**
     * Validates the components and copies the list.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ParisonNotices {
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(publisher, "publisher");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(license, "license");
        Objects.requireNonNull(copyright, "copyright");
        Objects.requireNonNull(licenseKey, "licenseKey");
        Objects.requireNonNull(licenseText, "licenseText");
        Objects.requireNonNull(notice, "notice");
        Objects.requireNonNull(about, "about");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(thirdParty, "thirdParty");
        Objects.requireNonNull(artwork, "artwork");
        trademarks = List.copyOf(trademarks);
    }
}
