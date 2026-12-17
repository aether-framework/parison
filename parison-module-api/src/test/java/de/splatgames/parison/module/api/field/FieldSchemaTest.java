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

package de.splatgames.parison.module.api.field;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.testing.Seeds;
import java.util.List;
import java.util.Random;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests that a field schema checks values exactly as they are, never coercing them, and that presets fill what a
 * field leaves open.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FieldSchemaTest {

    /**
     * Parses the JSON of the tests.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * A schema with a field of every simple kind, a list of groups and a reference.
     */
    private static final FieldSchema SCHEMA = FieldSchema.of(
            Field.of("name", label("Name"), FieldType.TEXT).asMandatory().withMaxLength(8),
            Field.of("level", label("Level"), FieldType.INT).withBounds(1, 99),
            Field.of("speed", label("Speed"), FieldType.FLOAT),
            Field.of("hostile", label("Hostile"), FieldType.BOOL),
            Field.of("tint", label("Tint"), FieldType.COLOR),
            Field.of("mood", label("Mood"), FieldType.choice("calm", "angry")),
            Field.of("tags", label("Tags"), FieldType.flags("shop", "quest")),
            Field.of("stats", label("Stats"), FieldType.listOf(FieldType.group(
                    Field.of("hp", label("HP"), FieldType.INT).asMandatory()))),
            Field.of("home", label("Home"), FieldType.reference(DocumentType.of(ModuleId.of("acme.maps"), "map",
                    Notes.class))),
            Field.of("portrait", label("Portrait"), FieldType.FILE),
            Field.of("script", label("Script"), FieldType.custom("acme.npc/script")));

    @Test
    @DisplayName("accepts values that have exactly the form of their fields")
    void acceptsFittingValues() {
        assertThat(SCHEMA.check(json("{\"name\":\"Ada\",\"level\":3,\"speed\":1.5,\"hostile\":false,"
                + "\"tint\":\"#a0c4ff\",\"mood\":\"calm\",\"tags\":[\"shop\"],\"stats\":[{\"hp\":10}],"
                + "\"home\":{\"document\":\"019a\"},\"portrait\":{\"asset\":\"a1\"},\"script\":[1,2]}"))).isEmpty();
        assertThat(SCHEMA.check(json("{\"name\":\"Ada\",\"speed\":2}"))).isEmpty();
    }

    @Test
    @DisplayName("never coerces: text is not a number, 3.0 is not a whole number, \"true\" is not a yes")
    void neverCoerces() {
        assertThat(SCHEMA.check(json("{\"name\":\"Ada\",\"level\":\"12\"}")))
                .containsExactly(new FieldViolation("level", FieldViolation.TYPE, "Expected a whole number"));
        assertThat(SCHEMA.check(json("{\"name\":\"Ada\",\"level\":3.0}")))
                .containsExactly(new FieldViolation("level", FieldViolation.TYPE, "Expected a whole number"));
        assertThat(SCHEMA.check(json("{\"name\":\"Ada\",\"hostile\":\"true\"}")))
                .containsExactly(new FieldViolation("hostile", FieldViolation.TYPE, "Expected yes or no"));
        assertThat(SCHEMA.check(json("{\"name\":12}")))
                .containsExactly(new FieldViolation("name", FieldViolation.TYPE, "Expected text"));
        assertThat(SCHEMA.check(json("{\"name\":\"Ada\",\"speed\":\"1.5\"}")))
                .containsExactly(new FieldViolation("speed", FieldViolation.TYPE, "Expected a number"));
    }

    @Test
    @DisplayName("reports missing mandatory values, unknown keys, bounds and paths inside lists of groups")
    void reportsViolationsWithPaths() {
        assertThat(SCHEMA.check(json("{\"level\":100,\"extra\":1,\"stats\":[{\"hp\":1},{\"mp\":2}],"
                + "\"mood\":\"sad\",\"tags\":[\"shop\",\"shop\"],\"home\":{\"id\":\"x\"},\"portrait\":\"a1\","
                + "\"tint\":\"blue\",\"script\":null}"))).containsExactlyInAnyOrder(
                new FieldViolation("name", FieldViolation.REQUIRED, "A value is required"),
                new FieldViolation("level", FieldViolation.MAX, "At most 99"),
                new FieldViolation("tint", FieldViolation.TYPE, "Expected a color such as #a0c4ff"),
                new FieldViolation("mood", FieldViolation.OPTION, "Expected one of calm, angry"),
                new FieldViolation("tags[1]", FieldViolation.REPEATED, "Listed twice"),
                new FieldViolation("stats[1].hp", FieldViolation.REQUIRED, "A value is required"),
                new FieldViolation("stats[1].mp", FieldViolation.UNKNOWN_FIELD, "Not a field of the schema"),
                new FieldViolation("home", FieldViolation.TYPE, "Expected a document"),
                new FieldViolation("portrait", FieldViolation.TYPE, "Expected a file"),
                new FieldViolation("extra", FieldViolation.UNKNOWN_FIELD, "Not a field of the schema"));
        assertThat(SCHEMA.check(json("[]")))
                .containsExactly(new FieldViolation("", FieldViolation.TYPE, "Expected an object of fields"));
    }

    @Test
    @DisplayName("lets a preset fill what a field leaves open, and uses a field without its preset when it is gone")
    void appliesPresets() {
        final Field preset = Field.of("stat", label("Stat"), FieldType.INT).withBounds(0, 10).asMandatory()
                .withUnit("pt");
        final FieldSchema schema = FieldSchema.of(Field.of("hp", label("HP"), FieldType.INT).withPreset("stat")
                .withUnit("hp")).withPreset(preset);

        final Field resolved = schema.resolved().getFirst();
        assertThat(resolved.mandatory()).isTrue();
        assertThat(resolved.unit()).contains("hp");
        assertThat(resolved.max()).hasValue(10);
        assertThat(schema.presetProblems()).isEmpty();
        assertThat(schema.check(json("{\"hp\":11}")))
                .containsExactly(new FieldViolation("hp", FieldViolation.MAX, "At most 10"));
        assertThat(schema.check(json("{}")))
                .containsExactly(new FieldViolation("hp", FieldViolation.REQUIRED, "A value is required"));

        final FieldSchema orphaned = FieldSchema.of(Field.of("hp", label("HP"), FieldType.INT).withPreset("stat"));
        assertThat(orphaned.presetProblems()).containsExactly("The field hp names the preset stat, which the schema "
                + "lacks");
        assertThat(orphaned.check(json("{\"hp\":11}"))).isEmpty();
        final FieldSchema mismatched = FieldSchema.of(Field.of("hp", label("HP"), FieldType.TEXT).withPreset("stat"))
                .withPreset(preset);
        assertThat(mismatched.presetProblems()).containsExactly("The field hp has another type than its preset stat");
        assertThat(mismatched.resolved().getFirst().mandatory()).isFalse();
    }

    @Test
    @DisplayName("refuses repeated field ids and null")
    void refusesRepeatedIdsAndNull() {
        assertThatThrownBy(() -> FieldSchema.of(Field.of("a", label("A"), FieldType.TEXT),
                Field.of("a", label("A"), FieldType.INT))).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The schema has two fields with the id a");
        assertThatThrownBy(() -> SCHEMA.check(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Field.of("a", null, FieldType.TEXT)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> FieldType.listOf(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("never throws on random values and accepts only what has the form of its field (seeded)")
    void neverThrowsOnRandomValues() {
        for (final long seed : Seeds.of(2, 11L, 23L, 37L, 41L, 53L, 67L).toArray()) {
            final Random random = new Random(seed);
            for (int round = 0; round < 200; round++) {
                final ObjectNode values = JsonNodeFactory.instance.objectNode();
                for (final String key : List.of("name", "level", "speed", "hostile", "tint", "mood", "stats", "x")) {
                    if (random.nextBoolean()) {
                        values.set(key, randomValue(random, 2));
                    }
                }
                final List<FieldViolation> violations = SCHEMA.check(values);
                final JsonNode level = values.get("level");
                final boolean levelFits = level == null || level.isNull() || (level.isInt() && level.intValue() >= 1
                        && level.intValue() <= 99);
                assertThat(violations.stream().anyMatch(violation -> violation.path().equals("level")))
                        .as("seed %d round %d: %s", seed, round, values).isEqualTo(!levelFits);
                assertThat(violations.stream().anyMatch(violation -> violation.path().equals("x")))
                        .as("seed %d round %d: %s", seed, round, values).isEqualTo(values.has("x"));
            }
        }
    }

    /**
     * Returns a random JSON value.
     *
     * @param random the source of randomness
     * @param depth  how deep containers may still nest
     * @return the value
     */
    @NotNull
    private static JsonNode randomValue(@NotNull final Random random, final int depth) {
        final JsonNodeFactory nodes = JsonNodeFactory.instance;
        return switch (random.nextInt(depth > 0 ? 9 : 7)) {
            case 0 -> nodes.stringNode(random.nextBoolean() ? "12" : "#a0c4ff");
            case 1 -> nodes.numberNode(random.nextInt(200) - 50);
            case 2 -> nodes.numberNode(random.nextDouble() * 10);
            case 3 -> nodes.booleanNode(random.nextBoolean());
            case 4 -> nodes.nullNode();
            case 5 -> nodes.stringNode("calm");
            case 6 -> nodes.numberNode(3.0);
            case 7 -> {
                final var array = nodes.arrayNode();
                for (int i = random.nextInt(3); i > 0; i--) {
                    array.add(randomValue(random, depth - 1));
                }
                yield array;
            }
            default -> {
                final ObjectNode object = nodes.objectNode();
                object.set("hp", randomValue(random, depth - 1));
                yield object;
            }
        };
    }

    /**
     * Parses JSON.
     *
     * @param text the JSON text
     * @return the value
     */
    @NotNull
    private static JsonNode json(@NotNull final String text) {
        return MAPPER.readTree(text);
    }

    /**
     * Returns an untranslated label.
     *
     * @param text the label
     * @return the label
     */
    @NotNull
    private static LocalizedText label(@NotNull final String text) {
        return LocalizedText.of(text);
    }
}
