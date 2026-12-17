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

package de.splatgames.parison.world.api.declaration;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The stored form of a variable's value: {@code {"integer": 3}}, {@code {"decimal": 2.5}} or {@code {"text": "a"}}.
 *
 * <p>The type is named, never guessed from the number, so the integer 3 and the decimal 3.0 stay apart.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class VariableValueJson implements Codec<VariableValue> {

    /**
     * The field of an integer value.
     */
    private static final String INTEGER = "integer";

    /**
     * The field of a decimal value.
     */
    private static final String DECIMAL = "decimal";

    /**
     * The field of a text value.
     */
    private static final String TEXT = "text";

    /**
     * Makes the JSON nodes.
     */
    @NotNull
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * Creates the codec.
     */
    VariableValueJson() {
        // Stateless.
    }

    /**
     * Encodes a value.
     *
     * @param <T>    the data representation
     * @param input  the value
     * @param ops    the operations
     * @param prefix ignored: the value is a whole node
     * @return the encoding
     */
    @NotNull
    @Override
    public <T> DataResult<T> encode(@NotNull final VariableValue input, @NotNull final DynamicOps<T> ops,
                                    @NotNull final T prefix) {
        final ObjectNode node = NODES.objectNode();
        switch (input) {
            case VariableValue.IntegerValue integer -> node.put(INTEGER, integer.value());
            case VariableValue.DecimalValue decimal -> node.put(DECIMAL, decimal.value());
            case VariableValue.TextValue text -> node.put(TEXT, text.value());
        }
        return DataResult.success(ops.convertTo(JsonNodeOps.INSTANCE, node));
    }

    /**
     * Decodes a value.
     *
     * @param <T>   the data representation
     * @param ops   the operations
     * @param input the data
     * @return the value and an empty rest, or an error naming the fault
     */
    @NotNull
    @Override
    public <T> DataResult<Pair<VariableValue, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
        final JsonNode node = JsonNodeOps.INSTANCE.convertTo(ops, input);
        if (!node.isObject() || node.size() != 1) {
            return DataResult.error("A variable value is an object with one of integer, decimal or text");
        }
        final Map.Entry<String, JsonNode> entry = node.properties().iterator().next();
        final JsonNode value = entry.getValue();
        final VariableValue decoded;
        switch (entry.getKey()) {
            case INTEGER -> {
                if (!value.isIntegralNumber() || !value.canConvertToLong()) {
                    return DataResult.error("An integer variable value is a whole number, not " + value);
                }
                decoded = new VariableValue.IntegerValue(value.longValue());
            }
            case DECIMAL -> {
                if (!value.isNumber() || !Double.isFinite(value.doubleValue())) {
                    return DataResult.error("A decimal variable value is a finite number, not " + value);
                }
                decoded = new VariableValue.DecimalValue(value.doubleValue());
            }
            case TEXT -> {
                if (!value.isString()) {
                    return DataResult.error("A text variable value is text, not " + value);
                }
                decoded = new VariableValue.TextValue(value.stringValue());
            }
            default -> {
                return DataResult.error("A variable value is integer, decimal or text, not " + entry.getKey());
            }
        }
        return DataResult.success(Pair.of(decoded, ops.empty()));
    }

    /**
     * Names the codec.
     *
     * @return the name
     */
    @NotNull
    @Override
    public String toString() {
        return "VariableValue.CODEC";
    }

    /**
     * Builds the JSON Schema of the value form: an object with exactly one of {@code integer}, {@code decimal} and
     * {@code text}.
     *
     * @return a new schema tree
     */
    @NotNull
    static JsonNode schema() {
        final ObjectNode root = NODES.objectNode();
        final ArrayNode forms = root.putArray("oneOf");
        for (final String field : List.of(INTEGER, DECIMAL, TEXT)) {
            final ObjectNode schema = forms.addObject();
            schema.put("type", "object");
            schema.putObject("properties").putObject(field).put("type", switch (field) {
                case INTEGER -> "integer";
                case DECIMAL -> "number";
                default -> "string";
            });
            schema.putArray("required").add(field);
            schema.put("additionalProperties", false);
        }
        return root;
    }
}
