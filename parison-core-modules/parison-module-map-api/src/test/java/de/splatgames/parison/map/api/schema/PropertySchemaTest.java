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
import de.splatgames.parison.module.api.LocalizedText;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests of {@link PropertySchema}: building, checking, defaults and normalizing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PropertySchemaTest {

    /**
     * The schema of every value type, as the JSON fixture holds it.
     */
    @NotNull
    private static final PropertySchema EVERY = SchemaJsonTest.everyType(true);

    /**
     * A facing enum the tests share.
     */
    private enum Facing {
        /**
         * Down.
         */
        DOWN,
        /**
         * Up.
         */
        UP
    }

    @Test
    @DisplayName("fields keep their order and are found by name")
    void listsFields() {
        assertThat(EVERY.fields()).extracting(SchemaField::name).startsWith("title", "notes", "count")
                .endsWith("item", "gradient");
        assertThat(EVERY.field("radius").orElseThrow().type()).isEqualTo(ValueType.FLOAT);
        assertThat(EVERY.field("nothing")).isEmpty();
        assertThat(EVERY.closed()).isTrue();
        assertThat(PropertySchema.EMPTY.closed()).isFalse();
        assertThat(PropertySchema.builder().text("a").integer("b").build().toString())
                .isEqualTo("PropertySchema[a, b]");
        assertThat(EVERY.toString()).endsWith(" closed");
    }

    @Test
    @DisplayName("properties that fit raise no problem, and an empty text counts as no value")
    void acceptsFittingProperties() {
        assertThat(EVERY.check(List.of(
                Property.string("title", "Bakery Door"),
                Property.of("count", "int", "4"),
                Property.of("radius", "int", "512"),
                Property.of("hidden", "bool", "true"),
                Property.of("tint", "color", "#ff102030"),
                Property.string("face", "left"),
                Property.of("seasons", "int", "15"),
                Property.string("offset", "1,2.5,-3"),
                Property.of("target", "object", "0"),
                Property.string("home", "map-1#obj-2"),
                Property.string("notes", ""),
                Property.of("sprite", "file", "")))).isEmpty();
    }

    @Test
    @DisplayName("each kind of problem is reported with its field and code")
    void reportsProblems() {
        assertThat(codes(EVERY.check(List.of(
                Property.string("count", "4"),
                Property.of("radius", "float", "wide"),
                Property.of("hidden", "bool", "yes"),
                Property.of("tint", "color", "red"),
                Property.string("face", "north"),
                Property.of("seasons", "int", "16"),
                Property.string("offset", "1,2"),
                Property.of("target", "object", "-1"),
                Property.string("home", "map-1"),
                Property.string("extra", "x")))))
                .containsExactly("extra:unknown", "title:required", "count:type", "radius:number", "hidden:bool",
                        "tint:color", "face:enum", "seasons:enum", "offset:vector", "target:object", "home:location");
    }

    @Test
    @DisplayName("ranges, steps, patterns and lengths are checked, and a length counts code points")
    void checksLimits() {
        final PropertySchema schema = PropertySchema.builder()
                .integer("low").range(5, 10)
                .integer("high").range(5, 10)
                .number("half").min(1).step(0.5)
                .text("word").pattern("[a-z]+")
                .text("short").maxLength(2)
                .build();

        assertThat(codes(schema.check(List.of(Property.of("low", "int", "4"), Property.of("high", "int", "11"),
                Property.of("half", "float", "1.75"), Property.string("word", "Abc"),
                Property.string("short", "abc")))))
                .containsExactly("low:min", "high:max", "half:step", "word:pattern", "short:max-length");
        assertThat(schema.check(List.of(Property.of("low", "int", "5"), Property.of("high", "int", "10"),
                Property.of("half", "float", "2.5"), Property.string("word", "abc"),
                Property.string("short", "🌲🌲")))).isEmpty();
    }

    @Test
    @DisplayName("members of a class and items of a list are checked with their paths")
    void checksNestedValues() {
        final Property light = new Property("light", "class", Optional.of("Light"), "",
                List.of(Property.of("intensity", "float", "9")), List.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty());
        final Property tags = new Property("tags", "list", Optional.empty(), "", List.of(),
                List.of(Property.string("", "ok"), Property.string("", "far too long for the field")),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());

        assertThat(EVERY.check(List.of(Property.string("title", "T"), light, tags)))
                .extracting(problem -> problem.field() + ":" + problem.code())
                .containsExactly("tags[1]:max-length", "light.intensity:max");
    }

    @Test
    @DisplayName("flags stored as names accept any set of the values, and a codec's message is passed on")
    void checksFlagsAndCodecs() {
        final ValueCodec range = ValueCodec.of("acme.weather:range", text -> text.matches("\\d+-\\d+")
                ? Optional.empty() : Optional.of(LocalizedText.of("Write a range such as 2-5")));
        final PropertySchema schema = PropertySchema.builder()
                .flags("days", "mon", "tue", "wed")
                .text("rain").codec(range)
                .build();

        assertThat(schema.check(List.of(Property.string("days", "mon,wed"), Property.string("rain", "2-5"))))
                .isEmpty();
        final List<SchemaProblem> problems = schema.check(List.of(Property.string("days", "mon,sun"),
                Property.string("rain", "lots")));
        assertThat(codes(problems)).containsExactly("days:enum", "rain:format");
        assertThat(problems.get(1).message().text()).isEqualTo("Write a range such as 2-5");
        assertThat(schema.field("rain").orElseThrow().tiledType()).isEqualTo("string");
    }

    @Test
    @DisplayName("an enum stored as numbers accepts indexes, and messages come in English, German and Japanese")
    void checksNumberedEnums() {
        final PropertySchema schema = PropertySchema.builder()
                .enumeration("face", "down", "up").storage(EnumStorage.INT)
                .build();

        assertThat(schema.check(List.of(Property.of("face", "int", "1")))).isEmpty();
        final SchemaProblem problem = schema.check(List.of(Property.of("face", "int", "2"))).getFirst();
        assertThat(problem.code()).isEqualTo("enum");
        assertThat(problem.message().text()).isEqualTo("\"2\" is not one of the values.");
        assertThat(problem.message().in("de")).isEqualTo("„2“ ist keiner der Werte.");
        assertThat(problem.message().in("ja")).isEqualTo("「2」は選択肢にありません。");
        assertThat(schema.field("face").orElseThrow().tiledType()).isEqualTo("int");
    }

    @Test
    @DisplayName("a required field with a default is satisfied by it, and the first of two names is checked")
    void requiredFieldsWithDefaults() {
        final PropertySchema schema = PropertySchema.builder()
                .integer("hp").required().defaultValue(10)
                .integer("level")
                .build();

        assertThat(schema.check(List.of())).isEmpty();
        assertThat(codes(schema.check(List.of(Property.of("level", "int", "x"), Property.of("level", "int", "3")))))
                .containsExactly("level:integer");
    }

    @Test
    @DisplayName("a quoted value in a message has no control characters and is cut short")
    void quotesSafely() {
        final PropertySchema schema = PropertySchema.builder().closed().build();

        final SchemaProblem problem = schema.check(List.of(Property.string("a\nb" + "x".repeat(100), ""))).getFirst();
        assertThat(problem.field()).startsWith("a\nb");
        assertThat(problem.message().text()).isEqualTo("The schema has no field \"a b" + "x".repeat(57) + "\".");
    }

    @Test
    @DisplayName("defaults give a new object its typed properties, and a field writes its Tiled type")
    void writesDefaultsAsTiled() {
        assertThat(EVERY.defaults()).containsExactly(Property.of("count", "int", "3"),
                Property.of("hidden", "bool", "false"),
                new Property("face", "string", Optional.of("Facing"), "down", List.of(), List.of(), Optional.empty(),
                        Optional.empty(), Optional.empty(), Optional.empty()));
        assertThat(EVERY.fields()).extracting(SchemaField::tiledType).containsExactly("string", "string", "int",
                "float", "bool", "color", "string", "int", "string", "list", "class", "file", "object", "string",
                "string", "string", "string");
        assertThatThrownBy(() -> EVERY.field("tags").orElseThrow().item().orElseThrow().property("x"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("normalizing writes a codec's canonical text and leaves the rest as it is")
    void normalizes() {
        final ValueCodec upper = new UpperCodec();
        final PropertySchema schema = PropertySchema.builder().text("code").codec(upper).text("plain").build();

        assertThat(schema.normalized(List.of(Property.string("code", "ab"), Property.string("plain", "ab"),
                Property.string("code", " ")))).containsExactly(Property.string("code", "AB"),
                Property.string("plain", "ab"), Property.string("code", " "));
    }

    @Test
    @DisplayName("a Java enum gives its constants in lower case")
    void javaEnums() {
        final PropertySchema schema = PropertySchema.builder().enumeration("face", Facing.class).build();

        assertThat(schema.field("face").orElseThrow().values()).containsExactly("down", "up");
    }

    @Test
    @DisplayName("refining before a field, after a built field, or naming a field twice is refused")
    void refusesMisuse() {
        assertThatThrownBy(() -> PropertySchema.builder().required()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Start a field");
        assertThatThrownBy(() -> PropertySchema.builder().field(SchemaField.builder("a", ValueType.TEXT).build())
                .required()).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> PropertySchema.builder().text("a").integer("a").build())
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("\"a\"");
        assertThatThrownBy(() -> PropertySchema.builder().text(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> EVERY.check(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> EVERY.field(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("schemas with the same fields are equal")
    void equality() {
        assertThat(SchemaJsonTest.everyType(false)).isEqualTo(SchemaJsonTest.everyType(false))
                .hasSameHashCodeAs(SchemaJsonTest.everyType(false)).isNotEqualTo(EVERY);
        assertThat(PropertySchema.builder().text("a").build()).isNotEqualTo(PropertySchema.builder().text("a")
                .closed().build());
    }

    /**
     * Returns the problems as {@code field:code}.
     *
     * @param problems the problems
     * @return their short forms
     */
    @NotNull
    private static List<String> codes(@NotNull final List<SchemaProblem> problems) {
        return problems.stream().map(problem -> problem.field() + ":" + problem.code()).toList();
    }

    /**
     * A codec whose canonical text is upper case and that refuses blank text.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class UpperCodec implements ValueCodec {

        /**
         * Returns the id.
         *
         * @return {@code test:upper}
         */
        @NotNull
        @Override
        public String id() {
            return "test:upper";
        }

        /**
         * Refuses blank text.
         *
         * @param text the text
         * @return the problem, or empty
         */
        @NotNull
        @Override
        public Optional<LocalizedText> check(@NotNull final String text) {
            return text.isBlank() ? Optional.of(LocalizedText.of("Blank")) : Optional.empty();
        }

        /**
         * Writes text in upper case.
         *
         * @param text the text
         * @return the upper-case text
         */
        @NotNull
        @Override
        public String normalize(@NotNull final String text) {
            return text.toUpperCase(java.util.Locale.ROOT);
        }
    }
}
