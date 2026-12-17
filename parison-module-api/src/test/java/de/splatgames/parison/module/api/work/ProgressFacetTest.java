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

package de.splatgames.parison.module.api.work;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the rules of {@link ProgressFacet}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProgressFacetTest {

    @Test
    @DisplayName("the factories set the kind and keep id and counts")
    void factoriesSetKind() {
        assertThat(ProgressFacet.language("pt-BR", 298, 340))
                .isEqualTo(new ProgressFacet(ProgressFacet.Kind.LANGUAGE, "pt-BR", 298, 340));
        assertThat(ProgressFacet.of("dialogue", 12, 40))
                .isEqualTo(new ProgressFacet(ProgressFacet.Kind.PLAIN, "dialogue", 12, 40));
    }

    @Test
    @DisplayName("accepts the limits: zero of zero, all done, and an id of 64 characters")
    void acceptsLimits() {
        assertThat(ProgressFacet.of("empty", 0, 0).complete()).isTrue();
        assertThat(ProgressFacet.of("all", 5, 5).complete()).isTrue();
        assertThat(ProgressFacet.of("some", 4, 5).complete()).isFalse();
        assertThat(ProgressFacet.of("x".repeat(64), 0, 1).id()).hasSize(64);
        assertThat(ProgressFacet.of("Dialog üß 😀", 0, 1).id()).isEqualTo("Dialog üß "
                + "😀");
    }

    @Test
    @DisplayName("rejects negative counts and more done than total")
    void rejectsBadCounts() {
        assertThatThrownBy(() -> ProgressFacet.of("lines", -1, 3)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The progress facet lines has negative counts (-1 of 3); count from 0");
        assertThatThrownBy(() -> ProgressFacet.of("lines", 0, -3)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The progress facet lines has negative counts (0 of -3); count from 0");
        assertThatThrownBy(() -> ProgressFacet.language("ja", 4, 3)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The progress facet ja has more done than total items (4 of 3)");
    }

    @Test
    @DisplayName("rejects blank, overlong and multi-line plain ids")
    void rejectsBadPlainIds() {
        assertThatThrownBy(() -> ProgressFacet.of(" ", 0, 1)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A progress facet id must not be blank");
        assertThatThrownBy(() -> ProgressFacet.of("", 0, 1)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A progress facet id must not be blank");
        assertThatThrownBy(() -> ProgressFacet.of("x".repeat(65), 0, 1)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The progress facet id \"" + "x".repeat(64) + "...\" has 65 characters; the maximum is 64");
        assertThatThrownBy(() -> ProgressFacet.of("two\nlines", 0, 1)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The progress facet id \"two\nlines\" contains a control character such as a line break; "
                        + "use a short single-line name");
        assertThatThrownBy(() -> ProgressFacet.of("cr\r", 0, 1)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("contains a control character");
    }

    @Test
    @DisplayName("accepts well-formed language tags as written and rejects others")
    void checksLanguageTags() {
        assertThat(ProgressFacet.language("zh-Hant-TW", 0, 1).id()).isEqualTo("zh-Hant-TW");
        assertThat(ProgressFacet.language("EN", 0, 1).id()).as("kept as written").isEqualTo("EN");
        assertThat(ProgressFacet.isLanguageTag("ja")).isTrue();
        assertThat(ProgressFacet.isLanguageTag("de-CH-1996")).isTrue();
        assertThat(ProgressFacet.isLanguageTag("en-x-pirate")).isTrue();
        assertThat(ProgressFacet.isLanguageTag("")).isFalse();
        assertThat(ProgressFacet.isLanguageTag("en_US")).isFalse();
        assertThat(ProgressFacet.isLanguageTag("en-ab-cd")).isFalse();
        assertThat(ProgressFacet.isLanguageTag("dialogue lines")).isFalse();
        assertThat(ProgressFacet.isLanguageTag(" en")).isFalse();
        assertThatThrownBy(() -> ProgressFacet.language("en_US", 0, 1)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The language progress facet id \"en_US\" is not a well-formed BCP 47 language tag; use a "
                        + "tag such as en, ja, pt-BR or zh-Hant-TW, or ProgressFacet.of(...) for a facet that is not "
                        + "a language");
        assertThatThrownBy(() -> ProgressFacet.language("", 0, 1)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("The language progress facet id \"\" is not a well-formed BCP 47");
    }

    @Test
    @DisplayName("rejects null right away")
    void rejectsNull() {
        assertThatThrownBy(() -> ProgressFacet.language(null, 0, 1)).isInstanceOf(NullPointerException.class)
                .hasMessage("id");
        assertThatThrownBy(() -> ProgressFacet.of(null, 0, 1)).isInstanceOf(NullPointerException.class)
                .hasMessage("id");
        assertThatThrownBy(() -> new ProgressFacet(null, "a", 0, 1)).isInstanceOf(NullPointerException.class)
                .hasMessage("kind");
        assertThatThrownBy(() -> ProgressFacet.isLanguageTag(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("text");
    }
}
