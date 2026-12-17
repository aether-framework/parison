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

package de.splatgames.parison.module.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the rules and the lookup of {@link LocalizedText}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LocalizedTextTest {

    /**
     * A text with three translations.
     */
    private static final LocalizedText NAME = LocalizedText.of("Dialogue", Map.of("de", "Dialoge", "ja", "会話",
            "zh-Hant", "對話"));

    @Test
    @DisplayName("finds the exact tag, ignoring case")
    void findsExactTag() {
        assertThat(NAME.in("de")).isEqualTo("Dialoge");
        assertThat(NAME.in("DE")).isEqualTo("Dialoge");
        assertThat(NAME.in("zh-hant")).isEqualTo("對話");
    }

    @Test
    @DisplayName("falls back from a longer tag to its language, then to the text")
    void fallsBack() {
        assertThat(NAME.in("de-AT")).isEqualTo("Dialoge");
        assertThat(NAME.in("zh-Hant-TW")).isEqualTo("對話");
        assertThat(NAME.in("fr")).isEqualTo("Dialogue");
        assertThat(NAME.in("zh-Hans")).isEqualTo("Dialogue");
        assertThat(NAME.in("")).isEqualTo("Dialogue");
        assertThat(LocalizedText.of("Plain").in("de")).isEqualTo("Plain");
    }

    @Test
    @DisplayName("sorts and freezes the translations")
    void sortsTranslations() {
        assertThat(NAME.translations().keySet()).containsExactly("de", "ja", "zh-Hant");
        assertThatThrownBy(() -> NAME.translations().put("fr", "x")).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("rejects blank, long and multi-line texts, naming which one")
    void rejectsBadTexts() {
        assertThatThrownBy(() -> LocalizedText.of(" ")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The text is blank");
        assertThatThrownBy(() -> LocalizedText.of("a".repeat(201))).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The text is 201 characters long, the maximum is 200");
        assertThatThrownBy(() -> LocalizedText.of("a\nb")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The text contains a control character such as a line break");
        assertThatThrownBy(() -> LocalizedText.of("ok", Map.of("de", "")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The translation for \"de\" is blank");
    }

    @Test
    @DisplayName("rejects tags that are not language tags or repeat a language")
    void rejectsBadTags() {
        assertThatThrownBy(() -> LocalizedText.of("ok", Map.of("not a tag", "x")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not a well-formed BCP 47");
        assertThatThrownBy(() -> LocalizedText.of("ok", Map.of("de", "a", "DE", "b")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("are for the same language");
        assertThatThrownBy(() -> LocalizedText.of("ok", null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> NAME.in(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("two texts are equal when text and translations are equal, whatever the map order")
    void equality() {
        assertThat(LocalizedText.of("a", Map.of("de", "b", "ja", "c")))
                .isEqualTo(LocalizedText.of("a", Map.of("ja", "c", "de", "b")));
        assertThat(LocalizedText.of("a")).isNotEqualTo(LocalizedText.of("a", Map.of("de", "b")));
    }
}
