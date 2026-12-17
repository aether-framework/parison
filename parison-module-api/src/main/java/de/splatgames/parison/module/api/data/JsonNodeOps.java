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

import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Lets Aether Datafixers read and write Jackson 3 {@link JsonNode} trees, the data representation every Parison module
 * exchanges with the server.
 *
 * <p>With these operations a module's codecs encode records into {@code JsonNode} trees and decode them back, and its
 * data fixes migrate stored documents. Because every format Parison reads or writes is converted to and from this
 * representation, a module that works with {@code JsonNode} works with every format.
 *
 * <h2>Mapping</h2>
 * <ul>
 *   <li>maps are {@link ObjectNode}s, lists are {@link ArrayNode}s, and {@link #empty()} is the JSON {@code null};</li>
 *   <li>map keys are strings: {@link #createMap(Stream)} and {@link #convertTo(DynamicOps, Object)} turn number and
 *       boolean keys into their decimal or {@code true}/{@code false} text and reject container and null keys;</li>
 *   <li>numbers keep their Java type: {@code byte}, {@code short} and {@code int} become int nodes, {@code long},
 *       {@code float}, {@code double}, {@link BigInteger} and {@link BigDecimal} become nodes of their own type, and
 *       any other {@link Number} becomes a double node;</li>
 *   <li>a JSON {@code null} is neither a map, a list, a string, a number nor a boolean, and neither is Jackson's
 *       missing node, which a parser returns for an empty document; {@link #convertTo(DynamicOps, Object)} turns
 *       both into the JSON {@code null}.</li>
 * </ul>
 *
 * <h2>Immutability</h2>
 * The operations never modify a node they are given. {@link #set(JsonNode, String, JsonNode) set},
 * {@link #remove(JsonNode, String) remove}, {@link #mergeToList(JsonNode, JsonNode) mergeToList} and both
 * {@code mergeToMap} methods return a new container that shares the unchanged children with the input. Callers must
 * therefore treat every node they pass in or get back as immutable; modifying one would also change every tree that
 * shares it. Copying is shallow, so each of these calls costs time proportional to the size of the one container it
 * copies, not to the size of the whole tree.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe, provided the nodes passed to them are not modified concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DynamicOps
 */
public final class JsonNodeOps implements DynamicOps<JsonNode> {

    /**
     * The shared instance, creating nodes with Jackson's default {@link JsonNodeFactory}.
     */
    public static final JsonNodeOps INSTANCE = new JsonNodeOps(JsonNodeFactory.instance);

    /**
     * Creates every node these operations return.
     */
    @NotNull
    private final JsonNodeFactory factory;

    /**
     * Creates operations that build nodes with the given factory.
     *
     * <p>Most callers use {@link #INSTANCE}. A custom factory is needed only when nodes must come from a factory
     * configured differently, for example one that keeps exact decimal values.
     *
     * @param factory the factory that creates every returned node
     * @throws NullPointerException if {@code factory} is {@code null}
     */
    public JsonNodeOps(@NotNull final JsonNodeFactory factory) {
        this.factory = Objects.requireNonNull(factory, "factory");
    }

    /**
     * Returns the JSON {@code null}, the value of absent data.
     *
     * @return the null node
     */
    @NotNull
    @Override
    public JsonNode empty() {
        return this.factory.nullNode();
    }

    /**
     * Returns a new, empty object node.
     *
     * @return an empty object node
     */
    @NotNull
    @Override
    public JsonNode emptyMap() {
        return this.factory.objectNode();
    }

    /**
     * Returns a new, empty array node.
     *
     * @return an empty array node
     */
    @NotNull
    @Override
    public JsonNode emptyList() {
        return this.factory.arrayNode();
    }

    /**
     * Tells whether the node is an object.
     *
     * @param value the node to inspect
     * @return {@code true} for an object node
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Override
    public boolean isMap(@NotNull final JsonNode value) {
        return Objects.requireNonNull(value, "value").isObject();
    }

    /**
     * Tells whether the node is an array.
     *
     * @param value the node to inspect
     * @return {@code true} for an array node
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Override
    public boolean isList(@NotNull final JsonNode value) {
        return Objects.requireNonNull(value, "value").isArray();
    }

    /**
     * Tells whether the node is a string.
     *
     * @param value the node to inspect
     * @return {@code true} for a string node
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Override
    public boolean isString(@NotNull final JsonNode value) {
        return Objects.requireNonNull(value, "value").isString();
    }

    /**
     * Tells whether the node is a number of any kind.
     *
     * @param value the node to inspect
     * @return {@code true} for a numeric node
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Override
    public boolean isNumber(@NotNull final JsonNode value) {
        return Objects.requireNonNull(value, "value").isNumber();
    }

    /**
     * Tells whether the node is a boolean.
     *
     * @param value the node to inspect
     * @return {@code true} for a boolean node
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Override
    public boolean isBoolean(@NotNull final JsonNode value) {
        return Objects.requireNonNull(value, "value").isBoolean();
    }

    /**
     * Creates a string node.
     *
     * @param value the text
     * @return a string node holding {@code value}
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Override
    public JsonNode createString(@NotNull final String value) {
        return this.factory.stringNode(Objects.requireNonNull(value, "value"));
    }

    /**
     * Creates an int node.
     *
     * @param value the number
     * @return an int node holding {@code value}
     */
    @NotNull
    @Override
    public JsonNode createInt(final int value) {
        return this.factory.numberNode(value);
    }

    /**
     * Creates a long node.
     *
     * @param value the number
     * @return a long node holding {@code value}
     */
    @NotNull
    @Override
    public JsonNode createLong(final long value) {
        return this.factory.numberNode(value);
    }

    /**
     * Creates a float node.
     *
     * @param value the number, including infinities and NaN, which JSON text cannot represent
     * @return a float node holding {@code value}
     */
    @NotNull
    @Override
    public JsonNode createFloat(final float value) {
        return this.factory.numberNode(value);
    }

    /**
     * Creates a double node.
     *
     * @param value the number, including infinities and NaN, which JSON text cannot represent
     * @return a double node holding {@code value}
     */
    @NotNull
    @Override
    public JsonNode createDouble(final double value) {
        return this.factory.numberNode(value);
    }

    /**
     * Creates an int node from a byte; JSON has no byte type.
     *
     * @param value the number
     * @return an int node holding {@code value}
     */
    @NotNull
    @Override
    public JsonNode createByte(final byte value) {
        return this.factory.numberNode((int) value);
    }

    /**
     * Creates an int node from a short; JSON has no short type.
     *
     * @param value the number
     * @return an int node holding {@code value}
     */
    @NotNull
    @Override
    public JsonNode createShort(final short value) {
        return this.factory.numberNode((int) value);
    }

    /**
     * Creates a boolean node.
     *
     * @param value the truth value
     * @return a boolean node holding {@code value}
     */
    @NotNull
    @Override
    public JsonNode createBoolean(final boolean value) {
        return this.factory.booleanNode(value);
    }

    /**
     * Creates a numeric node that keeps the Java type of the number as described on {@link JsonNodeOps}.
     *
     * @param value the number
     * @return a numeric node holding {@code value}
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Override
    public JsonNode createNumeric(@NotNull final Number value) {
        Objects.requireNonNull(value, "value");
        return switch (value) {
            case final Integer number -> this.factory.numberNode(number.intValue());
            case final Short number -> this.factory.numberNode((int) number.shortValue());
            case final Byte number -> this.factory.numberNode((int) number.byteValue());
            case final Long number -> this.factory.numberNode(number.longValue());
            case final Float number -> this.factory.numberNode(number.floatValue());
            case final Double number -> this.factory.numberNode(number.doubleValue());
            case final BigInteger number -> this.factory.numberNode(number);
            case final BigDecimal number -> this.factory.numberNode(number);
            default -> this.factory.numberNode(value.doubleValue());
        };
    }

    /**
     * Reads the text of a string node.
     *
     * @param input the node to read
     * @return the text, or an error naming the node type if {@code input} is not a string node
     * @throws NullPointerException if {@code input} is {@code null}
     */
    @NotNull
    @Override
    public DataResult<String> getStringValue(@NotNull final JsonNode input) {
        Objects.requireNonNull(input, "input");
        if (!input.isString()) {
            return DataResult.error("Not a string: " + describe(input));
        }
        return DataResult.success(input.stringValue());
    }

    /**
     * Reads the number of a numeric node, in the Java type the node holds.
     *
     * @param input the node to read
     * @return the number, or an error naming the node type if {@code input} is not a numeric node
     * @throws NullPointerException if {@code input} is {@code null}
     */
    @NotNull
    @Override
    public DataResult<Number> getNumberValue(@NotNull final JsonNode input) {
        Objects.requireNonNull(input, "input");
        if (!input.isNumber()) {
            return DataResult.error("Not a number: " + describe(input));
        }
        return DataResult.success(input.numberValue());
    }

    /**
     * Reads the value of a boolean node.
     *
     * @param input the node to read
     * @return the truth value, or an error naming the node type if {@code input} is not a boolean node
     * @throws NullPointerException if {@code input} is {@code null}
     */
    @NotNull
    @Override
    public DataResult<Boolean> getBooleanValue(@NotNull final JsonNode input) {
        Objects.requireNonNull(input, "input");
        if (!input.isBoolean()) {
            return DataResult.error("Not a boolean: " + describe(input));
        }
        return DataResult.success(input.booleanValue());
    }

    /**
     * Creates an array node with the given elements in stream order.
     *
     * @param values the elements; the stream is consumed
     * @return a new array node
     * @throws NullPointerException if {@code values} is {@code null} or contains {@code null}
     */
    @NotNull
    @Override
    public JsonNode createList(@NotNull final Stream<JsonNode> values) {
        Objects.requireNonNull(values, "values");
        final ArrayNode array = this.factory.arrayNode();
        values.forEach(element -> array.add(Objects.requireNonNull(element, "list element")));
        return array;
    }

    /**
     * Returns the elements of an array node in order.
     *
     * @param input the node to read
     * @return the elements, or an error naming the node type if {@code input} is not an array node
     * @throws NullPointerException if {@code input} is {@code null}
     */
    @NotNull
    @Override
    public DataResult<Stream<JsonNode>> getList(@NotNull final JsonNode input) {
        Objects.requireNonNull(input, "input");
        if (!input.isArray()) {
            return DataResult.error("Not an array: " + describe(input));
        }
        return DataResult.success(input.values().stream());
    }

    /**
     * Returns a new array node with the elements of {@code list} followed by {@code value}.
     *
     * @param list  the array to extend, or the JSON {@code null} for an empty one
     * @param value the element to append
     * @return the new array, or an error naming the node type if {@code list} is neither an array nor {@code null}
     * @throws NullPointerException if {@code list} or {@code value} is {@code null}
     */
    @NotNull
    @Override
    public DataResult<JsonNode> mergeToList(@NotNull final JsonNode list, @NotNull final JsonNode value) {
        Objects.requireNonNull(list, "list");
        Objects.requireNonNull(value, "value");
        if (!list.isArray() && !list.isNull()) {
            return DataResult.error("Not an array: " + describe(list));
        }
        final ArrayNode result = this.factory.arrayNode();
        if (list.isArray()) {
            result.addAll(list.values());
        }
        result.add(value);
        return DataResult.success(result);
    }

    /**
     * Returns the value of a property of an object node.
     *
     * @param value the node to read
     * @param key   the property name
     * @return the property value, or {@code null} if {@code value} is not an object or has no such property
     * @throws NullPointerException if {@code value} or {@code key} is {@code null}
     */
    @Nullable
    @Override
    public JsonNode get(@NotNull final JsonNode value, @NotNull final String key) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(key, "key");
        return value.isObject() ? value.get(key) : null;
    }

    /**
     * Returns a new object node with the property set, replacing an existing value of the same name in place.
     *
     * @param value    the object to copy; anything other than an object is replaced by a new object with just this
     *                 property
     * @param key      the property name
     * @param newValue the property value
     * @return the new object node
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public JsonNode set(@NotNull final JsonNode value, @NotNull final String key, @NotNull final JsonNode newValue) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(newValue, "newValue");
        final ObjectNode result = this.copyOfObject(value);
        result.set(key, newValue);
        return result;
    }

    /**
     * Returns a new object node without the property.
     *
     * @param value the object to copy
     * @param key   the property name
     * @return the new object node, or {@code value} itself if it is not an object
     * @throws NullPointerException if {@code value} or {@code key} is {@code null}
     */
    @NotNull
    @Override
    public JsonNode remove(@NotNull final JsonNode value, @NotNull final String key) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(key, "key");
        if (!value.isObject()) {
            return value;
        }
        final ObjectNode result = this.copyOfObject(value);
        result.remove(key);
        return result;
    }

    /**
     * Tells whether an object node has the property.
     *
     * @param value the node to inspect
     * @param key   the property name
     * @return {@code true} if {@code value} is an object with a property of that name, even one whose value is the
     *         JSON {@code null}
     * @throws NullPointerException if {@code value} or {@code key} is {@code null}
     */
    @Override
    public boolean has(@NotNull final JsonNode value, @NotNull final String key) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(key, "key");
        return value.isObject() && value.has(key);
    }

    /**
     * Creates an object node from key-value pairs in stream order; a later pair with the same key replaces the value of
     * an earlier one in place.
     *
     * @param entries the pairs; a {@code null} value becomes the JSON {@code null}
     * @return the new object node
     * @throws NullPointerException if {@code entries} is {@code null}
     * @throws IllegalArgumentException if a key is {@code null}, an array, an object or the JSON {@code null}
     */
    @NotNull
    @Override
    public JsonNode createMap(@NotNull final Stream<Pair<JsonNode, JsonNode>> entries) {
        Objects.requireNonNull(entries, "entries");
        final ObjectNode object = this.factory.objectNode();
        entries.forEach(entry -> {
            final JsonNode entryValue = entry.second();
            object.set(keyText(entry.first()), entryValue == null ? this.empty() : entryValue);
        });
        return object;
    }

    /**
     * Returns the properties of an object node in their order, with string-node keys.
     *
     * @param input the node to read
     * @return the properties, or an error naming the node type if {@code input} is not an object node
     * @throws NullPointerException if {@code input} is {@code null}
     */
    @NotNull
    @Override
    public DataResult<Stream<Pair<JsonNode, JsonNode>>> getMapEntries(@NotNull final JsonNode input) {
        Objects.requireNonNull(input, "input");
        if (!input.isObject()) {
            return DataResult.error("Not an object: " + describe(input));
        }
        return DataResult.success(input.properties().stream()
                .map(property -> Pair.of(this.createString(property.getKey()), property.getValue())));
    }

    /**
     * Returns a new object node with one more property.
     *
     * @param map   the object to copy, or the JSON {@code null} for an empty one
     * @param key   the property name, a string node
     * @param value the property value
     * @return the new object node, or an error if {@code map} is neither an object nor {@code null} or {@code key} is
     *         not a string node
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public DataResult<JsonNode> mergeToMap(@NotNull final JsonNode map,
                                           @NotNull final JsonNode key,
                                           @NotNull final JsonNode value) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        if (!map.isObject() && !map.isNull()) {
            return DataResult.error("Not an object: " + describe(map));
        }
        if (!key.isString()) {
            return DataResult.error("Key is not a string: " + describe(key));
        }
        final ObjectNode result = this.copyOfObject(map);
        result.set(key.stringValue(), value);
        return DataResult.success(result);
    }

    /**
     * Returns a new object node with the properties of {@code map} and then those of {@code other}, which win on equal
     * names.
     *
     * @param map   the first object, or the JSON {@code null} for an empty one
     * @param other the second object, or the JSON {@code null} for an empty one
     * @return the new object node, or an error if either argument is neither an object nor {@code null}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public DataResult<JsonNode> mergeToMap(@NotNull final JsonNode map, @NotNull final JsonNode other) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(other, "other");
        if (!map.isObject() && !map.isNull()) {
            return DataResult.error("First argument is not an object: " + describe(map));
        }
        if (!other.isObject() && !other.isNull()) {
            return DataResult.error("Second argument is not an object: " + describe(other));
        }
        final ObjectNode result = this.copyOfObject(map);
        for (final Map.Entry<String, JsonNode> property : other.properties()) {
            result.set(property.getKey(), property.getValue());
        }
        return DataResult.success(result);
    }

    /**
     * Converts a value of another representation into a {@code JsonNode} tree.
     *
     * <p>Each value is tested in this order and converted as the first matching kind: boolean, number, string, list,
     * map. A value of none of these kinds, such as the other representation's null, becomes the JSON {@code null}.
     * Map keys are converted like {@link #createMap(Stream)} converts them. A value from this same instance is returned
     * unchanged; a value from another instance, even of this class, is rebuilt with this instance's factory.
     *
     * <p>The conversion recurses once per nesting level of the input, so its stack depth equals the input's depth.
     *
     * @param <U>   the other representation
     * @param ops   the operations of the other representation
     * @param input the value to convert
     * @return the converted tree
     * @throws NullPointerException if {@code ops} or {@code input} is {@code null}
     * @throws IllegalArgumentException if a map of the input has a key that is a container or null
     */
    @NotNull
    @Override
    public <U> JsonNode convertTo(@NotNull final DynamicOps<U> ops, @NotNull final U input) {
        Objects.requireNonNull(ops, "ops");
        Objects.requireNonNull(input, "input");
        if (ops == this && input instanceof final JsonNode node) {
            return node;
        }
        final DataResult<Boolean> bool = ops.getBooleanValue(input);
        if (bool.isSuccess()) {
            return this.createBoolean(bool.result().orElseThrow());
        }
        final DataResult<Number> number = ops.getNumberValue(input);
        if (number.isSuccess()) {
            return this.createNumeric(number.result().orElseThrow());
        }
        final DataResult<String> string = ops.getStringValue(input);
        if (string.isSuccess()) {
            return this.createString(string.result().orElseThrow());
        }
        final DataResult<Stream<U>> list = ops.getList(input);
        if (list.isSuccess()) {
            return this.createList(list.result().orElseThrow().map(element -> this.convertTo(ops, element)));
        }
        final DataResult<Stream<Pair<U, U>>> map = ops.getMapEntries(input);
        if (map.isSuccess()) {
            final ObjectNode object = this.factory.objectNode();
            map.result().orElseThrow().forEach(entry -> {
                final U key = entry.first();
                if (key == null) {
                    throw new IllegalArgumentException("Map key is null");
                }
                final U entryValue = entry.second();
                object.set(keyText(this.convertTo(ops, key)),
                        entryValue == null ? this.empty() : this.convertTo(ops, entryValue));
            });
            return object;
        }
        return this.empty();
    }

    /**
     * Returns the name of these operations.
     *
     * @return {@code JsonNodeOps}
     */
    @NotNull
    @Override
    public String toString() {
        return "JsonNodeOps";
    }

    /**
     * Returns a new object node with the properties of the given node, or an empty one if it is not an object.
     *
     * <p>The copy is shallow on purpose: the operations treat nodes as immutable, so sharing children is safe and
     * keeps every update proportional to one container instead of the whole tree.
     *
     * @param value the node to copy
     * @return a new object node
     */
    @NotNull
    private ObjectNode copyOfObject(@NotNull final JsonNode value) {
        final ObjectNode result = this.factory.objectNode();
        if (value.isObject()) {
            for (final Map.Entry<String, JsonNode> property : value.properties()) {
                result.set(property.getKey(), property.getValue());
            }
        }
        return result;
    }

    /**
     * Returns the property name a key node stands for.
     *
     * @param key the key node
     * @return the text of a string key, or the decimal or {@code true}/{@code false} text of a number or boolean key
     * @throws IllegalArgumentException if {@code key} is {@code null}, a container or the JSON {@code null}
     */
    @NotNull
    @Contract("null -> fail")
    private static String keyText(@Nullable final JsonNode key) {
        if (key == null) {
            throw new IllegalArgumentException("Map key is null");
        }
        if (key.isString()) {
            return key.stringValue();
        }
        if (key.isNumber() || key.isBoolean()) {
            return key.asString();
        }
        throw new IllegalArgumentException("Map key must be a string, a number or a boolean, not " + describe(key));
    }

    /**
     * Describes a node for an error message by its type, without its content.
     *
     * <p>The content is left out because a document can be large and may hold user data that does not belong in a log.
     *
     * @param node the node to describe
     * @return the node type in lower case, for example {@code object} or {@code string}
     */
    @NotNull
    private static String describe(@NotNull final JsonNode node) {
        return node.getNodeType().name().toLowerCase(Locale.ROOT);
    }
}
