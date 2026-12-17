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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.platform.legal.notice.dto.ParisonNotices;
import de.splatgames.parison.server.platform.legal.notice.dto.SecurityInformation;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the legal notices service on small bundles: reading and refusing a bundle, choosing the language, and the
 * security contact file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LegalNoticesTest {

    /**
     * A minimal bundle; {@code FORMAT} stands for the format version, {@code KEY} for the key of Parison's license
     * text.
     */
    private static final String BUNDLE = """
            {"formatVersion": FORMAT, "partial": false, "partialReasons": [], "future": "ignored",
             "parison": {"name": "Parison", "publisher": "Splatgames.de Software", "version": "1.0",
              "license": "Apache-2.0", "licenseKey": "KEY", "copyright": "Copyright 2026 Splatgames.de Software",
              "notice": "Parison NOTICE", "securityContact": "security@splatgames.de",
              "texts": {"about": {"en": "About", "de": "Über", "ja": "概要"},
                        "scope": {"en": "Scope", "de": "Geltung", "ja": "範囲"},
                        "thirdParty": {"en": "Third", "de": "Dritte", "ja": "第三者"},
                        "artwork": {"en": "Art", "de": "Kunst"},
                        "security": {"en": "Report", "de": "Melden", "ja": "報告"}},
              "trademarks": [{"en": "Marks", "de": "Marken", "ja": "商標"}]},
             "counts": {"components": 1, "maven": 1, "npm": 0, "assets": 0, "classpathArtifacts": 2,
              "ownArtifacts": 1, "licenses": 1, "notices": 1, "canonicalTexts": 0},
             "components": [{"id": "maven-org.example-core", "ecosystem": "maven", "kind": "library",
              "group": "org.example", "name": "core", "displayName": "Core", "version": "1.0", "url": null,
              "declaredLicense": "Apache-2.0", "licenses": ["Apache-2.0"], "elected": null, "electionReason": null,
              "licenseTexts": [{"key": "license-a", "file": "META-INF/LICENSE", "source": "component",
               "bundled": false}],
              "notices": [{"key": "notice-a", "file": "META-INF/NOTICE"}], "copyright": []}],
             "licenses": [{"key": "license-a", "ids": ["Apache-2.0"], "source": "component",
              "canonicalSource": null, "components": ["maven-org.example-core"], "text": "Apache License"}],
             "notices": [{"key": "notice-a", "components": ["maven-org.example-core"], "text": "Core NOTICE"}]}
            """;

    @Test
    @DisplayName("a bundle is read, unknown fields ignored, and its texts found by key")
    void readsBundle() {
        final LegalNotices notices = new LegalNotices(parse(LegalNotices.FORMAT_VERSION, "license-a"), "2.0");

        assertThat(notices.overview().components()).hasSize(1);
        assertThat(notices.overview().licenses().getFirst().key()).isEqualTo("license-a");
        assertThat(notices.license("license-a")).hasValueSatisfying(
                (license) -> assertThat(license.text()).isEqualTo("Apache License"));
        assertThat(notices.notice("notice-a")).hasValueSatisfying(
                (notice) -> assertThat(notice.text()).isEqualTo("Core NOTICE"));
        assertThat(notices.license("license-b")).isEmpty();
        assertThat(notices.notice("license-a")).isEmpty();
    }

    @Test
    @DisplayName("a bundle of another format version, a broken bundle and one without Parison's license are refused")
    void refusesBadBundles() {
        assertThatThrownBy(() -> parse(LegalNotices.FORMAT_VERSION + 1, "license-a"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("format version");
        assertThatThrownBy(() -> LegalNotices.parse(stream("{\"formatVersion\": 1")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("not a valid bundle");
        assertThatThrownBy(() -> LegalNotices.parse(stream("{\"formatVersion\": 1}")))
                .isInstanceOf(IllegalStateException.class);
        final NoticesBundle withoutLicense = parse(LegalNotices.FORMAT_VERSION, "license-missing");
        assertThatThrownBy(() -> new LegalNotices(withoutLicense, "2.0"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Parison's own license");
    }

    @Test
    @DisplayName("the language is picked from a tag, and any other language or none gets English")
    void picksLanguage() {
        assertThat(LegalNotices.language(null)).isEqualTo("en");
        assertThat(LegalNotices.language(" ")).isEqualTo("en");
        assertThat(LegalNotices.language("fr")).isEqualTo("en");
        assertThat(LegalNotices.language("de-DE")).isEqualTo("de");
        assertThat(LegalNotices.language("JA_jp")).isEqualTo("ja");
        assertThat(LegalNotices.language("deu")).isEqualTo("en");
    }

    @Test
    @DisplayName("Parison's notices carry the running version and fall back to English for a missing language")
    void localizesParisonNotices() {
        final LegalNotices notices = new LegalNotices(parse(LegalNotices.FORMAT_VERSION, "license-a"), "2.0");

        final ParisonNotices german = notices.parison("de");
        assertThat(german.language()).isEqualTo("de");
        assertThat(german.version()).isEqualTo("2.0");
        assertThat(german.about()).isEqualTo("Über");
        assertThat(german.trademarks()).containsExactly("Marken");
        assertThat(german.licenseText()).isEqualTo("Apache License");
        assertThat(notices.parison("ja").artwork()).isEqualTo("Art");
        assertThat(notices.parison("fr").scope()).isEqualTo("Scope");

        final SecurityInformation security = notices.security("ja");
        assertThat(security.contact()).isEqualTo("security@splatgames.de");
        assertThat(security.publisher()).isEqualTo("Splatgames.de Software");
        assertThat(security.text()).isEqualTo("報告");
        assertThat(security.securityTxt()).isEqualTo("/.well-known/security.txt");
    }

    @Test
    @DisplayName("security.txt names the contact and expires half a year after the start of the day")
    void writesSecurityTxt() {
        final LegalNotices notices = new LegalNotices(parse(LegalNotices.FORMAT_VERSION, "license-a"), "2.0");

        assertThat(notices.securityTxt(Instant.parse("2026-12-11T20:15:30.123Z"))).isEqualTo("""
                # Parison, published by Splatgames.de Software.
                # This contact is for vulnerabilities in Parison itself. Questions about this server,
                # its accounts or its data go to the people who run it.
                Contact: mailto:security@splatgames.de
                Expires: 2027-06-09T00:00:00Z
                Preferred-Languages: en, de, ja
                """);
    }

    /**
     * Parses the minimal bundle.
     *
     * @param formatVersion the format version to write
     * @param licenseKey    the key of Parison's license text to write
     * @return the bundle
     */
    @NotNull
    private static NoticesBundle parse(final int formatVersion, @NotNull final String licenseKey) {
        final String text = BUNDLE.replace("FORMAT", Integer.toString(formatVersion)).replace("KEY", licenseKey);
        return LegalNotices.parse(stream(text));
    }

    /**
     * Returns a stream of a text.
     *
     * @param text the text
     * @return its UTF-8 bytes as a stream
     */
    @NotNull
    private static ByteArrayInputStream stream(@NotNull final String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }
}
