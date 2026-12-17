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

package de.splatgames.parison.map.api.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldViolation;
import de.splatgames.parison.module.api.testing.Seeds;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests of {@link PropertyFields}: the core field form of the shared schema, the value of each Tiled text, the
 * lossless way back, and where the core's check agrees with the schema's own.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PropertyFieldsTest {

    /**
     * Reads the fixtures.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The core form the shared schema has, written by the core's codec.
     */
    @NotNull
    private static final String FORM = """
            {"fields": [
              {"id": "title", "label": {"text": "Title", "translations": {"de": "Titel", "ja": "タイトル"}},
               "type": {"kind": "text"}, "mandatory": true, "pattern": "[A-Za-z ]+", "maxLength": 12},
              {"id": "note", "label": {"text": "Note"}, "type": {"kind": "multiline"}},
              {"id": "count", "label": {"text": "count"}, "type": {"kind": "int"}, "defaultValue": 2, "min": 0,
               "max": 10},
              {"id": "radius", "label": {"text": "radius"}, "type": {"kind": "float"}, "unit": "pixels",
               "defaultValue": 64, "min": 0, "max": 1024},
              {"id": "delay", "label": {"text": "delay"}, "type": {"kind": "float"}, "unit": "milliseconds", "min": 0},
              {"id": "lit", "label": {"text": "lit"}, "type": {"kind": "bool"}, "defaultValue": true},
              {"id": "tint", "label": {"text": "tint"}, "type": {"kind": "color"}},
              {"id": "face", "label": {"text": "Facing", "translations": {"de": "Blickrichtung", "ja": "向き"}},
               "type": {"kind": "choice", "options": ["down", "up", "left", "right"]}, "defaultValue": "down"},
              {"id": "dir", "label": {"text": "dir"},
               "type": {"kind": "choice", "options": ["North", "East", "South", "West"]}},
              {"id": "mood", "label": {"text": "mood"}, "type": {"kind": "flags", "options": ["calm", "angry", "sad"]}},
              {"id": "seasons", "label": {"text": "seasons"},
               "type": {"kind": "flags", "options": ["spring", "summer", "autumn", "winter"]}},
              {"id": "glow", "label": {"text": "glow"}, "type": {"kind": "custom", "custom": "core.map/vector"}},
              {"id": "kinds", "label": {"text": "kinds"}, "type": {"kind": "list", "item": {"kind": "text"}}},
              {"id": "where", "label": {"text": "where"}, "type": {"kind": "group", "fields": [
                {"id": "x", "label": {"text": "x"}, "type": {"kind": "float"}, "defaultValue": 0.5}]}},
              {"id": "sprite", "label": {"text": "sprite"}, "type": {"kind": "custom", "custom": "core.map/file"}},
              {"id": "target", "label": {"text": "target"}, "type": {"kind": "custom", "custom": "core.map/object"}},
              {"id": "home", "label": {"text": "home"}, "type": {"kind": "custom", "custom": "core.map/location"}},
              {"id": "next", "label": {"text": "next"},
               "type": {"kind": "reference", "documentTypes": ["core.map:map"]}},
              {"id": "item", "label": {"text": "item"}, "type": {"kind": "custom", "custom": "core.map/reference"}}
            ]}
            """;

    /**
     * The core value of each written text of the fixture, as JSON.
     */
    @NotNull
    private static final String VALUES = """
            {"title": "Bakery", "count": 4, "radius": 0.5, "lit": false, "tint": "#80ff8800", "face": "up",
             "dir": "South", "mood": ["calm", "sad"], "seasons": ["spring", "autumn"], "glow": "1,0.5,0",
             "sprite": "lamp.png", "target": "37",
             "home": "019a0000-0000-7000-8000-000000000001#019a0000-0000-7000-8000-0000000000d1",
             "next": {"document": "harbor"}, "item": "starely:item/rock_crystal"}
            """;

    /**
     * Problem codes of the schema's own check for rules the core form does not carry: steps, and the forms of
     * vectors and object ids, which are custom types the core leaves to their module.
     */
    @NotNull
    private static final Set<String> NOT_CARRIED = Set.of("step", "vector", "object");

    @Test
    @DisplayName("the shared schema has the core form with its labels, bounds, options, groups and custom types")
    void mapsTheSharedSchema() {
        final PropertyFields form = PropertyFields.of(schema());

        assertThat(reparse(FieldSchema.CODEC.encodeStart(JsonNodeOps.INSTANCE, form.schema()).result().orElseThrow()))
                .isEqualTo(JSON.readTree(FORM));
        assertThat(form.source()).isEqualTo(schema());
        assertThat(form.field("face")).contains(schema().field("face").orElseThrow());
        assertThat(form.id("face")).contains("face");
        assertThat(form.id("nothing")).isEmpty();
        assertThat(form.field("nothing")).isEmpty();
    }

    @Test
    @DisplayName("every written text of the fixture has the value the core form expects, and the core accepts it")
    void encodesTheWrittenTexts() {
        final PropertySchema schema = schema();
        final PropertyFields form = PropertyFields.of(schema);
        final List<Property> properties = new ArrayList<>();
        for (final JsonNode entry : cases().get("tiled")) {
            final String text = entry.get("text").stringValue();
            final SchemaField field = schema.field(entry.get("field").stringValue()).orElseThrow();
            if (field.type() != ValueType.LIST && field.type() != ValueType.CLASS) {
                properties.add(field.property(text));
            }
        }

        final JsonNode values = form.values(properties);

        assertThat(reparse(values)).isEqualTo(JSON.readTree(VALUES));
        assertThat(form.schema().check(values)).isEmpty();
    }

    @Test
    @DisplayName("a value of the core form writes back the text it was read from")
    void decodesTheWrittenTexts() {
        final PropertySchema schema = schema();
        final JsonNode values = JSON.readTree(VALUES);
        for (final String name : values.propertyNames()) {
            final SchemaField field = schema.field(name).orElseThrow();
            final String expected = cases().get("tiled").valueStream()
                    .filter(entry -> entry.get("field").stringValue().equals(name)).findFirst().orElseThrow()
                    .get("text").stringValue();

            assertThat(PropertyFields.text(field, values.get(name))).as(name).contains(expected);
        }
    }

    @Test
    @DisplayName("lists, classes, empty texts and properties of another Tiled type have their values")
    void encodesStructures() {
        final PropertySchema schema = schema();
        final PropertyFields form = PropertyFields.of(schema);
        final Property list = new Property("kinds", "list", Optional.empty(), "", List.of(),
                List.of(Property.of("", "string", "door"), Property.of("", "int", "4")), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty());
        final Property point = new Property("where", "class", Optional.of("Point"), "",
                List.of(Property.of("x", "float", "1.25"), Property.of("y", "int", "3")), List.of(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());

        final JsonNode values = form.values(List.of(list, point, Property.of("count", "int", ""),
                Property.of("lit", "string", "true"), Property.of("count", "int", "9"), Property.of("other", "int",
                        "1")));

        assertThat(reparse(values)).isEqualTo(JSON.readTree("""
                {"kinds": ["door", {"tiled": "4"}], "where": {"x": 1.25}, "lit": {"tiled": "true"}}"""));
    }

    @Test
    @DisplayName("a name that is no core id gets an id of its position, and no id is taken twice")
    void givesIdsToEveryName() {
        final PropertySchema schema = PropertySchema.builder().text("Spawn Point").text("p_0").text("speed")
                .text("_hidden").build();

        final PropertyFields form = PropertyFields.of(schema);

        assertThat(form.schema().fields()).extracting(field -> field.id()).containsExactly("p_0", "p_1", "speed",
                "p_3");
        assertThat(form.schema().fields()).extracting(field -> field.label().text()).containsExactly("Spawn Point",
                "p_0", "speed", "_hidden");
        assertThat(form.id("Spawn Point")).contains("p_0");
        assertThat(form.field("p_1")).map(SchemaField::name).contains("p_0");
        assertThat(PropertyFields.of(PropertySchema.EMPTY).schema().fields()).isEmpty();
    }

    @Test
    @DisplayName("enum values the core cannot list, a class without members and a codec field are custom types")
    void fallsBackToCustomTypes() {
        final String long64 = "v".repeat(65);
        final PropertySchema schema = PropertySchema.builder()
                .field(SchemaField.builder("odd", ValueType.ENUM).values("a", long64).build())
                .field(SchemaField.builder("empty", ValueType.CLASS).propertyType("Nothing")
                        .members(PropertySchema.EMPTY).build())
                .field(SchemaField.builder("coded", ValueType.TEXT).codec(ValueCodec.of("acme.time",
                        text -> Optional.empty())).build())
                .build();

        final PropertyFields form = PropertyFields.of(schema);

        assertThat(form.schema().fields()).extracting(field -> field.type().custom().orElseThrow())
                .containsExactly(PropertyFields.ENUM, PropertyFields.CLASS, PropertyFields.CODEC);
        assertThat(reparse(form.values(List.of(Property.string("odd", long64), Property.of("empty", "class", ""),
                Property.string("coded", "12:00"))))).isEqualTo(JSON.readTree(
                "{\"odd\": \"" + long64 + "\", \"empty\": {}, \"coded\": \"12:00\"}"));
    }

    @Test
    @DisplayName("the core's check finds a problem exactly where the schema's does, but for rules it does not carry")
    void agreesWithTheSchemaCheck() {
        final PropertySchema schema = schema();
        int compared = 0;
        for (final JsonNode entry : cases().get("checks")) {
            final JsonNode problem = entry.get("problem");
            if (!problem.isNull() && NOT_CARRIED.contains(problem.get("code").stringValue())) {
                continue;
            }
            final SchemaField field = schema.field(entry.get("field").stringValue()).orElseThrow();
            final PropertyFields alone = PropertyFields.of(PropertySchema.builder().field(field).build());

            final List<FieldViolation> found = alone.schema().check(alone.values(List.of(field.property(
                    entry.get("text").stringValue()))));

            assertThat(found).as(entry.toString()).hasSize(problem.isNull() ? 0 : 1);
            compared++;
        }
        assertThat(compared).isEqualTo(30);
    }

    @Test
    @DisplayName("a list or a class has no single text")
    void refusesTextsOfStructures() {
        final SchemaField kinds = schema().field("kinds").orElseThrow();

        assertThatThrownBy(() -> PropertyFields.value(kinds, "a")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("kinds");
        assertThatThrownBy(() -> PropertyFields.text(kinds, JSON.readTree("[]")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * The seeds of the round-trip test.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(3, 7L, 19L, 43L, 97L, 173L, 331L, 619L, 1201L);
    }

    @ParameterizedTest
    @MethodSource("seeds")
    @DisplayName("every text of every simple field comes back unchanged from its value, valid or not")
    void roundTripsEveryText(final long seed) {
        final Random random = new Random(seed);
        final List<SchemaField> fields = schema().fields().stream()
                .filter(field -> field.type() != ValueType.LIST && field.type() != ValueType.CLASS).toList();
        for (int step = 0; step < 2_000; step++) {
            final SchemaField field = fields.get(random.nextInt(fields.size()));
            final String text = text(random);

            final JsonNode value = PropertyFields.value(field, text);

            assertThat(PropertyFields.text(field, value)).as("seed %d step %d: %s = %s as %s", seed, step,
                    field.name(), text, value).contains(text);
            assertThat(value.isNull()).as("seed %d step %d: %s = %s", seed, step, field.name(), text)
                    .isEqualTo(text.isEmpty());
        }
    }

    /**
     * Makes a text a person or a file may hold: numbers in odd forms, option names, flags, colors and noise.
     *
     * @param random the source of randomness
     * @return the text
     */
    @NotNull
    private static String text(@NotNull final Random random) {
        final String[] pieces = {"", "0", "-0", "+4", "007", "4", "12", "9", "16", "-2", "1.5", "0.30", "1e3", "1E+3",
                "64", "9007199254740993", "-9223372036854775808", "true", "false", "True", "#ff8800", "#80ff8800",
                "orange", "up", "North", "South", "calm", "sad", "happy", ",", " ", "\n", "Bakery", "ä", "😀", "NaN",
                "Infinity", "1,0.5,0", "harbor", "{\"tiled\":1}", "[]"};
        final int parts = 1 + random.nextInt(3);
        final StringBuilder text = new StringBuilder();
        for (int i = 0; i < parts; i++) {
            if (i > 0 && random.nextInt(3) == 0) {
                text.append(',');
            }
            text.append(pieces[random.nextInt(pieces.length)]);
        }
        return text.toString();
    }

    /**
     * Reads the shared cases.
     *
     * @return the cases
     */
    @NotNull
    private static JsonNode cases() {
        try (InputStream input = Objects.requireNonNull(PropertyFieldsTest.class.getResourceAsStream(
                "schema-cases.json"), "schema-cases.json")) {
            return JSON.readTree(input);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Reads the shared schema.
     *
     * @return the schema
     */
    @NotNull
    private static PropertySchema schema() {
        return PropertySchema.CODEC.parse(JsonNodeOps.INSTANCE, cases().get("schema")).result().orElseThrow();
    }

    /**
     * Writes a node and reads it back, so numbers compare by value.
     *
     * @param node the node
     * @return the node as read back
     */
    @NotNull
    private static JsonNode reparse(@NotNull final JsonNode node) {
        return JSON.readTree(JSON.writeValueAsString(node));
    }
}
