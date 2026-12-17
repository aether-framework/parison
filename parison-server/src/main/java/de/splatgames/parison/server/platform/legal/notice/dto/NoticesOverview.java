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
 * The notices of the third-party software Parison ships, without the texts, as returned by
 * {@code GET /api/v1/legal/notices}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param partial        whether part of the software is missing from the notices because the build left it out;
 *                       never the case in a release
 * @param partialReasons what is missing and why, empty when complete
 * @param counts         how many components and texts there are
 * @param components     every component, Java libraries first, then npm packages, then assets, each by id
 * @param licenses       every distinct license text without the text, ordered by SPDX id
 * @param notices        every distinct notice text without the text
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "The notices of the third-party software Parison ships. The texts are loaded by key.")
public record NoticesOverview(
        @Schema(description = "Whether part of the shipped software is missing from the notices because the build "
                + "left it out (a development build without the web build). Never the case in a release.",
                example = "false")
        boolean partial,
        @Schema(description = "What is missing and why; empty when the notices are complete.")
        @NotNull List<String> partialReasons,
        @Schema(description = "How many components and texts there are.")
        @NotNull NoticeCounts counts,
        @Schema(description = "Every component: Java libraries, then npm packages, then assets, each by id.")
        @NotNull List<NoticeComponent> components,
        @Schema(description = "Every distinct license text without its text, ordered by SPDX id.")
        @NotNull List<LicenseSummary> licenses,
        @Schema(description = "Every distinct notice text without its text.")
        @NotNull List<NoticeSummary> notices) {

    /**
     * Validates the components and copies the lists.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public NoticesOverview {
        Objects.requireNonNull(counts, "counts");
        partialReasons = List.copyOf(partialReasons);
        components = List.copyOf(components);
        licenses = List.copyOf(licenses);
        notices = List.copyOf(notices);
    }
}
