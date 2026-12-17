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
import de.splatgames.parison.module.api.data.JsonNodeOps;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the value check with custom types, the custom type registry, violation codes and the failure paths of the
 * schema codec.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FieldValuesTest {

    /**
     * Parses the JSON of the tests.
     */
    @NotNull
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * A schema with a condition field, a list of conditions and a plain number.
     */
    @NotNull
    private static final FieldSchema SCHEMA = FieldSchema.of(
            Field.of("when", LocalizedText.of("When"), FieldType.custom("core.world/condition")).asMandatory(),
            Field.of("also", LocalizedText.of("Also"), FieldType.listOf(FieldType.custom("core.world/condition"))),
            Field.of("level", LocalizedText.of("Level"), FieldType.INT));

    @Test
    @DisplayName("a custom type's violations are placed below the field and its items")
    void placesCustomViolations() {
        final FieldTypes types = FieldTypes.of(Map.of("core.world/condition", type("condition", value ->
                value.has("term") ? List.of() : List.of(new FieldViolation("", "no-term", "Name a term"),
                        new FieldViolation("term", "no-term", "Name a term"),
                        new FieldViolation("[0]", "first", "First")))));
        assertThat(FieldValues.check(SCHEMA, json("{\"when\":{\"term\":1},\"also\":[{},{\"term\":2}]}"), types))
                .extracting(FieldViolation::path).containsExactly("also[0]", "also[0].term", "also[0][0]");
        assertThat(FieldValues.check(SCHEMA, json("{}"), types)).containsExactly(
                new FieldViolation("when", FieldViolation.REQUIRED, "A value is required"));
    }

    @Test
    @DisplayName("a custom check gets a copy: changing it changes nothing stored")
    void customChecksSeeACopy() {
        final List<JsonNode> seen = new ArrayList<>();
        final FieldTypes types = FieldTypes.of(Map.of("core.world/condition", type("condition", value -> {
            seen.add(value);
            ((ObjectNode) value).put("term", "changed");
            return List.of();
        })));
        final JsonNode values = json("{\"when\":{\"term\":\"season\"}}");
        final JsonNode before = values.deepCopy();
        assertThat(FieldValues.check(SCHEMA, values, types)).isEmpty();
        assertThat(values).isEqualTo(before);
        assertThat(seen).hasSize(1);
    }

    @Test
    @DisplayName("a custom check that throws or answers null is reported, and the other fields are still checked")
    void reportsFailingCustomChecks() {
        final JsonNode values = json("{\"when\":{},\"level\":\"5\"}");
        final FieldTypes throwing = FieldTypes.of(Map.of("core.world/condition", type("condition", value -> {
            throw new IllegalStateException("broken");
        })));
        assertThat(FieldValues.check(SCHEMA, values, throwing)).extracting(FieldViolation::path, FieldViolation::code)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("when", FieldViolation.CUSTOM_FAILED),
                        org.assertj.core.groups.Tuple.tuple("level", FieldViolation.TYPE));
        final FieldTypes answeringNull = FieldTypes.of(Map.of("core.world/condition", type("condition",
                value -> null)));
        assertThat(FieldValues.check(SCHEMA, values, answeringNull)).extracting(FieldViolation::code)
                .containsExactly(FieldViolation.CUSTOM_FAILED, FieldViolation.TYPE);
    }

    @Test
    @DisplayName("an unknown custom type accepts every value but null")
    void unknownCustomTypesAcceptAnything() {
        assertThat(FieldValues.check(SCHEMA, json("{\"when\":7,\"also\":[\"x\",null]}"))).containsExactly(
                new FieldViolation("also[1]", FieldViolation.EMPTY_ITEM, "An item is empty"));
    }

    @Test
    @DisplayName("whole numbers are checked as written, never converted")
    void neverConvertsNumbers() {
        assertThat(FieldValues.check(SCHEMA, json("{\"when\":1,\"level\":3.0}"))).extracting(FieldViolation::code)
                .containsExactly(FieldViolation.TYPE);
        assertThat(FieldValues.check(SCHEMA, json("{\"when\":1,\"level\":-9007199254740991}"))).isEmpty();
        assertThat(FieldValues.check(SCHEMA, json("{\"when\":1,\"level\":-9007199254740992}")))
                .extracting(FieldViolation::code).containsExactly(FieldViolation.TYPE);
        assertThat(FieldValues.check(SCHEMA, json("{\"when\":1,\"level\":123456789012345678901234567890}")))
                .extracting(FieldViolation::code).containsExactly(FieldViolation.TYPE);
    }

    @Test
    @DisplayName("the registry keys a type by its module id and name and refuses other keys")
    void registersTypesById() {
        final CustomFieldType condition = type("condition", value -> List.of());
        assertThat(FieldTypes.id(ModuleId.of("core.world"), condition)).isEqualTo("core.world/condition");
        assertThat(FieldTypes.of(Map.of("core.world/condition", condition)).find("core.world/condition"))
                .contains(condition);
        assertThat(FieldTypes.NONE.find("core.world/condition")).isEmpty();
        assertThat(FieldTypes.POINT.id()).isEqualTo("core.fields/field-types@1");
        assertThatThrownBy(() -> FieldTypes.of(Map.of("core.world/other", condition)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("listed under the id");
        assertThatThrownBy(() -> FieldTypes.of(Map.of("condition", condition)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FieldTypes.id(ModuleId.of("core.world"), type("Bad Name", value -> List.of())))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("violation codes keep their form, and a violation moves below a path")
    void violationCodes() {
        assertThatThrownBy(() -> new FieldViolation("a", "Bad", "m")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FieldViolation("a", "a--b", "m")).isInstanceOf(IllegalArgumentException.class);
        final FieldViolation violation = new FieldViolation("", "x", "m");
        assertThat(violation.below("")).isSameAs(violation);
        assertThat(violation.below("a").path()).isEqualTo("a");
        assertThat(new FieldViolation("b", "x", "m").below("a").path()).isEqualTo("a.b");
        assertThat(new FieldViolation("[1]", "x", "m").below("a").path()).isEqualTo("a[1]");
    }

    @Test
    @DisplayName("the codec names what is wrong, refuses types nested too deep, and never throws")
    void codecFailures() {
        assertThat(FieldSchema.CODEC.parse(JsonNodeOps.INSTANCE, json("{\"fields\":[{\"id\":\"a\",\"label\":"
                + "{\"text\":\"A\"},\"type\":{\"kind\":\"int\"},\"mandatory\":1}]}")).error().orElseThrow())
                .contains("fields[0] (a).mandatory is not true or false");
        final StringBuilder deep = new StringBuilder("{\"fields\":[{\"id\":\"a\",\"label\":{\"text\":\"A\"},\"type\":");
        final int levels = FieldSchemaJson.MAX_DEPTH + 1;
        deep.append("{\"kind\":\"list\",\"item\":".repeat(levels)).append("{\"kind\":\"int\"}")
                .append("}".repeat(levels)).append("}]}");
        assertThat(FieldSchema.CODEC.parse(JsonNodeOps.INSTANCE, json(deep.toString())).error()).isPresent();
        assertThat(FieldSchema.CODEC.parse(JsonNodeOps.INSTANCE, json("[]")).error()).isPresent();
        final FieldSchema schema = FieldSchema.of(Field.of("a", LocalizedText.of("A"), FieldType.FLOAT)
                .withBounds(-0.5, 1e20).withDefault(JsonNodeFactory.instance.numberNode(0.25)));
        assertThat(FieldSchema.CODEC.parse(JsonNodeOps.INSTANCE,
                FieldSchema.CODEC.encodeStart(JsonNodeOps.INSTANCE, schema).result().orElseThrow()).result())
                .contains(schema);
    }

    @Test
    @DisplayName("resolved fields carry the presets of groups inside lists")
    void resolvesGroupsInsideLists() {
        final FieldSchema schema = FieldSchema.of(Field.of("stats", LocalizedText.of("Stats"), FieldType.listOf(
                FieldType.group(Field.of("hp", LocalizedText.of("HP"), FieldType.INT).withPreset("stat")))))
                .withPreset(Field.of("stat", LocalizedText.of("Stat"), FieldType.INT).asMandatory());
        final Field hp = schema.resolved().getFirst().type().item().orElseThrow().fields().getFirst();
        assertThat(hp.mandatory()).isTrue();
        assertThat(hp.preset()).isEmpty();
    }

    /**
     * Returns a custom type.
     *
     * @param name  its name
     * @param check its check
     * @return the type
     */
    @NotNull
    private static CustomFieldType type(@NotNull final String name,
                                        @NotNull final Function<JsonNode, List<FieldViolation>> check) {
        return new Lambda(name, check);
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
     * A custom type made of a name and a check.
     *
     * @param name  the type's name
     * @param check the type's check
     * @author Erik Pförtner
     */
    private record Lambda(@NotNull String name, @NotNull Function<JsonNode, List<FieldViolation>> check)
            implements CustomFieldType {

        /**
         * Titles the type.
         *
         * @return its title
         */
        @NotNull
        @Override
        public LocalizedText title() {
            return LocalizedText.of("Type " + this.name);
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
            return this.check.apply(value);
        }
    }
}
