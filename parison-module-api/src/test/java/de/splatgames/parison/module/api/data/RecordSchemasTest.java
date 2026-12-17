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

package de.splatgames.parison.module.api.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.codec.Codecs;
import de.splatgames.parison.module.api.tool.ToolField;
import java.lang.invoke.MethodHandles;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the JSON Schemas {@link RecordSchemas} derives, field by field, and the declarations it refuses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RecordSchemasTest {

    /**
     * Reads expected schemas.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The lookup that reaches the records of this test.
     */
    @NotNull
    private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

    /**
     * A tool input as a module writes it.
     *
     * @param text  the text to look for
     * @param limit the most terms to return
     * @param note  an optional note
     * @param tags  bounded tags
     */
    record FindTerms(
            @ToolField(value = "Text the term contains", example = "sword") @NotNull String text,
            @ToolField(value = "The most terms to return", min = 1, max = 200, example = "20") int limit,
            @ToolField(value = "A note", maxLength = 10) @NotNull Optional<String> note,
            @ToolField(value = "Tags", maxItems = 5, maxLength = 8) @NotNull List<String> tags) {
    }

    @Test
    @DisplayName("describes a tool input with descriptions, examples, bounds and the required fields")
    void describesAToolInput() throws Exception {
        final ObjectNode schema = RecordSchemas.derive(LOOKUP, FindTerms.class);

        assertThat(JSON.readTree(schema.toString())).isEqualTo(JSON.readTree("""
                {"$schema": "https://json-schema.org/draft/2020-12/schema", "type": "object", "properties": {
                  "text": {"type": "string", "description": "Text the term contains", "examples": ["sword"]},
                  "limit": {"type": "integer", "minimum": 1, "maximum": 200,
                            "description": "The most terms to return", "examples": [20]},
                  "note": {"type": "string", "maxLength": 10, "description": "A note"},
                  "tags": {"type": "array", "items": {"type": "string", "maxLength": 8}, "maxItems": 5,
                           "description": "Tags"}},
                 "required": ["text", "limit"]}"""));
    }

    /**
     * Every scalar.
     *
     * @param flag  a boolean
     * @param tiny  a byte
     * @param count an int
     * @param ratio a float
     * @param real  a double
     * @param color an enum
     */
    record Scalars(boolean flag, byte tiny, @NotNull Integer count, float ratio, double real,
                   @NotNull SchemaZoo.Color color) {
    }

    @Test
    @DisplayName("gives numbers the range of their Java type and enums their constant names")
    void describesScalars() {
        final ObjectNode properties = (ObjectNode) RecordSchemas.derive(LOOKUP, Scalars.class).get("properties");

        assertThat(properties.get("flag")).isEqualTo(object("type", "boolean"));
        assertThat(properties.get("tiny").get("minimum").longValue()).isEqualTo(-128);
        assertThat(properties.get("tiny").get("maximum").longValue()).isEqualTo(127);
        assertThat(properties.get("count").get("type").stringValue()).isEqualTo("integer");
        assertThat(properties.get("count").get("maximum").longValue()).isEqualTo(Integer.MAX_VALUE);
        assertThat(properties.get("ratio").get("type").stringValue()).isEqualTo("number");
        assertThat(properties.get("ratio").get("maximum").doubleValue()).isEqualTo(Float.MAX_VALUE);
        assertThat(properties.get("real").get("minimum").doubleValue()).isEqualTo(-Double.MAX_VALUE);
        assertThat(properties.get("color").get("enum").valueStream().map(JsonNode::stringValue))
                .containsExactly("RED", "GREEN", "BLUE");
    }

    @Test
    @DisplayName("refers to a record that contains itself instead of writing it forever")
    void refersToRecursiveRecords() throws Exception {
        final ObjectNode tree = RecordSchemas.derive(LOOKUP, SchemaZoo.Tree.class);
        final ObjectNode forest = RecordSchemas.derive(LOOKUP, SchemaZoo.Forest.class);

        assertThat(tree.at("/properties/children/items")).isEqualTo(JSON.readTree("{\"$ref\": \"#\"}"));
        assertThat(tree.at("/properties/parent/$ref").stringValue()).isEqualTo("#");
        assertThat(tree.has("$defs")).isFalse();
        assertThat(forest.at("/properties/nodes/items/$ref").stringValue()).isEqualTo("#/$defs/Node");
        assertThat(forest.at("/$defs/Node/properties/kids/additionalProperties/$ref").stringValue())
                .isEqualTo("#/$defs/Node");
    }

    @Test
    @DisplayName("writes a record that occurs twice in place both times, since it does not contain itself")
    void writesRepeatedRecordsInPlace() {
        final ObjectNode deep = RecordSchemas.derive(LOOKUP, SchemaZoo.Deep.class);

        assertThat(deep.has("$defs")).isFalse();
        assertThat(deep.at("/properties/first")).isEqualTo(deep.at("/properties/second"));
        assertThat(deep.at("/properties/first/properties/inner/required/0").stringValue()).isEqualTo("name");
    }

    /**
     * A bound on a value it cannot apply to.
     *
     * @param name a text with a number bound
     */
    record MinOnText(@ToolField(value = "A name", min = 1) @NotNull String name) {
    }

    /**
     * A length bound on a number.
     *
     * @param count a number with a length bound
     */
    record LengthOnNumber(@ToolField(value = "A count", maxLength = 3) int count) {
    }

    /**
     * An item bound on a text.
     *
     * @param name a text with an item bound
     */
    record ItemsOnText(@ToolField(value = "A name", maxItems = 3) @NotNull String name) {
    }

    /**
     * Contradicting bounds.
     *
     * @param count a number whose least value is above its greatest
     */
    record Upside(@ToolField(value = "A count", min = 5, max = 1) int count) {
    }

    /**
     * An example that does not fit.
     *
     * @param count a number with a text example
     */
    record WrongExample(@ToolField(value = "A count", example = "many") int count) {
    }

    /**
     * An example out of bounds.
     *
     * @param count a number with an example above its bound
     */
    record OutOfBoundsExample(@ToolField(value = "A count", max = 10, example = "11") int count) {
    }

    @Test
    @DisplayName("refuses a bound that cannot apply, contradicting bounds and an example that does not fit")
    void refusesBrokenDeclarations() {
        assertThatThrownBy(() -> RecordSchemas.derive(LOOKUP, MinOnText.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("min and max of component 'name'").hasMessageContaining("bound numbers");
        assertThatThrownBy(() -> RecordCodecs.exact(LOOKUP, LengthOnNumber.class))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("maxLength of component 'count'");
        assertThat(RecordCodecs.derive(LOOKUP, LengthOnNumber.class)).as("documents ignore tool bounds").isNotNull();
        assertThatThrownBy(() -> RecordSchemas.derive(LOOKUP, ItemsOnText.class))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("maxItems of component 'name'");
        assertThatThrownBy(() -> RecordSchemas.derive(LOOKUP, Upside.class))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("min of component 'count'")
                .hasMessageContaining("is above its max");
        assertThatThrownBy(() -> RecordSchemas.derive(LOOKUP, WrongExample.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("The example of component 'count'").hasMessageContaining("not JSON");
        assertThatThrownBy(() -> RecordSchemas.derive(LOOKUP, OutOfBoundsExample.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not fit the field: 11 is above the greatest value 10");
    }

    /**
     * A type with its own codec and no schema.
     *
     * @param value the value
     */
    record Opaque(@NotNull String value) {

        /**
         * The hand-written codec.
         */
        public static final Codec<Opaque> CODEC = Codecs.STRING.xmap(Opaque::new, Opaque::value);
    }

    /**
     * A type with its own codec and its schema.
     *
     * @param value the value
     */
    record Described(@NotNull String value) {

        /**
         * The hand-written codec.
         */
        public static final Codec<Described> CODEC = Codecs.STRING.xmap(Described::new, Described::value);

        /**
         * What the codec reads.
         */
        public static final JsonNode SCHEMA = object("type", "string");
    }

    /**
     * Holds an opaque value.
     *
     * @param opaque the value
     */
    record HoldsOpaque(@NotNull Opaque opaque) {
    }

    /**
     * Holds a described value.
     *
     * @param described the value
     * @param more      more of them
     */
    record HoldsDescribed(@NotNull Described described, @NotNull Map<String, Described> more) {
    }

    @Test
    @DisplayName("uses the schema a hand-written codec declares, and refuses one that declares none")
    void handlesHandWrittenCodecs() {
        assertThatThrownBy(() -> RecordSchemas.derive(LOOKUP, HoldsOpaque.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("has its own codec, so its JSON Schema cannot be derived")
                .hasMessageContaining("public static final JsonNode SCHEMA");
        final ObjectNode schema = RecordSchemas.derive(LOOKUP, HoldsDescribed.class);
        assertThat(schema.at("/properties/described")).isEqualTo(object("type", "string"));
        assertThat(schema.at("/properties/more/additionalProperties")).isEqualTo(object("type", "string"));
        assertThat(RecordCodecs.derive(LOOKUP, HoldsOpaque.class)).isNotNull();
    }

    @Test
    @DisplayName("returns a new tree on every call")
    void returnsANewTree() {
        final ObjectNode first = RecordSchemas.derive(LOOKUP, FindTerms.class);
        first.put("type", "changed");

        assertThat(RecordSchemas.derive(LOOKUP, FindTerms.class).get("type").stringValue()).isEqualTo("object");
    }

    /**
     * Returns an object node with one property.
     *
     * @param name  the property name
     * @param value the text value
     * @return the node
     */
    @NotNull
    private static ObjectNode object(@NotNull final String name, @NotNull final String value) {
        return JsonNodeFactory.instance.objectNode().put(name, value);
    }
}
