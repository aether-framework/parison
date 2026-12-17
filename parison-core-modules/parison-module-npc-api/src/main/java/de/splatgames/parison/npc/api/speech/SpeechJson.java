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

package de.splatgames.parison.npc.api.speech;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * What the stored forms of this package have in common: known fields are read strictly, every other one is kept.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SpeechJson {

    /**
     * Not instantiated.
     */
    private SpeechJson() {
    }

    /**
     * Returns an object.
     *
     * @param node the JSON
     * @return the JSON
     * @throws IllegalArgumentException if it is no object
     */
    @NotNull
    static JsonNode object(@NotNull final JsonNode node) {
        if (!node.isObject()) {
            throw new IllegalArgumentException("an object is expected, not " + node.getNodeType());
        }
        return node;
    }

    /**
     * Returns the fields of an object beside the known ones.
     *
     * @param node  the object
     * @param known the names of the known fields
     * @return copies of the others, in stored order
     */
    @NotNull
    static Map<String, JsonNode> unknown(@NotNull final JsonNode node, @NotNull final Set<String> known) {
        final Map<String, JsonNode> unknown = new LinkedHashMap<>();
        for (final Map.Entry<String, JsonNode> field : node.properties()) {
            if (!known.contains(field.getKey())) {
                unknown.put(field.getKey(), field.getValue().deepCopy());
            }
        }
        return unknown;
    }

    /**
     * Writes fields that were kept.
     *
     * @param node    the object to write into
     * @param unknown the fields
     * @return the object
     */
    @NotNull
    static ObjectNode keep(@NotNull final ObjectNode node, @NotNull final Map<String, JsonNode> unknown) {
        unknown.forEach((name, value) -> node.set(name, value.deepCopy()));
        return node;
    }

    /**
     * Reads a text that may be missing.
     *
     * @param node the object
     * @param name the field's name
     * @return the text, or {@code null} if the field is missing
     * @throws IllegalArgumentException if the field is there and no text
     */
    @Nullable
    static String text(@NotNull final JsonNode node, @NotNull final String name) {
        final JsonNode value = node.get(name);
        if (value != null && !value.isString()) {
            throw new IllegalArgumentException("\"" + name + "\" is a text");
        }
        return value == null ? null : value.stringValue();
    }

    /**
     * Reads the id of an object.
     *
     * @param node  the object
     * @param owner whose id it is, for {@link PartId#require(String, String)}
     * @return the id
     * @throws IllegalArgumentException if it is missing or no id
     */
    @NotNull
    static String readId(@NotNull final JsonNode node, @NotNull final String owner) {
        final String id = text(object(node), "id");
        if (id == null) {
            throw new IllegalArgumentException("\"id\" is missing");
        }
        return PartId.require(id, owner);
    }

    /**
     * Reads a value that may be missing.
     *
     * @param <A>   the value type
     * @param codec the codec
     * @param node  the object
     * @param name  the field's name
     * @return the value, or {@code null} if the field is missing
     * @throws IllegalArgumentException if the field is there and malformed
     */
    @Nullable
    static <A> A value(@NotNull final Codec<A> codec, @NotNull final JsonNode node, @NotNull final String name) {
        final JsonNode value = node.get(name);
        return value == null ? null : decode(codec, value, name);
    }

    /**
     * Reads a list, which is empty if it is missing.
     *
     * @param <A>   the element type
     * @param codec the codec of an element
     * @param node  the object
     * @param name  the field's name
     * @return the elements
     * @throws IllegalArgumentException if the field is there and no list, or an element is malformed
     */
    @NotNull
    static <A> List<A> list(@NotNull final Codec<A> codec, @NotNull final JsonNode node, @NotNull final String name) {
        final List<A> elements = new ArrayList<>();
        if (node.has(name)) {
            if (!node.get(name).isArray()) {
                throw new IllegalArgumentException("\"" + name + "\" is a list");
            }
            for (final JsonNode element : node.get(name)) {
                elements.add(decode(codec, element, name));
            }
        }
        return elements;
    }

    /**
     * Decodes a value.
     *
     * @param <A>   the value type
     * @param codec the codec
     * @param node  the JSON
     * @param name  the name of the field that holds it, for the message
     * @return the value
     * @throws IllegalArgumentException if it is malformed
     */
    @NotNull
    private static <A> A decode(@NotNull final Codec<A> codec, @NotNull final JsonNode node,
                                @NotNull final String name) {
        final DataResult<A> result = codec.parse(JsonNodeOps.INSTANCE, node);
        final Optional<A> value = result.isError() ? Optional.empty() : result.result();
        return value.orElseThrow(() -> new IllegalArgumentException("\"" + name + "\": "
                + result.error().orElse("no value")));
    }

    /**
     * Encodes a value. The node is returned as the codec made it, so a reference inside it is found.
     *
     * @param <A>   the value type
     * @param codec the codec
     * @param value the value
     * @return the JSON
     * @throws IllegalArgumentException if the codec refuses the value
     */
    @NotNull
    static <A> JsonNode encode(@NotNull final Codec<A> codec, @NotNull final A value) {
        final DataResult<JsonNode> result = codec.encodeStart(JsonNodeOps.INSTANCE, value);
        if (result.isError()) {
            throw new IllegalArgumentException(result.error().orElse("no value"));
        }
        return result.result().orElseThrow();
    }

    /**
     * Encodes a list.
     *
     * @param <A>    the element type
     * @param codec  the codec of an element
     * @param values the elements
     * @return the JSON
     * @throws IllegalArgumentException if the codec refuses an element
     */
    @NotNull
    static <A> ArrayNode encode(@NotNull final Codec<A> codec, @NotNull final List<A> values) {
        final ArrayNode array = JsonNodeFactory.instance.arrayNode();
        values.forEach(value -> array.add(encode(codec, value)));
        return array;
    }

    /**
     * A codec over a JSON form written by hand.
     *
     * @param <A>    the value type
     * @param what   what the codec handles, for messages
     * @param writer writes a value, throwing {@link IllegalArgumentException} for one that has no stored form
     * @param reader reads a value, throwing {@link IllegalArgumentException} for bad JSON
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Form<A>(@NotNull String what,
                   @NotNull Function<A, JsonNode> writer,
                   @NotNull Function<JsonNode, A> reader) implements Codec<A> {

        /**
         * Encodes a value; with Parison's JSON operations the written nodes are returned as they are, so reference
         * marks inside them keep their identity.
         *
         * @param <T>    the data representation
         * @param input  the value
         * @param ops    the operations
         * @param prefix ignored: the value is a whole node
         * @return the encoding, or an error naming the fault
         */
        @NotNull
        @Override
        @SuppressWarnings("unchecked")
        public <T> DataResult<T> encode(@NotNull final A input, @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            try {
                final JsonNode node = this.writer.apply(input);
                return DataResult.success(ops == JsonNodeOps.INSTANCE ? (T) node
                        : ops.convertTo(JsonNodeOps.INSTANCE, node));
            } catch (final IllegalArgumentException failure) {
                return DataResult.error("Invalid " + this.what + ": " + failure.getMessage());
            }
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
        public <T> DataResult<Pair<A, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
            try {
                return DataResult.success(Pair.of(this.reader.apply(JsonNodeOps.INSTANCE.convertTo(ops, input)),
                        ops.empty()));
            } catch (final IllegalArgumentException failure) {
                return DataResult.error("Invalid " + this.what + ": " + failure.getMessage());
            }
        }
    }
}
