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

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.References;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.cast.Activity;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.cast.RelationType;
import de.splatgames.parison.npc.api.cast.Role;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.ExportKeys;
import de.splatgames.parison.npc.api.expression.Expression;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests that characters point at everything by id, so renaming anything changes no stored reference.
 *
 * <p>A seeded random project of characters points at archetypes, other characters, translated strings, map
 * locations, world flags, rigs and their parts, the cast's activities, other characters' plans, files and documents in
 * team fields. The test stores each character as JSON text, finds its references the way Parison indexes them,
 * renames export keys and the names and keys of everything in the cast at random, stores again, and checks that every
 * reference set stayed the same and that each pointer the character was made with was found.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReferenceNameFreeTest {

    /**
     * Reads and writes stored JSON text.
     */
    private static final ObjectMapper JSON = JsonMapper.builder().build();

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("renaming every nameable thing at random leaves every stored reference set as it was")
    void renamesKeepReferences(final long seed) {
        final RandomCharacters project = new RandomCharacters(seed);
        final Random random = new Random(seed * 31 + 7);
        final Map<String, CharacterContent> characters = new LinkedHashMap<>();
        for (int index = 0; index < 6; index++) {
            final String key = "c" + index;
            characters.put(key, project.character(key));
        }
        CastContent cast = cast(project, random);
        final Map<String, List<String>> before = new LinkedHashMap<>();
        characters.forEach((key, content) -> before.put(key, references(store(content))));
        final List<String> castBefore = castReferences(cast);

        for (int round = 0; round < 3; round++) {
            final Map<String, CharacterContent> renamed = new LinkedHashMap<>();
            for (final Map.Entry<String, CharacterContent> entry : characters.entrySet()) {
                final CharacterContent content = entry.getValue();
                final String newKey = random.nextBoolean() || content.formerKeys().isEmpty()
                        ? content.key() + "_r" + round
                        : content.formerKeys().getFirst();
                renamed.put(entry.getKey(), ExportKeys.rename(content, newKey));
            }
            characters.putAll(renamed);
            cast = cast(project, random);
        }

        for (final Map.Entry<String, CharacterContent> entry : characters.entrySet()) {
            final List<String> after = references(store(entry.getValue()));
            assertThat(after).as("seed %d, character %s", seed, entry.getKey())
                    .isEqualTo(before.get(entry.getKey()));
            assertThat(after).as("seed %d, character %s finds every pointer it holds", seed, entry.getKey())
                    .containsAll(project.expected.get(entry.getKey()));
        }
        assertThat(castReferences(cast)).isEqualTo(castBefore);
    }

    /**
     * Returns the seeds.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(20, LongStream.range(1, 301).toArray());
    }

    /**
     * Makes the project's cast with random keys and names for the same ids.
     *
     * @param project the project
     * @param random  the random source
     * @return the cast
     */
    @NotNull
    private static CastContent cast(@NotNull final RandomCharacters project, @NotNull final Random random) {
        final String suffix = Integer.toString(random.nextInt(1000));
        final List<Activity> activities = new ArrayList<>();
        for (int index = 0; index < project.activities.size(); index++) {
            activities.add(new Activity(project.activities.get(index), "act" + index + "_" + suffix,
                    "Activity " + suffix));
        }
        final List<Expression> expressions = new ArrayList<>();
        for (int index = 0; index < project.expressions.size(); index++) {
            expressions.add(new Expression(project.expressions.get(index), "mood" + index + "_" + suffix,
                    "Mood " + suffix));
        }
        final List<Role> roles = List.of(new Role("merchant", "Merchant " + suffix),
                new Role("guard", "Guard " + suffix),
                new Role("farmer", "Farmer " + suffix));
        final List<RelationType> types = CastContent.STARTING_RELATION_TYPES.stream()
                .map(type -> new RelationType(type.key(), type.name() + " " + suffix, type.inverse()))
                .toList();
        return new CastContent(roles, activities, expressions, types, CastContent.INITIAL.fields(), true, true);
    }

    /**
     * Writes a character as the stored JSON text and reads it back, as storing and loading does.
     *
     * @param content the character
     * @return the stored JSON
     */
    @NotNull
    private static JsonNode store(@NotNull final CharacterContent content) {
        final JsonNode encoded = CharacterContent.CODEC.encodeStart(JsonNodeOps.INSTANCE, content).result()
                .orElseThrow();
        return JSON.readTree(JSON.writeValueAsString(encoded));
    }

    /**
     * Finds a character's references as {@code kind target} lines, in a stable order.
     *
     * @param stored the stored JSON
     * @return the lines
     */
    @NotNull
    private static List<String> references(@NotNull final JsonNode stored) {
        return References.find(CharacterContent.CODEC, stored).result().orElseThrow().stream()
                .map(ReferenceNameFreeTest::line).sorted().toList();
    }

    /**
     * Finds a cast's references.
     *
     * @param cast the cast
     * @return the lines
     */
    @NotNull
    private static List<String> castReferences(@NotNull final CastContent cast) {
        final JsonNode encoded = CastContent.CODEC.encodeStart(JsonNodeOps.INSTANCE, cast).result().orElseThrow();
        return References.find(CastContent.CODEC, encoded).result().orElseThrow().stream()
                .map(ReferenceNameFreeTest::line).sorted().toList();
    }

    /**
     * Writes a found reference as a line.
     *
     * @param found the reference
     * @return {@code kind target}
     */
    @NotNull
    private static String line(@NotNull final FoundReference found) {
        return found.kind() + " " + found.target();
    }
}
