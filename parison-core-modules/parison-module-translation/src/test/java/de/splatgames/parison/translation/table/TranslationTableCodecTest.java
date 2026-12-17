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

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.translation.Fixtures;
import de.splatgames.parison.translation.format.CsvFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the stored form of {@link TranslationTable}: its codec, unknown fields and canonical texts and notes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TranslationTableCodecTest {

    /**
     * Reads the JSON text of the tests.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * A stored table with unknown fields on the table and on its entries, in an order the codec keeps.
     */
    private static final String WITH_UNKNOWN_FIELDS = "{\"sourceLocale\":\"en\",\"locales\":[\"en\",\"de\"],"
            + "\"entries\":[{\"id\":\"" + Fixtures.START_ID + "\",\"key\":\"menu.start\",\"texts\":{\"en\":"
            + "{\"text\":\"Start\"}},\"note\":\"Main menu\",\"layout\":{\"screen\":\"title\","
            + "\"max\":[12,2.5,null]},\"approved\":true}],"
            + "\"glossary\":[\"Mira\"],\"style\":\"formal\"}";

    @Test
    @DisplayName("keeps unknown fields of the table and of each entry, and writes them after the known fields")
    void keepsUnknownFields() {
        final TranslationTable table = decode(WITH_UNKNOWN_FIELDS);

        assertThat(table.unknownFields()).containsOnlyKeys("glossary", "style");
        assertThat(List.copyOf(table.unknownFields().keySet())).containsExactly("glossary", "style");
        assertThat(table.entries().getFirst().unknownFields()).containsOnlyKeys("layout", "approved");
        assertThat(encode(table)).isEqualTo(WITH_UNKNOWN_FIELDS);
        assertThat(decode(encode(table))).isEqualTo(table);
    }

    @Test
    @DisplayName("writes unknown fields given in code after the known fields, in their order")
    void writesUnknownFieldsFromCode() {
        final Map<String, JsonNode> fields = new LinkedHashMap<>();
        fields.put("zeta", JsonNodeOps.INSTANCE.createInt(1));
        fields.put("alpha", JsonNodeOps.INSTANCE.createString("a"));
        final TranslationTable table = new TranslationTable("en", List.of("en"), List.of(new TranslationTable.Entry(
                Fixtures.QUIT_ID, "menu.quit", Map.of(), Optional.empty(), Optional.empty(), OptionalInt.empty(),
                Map.of(), Map.of("extra", JsonNodeOps.INSTANCE.createBoolean(false)))), false, fields);

        assertThat(encode(table)).isEqualTo("{\"sourceLocale\":\"en\",\"locales\":[\"en\"],\"entries\":[{\"id\":\""
                + Fixtures.QUIT_ID + "\",\"key\":\"menu.quit\",\"texts\":{},\"extra\":false}],\"zeta\":1,"
                + "\"alpha\":\"a\"}");
    }

    @Test
    @DisplayName("shares no node with its callers, so changing one changes neither the table nor what it writes")
    void copiesUnknownFields() {
        final ObjectNode context = (ObjectNode) MAPPER.readTree("{\"screen\":\"title\"}");
        final TranslationTable table = new TranslationTable("en", List.of("en"), List.of(), false, Map.of("context",
                context));
        context.put("screen", "changed");
        ((ObjectNode) table.unknownFields().get("context")).put("screen", "changed too");
        final JsonNode stored = TranslationTable.CODEC.encodeStart(JsonNodeOps.INSTANCE, table)
                .getOrThrow(AssertionError::new);
        ((ObjectNode) stored.get("context")).put("screen", "changed in the output");

        assertThat(table.unknownFields().get("context").get("screen").asString()).isEqualTo("title");
        assertThat(encode(table)).contains("\"context\":{\"screen\":\"title\"}");
        assertThatThrownBy(() -> table.unknownFields().put("x", context))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("rejects an unknown field named like a known one, and null names and values")
    void rejectsKnownNamesAsUnknownFields() {
        assertThatThrownBy(() -> new TranslationTable("en", List.of("en"), List.of(), false, Map.of("locales",
                JsonNodeOps.INSTANCE.emptyList())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("TranslationTable reads the field locales itself; it cannot be an unknown field");
        assertThatThrownBy(() -> new TranslationTable.Entry(Fixtures.QUIT_ID, "menu.quit", Map.of(),
                Optional.empty(), Optional.empty(), OptionalInt.empty(), Map.of(), Map.of("note",
                JsonNodeOps.INSTANCE.createString("x"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Entry reads the field note itself; it cannot be an unknown field");
        final Map<String, JsonNode> nullValue = new LinkedHashMap<>();
        nullValue.put("x", null);
        assertThatThrownBy(() -> new TranslationTable("en", List.of("en"), List.of(), false, nullValue))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("unknownFields value");
    }

    @Test
    @DisplayName("drops an empty note and empty texts, in code and when reading")
    void dropsEmptyNoteAndTexts() {
        final TranslationTable.Entry entry = new TranslationTable.Entry(Fixtures.QUIT_ID, "menu.quit",
                Fixtures.texts("en", "Quit", "de", ""), Optional.of(""));

        assertThat(entry.note()).isEmpty();
        assertThat(entry.texts()).containsExactly(Map.entry("en", TranslationTable.Text.of("Quit")));
        final TranslationTable read = decode("{\"sourceLocale\":\"en\",\"locales\":[\"en\",\"de\"],\"entries\":[{"
                + "\"id\":\"" + Fixtures.QUIT_ID + "\",\"key\":\"menu.quit\",\"texts\":{\"en\":{\"text\":"
                + "\"Quit\"},\"de\":{\"text\":\"\"}},\"note\":\"\"}]}");
        assertThat(read.entries().getFirst()).isEqualTo(entry);
        assertThat(encode(read)).isEqualTo("{\"sourceLocale\":\"en\",\"locales\":[\"en\",\"de\"],\"entries\":[{"
                + "\"id\":\"" + Fixtures.QUIT_ID + "\",\"key\":\"menu.quit\",\"texts\":{\"en\":{\"text\":"
                + "\"Quit\"}}}]}");
    }

    @Test
    @DisplayName("reads missing collections as empty and refuses null, wrong types and missing required fields")
    void readsTheStoredShape() {
        assertThat(decode("{\"sourceLocale\":\"en\",\"locales\":[\"en\"]}").entries()).isEmpty();
        assertThat(decode("{\"sourceLocale\":\"en\",\"locales\":[\"en\"],\"entries\":[{\"id\":\""
                + Fixtures.QUIT_ID + "\",\"key\":\"menu.quit\"}]}").entries().getFirst().texts()).isEmpty();
        assertThat(error("{\"locales\":[\"en\"]}")).isEqualTo("Missing field 'sourceLocale' of TranslationTable");
        assertThat(error("{\"sourceLocale\":\"en\"}")).isEqualTo("TranslationTable rejected the decoded values: "
                + "A translation table needs at least one locale");
        assertThat(error("{\"sourceLocale\":\"en\",\"locales\":null}")).startsWith("TranslationTable.locales: ");
        assertThat(error("{\"sourceLocale\":\"en\",\"locales\":[\"en\"],\"entries\":[{\"id\":\"" + Fixtures.QUIT_ID
                + "\",\"key\":\"a\",\"note\":null}]}")).startsWith("TranslationTable.entries[0]: Entry.note: ");
        assertThat(error("{\"sourceLocale\":\"en\",\"locales\":[\"en\"],\"entries\":[{\"id\":\"" + Fixtures.QUIT_ID
                + "\",\"key\":\"a\",\"texts\":{\"en\":5}}]}"))
                .isEqualTo("TranslationTable.entries[0]: Entry.texts.en: Invalid text object: a text is a map with a "
                        + "field text");
        assertThat(error("{\"sourceLocale\":\"en\",\"locales\":[\"en\"],\"entries\":[{\"id\":\"" + Fixtures.QUIT_ID
                + "\"}]}")).isEqualTo("TranslationTable.entries[0]: Missing field 'key' of Entry");
        assertThat(error("[]")).isEqualTo("TranslationTable must be a map");
    }

    @Test
    @DisplayName("checks the locales before the entries, so broken locales are reported first")
    void reportsLocalesBeforeEntries() {
        assertThat(error("{\"sourceLocale\":\"en\",\"locales\":[\"EN\",\"en\"],\"entries\":[{\"id\":\"bad\","
                + "\"key\":\"a\"}]}"))
                .isEqualTo("TranslationTable rejected the decoded values: Invalid locale \"EN\"; use a language tag "
                        + "such as en, de or pt-BR");
        assertThat(error("{\"sourceLocale\":\"en\",\"locales\":[\"en\"],\"entries\":[{\"id\":\"bad\","
                + "\"key\":\"a\"}]}"))
                .isEqualTo("TranslationTable.entries[0]: Entry rejected the decoded values: Invalid entry id "
                        + "\"bad\" of key a");
    }

    @Test
    @DisplayName("refuses locales that differ only in case, in code and when reading")
    void refusesLocalesThatDifferInCase() {
        assertThatThrownBy(() -> new TranslationTable("en", List.of("en", "pt-BR", "pt-br"), List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The locale pt-br is listed twice, as pt-BR; language tags do not distinguish case");
        assertThat(error("{\"sourceLocale\":\"en\",\"locales\":[\"en\",\"zh-Hant\",\"zh-HANT\"]}"))
                .isEqualTo("TranslationTable rejected the decoded values: The locale zh-HANT is listed twice, as "
                        + "zh-Hant; language tags do not distinguish case");
        assertThatThrownBy(() -> new TranslationTable("pt-br", List.of("pt-BR"), List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The source locale pt-br is not one of the locales [pt-BR]");
    }

    @Test
    @DisplayName("keeps the unknown fields of the table and of updated entries through a CSV import")
    void keepsUnknownFieldsThroughCsvImport() {
        final TranslationTable current = decode(WITH_UNKNOWN_FIELDS);

        final DataResult<TranslationTable> read = new CsvFormat().read(FileSet.builder().text("translations.csv",
                "key,en,de\nmenu.start,Start,Starten\nmenu.quit,Quit,Beenden\n").build(), current);

        final TranslationTable imported = read.result().orElseThrow();
        assertThat(imported.unknownFields()).isEqualTo(current.unknownFields());
        assertThat(imported.entries().getFirst().unknownFields())
                .isEqualTo(current.entries().getFirst().unknownFields());
        assertThat(imported.entries().get(1).unknownFields()).isEmpty();
    }

    /**
     * Decodes a stored table.
     *
     * @param json the stored JSON text
     * @return the table
     */
    @NotNull
    private static TranslationTable decode(@NotNull final String json) {
        return TranslationTable.CODEC.parse(JsonNodeOps.INSTANCE, MAPPER.readTree(json))
                .getOrThrow(AssertionError::new);
    }

    /**
     * Encodes a table.
     *
     * @param table the table
     * @return the stored JSON text
     */
    @NotNull
    private static String encode(@NotNull final TranslationTable table) {
        return MAPPER.writeValueAsString(TranslationTable.CODEC.encodeStart(JsonNodeOps.INSTANCE, table)
                .getOrThrow(AssertionError::new));
    }

    /**
     * Decodes a stored table that the codec must refuse.
     *
     * @param json the stored JSON text
     * @return the error message
     */
    @NotNull
    private static String error(@NotNull final String json) {
        return TranslationTable.CODEC.parse(JsonNodeOps.INSTANCE, MAPPER.readTree(json)).error().orElseThrow();
    }
}
