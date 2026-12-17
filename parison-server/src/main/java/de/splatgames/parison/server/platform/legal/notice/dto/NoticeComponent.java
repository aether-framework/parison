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
 * One piece of third-party software Parison ships: a Java library, an npm package in the browser bundle or an asset
 * such as a font, with its version, its license and the keys of its texts.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id              a stable id, safe in a URL path, for example {@code maven-org.springframework-spring-core}
 * @param ecosystem       {@code maven}, {@code npm} or {@code asset}
 * @param kind            {@code library} or, for an asset, what it is, for example {@code font}
 * @param group           the Maven group id, {@code null} for npm packages and assets
 * @param name            the artifact id, package name or asset id
 * @param displayName     the human-readable name
 * @param version         the shipped version, {@code null} for an asset without one
 * @param url             the project's home page, {@code null} when unknown
 * @param declaredLicense the SPDX expression the component declares, {@code null} for an asset
 * @param licenses        the SPDX ids Parison uses the component under, never empty
 * @param elected         the alternative chosen when the component offers a choice of licenses, else {@code null}
 * @param electionReason  why that alternative was chosen, {@code null} without a choice
 * @param licenseTexts    the license texts, the component's own first
 * @param notices         the notice files the component carries
 * @param copyright       its copyright lines, possibly empty
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "One piece of third-party software Parison ships, with its license.")
public record NoticeComponent(
        @Schema(description = "A stable id, safe in a URL path.", example = "maven-org.springframework-spring-core")
        @NotNull String id,
        @Schema(description = "Where the component comes from.", allowableValues = {"maven", "npm", "asset"},
                example = "maven")
        @NotNull String ecosystem,
        @Schema(description = "`library`, or for an asset what it is.", example = "library")
        @NotNull String kind,
        @Schema(description = "The Maven group id; absent for npm packages and assets.",
                example = "org.springframework", nullable = true)
        @Nullable String group,
        @Schema(description = "The artifact id, package name or asset id.", example = "spring-core")
        @NotNull String name,
        @Schema(description = "The human-readable name.", example = "Spring Core")
        @NotNull String displayName,
        @Schema(description = "The shipped version; absent for an asset without one.", example = "7.0.1",
                nullable = true)
        @Nullable String version,
        @Schema(description = "The project's home page; absent when unknown.", example = "https://spring.io",
                nullable = true)
        @Nullable String url,
        @Schema(description = "The SPDX expression the component declares; a choice is joined with `OR`. Absent "
                + "for an asset.", example = "Apache-2.0", nullable = true)
        @Nullable String declaredLicense,
        @Schema(description = "The SPDX ids Parison uses the component under; never empty.",
                example = "[\"Apache-2.0\"]")
        @NotNull List<String> licenses,
        @Schema(description = "The alternative Parison chose when the component offers a choice of licenses.",
                example = "EPL-2.0", nullable = true)
        @Nullable String elected,
        @Schema(description = "Why that alternative was chosen.", nullable = true)
        @Nullable String electionReason,
        @Schema(description = "The license texts, the component's own first.")
        @NotNull List<ComponentText> licenseTexts,
        @Schema(description = "The notice files the component carries.")
        @NotNull List<ComponentNotice> notices,
        @Schema(description = "The copyright lines of the component, possibly empty.",
                example = "[\"Copyright (c) 2002-2025 the original author or authors.\"]")
        @NotNull List<String> copyright) {

    /**
     * Validates the components and copies the lists.
     *
     * @throws NullPointerException if a required component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public NoticeComponent {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(ecosystem, "ecosystem");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(displayName, "displayName");
        licenses = List.copyOf(licenses);
        licenseTexts = List.copyOf(licenseTexts);
        notices = List.copyOf(notices);
        copyright = List.copyOf(copyright);
    }
}
