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

import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.translation.table.TranslationTable;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the fix of translation tables from version 3 to 4, which makes room for speaker references: every speaker
 * typed in before is kept exactly, and a field {@code speakerRef} stored before version 4 never becomes a reference.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TranslationDataSpeakerRefsTest {

    /**
     * Reads and writes the JSON of the tests.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Speakers people typed, among them names with quotes, spaces and other scripts.
     */
    private static final String[] SPEAKERS = {"Mira", "Bram der Schmied", "語り手", "\"Old\" Tom", "x".repeat(100)};

    /**
     * Returns the seeds of the random tables: a few in a normal build, all of them in the long run.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(8, LongStream.range(1, 101).toArray());
    }

    @Test
    @DisplayName("migrates the golden version 3 table to exactly the golden version 4 table, field order included")
    void migratesTheGoldenTable() throws IOException {
        final JsonNode migrated = TranslationData.speakerRefs(
                new Dynamic<>(JsonNodeOps.INSTANCE, resource("/migration/table-v3.json"))).value();

        assertThat(MAPPER.writeValueAsString(migrated))
                .isEqualTo(MAPPER.writeValueAsString(resource("/migration/table-v3-migrated.json")));
    }

    @Test
    @DisplayName("the migrated golden table keeps every typed speaker and no row has a speaker reference")
    void keepsEveryTypedSpeaker() throws IOException {
        final TranslationTable table = TranslationTable.CODEC.parse(JsonNodeOps.INSTANCE,
                resource("/migration/table-v3-migrated.json")).getOrThrow(AssertionError::new);

        assertThat(table.entries()).allSatisfy(entry -> assertThat(entry.speakerRef()).isEmpty());
        assertThat(table.entries()).extracting(TranslationTable.Entry::speaker).containsExactly(
                Optional.of("Mira"), Optional.of("Bram der Schmied"), Optional.of("語り手 \"the narrator\""),
                Optional.empty());
        assertThat(table.entry("dialogue.bram.shout").orElseThrow().unknownFields())
                .containsOnlyKeys("v3.speakerRef", "v3.v3.speakerRef");
        assertThat(table.entry("menu.start").orElseThrow().owner()).isPresent();
        assertThat(table.unknownFields()).containsOnlyKeys("speakerRef");
        final JsonNode written = TranslationTable.CODEC.encodeStart(JsonNodeOps.INSTANCE, table)
                .getOrThrow(AssertionError::new);
        assertThat(written).isEqualTo(resource("/migration/table-v3-migrated.json"));
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("every speaker of a random version 3 table is the same after the fix, and nothing is lost")
    void keepsSpeakersOfRandomTables(final long seed) {
        final Random random = new Random(seed);
        final ArrayNode entries = JsonNodeFactory.instance.arrayNode();
        final List<JsonNode> speakers = new ArrayList<>();
        final int count = 1 + random.nextInt(30);
        for (int index = 0; index < count; index++) {
            final ObjectNode entry = JsonNodeFactory.instance.objectNode();
            entry.put("id", String.format("019a0000-0000-7000-8000-%012d", index + 1));
            entry.put("key", "line." + index);
            if (random.nextInt(4) == 0) {
                entry.put("speakerRef", "stray-" + index);
            }
            entry.set("texts", JsonNodeFactory.instance.objectNode()
                    .set("en", JsonNodeFactory.instance.objectNode().put("text", "Line " + index)));
            if (random.nextBoolean()) {
                entry.put("speaker", SPEAKERS[random.nextInt(SPEAKERS.length)]);
            }
            if (random.nextInt(4) == 0) {
                entry.put("v3.speakerRef", "earlier " + index);
            }
            speakers.add(entry.get("speaker"));
            entries.add(entry);
        }
        final ObjectNode stored = JsonNodeFactory.instance.objectNode().put("sourceLocale", "en");
        stored.set("locales", JsonNodeFactory.instance.arrayNode().add("en"));
        stored.set("entries", entries);

        final JsonNode migrated = TranslationData.speakerRefs(new Dynamic<>(JsonNodeOps.INSTANCE, stored.deepCopy()))
                .value();
        final TranslationTable table = TranslationTable.CODEC.parse(JsonNodeOps.INSTANCE, migrated)
                .getOrThrow(AssertionError::new);

        assertThat(table.entries()).hasSize(count);
        for (int index = 0; index < count; index++) {
            final TranslationTable.Entry entry = table.entries().get(index);
            final JsonNode before = entries.get(index);
            assertThat(entry.speaker()).isEqualTo(Optional.ofNullable(speakers.get(index)).map(JsonNode::asString));
            assertThat(entry.speakerRef()).isEmpty();
            final List<JsonNode> keptValues = new ArrayList<>(entry.unknownFields().values());
            if (before.has("speakerRef")) {
                assertThat(keptValues).contains(before.get("speakerRef"));
            }
            if (before.has("v3.speakerRef")) {
                assertThat(keptValues).contains(before.get("v3.speakerRef"));
            }
            assertThat(migrated.get("entries").get(index).size()).isEqualTo(before.size());
        }
    }

    @Test
    @DisplayName("a version 1 table goes through every fix, so its typed speaker stays and its speakerRef is renamed")
    void versionOneTablesKeepTheirSpeaker() {
        final JsonNode stored = MAPPER.readTree("{\"sourceLocale\":\"en\",\"locales\":[\"en\"],\"entries\":[{\"id\":\""
                + Fixtures.START_ID + "\",\"key\":\"a\",\"speaker\":\"Mira\",\"speakerRef\":\"char-1\","
                + "\"texts\":{\"en\":\"A\"}}]}");

        final JsonNode migrated = TranslationData.migrate(new Dynamic<>(JsonNodeOps.INSTANCE, stored.deepCopy()))
                .value();

        final JsonNode entry = migrated.get("entries").get(0);
        assertThat(entry.get("speaker").asString()).isEqualTo("Mira");
        assertThat(entry.has("speakerRef")).isFalse();
        assertThat(entry.get("v3.speakerRef").asString()).isEqualTo("char-1");
    }

    @Test
    @DisplayName("content without the shape of a table is left as it is")
    void leavesMalformedContent() {
        final JsonNode odd = MAPPER.readTree("{\"entries\":[7,[\"speakerRef\"]],\"speakerRef\":1}");

        assertThat(TranslationData.speakerRefs(new Dynamic<>(JsonNodeOps.INSTANCE, odd.deepCopy())).value())
                .isEqualTo(odd);
        final JsonNode list = MAPPER.readTree("[{\"speakerRef\":1}]");
        assertThat(TranslationData.speakerRefs(new Dynamic<>(JsonNodeOps.INSTANCE, list.deepCopy())).value())
                .isEqualTo(list);
    }

    /**
     * Reads a test resource.
     *
     * @param name the resource name
     * @return the JSON
     * @throws IOException if reading fails
     */
    @NotNull
    private static JsonNode resource(@NotNull final String name) throws IOException {
        try (InputStream input = Objects.requireNonNull(TranslationDataSpeakerRefsTest.class
                .getResourceAsStream(name), name)) {
            return MAPPER.readTree(input);
        }
    }
}
