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

import de.splatgames.parison.server.platform.legal.notice.dto.ComponentNotice;
import de.splatgames.parison.server.platform.legal.notice.dto.ComponentText;
import de.splatgames.parison.server.platform.legal.notice.dto.LicenseText;
import de.splatgames.parison.server.platform.legal.notice.dto.NoticeComponent;
import de.splatgames.parison.server.platform.legal.notice.dto.NoticeText;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the legal notices the build packaged into the server: that every shipped component is listed with a license
 * Parison may use and a license text, that the elections are applied, and that Parison's own notices are complete in
 * every language.
 *
 * <p>This is the last of the checks on the notices: the build script refuses a component it cannot account for, its
 * own tests check that it does, and this test checks the bundle that actually ships.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PackagedNoticesTest {

    /**
     * The SPDX ids a shipped component may be used under.
     */
    private static final Set<String> ALLOWED = Set.of("0BSD", "Apache-2.0", "BSD-2-Clause", "BSD-3-Clause",
            "CC0-1.0", "EPL-1.0", "EPL-2.0", "ISC", "MIT", "MIT-0", "MPL-2.0", "OFL-1.1");

    /**
     * The packaged bundle.
     */
    private static NoticesBundle bundle;

    /**
     * The components by id.
     */
    private static Map<String, NoticeComponent> components;

    /**
     * Reads the packaged bundle once.
     */
    @BeforeAll
    static void readBundle() {
        bundle = LegalNotices.read(PackagedNoticesTest.class.getClassLoader());
        components = bundle.components().stream()
                .collect(Collectors.toMap(NoticeComponent::id, Function.identity()));
    }

    @Test
    @DisplayName("every component has a license Parison may use and a license text of its own")
    void everyComponentHasAnAllowedLicenseAndText() {
        final Map<String, LicenseText> licenses = bundle.licenses().stream()
                .collect(Collectors.toMap(LicenseText::key, Function.identity()));
        assertThat(bundle.components()).isNotEmpty();
        for (final NoticeComponent component : bundle.components()) {
            assertThat(component.licenses()).as(component.id()).isNotEmpty();
            assertThat(ALLOWED).as(component.id()).containsAll(component.licenses());
            final List<ComponentText> own = component.licenseTexts().stream()
                    .filter((text) -> !text.bundled()).toList();
            assertThat(own).as(component.id() + " has a license text of its own").isNotEmpty();
            for (final ComponentText text : component.licenseTexts()) {
                final LicenseText license = licenses.get(text.key());
                assertThat(license).as(component.id() + " names " + text.key()).isNotNull();
                assertThat(license.text()).isNotBlank();
                assertThat(license.components()).contains(component.id());
            }
            for (final ComponentText ownText : own) {
                assertThat(licenses.get(ownText.key()).ids()).as(component.id())
                        .containsAnyElementsOf(component.licenses());
            }
        }
    }

    @Test
    @DisplayName("ids are unique, every text is listed once, and the notice keys resolve")
    void idsAndKeysAreConsistent() {
        assertThat(components).hasSize(bundle.components().size());
        final Set<String> texts = new HashSet<>();
        for (final LicenseText license : bundle.licenses()) {
            assertThat(texts.add(license.text())).as(license.key() + " is a distinct text").isTrue();
            if ("canonical".equals(license.source())) {
                assertThat(license.canonicalSource()).as(license.key()).startsWith("https://");
            }
        }
        final Set<String> noticeKeys = bundle.notices().stream().map(NoticeText::key).collect(Collectors.toSet());
        for (final NoticeComponent component : bundle.components()) {
            for (final ComponentNotice notice : component.notices()) {
                assertThat(noticeKeys).as(component.id()).contains(notice.key());
            }
        }
    }

    @Test
    @DisplayName("every jar of the runtime class path is either listed or Parison's own, and the starter is listed")
    void everyClassPathJarIsAccountedFor() {
        final List<NoticeComponent> packaged = List.of(
                this.component("maven-org.springframework.boot-spring-boot-loader"),
                this.component("maven-org.springframework.boot-spring-boot-jarmode-tools"));
        assertThat(packaged).allSatisfy(part -> {
            assertThat(part.licenses()).containsExactly("Apache-2.0");
            assertThat(part.version())
                    .isEqualTo(this.component("maven-org.springframework.boot-spring-boot").version());
        });
        assertThat(bundle.counts().maven()).isPositive();
        assertThat(bundle.counts().maven() - packaged.size() + bundle.counts().ownArtifacts())
                .isEqualTo(bundle.counts().classpathArtifacts());
        assertThat(bundle.counts().components()).isEqualTo(bundle.components().size());
        assertThat(this.component("maven-org.springframework-spring-core").licenses()).containsExactly("Apache-2.0");
        assertThat(this.component("maven-de.splatgames.aether.datafixers-aether-datafixers-core")).isNotNull();
    }

    @Test
    @DisplayName("the components offered under a choice of licenses are used under the elected one")
    void electionsAreApplied() {
        this.assertElected("maven-ch.qos.logback-logback-core", "EPL-2.0");
        this.assertElected("maven-ch.qos.logback-logback-classic", "EPL-2.0");
        this.assertElected("maven-jakarta.mail-jakarta.mail-api", "EPL-2.0");
        this.assertElected("maven-org.eclipse.angus-angus-mail", "EPL-2.0");
        this.assertElected("maven-com.h2database-h2", "MPL-2.0");
    }

    @Test
    @DisplayName("the fonts and, unless the web build was skipped, the browser's packages are listed")
    void fontsAndBrowserPackagesAreListed() {
        assertThat(this.component("asset-recursive").licenses()).containsExactly("OFL-1.1");
        assertThat(this.component("asset-ibm-plex-sans-jp").licenses()).containsExactly("OFL-1.1");
        if (bundle.partial()) {
            assertThat(bundle.partialReasons()).isNotEmpty();
            return;
        }
        assertThat(bundle.counts().npm()).isPositive();
        assertThat(this.component("npm-react").licenses()).containsExactly("MIT");
        assertThat(this.component("npm-react-remove-scroll-bar").licenseTexts()).isNotEmpty();
    }

    @Test
    @DisplayName("Parison's own notices name Splatgames.de Software and are complete in every language")
    void parisonNoticesAreComplete() {
        final NoticesBundle.Parison own = bundle.parison();
        assertThat(own.publisher()).isEqualTo("Splatgames.de Software");
        assertThat(own.securityContact()).isEqualTo("security@splatgames.de");
        assertThat(own.license()).isEqualTo("Apache-2.0");
        assertThat(own.notice()).contains("Splatgames.de Software");
        assertThat(bundle.licenses().stream().map(LicenseText::key)).contains(own.licenseKey());
        for (final String section : List.of("about", "scope", "thirdParty", "artwork", "security")) {
            assertThat(own.texts()).as(section).containsKey(section);
            for (final String language : LegalNotices.LANGUAGES) {
                assertThat(own.texts().get(section).get(language)).as(section + "." + language).isNotBlank();
            }
        }
        assertThat(own.texts().get("scope").get("en")).contains("Splatgames.de Software").contains("fork");
        assertThat(own.trademarks()).isNotEmpty();
        assertThat(own.trademarks().getFirst().get("en")).contains("Splatgames.de Software");
    }

    /**
     * Returns a component that must be listed.
     *
     * @param id the component's id
     * @return the component
     */
    @NotNull
    private NoticeComponent component(@NotNull final String id) {
        final NoticeComponent component = components.get(id);
        assertThat(component).as(id + " is listed").isNotNull();
        return component;
    }

    /**
     * Checks that a component is used under the elected license.
     *
     * @param id      the component's id
     * @param elected the elected SPDX id
     */
    private void assertElected(@NotNull final String id, @NotNull final String elected) {
        final NoticeComponent component = this.component(id);
        assertThat(component.elected()).as(id).isEqualTo(elected);
        assertThat(component.licenses()).as(id).containsExactly(elected);
        assertThat(component.electionReason()).as(id).isNotBlank();
    }
}
