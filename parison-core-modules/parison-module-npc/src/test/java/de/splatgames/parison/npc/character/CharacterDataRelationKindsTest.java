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

package de.splatgames.parison.npc.character;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.character.CharacterContent;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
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
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the step of stored characters from relation kinds as fixed names to relation kinds as cast keys: the golden
 * version 1 character becomes the golden version 2 character exactly, every fixed name becomes its starting key, and
 * nothing else of a character changes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CharacterDataRelationKindsTest {

    /**
     * Reads and writes JSON.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The fixed names of version 1.
     */
    private static final List<String> FIXED = List.of("FAMILY", "FRIEND", "ROMANCE", "RIVAL", "WORK", "OTHER");

    @Test
    @DisplayName("the golden version 1 character migrates to exactly the golden version 2 character, order included")
    void migratesTheGolden() throws IOException {
        final JsonNode migrated = migrate(resource("/golden/character-v1.json"));

        assertThat(MAPPER.writeValueAsString(migrated))
                .isEqualTo(MAPPER.writeValueAsString(resource("/golden/character-v2.json")));
        assertThat(CharacterContent.CODEC.parse(JsonNodeOps.INSTANCE, migrated).isSuccess()).isTrue();
    }

    @Test
    @DisplayName("a character without relations, and content of another shape, are left exactly as they are")
    void leavesOtherShapes() throws IOException {
        final JsonNode minimal = resource("/golden/character-minimal-v1.json");
        assertThat(migrate(minimal)).isEqualTo(minimal);
        for (final String odd : List.of("[1,2]", "\"x\"", "{\"values\":7}", "{\"values\":{\"relations\":{}}}",
                "{\"values\":{\"relations\":[3,{\"kind\":4},{\"kind\":\"friend\"},{\"kind\":\"Rival\"}]}}")) {
            final JsonNode node = MAPPER.readTree(odd);
            assertThat(migrate(node)).as(odd).isEqualTo(node);
        }
    }

    /**
     * Returns the seeds of {@link #keepsEverythingElse(long)}.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(8, LongStream.range(1, 201).toArray());
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("random version 1 characters keep every field, every relation and its order; only fixed names change")
    void keepsEverythingElse(final long seed) {
        final Random random = new Random(seed);
        final ObjectNode character = MAPPER.createObjectNode();
        character.put("key", "c" + seed);
        final ObjectNode values = character.putObject("values");
        values.put("walkSpeed", random.nextDouble());
        final ArrayNode relations = values.putArray("relations");
        final int count = random.nextInt(8);
        for (int i = 0; i < count; i++) {
            final ObjectNode relation = relations.addObject();
            relation.put("id", "r" + i);
            final int shape = random.nextInt(4);
            if (shape == 0) {
                relation.put("kind", "custom_" + i);
            } else if (shape == 1) {
                relation.put("note", "n");
            } else {
                relation.put("kind", FIXED.get(random.nextInt(FIXED.size())));
            }
            relation.put("note", "since " + i);
            relation.put("v9.later", random.nextInt());
        }
        character.putArray("aspects").addObject().put("$payload", "x.y:z");
        final JsonNode before = character.deepCopy();

        final JsonNode after = migrate(character);

        assertThat(after.propertyNames()).containsExactlyElementsOf(before.propertyNames());
        assertThat(after.get("aspects")).isEqualTo(before.get("aspects"));
        assertThat(after.get("values").get("walkSpeed")).isEqualTo(before.get("values").get("walkSpeed"));
        final JsonNode migrated = after.get("values").get("relations");
        assertThat(migrated.size()).isEqualTo(count);
        for (int i = 0; i < count; i++) {
            final ObjectNode expected = (ObjectNode) before.get("values").get("relations").get(i).deepCopy();
            final JsonNode kind = expected.get("kind");
            if (kind != null && FIXED.contains(kind.asString())) {
                expected.put("kind", kind.asString().toLowerCase(Locale.ROOT));
            }
            assertThat(MAPPER.writeValueAsString(migrated.get(i))).as("seed %d relation %d", seed, i)
                    .isEqualTo(MAPPER.writeValueAsString(expected));
        }
    }

    /**
     * Runs the fix on a copy.
     *
     * @param stored the version 1 content
     * @return the version 2 content
     */
    @NotNull
    private static JsonNode migrate(@NotNull final JsonNode stored) {
        return CharacterData.relationKindKeys(new Dynamic<>(JsonNodeOps.INSTANCE, stored.deepCopy())).value();
    }

    /**
     * Reads a test resource.
     *
     * @param name the resource
     * @return its JSON
     * @throws IOException if it cannot be read
     */
    @NotNull
    private static JsonNode resource(@NotNull final String name) throws IOException {
        try (InputStream input = Objects.requireNonNull(CharacterDataRelationKindsTest.class
                .getResourceAsStream(name), name)) {
            return MAPPER.readTree(input);
        }
    }
}
