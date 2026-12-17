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

/**
 * How to report a vulnerability in Parison, in one language, as returned by {@code GET /api/v1/legal/security}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param language    the language of the text: {@code en}, {@code de} or {@code ja}
 * @param contact     the address vulnerabilities in Parison itself are reported to
 * @param publisher   who receives the reports, {@code Splatgames.de Software}
 * @param version     the version of the running server, to name in a report
 * @param text        how to report, in the language
 * @param securityTxt the path of the machine-readable contact file
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "How to report a vulnerability in Parison itself.")
public record SecurityInformation(
        @Schema(description = "The language of the text.", allowableValues = {"en", "de", "ja"}, example = "en")
        @NotNull String language,
        @Schema(description = "The address vulnerabilities in Parison itself are reported to.",
                example = "security@splatgames.de")
        @NotNull String contact,
        @Schema(description = "Who receives the reports.", example = "Splatgames.de Software")
        @NotNull String publisher,
        @Schema(description = "The version of the running server, to name in a report; `unknown` without build "
                + "information.", example = "0.1.0")
        @NotNull String version,
        @Schema(description = "How to report, in the language.")
        @NotNull String text,
        @Schema(description = "The path of the machine-readable contact file (RFC 9116).",
                example = "/.well-known/security.txt")
        @NotNull String securityTxt) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SecurityInformation {
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(contact, "contact");
        Objects.requireNonNull(publisher, "publisher");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(securityTxt, "securityTxt");
    }
}
