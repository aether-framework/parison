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

package de.splatgames.parison.translation.table;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.module.api.work.ProgressState;
import de.splatgames.parison.translation.Fixtures;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests the rules of {@link TranslationTable} and its entries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TranslationTableTest {

    @Test
    @DisplayName("starts empty with English as its only locale")
    void startsEmpty() {
        assertThat(TranslationTable.empty()).isEqualTo(new TranslationTable("en", List.of("en"), List.of()));
    }

    @Test
    @DisplayName("finds a row by its id in every copy of the table, and is equal to a table of the same entries")
    void findsRowById() {
        final TranslationTable.Entry first =
                TranslationTable.Entry.create("a", Fixtures.texts("en", "A"), Optional.empty());
        final TranslationTable.Entry second =
                TranslationTable.Entry.create("b", Fixtures.texts("en", "B"), Optional.empty());
        final TranslationTable table = new TranslationTable("en", List.of("en"), List.of(first, second));

        assertThat(table.row(second.id())).contains(second);
        assertThat(table.row("b")).isEmpty();
        assertThat(table.withEntries(List.of(first)).row(second.id())).isEmpty();
        assertThat(table.withEntries(table.entries())).isEqualTo(table).hasSameHashCodeAs(table);
        assertThat(table.entries()).isEqualTo(List.of(first, second));
        assertThatThrownBy(() -> table.entries().add(first)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> table.entries().set(0, second)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> table.entries().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("reports one language facet per target locale, without the source locale")
    void reportsProgressPerTargetLocale() {
        final TranslationTable table = new TranslationTable("en", List.of("de", "en", "ja"), List.of(
                TranslationTable.Entry.create("a", Fixtures.texts("en", "A", "de", "A", "ja", "  "), Optional.empty()),
                TranslationTable.Entry.create("b", Fixtures.texts("en", "B", "de", "B"), Optional.empty()),
                TranslationTable.Entry.create("c", Fixtures.texts("en", "C", "ja", "\u30b7"), Optional.empty())));

        assertThat(table.progress()).containsExactly(
                ProgressFacet.language("de", Map.of(ProgressState.DONE, 2, ProgressState.MISSING, 1)),
                ProgressFacet.language("ja", Map.of(ProgressState.DONE, 1, ProgressState.MISSING, 2)));
        assertThat(table.progress()).extracting(ProgressFacet::done, ProgressFacet::total)
                .containsExactly(tuple(2, 3), tuple(1, 3));
    }

    @Test
    @DisplayName("reports nothing for a table with only its source locale, and zero of zero for one without entries")
    void reportsProgressOfSmallTables() {
        assertThat(TranslationTable.empty().progress()).isEmpty();
        assertThat(new TranslationTable("en", List.of("en", "fr"), List.of()).progress())
                .containsExactly(ProgressFacet.language("fr", 0, 0));
    }

    @Test
    @DisplayName("reports a locale that is no well-formed language tag as a plain facet")
    void reportsOddLocalesAsPlainFacets() {
        final TranslationTable table = new TranslationTable("en", List.of("en", "en-ab-cd"), List.of(
                TranslationTable.Entry.create("a", Fixtures.texts("en", "A", "en-ab-cd", "A"), Optional.empty())));

        assertThat(table.progress()).containsExactly(ProgressFacet.of("en-ab-cd", Map.of(ProgressState.DONE, 1)));
        assertThat(table.progress().getFirst().kind()).isEqualTo(ProgressFacet.Kind.PLAIN);
    }

    @Test
    @DisplayName("finds entries by key")
    void findsEntriesByKey() {
        assertThat(Fixtures.table().entry("menu.quit")).hasValueSatisfying(
                entry -> assertThat(entry.id()).isEqualTo(Fixtures.QUIT_ID));
        assertThat(Fixtures.table().entry("missing")).isEmpty();
    }

    @Test
    @DisplayName("drops empty texts and keeps the order of the others")
    void dropsEmptyTexts() {
        final TranslationTable.Entry entry = TranslationTable.Entry.create("a",
                Fixtures.texts("de", "Hallo", "en", "", "ja", "やあ"), Optional.empty());

        assertThat(entry.texts()).containsExactly(Map.entry("de", TranslationTable.Text.of("Hallo")),
                Map.entry("ja", TranslationTable.Text.of("やあ")));
        assertThat(StableIds.isValid(entry.id())).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "de", "pt-BR", "zh-Hant-TW", "yue", "es-419"})
    @DisplayName("accepts simplified BCP 47 locales")
    void acceptsLocales(@NotNull final String locale) {
        assertThat(TranslationTable.isValidLocale(locale)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "e", "EN", "en_US", "en-", "en-x", "english", "en-123456789"})
    @DisplayName("rejects malformed locales")
    void rejectsLocales(@NotNull final String locale) {
        assertThat(TranslationTable.isValidLocale(locale)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "menu start", "menü", "a\\nb"})
    @DisplayName("rejects malformed keys")
    void rejectsKeys(@NotNull final String key) {
        assertThat(TranslationTable.isValidKey(key)).isFalse();
        assertThatThrownBy(() -> TranslationTable.Entry.create(key, Map.of(), Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid key \"" + key + "\"; use 1 to 200 ASCII letters, digits and . _ - : /");
    }

    @Test
    @DisplayName("accepts keys up to the maximum length with all allowed characters")
    void acceptsKeys() {
        assertThat(TranslationTable.isValidKey("starely:dialog/mira.hello_1-a")).isTrue();
        assertThat(TranslationTable.isValidKey("k".repeat(200))).isTrue();
        assertThat(TranslationTable.isValidKey("k".repeat(201))).isFalse();
    }

    @Test
    @DisplayName("rejects tables that break a rule, naming it")
    void rejectsBrokenTables() {
        final TranslationTable.Entry start = Fixtures.table().entries().getFirst();
        final TranslationTable.Entry copy = TranslationTable.Entry.create("menu.start", Map.of(), Optional.empty());

        assertThatThrownBy(() -> new TranslationTable("en", List.of(), List.of()))
                .hasMessage("A translation table needs at least one locale");
        assertThatThrownBy(() -> new TranslationTable("en", List.of("en", "EN"), List.of()))
                .hasMessage("Invalid locale \"EN\"; use a language tag such as en, de or pt-BR");
        assertThatThrownBy(() -> new TranslationTable("en", List.of("en", "en"), List.of()))
                .hasMessage("The locale en is listed twice");
        assertThatThrownBy(() -> new TranslationTable("fr", List.of("en"), List.of()))
                .hasMessage("The source locale fr is not one of the locales [en]");
        assertThatThrownBy(() -> new TranslationTable("en", List.of("en", "de", "ja"), List.of(start, start)))
                .hasMessage("The entry id " + Fixtures.START_ID + " is used twice");
        assertThatThrownBy(() -> new TranslationTable("en", List.of("en", "de", "ja"), List.of(start, copy)))
                .hasMessage("The key menu.start is used twice");
        assertThatThrownBy(() -> new TranslationTable("en", List.of("en"), List.of(start)))
                .hasMessage("The entry menu.start has a text in de, which is not one of the locales [en]");
        assertThatThrownBy(() -> new TranslationTable.Entry("not-an-id", "a", Map.of(), Optional.empty()))
                .hasMessage("Invalid entry id \"not-an-id\" of key a");
    }
}
