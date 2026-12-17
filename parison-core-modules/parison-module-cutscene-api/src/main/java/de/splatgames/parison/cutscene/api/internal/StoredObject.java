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

package de.splatgames.parison.cutscene.api.internal;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.npc.api.speech.PartId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Function;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * What was stored in an object, kept beside the values read from it, so that writing loses nothing: neither a field
 * this version does not know, at any depth, nor a known field whose value it cannot read.
 *
 * <p>A value class reads its fields from one, holds it, and gives it what it writes; {@link #write} adds what is
 * missing there. Whoever changes a field calls {@link #without} first, so the old value does not come back.
 *
 * <p>Reading notes unreadable fields in the object and belongs to one thread. Once the value that holds it is built,
 * nothing changes it any more.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class StoredObject {

    /**
     * What was stored, without the fields that keep their own rest.
     */
    @NotNull
    private final ObjectNode raw;

    /**
     * The names of the known fields.
     */
    @NotNull
    @Unmodifiable
    private final Set<String> known;

    /**
     * The known fields whose value could not be read.
     */
    @NotNull
    private final Set<String> unread;

    /**
     * Creates the object.
     *
     * @param raw    what was stored; not copied
     * @param known  the names of the known fields
     * @param unread the known fields whose value could not be read; not copied
     */
    private StoredObject(@NotNull final ObjectNode raw, @NotNull final Set<String> known,
                         @NotNull final Set<String> unread) {
        this.raw = raw;
        this.known = known;
        this.unread = unread;
    }

    /**
     * Returns the object of a value that was not read.
     *
     * @param known the names of the known fields
     * @return an object without anything to keep
     */
    @NotNull
    public static StoredObject empty(@NotNull final Set<String> known) {
        return new StoredObject(JsonNodeFactory.instance.objectNode(), Set.copyOf(known), new LinkedHashSet<>());
    }

    /**
     * Starts reading.
     *
     * @param node  the JSON
     * @param known the names of the known fields
     * @return the object
     * @throws IllegalArgumentException if the JSON is no object
     */
    @NotNull
    public static StoredObject of(@NotNull final JsonNode node, @NotNull final Set<String> known) {
        if (!node.isObject()) {
            throw new IllegalArgumentException("an object is expected, not " + node.getNodeType());
        }
        return new StoredObject((ObjectNode) node.deepCopy(), Set.copyOf(known), new LinkedHashSet<>());
    }

    /**
     * Tells whether a field is stored.
     *
     * @param name the field's name
     * @return {@code true} if it is there, readable or not
     */
    public boolean has(@NotNull final String name) {
        return this.raw.has(name);
    }

    /**
     * Reads the id of the object.
     *
     * @param owner whose id it is, for {@link PartId#require(String, String)}
     * @return the id
     * @throws IllegalArgumentException if it is missing, no text or has another form than a {@link PartId}
     */
    @NotNull
    public String id(@NotNull final String owner) {
        final JsonNode id = this.raw.get("id");
        if (id == null || !id.isString()) {
            throw new IllegalArgumentException("\"id\" is missing");
        }
        return PartId.require(id.stringValue(), owner);
    }

    /**
     * Reads a field that may be missing.
     *
     * @param <A>   the value type
     * @param name  the field's name
     * @param codec its codec
     * @return the value, or {@code null} if the field is missing or cannot be read
     */
    @Nullable
    public <A> A read(@NotNull final String name, @NotNull final Codec<A> codec) {
        return this.read(name, value -> codec.parse(JsonNodeOps.INSTANCE, value)
                .getOrThrow(IllegalArgumentException::new));
    }

    /**
     * Reads a field that may be missing.
     *
     * @param <A>    the value type
     * @param name   the field's name
     * @param reader reads a copy of its JSON, throwing {@link IllegalArgumentException} for a malformed one
     * @return the value, or {@code null} if the field is missing or cannot be read
     */
    @Nullable
    public <A> A read(@NotNull final String name, @NotNull final Function<JsonNode, A> reader) {
        final JsonNode value = this.raw.get(name);
        if (value == null) {
            return null;
        }
        try {
            return reader.apply(value.deepCopy());
        } catch (final IllegalArgumentException malformed) {
            this.unread.add(name);
            return null;
        }
    }

    /**
     * Reads a field whose value keeps what it does not know itself.
     *
     * @param <A>   the value type
     * @param name  the field's name
     * @param codec its codec
     * @return the value, or {@code null} if the field is missing or cannot be read
     */
    @Nullable
    public <A> A take(@NotNull final String name, @NotNull final Codec<A> codec) {
        final A value = this.read(name, codec);
        if (value != null) {
            this.raw.remove(name);
        }
        return value;
    }

    /**
     * Reads a list whose elements keep what they do not know themselves.
     *
     * @param <A>   the element type
     * @param name  the field's name
     * @param codec the codec of an element
     * @return the elements; empty if the field is missing or no list
     * @throws IllegalArgumentException if an element cannot be read
     */
    @NotNull
    public <A> List<A> takeList(@NotNull final String name, @NotNull final Codec<A> codec) {
        final JsonNode list = this.raw.get(name);
        final List<A> elements = new ArrayList<>();
        if (list != null && !list.isArray()) {
            this.unread.add(name);
        } else if (list != null) {
            for (final JsonNode element : list) {
                final DataResult<A> result = codec.parse(JsonNodeOps.INSTANCE, element);
                if (result.isError()) {
                    throw new IllegalArgumentException("\"" + name + "\" " + (elements.size() + 1) + ": "
                            + result.error().orElse("no value"));
                }
                elements.add(result.result().orElseThrow());
            }
            this.raw.remove(name);
        }
        return elements;
    }

    /**
     * Reads a text that may be missing.
     *
     * @param name the field's name
     * @return the text, or {@code null} if the field is missing or no text
     */
    @Nullable
    public String text(@NotNull final String name) {
        final JsonNode value = this.raw.get(name);
        if (value != null && !value.isString()) {
            this.unread.add(name);
            return null;
        }
        return value == null ? null : value.stringValue();
    }

    /**
     * Reads a word out of a few that may be missing.
     *
     * @param name  the field's name
     * @param words the words
     * @return the word, or {@code null} if the field is missing or something else
     */
    @Nullable
    public String word(@NotNull final String name, @NotNull final Set<String> words) {
        final String value = this.text(name);
        if (value != null && !words.contains(value)) {
            this.unread.add(name);
            return null;
        }
        return value;
    }

    /**
     * Reads a yes or no that may be missing.
     *
     * @param name    the field's name
     * @param missing what holds without the field
     * @return the value, or {@code missing} if the field is missing or neither
     */
    public boolean flag(@NotNull final String name, final boolean missing) {
        final JsonNode value = this.raw.get(name);
        if (value != null && !value.isBoolean()) {
            this.unread.add(name);
            return missing;
        }
        return value == null ? missing : value.booleanValue();
    }

    /**
     * Reads a whole number that may be missing.
     *
     * @param name the field's name
     * @param min  the smallest one allowed
     * @return the number, or empty if the field is missing or something else
     */
    @NotNull
    public OptionalInt whole(@NotNull final String name, final int min) {
        final JsonNode value = this.raw.get(name);
        if (value == null) {
            return OptionalInt.empty();
        }
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < min) {
            this.unread.add(name);
            return OptionalInt.empty();
        }
        return OptionalInt.of(value.intValue());
    }

    /**
     * Reads a number that may be missing.
     *
     * @param name the field's name
     * @return the number, or empty if the field is missing or something else
     */
    @NotNull
    public OptionalDouble decimal(@NotNull final String name) {
        final JsonNode value = this.raw.get(name);
        if (value != null && (!value.isNumber() || !Double.isFinite(value.doubleValue()))) {
            this.unread.add(name);
            return OptionalDouble.empty();
        }
        return value == null ? OptionalDouble.empty() : OptionalDouble.of(value.doubleValue());
    }

    /**
     * Refuses the object if a known field could not be read.
     *
     * @throws IllegalArgumentException if there is one, naming it
     */
    public void requireReadable() {
        if (!this.unread.isEmpty()) {
            throw new IllegalArgumentException("cannot read " + String.join(", ", this.unread));
        }
    }

    /**
     * Returns the known fields whose value could not be read.
     *
     * @return their names in stored order
     */
    @NotNull
    @Unmodifiable
    public Set<String> unreadFields() {
        return Set.copyOf(this.unread);
    }

    /**
     * Returns the fields this version does not know.
     *
     * @return their names
     */
    @NotNull
    @Unmodifiable
    public Set<String> unknownFields() {
        final Set<String> names = new LinkedHashSet<>(this.raw.propertyNames());
        names.removeAll(this.known);
        return Set.copyOf(names);
    }

    /**
     * Returns what is left to keep once fields are written anew.
     *
     * @param names the names of the fields
     * @return the rest
     */
    @NotNull
    public StoredObject without(@NotNull final String... names) {
        final ObjectNode rest = this.raw.deepCopy();
        final Set<String> stillUnread = new LinkedHashSet<>(this.unread);
        for (final String name : names) {
            rest.remove(Objects.requireNonNull(name, "name"));
            stillUnread.remove(name);
        }
        return new StoredObject(rest, this.known, stillUnread);
    }

    /**
     * Completes a written object with what was stored beside it.
     *
     * @param written what the value writes; its nodes stay the same objects
     * @return the same object, completed
     */
    @NotNull
    public ObjectNode write(@NotNull final ObjectNode written) {
        complete(written, this.raw);
        return written;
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
    public static <A> JsonNode encode(@NotNull final Codec<A> codec, @NotNull final A value) {
        return codec.encodeStart(JsonNodeOps.INSTANCE, value).getOrThrow(IllegalArgumentException::new);
    }

    /**
     * Encodes a number, without a fraction if it has none.
     *
     * @param value the number, finite
     * @return the JSON
     */
    @NotNull
    public static JsonNode number(final double value) {
        final int whole = (int) value;
        return whole == value ? JsonNodeFactory.instance.numberNode(whole)
                : JsonNodeFactory.instance.numberNode(value);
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
    public static <A> ArrayNode encode(@NotNull final Codec<A> codec, @NotNull final List<A> values) {
        final ArrayNode array = JsonNodeFactory.instance.arrayNode();
        values.forEach(value -> array.add(encode(codec, value)));
        return array;
    }

    /**
     * Adds the fields of a stored object that a written one lacks, at any depth.
     *
     * @param written the written object
     * @param stored  the stored object
     */
    private static void complete(@NotNull final ObjectNode written, @NotNull final JsonNode stored) {
        for (final Map.Entry<String, JsonNode> field : stored.properties()) {
            final JsonNode value = written.get(field.getKey());
            if (value == null) {
                written.set(field.getKey(), field.getValue().deepCopy());
            } else {
                completeValue(value, field.getValue());
            }
        }
    }

    /**
     * Completes a value of a field or an element of a list.
     *
     * @param written the written value
     * @param stored  the stored value
     */
    private static void completeValue(@NotNull final JsonNode written, @NotNull final JsonNode stored) {
        if (written instanceof final ObjectNode object && stored.isObject()) {
            complete(object, stored);
        } else if (written.isArray() && stored.isArray() && written.size() == stored.size()) {
            for (int index = 0; index < written.size(); index++) {
                completeValue(written.get(index), stored.get(index));
            }
        }
    }
}
