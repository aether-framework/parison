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
import de.splatgames.parison.translation.api.owned.AsideReason;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.ArrayList;
import java.util.List;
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
 * Tests the fix of translation tables from version 4 to 5, which says why a row is set aside instead of only that it
 * is: exactly the rows that were set aside before are so after, and nothing else of a table is touched.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TranslationDataAsideReasonsTest {

    /**
     * Reads the JSON of the tests.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Creates the test.
     */
    TranslationDataAsideReasonsTest() {
        // Nothing to initialize.
    }

    /**
     * Returns the seeds of the random tables.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(8, LongStream.range(1, 101).toArray());
    }

    @Test
    @DisplayName("the mark of the trash becomes its reason, a false one goes, and a stray context field is renamed")
    void marks() {
        final String stored = """
                {"sourceLocale":"en","locales":["en"],"context":"the table's own field stays","entries":[
                {"id":"1","key":"a","context":{"screen":"title"},"owner":{"document":"d","slot":"a","module":"m.n",\
                "retired":true}},
                {"id":"2","key":"b","owner":{"document":"d","slot":"b","module":"m.n","retired":false}},
                {"id":"3","key":"c","owner":{"document":"d","slot":"c","module":"m.n"}},
                {"id":"4","key":"d","owner":"odd"},"odd"]}""";

        assertThat(migrate(MAPPER.readTree(stored))).isEqualTo(MAPPER.readTree("""
                {"sourceLocale":"en","locales":["en"],"context":"the table's own field stays","entries":[
                {"id":"1","key":"a","v4.context":{"screen":"title"},"owner":{"document":"d","slot":"a",\
                "module":"m.n","aside":["owner-trashed"]}},
                {"id":"2","key":"b","owner":{"document":"d","slot":"b","module":"m.n"}},
                {"id":"3","key":"c","owner":{"document":"d","slot":"c","module":"m.n"}},
                {"id":"4","key":"d","owner":"odd"},"odd"]}"""));
        assertThat(migrate(MAPPER.readTree("[1]"))).isEqualTo(MAPPER.readTree("[1]"));
        assertThat(migrate(MAPPER.readTree("{\"entries\":4}"))).isEqualTo(MAPPER.readTree("{\"entries\":4}"));
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("of a random table the same rows are aside after the fix, with every text and note")
    void sameRows(final long seed) {
        final Random random = new Random(seed);
        final ArrayNode entries = JsonNodeFactory.instance.arrayNode();
        final List<Optional<Boolean>> marks = new ArrayList<>();
        for (int index = 0; index < 1 + random.nextInt(30); index++) {
            final ObjectNode entry = JsonNodeFactory.instance.objectNode()
                    .put("id", String.format("019a0000-0000-7000-8000-%012d", index + 1)).put("key", "line." + index)
                    .put("note", "Note " + index);
            entry.putObject("texts").putObject("en").put("text", "Line " + index);
            if (random.nextInt(4) == 0) {
                entry.put("context", "stray " + index);
            }
            if (random.nextInt(3) > 0) {
                final boolean aside = random.nextBoolean();
                final ObjectNode owner = entry.putObject("owner").put("document", "d").put("slot", "s" + index)
                        .put("module", "core.npc");
                if (aside || random.nextBoolean()) {
                    owner.put("retired", aside);
                }
                marks.add(Optional.of(aside));
            } else {
                marks.add(Optional.empty());
            }
            entries.add(entry);
        }
        final ObjectNode stored = JsonNodeFactory.instance.objectNode().put("sourceLocale", "en");
        stored.putArray("locales").add("en");
        stored.set("entries", entries);

        final TranslationTable table = TranslationTable.CODEC.parse(JsonNodeOps.INSTANCE, migrate(stored.deepCopy()))
                .getOrThrow(AssertionError::new);

        assertThat(table.entries()).hasSize(marks.size());
        for (int index = 0; index < marks.size(); index++) {
            final TranslationTable.Entry entry = table.entries().get(index);
            assertThat(entry.owner().map(owner -> owner.aside().contains(AsideReason.OWNER_TRASHED)))
                    .as("row %d", index).isEqualTo(marks.get(index));
            assertThat(entry.owner().map(TranslationTable.Owner::retired)).isEqualTo(marks.get(index));
            assertThat(entry.texts().get("en").text()).isEqualTo("Line " + index);
            assertThat(entry.note()).hasValue("Note " + index);
            assertThat(entry.context()).as("a stray field is never taken for a context").isEmpty();
            assertThat(entry.unknownFields().containsKey("v4.context")).isEqualTo(entries.get(index).has("context"));
        }
    }

    /**
     * Migrates a stored table.
     *
     * @param stored the version 4 table
     * @return the version 5 table
     */
    @NotNull
    private static JsonNode migrate(@NotNull final JsonNode stored) {
        return TranslationData.asideReasons(new Dynamic<>(JsonNodeOps.INSTANCE, stored)).value();
    }
}
