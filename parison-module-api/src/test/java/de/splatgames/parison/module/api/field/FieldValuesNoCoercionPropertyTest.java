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

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.testing.Seeds;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Property tests of the value check over random schemas, random values and random schema changes: a check never
 * changes a stored value, whatever the schema became, and reports exactly the values that no longer fit, as an
 * independent model of every field type says.
 *
 * <p>Each seed runs rounds of a random schema of flat fields and values for it, some fitting and some not, then
 * changes the schema step by step: another type, other bounds, fewer options, a field made mandatory or optional, a
 * preset added or removed, a field removed, and a trip through the JSON codec. After every step the values are
 * compared with a copy taken at the start, and the violations with the model's verdict per field.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FieldValuesNoCoercionPropertyTest {

    /**
     * Builds the values.
     */
    @NotNull
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * The field ids a random schema picks from; values may also hold keys the schema lost.
     */
    @NotNull
    private static final List<String> IDS = List.of("a", "b", "c", "d", "e", "f", "g");

    /**
     * The texts a random value picks from: empty, blank, plain, with digits, with a line break, a color, an option
     * and a long one.
     */
    @NotNull
    private static final List<String> TEXTS = List.of("", " ", "Bram", "Bram 2", "a\nb", "#a0c4ff", "calm", "12",
            "abcdefghijklmnopq");

    /**
     * The options a random choice or flags type picks from.
     */
    @NotNull
    private static final List<String> OPTIONS = List.of("calm", "angry", "sad", "12");

    /**
     * A custom type that accepts even whole numbers and tries to change every value it is given.
     */
    @NotNull
    private static final CustomFieldType EVEN = new Even();

    /**
     * A custom type that accepts even whole numbers and tries to change every value it is given.
     *
     * @author Erik Pförtner
     */
    private static final class Even implements CustomFieldType {

        /**
         * Creates the type.
         */
        Even() {
            // Stateless.
        }

        /**
         * Names the type.
         *
         * @return its name
         */
        @NotNull
        @Override
        public String name() {
            return "even";
        }

        /**
         * Titles the type.
         *
         * @return its title
         */
        @NotNull
        @Override
        public LocalizedText title() {
            return LocalizedText.of("Even");
        }

        /**
         * Checks a value.
         *
         * @param value the value
         * @return the violations
         */
        @NotNull
        @Override
        public List<FieldViolation> check(@NotNull final JsonNode value) {
            if (value instanceof ObjectNode object) {
                object.put("changed", true);
            } else if (value instanceof ArrayNode array) {
                array.add(1);
            }
            return value.isInt() && value.intValue() % 2 == 0 ? List.of()
                    : List.of(new FieldViolation("", "odd", "Expected an even number"));
        }
    }

    /**
     * A custom type whose check always fails.
     */
    @NotNull
    private static final CustomFieldType BROKEN = new Broken();

    /**
     * A custom type whose check always fails.
     *
     * @author Erik Pförtner
     */
    private static final class Broken implements CustomFieldType {

        /**
         * Creates the type.
         */
        Broken() {
            // Stateless.
        }

        /**
         * Names the type.
         *
         * @return its name
         */
        @NotNull
        @Override
        public String name() {
            return "broken";
        }

        /**
         * Titles the type.
         *
         * @return its title
         */
        @NotNull
        @Override
        public LocalizedText title() {
            return LocalizedText.of("Broken");
        }

        /**
         * Checks a value.
         *
         * @param value the value
         * @return the violations
         */
        @NotNull
        @Override
        public List<FieldViolation> check(@NotNull final JsonNode value) {
            throw new IllegalStateException("broken on purpose");
        }
    }

    /**
     * The custom types the checks know; a third custom id stays unknown.
     */
    @NotNull
    private static final FieldTypes TYPES = FieldTypes.of(Map.of("test.props/even", EVEN, "test.props/broken", BROKEN));

    /**
     * Returns the seeds.
     *
     * @return three seeds in every build, all of them in the long run
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(3, 101L, 211L, 307L, 401L, 503L, 601L, 701L, 809L, 907L, 1009L, 1103L, 1201L);
    }

    /**
     * Runs the rounds of one seed.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("schema changes never alter stored values, and exactly the values that do not fit are reported")
    void schemaChangesNeverAlterValues(final long seed) {
        final Random random = new Random(seed);
        for (int round = 0; round < 150; round++) {
            FieldSchema schema = randomSchema(random);
            final JsonNode values = randomValues(random, schema);
            final JsonNode before = values.deepCopy();
            for (int step = 0; step < 6; step++) {
                final String context = "seed " + seed + " round " + round + " step " + step + "\nschema: " + schema
                        + "\nvalues: " + values;
                final List<FieldViolation> violations = FieldValues.check(schema, values, TYPES);
                assertThat(values).as(context).isEqualTo(before);
                assertVerdicts(schema, values, violations, context);
                assertThat(FieldSchema.CODEC.parse(JsonNodeOps.INSTANCE,
                        FieldSchema.CODEC.encodeStart(JsonNodeOps.INSTANCE, schema).result().orElseThrow())
                        .result()).as(context).contains(schema);
                schema = change(random, schema);
            }
        }
    }

    /**
     * Compares the violations with the model's verdict for every field and every key.
     *
     * @param schema     the schema
     * @param values     the values
     * @param violations what the check reported
     * @param context    names the case in a failure
     */
    private static void assertVerdicts(@NotNull final FieldSchema schema,
                                       @NotNull final JsonNode values,
                                       @NotNull final List<FieldViolation> violations,
                                       @NotNull final String context) {
        for (final Field field : schema.resolved()) {
            final boolean fits = fits(field, values.get(field.id()));
            final boolean reported = violations.stream().anyMatch(violation -> violation.path().equals(field.id())
                    || violation.path().startsWith(field.id() + "[") || violation.path().startsWith(field.id() + "."));
            assertThat(reported).as(context + "\nfield " + field.id() + ": " + violations).isEqualTo(!fits);
        }
        for (final String key : values.propertyNames()) {
            final boolean known = schema.fields().stream().anyMatch(field -> field.id().equals(key));
            assertThat(violations.contains(new FieldViolation(key, FieldViolation.UNKNOWN_FIELD,
                    "Not a field of the schema"))).as(context + "\nkey " + key).isEqualTo(!known);
        }
    }

    /**
     * The model: whether a value fits its field, written without the check's code.
     *
     * @param field the field, with its preset applied
     * @param value the value, {@code null} if missing
     * @return whether the value fits
     */
    private static boolean fits(@NotNull final Field field, @Nullable final JsonNode value) {
        if (value == null || value.isNull()) {
            return !field.mandatory();
        }
        final FieldType type = field.type();
        return switch (type.kind()) {
            case TEXT, MULTILINE -> {
                if (!value.isString()) {
                    yield false;
                }
                final String text = value.stringValue();
                yield !(type.kind() == FieldType.Kind.TEXT && text.contains("\n"))
                        && !(field.mandatory() && text.strip().isEmpty())
                        && field.maxLength().stream().allMatch(most -> text.length() <= most)
                        && (text.isEmpty() || field.pattern().map(text::matches).orElse(true));
            }
            case INT -> value.isInt() && within(field, value.intValue());
            case FLOAT -> value.isNumber() && within(field, value.doubleValue());
            case BOOL -> value.isBoolean();
            case COLOR -> value.isString() && value.stringValue().equals("#a0c4ff");
            case CHOICE -> value.isString() && type.options().contains(value.stringValue());
            case FLAGS -> {
                if (!value.isArray()) {
                    yield false;
                }
                final List<String> seen = new ArrayList<>();
                for (final JsonNode flag : value) {
                    if (!flag.isString() || !type.options().contains(flag.stringValue())
                            || seen.contains(flag.stringValue())) {
                        yield false;
                    }
                    seen.add(flag.stringValue());
                }
                yield counted(field, value.size());
            }
            case LIST -> {
                if (!value.isArray()) {
                    yield false;
                }
                final Field item = Field.of("item", LocalizedText.of("Item"), type.item().orElseThrow());
                for (final JsonNode entry : value) {
                    if (entry.isNull() || !fits(item, entry)) {
                        yield false;
                    }
                }
                yield counted(field, value.size());
            }
            case FILE -> value.isObject() && value.path("asset").isString();
            case REFERENCE -> value.isObject() && value.path("document").isString()
                    && !value.path("document").stringValue().isBlank();
            case CUSTOM -> switch (type.custom().orElseThrow()) {
                case "test.props/even" -> value.isInt() && value.intValue() % 2 == 0;
                case "test.props/broken" -> false;
                default -> true;
            };
            case GROUP -> throw new IllegalStateException("The model has no groups");
        };
    }

    /**
     * Returns whether a number lies within the field's bounds.
     *
     * @param field  the field
     * @param number the number
     * @return whether it does
     */
    private static boolean within(@NotNull final Field field, final double number) {
        return field.min().stream().allMatch(least -> number >= least)
                && field.max().stream().allMatch(most -> number <= most);
    }

    /**
     * Returns whether a list's size suits the field.
     *
     * @param field the field
     * @param size  the number of items
     * @return whether it does
     */
    private static boolean counted(@NotNull final Field field, final int size) {
        return field.maxLength().stream().allMatch(most -> size <= most) && !(field.mandatory() && size == 0);
    }

    /**
     * Returns a random schema of flat fields, some with a preset.
     *
     * @param random the source of randomness
     * @return the schema
     */
    @NotNull
    private static FieldSchema randomSchema(@NotNull final Random random) {
        final List<Field> fields = new ArrayList<>();
        for (final String id : IDS) {
            if (random.nextInt(3) > 0) {
                fields.add(randomField(random, id));
            }
        }
        FieldSchema schema = new FieldSchema(fields, Map.of());
        if (random.nextBoolean()) {
            schema = addPreset(random, schema);
        }
        return schema;
    }

    /**
     * Returns a random field.
     *
     * @param random the source of randomness
     * @param id     the field's id
     * @return the field
     */
    @NotNull
    private static Field randomField(@NotNull final Random random, @NotNull final String id) {
        final FieldType type = randomType(random, true);
        return constrain(random, Field.of(id, LocalizedText.of("Field " + id), type));
    }

    /**
     * Gives a field random constraints that suit its type.
     *
     * @param random the source of randomness
     * @param field  the field
     * @return the field with its constraints
     */
    @NotNull
    private static Field constrain(@NotNull final Random random, @NotNull final Field field) {
        Field result = field;
        final FieldType.Kind kind = field.type().kind();
        if (random.nextInt(3) == 0) {
            result = result.asMandatory();
        }
        if ((kind == FieldType.Kind.INT || kind == FieldType.Kind.FLOAT) && random.nextBoolean()) {
            final int least = random.nextInt(20) - 10;
            result = result.withBounds(least, least + random.nextInt(30));
        }
        if ((kind == FieldType.Kind.TEXT || kind == FieldType.Kind.MULTILINE || kind == FieldType.Kind.LIST
                || kind == FieldType.Kind.FLAGS) && random.nextBoolean()) {
            result = result.withMaxLength(1 + random.nextInt(8));
        }
        if ((kind == FieldType.Kind.TEXT || kind == FieldType.Kind.MULTILINE) && random.nextInt(3) == 0) {
            result = result.withPattern(random.nextBoolean() ? "[A-Za-z ]+" : "[0-9]*");
        }
        return result;
    }

    /**
     * Returns a random type without groups.
     *
     * @param random   the source of randomness
     * @param withList whether the type may be a list
     * @return the type
     */
    @NotNull
    private static FieldType randomType(@NotNull final Random random, final boolean withList) {
        return switch (random.nextInt(withList ? 14 : 13)) {
            case 0 -> FieldType.TEXT;
            case 1 -> FieldType.MULTILINE;
            case 2 -> FieldType.INT;
            case 3 -> FieldType.FLOAT;
            case 4 -> FieldType.BOOL;
            case 5 -> FieldType.COLOR;
            case 6 -> FieldType.choice(someOptions(random).toArray(String[]::new));
            case 7 -> FieldType.flags(someOptions(random).toArray(String[]::new));
            case 8 -> FieldType.FILE;
            case 9 -> new FieldType(FieldType.Kind.REFERENCE, List.of(), Optional.empty(), List.of(),
                    List.of("acme.npc/character"), Optional.empty());
            case 10 -> FieldType.custom("test.props/even");
            case 11 -> FieldType.custom("test.props/broken");
            case 12 -> FieldType.custom("test.props/unknown");
            default -> FieldType.listOf(randomType(random, false));
        };
    }

    /**
     * Returns some of the options, at least one, in random order.
     *
     * @param random the source of randomness
     * @return the options
     */
    @NotNull
    private static List<String> someOptions(@NotNull final Random random) {
        final List<String> options = new ArrayList<>();
        for (final String option : OPTIONS) {
            if (random.nextBoolean()) {
                options.add(random.nextBoolean() ? options.size() : 0, option);
            }
        }
        if (options.isEmpty()) {
            options.add(OPTIONS.get(random.nextInt(OPTIONS.size())));
        }
        return options;
    }

    /**
     * Returns values for a schema: per field a fitting value, a random value or none, and sometimes a key the
     * schema lacks.
     *
     * @param random the source of randomness
     * @param schema the schema
     * @return the values
     */
    @NotNull
    private static JsonNode randomValues(@NotNull final Random random, @NotNull final FieldSchema schema) {
        final ObjectNode values = NODES.objectNode();
        for (final Field field : schema.resolved()) {
            switch (random.nextInt(4)) {
                case 0 -> {
                    // No value.
                }
                case 1 -> values.set(field.id(), randomValue(random, 2));
                default -> values.set(field.id(), fittingValue(random, field.type()));
            }
        }
        if (random.nextInt(4) == 0) {
            values.put("stray", 1);
        }
        return values;
    }

    /**
     * Returns a value of the form of a type, which may still break a field's constraints.
     *
     * @param random the source of randomness
     * @param type   the type
     * @return the value
     */
    @NotNull
    private static JsonNode fittingValue(@NotNull final Random random, @NotNull final FieldType type) {
        return switch (type.kind()) {
            case TEXT, MULTILINE -> NODES.stringNode(TEXTS.get(random.nextInt(TEXTS.size())));
            case INT -> NODES.numberNode(random.nextInt(60) - 20);
            case FLOAT -> NODES.numberNode(random.nextInt(400) / 8.0 - 20);
            case BOOL -> NODES.booleanNode(random.nextBoolean());
            case COLOR -> NODES.stringNode("#a0c4ff");
            case CHOICE -> NODES.stringNode(type.options().get(random.nextInt(type.options().size())));
            case FLAGS -> {
                final ArrayNode flags = NODES.arrayNode();
                for (final String option : type.options()) {
                    if (random.nextBoolean()) {
                        flags.add(option);
                    }
                }
                yield flags;
            }
            case LIST -> {
                final ArrayNode items = NODES.arrayNode();
                for (int i = random.nextInt(4); i > 0; i--) {
                    items.add(fittingValue(random, type.item().orElseThrow()));
                }
                yield items;
            }
            case FILE -> NODES.objectNode().put("asset", "a" + random.nextInt(9));
            case REFERENCE -> NODES.objectNode().put("document", "d" + random.nextInt(9));
            case CUSTOM -> NODES.numberNode(random.nextInt(10));
            case GROUP -> throw new IllegalStateException("The model has no groups");
        };
    }

    /**
     * Returns a random JSON value, often close to a value of another type: number text, whole numbers written with
     * a fraction, options in other case.
     *
     * @param random the source of randomness
     * @param depth  how deep containers may still nest
     * @return the value
     */
    @NotNull
    private static JsonNode randomValue(@NotNull final Random random, final int depth) {
        return switch (random.nextInt(depth > 0 ? 12 : 10)) {
            case 0 -> NODES.stringNode(TEXTS.get(random.nextInt(TEXTS.size())));
            case 1 -> NODES.numberNode(random.nextInt(60) - 20);
            case 2 -> NODES.numberNode(3.0);
            case 3 -> NODES.numberNode(random.nextDouble() * 40 - 20);
            case 4 -> NODES.booleanNode(random.nextBoolean());
            case 5 -> NODES.nullNode();
            case 6 -> NODES.stringNode("Calm");
            case 7 -> NODES.numberNode(9_007_199_254_740_993L);
            case 8 -> NODES.objectNode().put("asset", 5);
            case 9 -> NODES.objectNode().put("document", " ");
            case 10 -> {
                final ArrayNode array = NODES.arrayNode();
                for (int i = random.nextInt(4); i > 0; i--) {
                    array.add(randomValue(random, depth - 1));
                }
                yield array;
            }
            default -> {
                final ObjectNode object = NODES.objectNode();
                object.set(random.nextBoolean() ? "asset" : "document", randomValue(random, depth - 1));
                yield object;
            }
        };
    }

    /**
     * Changes a schema one random step.
     *
     * @param random the source of randomness
     * @param schema the schema
     * @return the changed schema
     */
    @NotNull
    private static FieldSchema change(@NotNull final Random random, @NotNull final FieldSchema schema) {
        if (schema.fields().isEmpty()) {
            return randomSchema(random);
        }
        final List<Field> fields = new ArrayList<>(schema.fields());
        final int index = random.nextInt(fields.size());
        final Field field = fields.get(index);
        switch (random.nextInt(7)) {
            case 0 -> fields.set(index, randomField(random, field.id()));
            case 1 -> fields.set(index, constrain(random, Field.of(field.id(), field.label(), field.type())));
            case 2 -> fields.set(index, field.mandatory() ? copy(field, false) : field.asMandatory());
            case 3 -> fields.remove(index);
            case 4 -> {
                return addPreset(random, schema);
            }
            case 5 -> {
                return new FieldSchema(fields, Map.of());
            }
            default -> {
                if (field.type().kind() == FieldType.Kind.CHOICE || field.type().kind() == FieldType.Kind.FLAGS) {
                    final FieldType fewer = field.type().kind() == FieldType.Kind.CHOICE
                            ? FieldType.choice(someOptions(random).toArray(String[]::new))
                            : FieldType.flags(someOptions(random).toArray(String[]::new));
                    fields.set(index, constrain(random, Field.of(field.id(), field.label(), fewer)));
                } else {
                    fields.set(index, randomField(random, field.id()));
                }
            }
        }
        return new FieldSchema(fields, schema.presets());
    }

    /**
     * Adds a preset for the type of a random field and points that field at it.
     *
     * @param random the source of randomness
     * @param schema the schema
     * @return the schema with the preset
     */
    @NotNull
    private static FieldSchema addPreset(@NotNull final Random random, @NotNull final FieldSchema schema) {
        if (schema.fields().isEmpty()) {
            return schema;
        }
        final List<Field> fields = new ArrayList<>(schema.fields());
        final int index = random.nextInt(fields.size());
        final Field field = fields.get(index);
        final Field preset = constrain(random, Field.of("p" + index, LocalizedText.of("Preset"), field.type()));
        fields.set(index, field.withPreset(preset.id()));
        final Map<String, Field> presets = new LinkedHashMap<>(schema.presets());
        presets.put(preset.id(), preset);
        return new FieldSchema(fields, presets);
    }

    /**
     * Returns a copy of a field with another mandatory flag.
     *
     * @param field     the field
     * @param mandatory the flag
     * @return the copy
     */
    @NotNull
    private static Field copy(@NotNull final Field field, final boolean mandatory) {
        return new Field(field.id(), field.label(), field.type(), mandatory, field.readOnly(), field.unit(),
                field.placeholder(), field.defaultValue(), field.min(), field.max(), field.pattern(),
                field.maxLength(), field.includedInExport(), field.preset());
    }
}
