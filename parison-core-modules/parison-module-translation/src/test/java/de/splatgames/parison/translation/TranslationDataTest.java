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

package de.splatgames.parison.translation;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.module.api.work.ProgressState;
import de.splatgames.parison.translation.table.TextState;
import de.splatgames.parison.translation.table.TranslationTable;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the data versions of translation tables and the fix from version 1 to 2, on the golden version 1 table, on
 * every translation document of the demo project, and on the names that collide with fields of version 2.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TranslationDataTest {

    /**
     * Reads and writes the JSON of the tests.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    @DisplayName("is at version 4, and the module's declaration of it has no problem")
    void declaresVersionFour() {
        assertThat(TranslationData.CURRENT).isEqualTo(new DataVersion(5));
        assertThat(new TranslationData.TextObjects().fromVersion()).isEqualTo(new DataVersion(1));
        assertThat(new TranslationData.TextObjects().toVersion()).isEqualTo(new DataVersion(2));
        assertThat(new TranslationData.TextObjects().name()).isEqualTo("text-objects");
        assertThat(new TranslationData.OwnerFields().fromVersion()).isEqualTo(new DataVersion(2));
        assertThat(new TranslationData.OwnerFields().toVersion()).isEqualTo(new DataVersion(3));
        assertThat(new TranslationData.OwnerFields().name()).isEqualTo("owner-fields");
        assertThat(new TranslationData.SpeakerRefFields().fromVersion()).isEqualTo(new DataVersion(3));
        assertThat(new TranslationData.SpeakerRefFields().toVersion()).isEqualTo(new DataVersion(4));

        assertThat(new TranslationData.AsideReasons().fromVersion()).isEqualTo(new DataVersion(4));
        assertThat(new TranslationData.AsideReasons().toVersion()).isEqualTo(new DataVersion(5));
        assertThat(new TranslationData.SpeakerRefFields().name()).isEqualTo("speaker-ref-fields");
        assertThat(ModuleDefinition.of(new TranslationModule())
                .document(TranslationModule.TABLE).orElseThrow().currentVersion()).isEqualTo(new DataVersion(5));
    }

    @Test
    @DisplayName("migrates the golden version 1 table to exactly the golden migrated table, field order included")
    void migratesTheGoldenTable() throws IOException {
        final JsonNode migrated = fix(WebContractTest.fixture("table-v1.json"));

        assertThat(MAPPER.writeValueAsString(migrated))
                .isEqualTo(MAPPER.writeValueAsString(WebContractTest.fixture("table-v1-migrated.json")));
    }

    @Test
    @DisplayName("the migrated golden table decodes, keeps every text and takes every translation as current")
    void decodesTheMigratedGoldenTable() throws IOException {
        final TranslationTable table = decode(WebContractTest.fixture("table-v1-migrated.json"));
        final TranslationTable.Entry fire = table.entry("dialog.fire").orElseThrow();

        assertThat(fire.speaker()).hasValue("Mira");
        assertThat(fire.maxLength()).hasValue(12);
        assertThat(fire.earlierSources()).isEmpty();
        assertThat(fire.unknownFields()).containsOnlyKeys("v1.earlierSources");
        assertThat(table.review()).isFalse();
        assertThat(table.unknownFields()).containsOnlyKeys("glossary", "v1.review");
        assertThat(table.entry("menu.start").orElseThrow().unknownFields()).containsOnlyKeys("approved", "v4.context");
        assertThat(table.entry("dialog.greeting").orElseThrow().unknownFields())
                .containsExactly(Map.entry("v1.v1.speaker", MAPPER.readTree("\"\"")),
                        Map.entry("v1.speaker", MAPPER.readTree("\"taken\"")),
                        Map.entry("v1.maxLength", MAPPER.readTree("\"long\"")));
        assertThat(table.entry("hud.blank").orElseThrow().texts()).containsOnlyKeys("en", "de");
        assertThat(table.entry("no.source").orElseThrow().texts().get("de").basis()).isEmpty();
        assertThat(table.progress()).containsExactly(
                ProgressFacet.language("de", Map.of(ProgressState.DONE, 2, ProgressState.PROBLEM, 1,
                        ProgressState.MISSING, 4)),
                ProgressFacet.language("ja", Map.of(ProgressState.DONE, 2, ProgressState.MISSING, 5)),
                ProgressFacet.language("pt-BR", Map.of(ProgressState.MISSING, 7)));
    }

    @Test
    @DisplayName("migrates every translation document of the demo project without losing or changing a text")
    void migratesTheDemoProject() throws IOException {
        final JsonNode documents = resource("/migration/preview-v1.json").get("documents");
        int entries = 0;
        int texts = 0;

        assertThat(documents).hasSize(14);
        for (final JsonNode document : documents) {
            final String name = document.get("name").asString();
            final JsonNode v1 = document.get("content");
            assertThat(document.get("dataVersion").asInt()).as(name).isEqualTo(1);

            final TranslationTable table = decode(fix(v1));

            final String sourceLocale = v1.get("sourceLocale").asString();
            assertThat(table.entries()).as(name).hasSize(v1.get("entries").size());
            for (int index = 0; index < table.entries().size(); index++) {
                final JsonNode stored = v1.get("entries").get(index);
                final TranslationTable.Entry entry = table.entries().get(index);
                entries++;
                assertThat(entry.id()).isEqualTo(stored.get("id").asString());
                assertThat(entry.key()).isEqualTo(stored.get("key").asString());
                assertThat(entry.note()).isEqualTo(stored.has("note")
                        ? Optional.of(stored.get("note").asString()).filter(note -> !note.isEmpty())
                        : Optional.empty());
                final List<String> storedLocales = new ArrayList<>();
                for (final Map.Entry<String, JsonNode> text : stored.get("texts").properties()) {
                    if (!text.getValue().asString().isEmpty()) {
                        storedLocales.add(text.getKey());
                    }
                }
                assertThat(List.copyOf(entry.texts().keySet())).as("%s %s", name, entry.key())
                        .isEqualTo(storedLocales);
                for (final Map.Entry<String, TranslationTable.Text> text : entry.texts().entrySet()) {
                    texts++;
                    final String locale = text.getKey();
                    final TranslationTable.Text value = text.getValue();
                    assertThat(value.text()).isEqualTo(stored.get("texts").get(locale).asString());
                    assertThat(value.draft()).isFalse();
                    assertThat(value.approved()).isEmpty();
                    assertThat(value.basis()).as("%s %s %s", name, entry.key(), locale).isEqualTo(
                            locale.equals(sourceLocale) ? Optional.empty() : table.sourceHash(entry));
                    assertThat(table.state(entry, locale)).isNotEqualTo(TextState.OUTDATED);
                }
                assertThat(entry.unknownFields()).isEmpty();
            }
            assertThat(decode(encode(table))).as("%s round trip", name).isEqualTo(table);
        }
        assertThat(entries).isEqualTo(686);
        assertThat(texts).isGreaterThan(1500);
    }

    @Test
    @DisplayName("the demo project keeps its progress: what had a text is done or a problem, what had none is missing")
    void keepsTheDemoProjectsProgress() throws IOException {
        for (final JsonNode document : resource("/migration/preview-v1.json").get("documents")) {
            final JsonNode v1 = document.get("content");
            final TranslationTable table = decode(fix(v1));
            for (final ProgressFacet facet : table.progress()) {
                int written = 0;
                for (final JsonNode entry : v1.get("entries")) {
                    final JsonNode text = entry.get("texts").get(facet.id());
                    if (text != null && !text.asString().isBlank()) {
                        written++;
                    }
                }

                assertThat(facet.count(ProgressState.DONE) + facet.count(ProgressState.PROBLEM))
                        .as("%s %s", document.get("name").asString(), facet.id()).isEqualTo(written);
                assertThat(facet.count(ProgressState.MISSING)).isEqualTo(facet.total() - written);
                assertThat(facet.count(ProgressState.ATTENTION) + facet.count(ProgressState.IN_PROGRESS))
                        .isZero();
            }
        }
    }

    @Test
    @DisplayName("keeps a colliding field when version 2 reads and writes it unchanged, and renames it otherwise")
    void renamesCollidingFields() {
        assertThat(fix(table("\"review\":true", "")).get("review").asBoolean()).isTrue();
        assertThat(fix(table("\"review\":false", "")).has("review")).isFalse();
        assertThat(fix(table("\"review\":false", "")).get("v1.review").asBoolean()).isFalse();
        assertThat(fix(table("\"review\":null", "")).get("v1.review").isNull()).isTrue();
        assertThat(entry(fix(table("", "\"speaker\":\"Mira\""))).get("speaker").asString()).isEqualTo("Mira");
        assertThat(entry(fix(table("", "\"speaker\":\"" + "s".repeat(101) + "\""))).has("v1.speaker")).isTrue();
        assertThat(entry(fix(table("", "\"speaker\":[\"Mira\"]"))).has("v1.speaker")).isTrue();
        assertThat(entry(fix(table("", "\"maxLength\":10000"))).get("maxLength").asInt()).isEqualTo(10_000);
        assertThat(entry(fix(table("", "\"maxLength\":12.0"))).has("maxLength")).isTrue();
        assertThat(decode(fix(table("", "\"maxLength\":12.0"))).entries().getFirst().maxLength()).hasValue(12);
        for (final String bad : List.of("0", "10001", "2.5", "\"12\"", "true", "null")) {
            assertThat(entry(fix(table("", "\"maxLength\":" + bad))).has("v1.maxLength")).as(bad).isTrue();
        }
        assertThat(entry(fix(table("", "\"earlierSources\":{}"))).has("v1.earlierSources")).isTrue();
        final JsonNode chained = entry(fix(table("", "\"speaker\":1,\"v1.speaker\":2,\"v1.v1.speaker\":3")));
        assertThat(List.copyOf(chained.propertyNames())).containsExactly("id", "key", "texts", "v1.v1.v1.speaker",
                "v1.speaker", "v1.v1.speaker");
        assertThat(chained.get("v1.v1.v1.speaker").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("keeps the place of a renamed field among the others, and every other field as it is")
    void keepsFieldOrder() {
        final JsonNode migrated = fix(table("\"style\":\"formal\",\"review\":\"yes\",\"glossary\":[1]", ""));

        assertThat(List.copyOf(migrated.propertyNames())).containsExactly("sourceLocale", "locales", "entries",
                "style", "v1.review", "glossary");
    }

    @Test
    @DisplayName("leaves content that is no version 1 table as it is, so decoding reports it")
    void leavesMalformedContent() {
        assertThat(fix(MAPPER.readTree("[1,2]"))).isEqualTo(MAPPER.readTree("[1,2]"));
        final JsonNode odd = MAPPER.readTree("{\"sourceLocale\":\"en\",\"locales\":[\"en\"],\"entries\":[7,{\"id\":"
                + "\"x\",\"key\":\"a\",\"texts\":{\"en\":5}},{\"id\":\"y\",\"key\":\"b\",\"texts\":[\"en\"]}]}");
        assertThat(fix(odd)).isEqualTo(odd);
        final JsonNode noSource = MAPPER.readTree("{\"sourceLocale\":3,\"locales\":[\"en\",\"de\"],\"entries\":[{"
                + "\"id\":\"x\",\"key\":\"a\",\"texts\":{\"en\":\"A\",\"de\":\"B\"}}]}");
        assertThat(entry(fix(noSource)).get("texts")).isEqualTo(MAPPER.readTree("{\"en\":{\"text\":\"A\"},"
                + "\"de\":{\"text\":\"B\"}}"));
    }

    /**
     * Runs the fix on a copy of a stored table.
     *
     * @param stored the version 1 table
     * @return the current table
     */
    @NotNull
    private static JsonNode fix(@NotNull final JsonNode stored) {
        return TranslationData.migrate(new Dynamic<>(JsonNodeOps.INSTANCE, stored.deepCopy())).value();
    }

    /**
     * Returns a version 1 table with one entry, extra fields on the table and on the entry.
     *
     * @param tableFields the extra fields of the table, as JSON members, possibly empty
     * @param entryFields the extra fields of the entry, as JSON members, possibly empty
     * @return the table
     */
    @NotNull
    private static JsonNode table(@NotNull final String tableFields, @NotNull final String entryFields) {
        return MAPPER.readTree("{\"sourceLocale\":\"en\",\"locales\":[\"en\",\"de\"],\"entries\":[{\"id\":\""
                + Fixtures.START_ID + "\",\"key\":\"a\",\"texts\":{\"en\":\"A\",\"de\":\"B\"}"
                + (entryFields.isEmpty() ? "" : "," + entryFields) + "}]"
                + (tableFields.isEmpty() ? "" : "," + tableFields) + "}");
    }

    /**
     * Returns the first entry of a stored table.
     *
     * @param table the stored table
     * @return the entry
     */
    @NotNull
    private static JsonNode entry(@NotNull final JsonNode table) {
        return table.get("entries").get(0);
    }

    /**
     * Decodes a stored version 2 table.
     *
     * @param stored the stored table
     * @return the table
     */
    @NotNull
    private static TranslationTable decode(@NotNull final JsonNode stored) {
        return TranslationTable.CODEC.parse(JsonNodeOps.INSTANCE, stored).getOrThrow(AssertionError::new);
    }

    /**
     * Encodes a table.
     *
     * @param table the table
     * @return the stored table
     */
    @NotNull
    private static JsonNode encode(@NotNull final TranslationTable table) {
        return TranslationTable.CODEC.encodeStart(JsonNodeOps.INSTANCE, table).getOrThrow(AssertionError::new);
    }

    /**
     * Reads a JSON resource of the test class path.
     *
     * @param name the absolute resource name
     * @return the parsed JSON
     * @throws IOException if the resource cannot be read
     */
    @NotNull
    private static JsonNode resource(@NotNull final String name) throws IOException {
        try (InputStream input = Objects.requireNonNull(TranslationDataTest.class.getResourceAsStream(name), name)) {
            return MAPPER.readTree(input);
        }
    }
}
