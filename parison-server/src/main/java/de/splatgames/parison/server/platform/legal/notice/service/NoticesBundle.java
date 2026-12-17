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
package de.splatgames.parison.server.platform.legal.notice.service;

import de.splatgames.parison.server.platform.legal.notice.dto.LicenseText;
import de.splatgames.parison.server.platform.legal.notice.dto.NoticeComponent;
import de.splatgames.parison.server.platform.legal.notice.dto.NoticeCounts;
import de.splatgames.parison.server.platform.legal.notice.dto.NoticeText;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The bundle of legal notices as the build writes it to {@value LegalNotices#RESOURCE}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param formatVersion  the version of the format, {@value LegalNotices#FORMAT_VERSION} for this server
 * @param partial        whether part of the shipped software is missing because the build left it out
 * @param partialReasons what is missing and why
 * @param parison        Parison's own notices
 * @param counts         how many components and texts there are
 * @param components     the third-party components
 * @param licenses       the distinct license texts
 * @param notices        the distinct notice texts
 * @author Erik Pförtner
 * @since 0.1.0
 */
record NoticesBundle(
        int formatVersion,
        boolean partial,
        @NotNull List<String> partialReasons,
        @NotNull Parison parison,
        @NotNull NoticeCounts counts,
        @NotNull List<NoticeComponent> components,
        @NotNull List<LicenseText> licenses,
        @NotNull List<NoticeText> notices) {

    /**
     * Validates the components and copies the lists.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    NoticesBundle {
        Objects.requireNonNull(parison, "parison");
        Objects.requireNonNull(counts, "counts");
        partialReasons = List.copyOf(partialReasons);
        components = List.copyOf(components);
        licenses = List.copyOf(licenses);
        notices = List.copyOf(notices);
    }

    /**
     * Parison's own notices in the bundle: its license and {@code NOTICE} file and the fixed texts in every language.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param name            the product name
     * @param publisher       the publisher
     * @param version         the version the bundle was built for
     * @param license         Parison's license as an SPDX id
     * @param licenseKey      the key of Parison's license text among the bundle's license texts
     * @param copyright       Parison's copyright line
     * @param notice          the text of Parison's {@code NOTICE} file
     * @param securityContact the address vulnerabilities are reported to
     * @param texts           the fixed texts by section, then by language
     * @param trademarks      the trademark statements, each by language
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Parison(
            @NotNull String name,
            @NotNull String publisher,
            @NotNull String version,
            @NotNull String license,
            @NotNull String licenseKey,
            @NotNull String copyright,
            @NotNull String notice,
            @NotNull String securityContact,
            @NotNull Map<String, Map<String, String>> texts,
            @NotNull List<Map<String, String>> trademarks) {

        /**
         * Validates the components and copies the collections.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Parison {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(publisher, "publisher");
            Objects.requireNonNull(version, "version");
            Objects.requireNonNull(license, "license");
            Objects.requireNonNull(licenseKey, "licenseKey");
            Objects.requireNonNull(copyright, "copyright");
            Objects.requireNonNull(notice, "notice");
            Objects.requireNonNull(securityContact, "securityContact");
            texts = Map.copyOf(texts);
            trademarks = List.copyOf(trademarks);
        }
    }
}
