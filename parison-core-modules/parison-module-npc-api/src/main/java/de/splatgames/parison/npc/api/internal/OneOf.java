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

package de.splatgames.parison.npc.api.internal;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * The codec of a sealed type whose stored form is an object with exactly one field: the field's name says which
 * alternative it is, its value is that alternative's own form, such as {@code {"leaveAt": 480}}.
 *
 * <p>Record derivation cannot encode a sealed interface, so each sealed value type of the character records declares
 * its {@code CODEC} with this class. Encoding and decoding go through the operations the caller passes, and an
 * alternative's encoding is put into the object as it is, so a reference that an alternative's codec marks is found
 * by a reference search exactly where it is stored.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param <S> the sealed type
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class OneOf<S> implements Codec<S> {

    /**
     * What the type is called in messages, such as {@code "a stop's time"}.
     */
    @NotNull
    private final String what;

    /**
     * The alternatives, in the order they were declared.
     */
    @NotNull
    private final List<Alternative<? extends S>> alternatives;

    /**
     * Creates the codec.
     *
     * @param what         what the type is called in messages
     * @param alternatives the alternatives
     */
    private OneOf(@NotNull final String what, @NotNull final List<Alternative<? extends S>> alternatives) {
        this.what = what;
        this.alternatives = List.copyOf(alternatives);
    }

    /**
     * Starts the codec of a sealed type.
     *
     * @param <S>  the sealed type
     * @param what what the type is called in messages, such as {@code "a stop's time"}
     * @return a builder without alternatives
     * @throws NullPointerException if {@code what} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static <S> Builder<S> of(@NotNull final String what) {
        return new Builder<>(Objects.requireNonNull(what, "what"));
    }

    /**
     * Encodes a value as an object with the field of its alternative.
     *
     * @param <T>    the data representation
     * @param input  the value
     * @param ops    the operations of the data representation
     * @param prefix ignored; the result is a map of its own
     * @return the object, or the alternative's error
     */
    @NotNull
    @Override
    public <T> DataResult<T> encode(@NotNull final S input, @NotNull final DynamicOps<T> ops,
                                    @NotNull final T prefix) {
        for (final Alternative<? extends S> alternative : this.alternatives) {
            if (alternative.type().isInstance(input)) {
                return alternative.encode(input, ops).map(encoded ->
                        ops.createMap(Stream.of(Pair.of(ops.createString(alternative.field()), encoded))));
            }
        }
        return DataResult.error(this.what + " of type " + input.getClass().getName() + " has no stored form");
    }

    /**
     * Decodes an object with exactly one known field.
     *
     * @param <T>   the data representation
     * @param ops   the operations of the data representation
     * @param input the stored object
     * @return the value, or an error naming the fields this type knows
     */
    @NotNull
    @Override
    public <T> DataResult<Pair<S, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
        final DataResult<Stream<Pair<T, T>>> entries = ops.getMapEntries(input);
        if (entries.isError()) {
            return DataResult.error(this.what + " is an object with one of " + this.fields());
        }
        final List<Pair<T, T>> fields = entries.result().orElseThrow().toList();
        if (fields.size() != 1) {
            return DataResult.error(this.what + " is an object with exactly one of " + this.fields() + ", not "
                    + fields.size() + " fields");
        }
        final Pair<T, T> field = fields.getFirst();
        final String name = ops.getStringValue(field.first()).result().orElse("");
        for (final Alternative<? extends S> alternative : this.alternatives) {
            if (alternative.field().equals(name)) {
                final DataResult<? extends S> decoded = alternative.codec().parse(ops, field.second());
                return decoded.isError()
                        ? DataResult.error(this.what + ": " + decoded.error().orElse(name + " does not decode"))
                        : DataResult.success(Pair.of(decoded.result().orElseThrow(), ops.empty()));
            }
        }
        return DataResult.error(this.what + " is one of " + this.fields() + ", not \"" + name + "\"");
    }

    /**
     * Lists the field names of the alternatives for messages.
     *
     * @return the names, comma separated
     */
    @NotNull
    private String fields() {
        return this.alternatives.stream().map(Alternative::field).collect(Collectors.joining(", "));
    }

    /**
     * Names the codec.
     *
     * @return the codec's name with its alternatives
     */
    @NotNull
    @Override
    public String toString() {
        return "OneOf[" + this.fields() + "]";
    }

    /**
     * Collects the alternatives of a sealed type.
     *
     * @param <S> the sealed type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder<S> {

        /**
         * What the type is called in messages.
         */
        @NotNull
        private final String what;

        /**
         * The alternatives so far.
         */
        @NotNull
        private final List<Alternative<? extends S>> alternatives = new ArrayList<>();

        /**
         * Creates an empty builder.
         *
         * @param what what the type is called in messages
         */
        private Builder(@NotNull final String what) {
            this.what = what;
        }

        /**
         * Adds an alternative.
         *
         * @param <A>   the alternative's type
         * @param field the field name that marks the alternative, distinct from the others
         * @param type  the alternative's class
         * @param codec the codec of the field's value
         * @return this builder
         * @throws NullPointerException     if an argument is {@code null}
         * @throws IllegalArgumentException if the field name is already taken
         */
        @NotNull
        @Contract("_, _, _ -> this")
        public <A extends S> Builder<S> or(@NotNull final String field, @NotNull final Class<A> type,
                                           @NotNull final Codec<A> codec) {
            Objects.requireNonNull(field, "field");
            if (this.alternatives.stream().anyMatch(alternative -> alternative.field().equals(field))) {
                throw new IllegalArgumentException("The field " + field + " already marks an alternative");
            }
            this.alternatives.add(new Alternative<>(field, Objects.requireNonNull(type, "type"),
                    Objects.requireNonNull(codec, "codec")));
            return this;
        }

        /**
         * Builds the codec.
         *
         * @return the codec of the sealed type
         * @throws IllegalStateException if no alternative was added
         */
        @NotNull
        @Contract("-> new")
        public Codec<S> build() {
            if (this.alternatives.isEmpty()) {
                throw new IllegalStateException(this.what + " has no alternative");
            }
            return new OneOf<>(this.what, this.alternatives);
        }
    }

    /**
     * One alternative of a sealed type.
     *
     * @param <A>   the alternative's type
     * @param field the field name that marks it
     * @param type  its class
     * @param codec the codec of the field's value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Alternative<A>(@NotNull String field, @NotNull Class<A> type, @NotNull Codec<A> codec) {

        /**
         * Encodes a value known to be of this alternative.
         *
         * @param <T>   the data representation
         * @param value the value
         * @param ops   the operations of the data representation
         * @return the encoded value
         */
        @NotNull
        <T> DataResult<T> encode(@NotNull final Object value, @NotNull final DynamicOps<T> ops) {
            return this.codec.encodeStart(ops, this.type.cast(value));
        }
    }
}
