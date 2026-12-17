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

package de.splatgames.parison.map.api.internal;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.map.api.form.SourceForm;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.module.api.data.RecordCodecs;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Helpers for the hand-written codecs of the records that a large map holds many of, {@link Property} and
 * {@link MapObject}, which leave out every field that holds its default.
 *
 * <p>A derived codec writes every field, which costs a map of 186,000 objects several megabytes of {@code []} and
 * {@code false}. The helpers write a field only when asked and read a missing field as its default. They work on any
 * {@link DynamicOps} and hand nested values to their own codecs with the same operations, so the references the core
 * finds by encoding a document again are the nodes the codecs of
 * {@link de.splatgames.parison.module.api.reference.AssetRef} and
 * {@link de.splatgames.parison.module.api.reference.DocumentRef} produced.
 *
 * <p>The class is internal: it is public only so the records of other packages of the map API can use it, and it is
 * not for modules.
 *
 * <p>The class is stateless and thread-safe; readers and writers are confined to one encoding or decoding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class Fields {

    /**
     * The codec of a source form, derived from the record.
     */
    @NotNull
    public static final Codec<SourceForm> SOURCE_FORM = RecordCodecs.derive(SourceForm.class);

    /**
     * Prevents instantiation; the class only holds helpers.
     */
    private Fields() {
    }

    /**
     * Signals a field that cannot be encoded or decoded; the codec turns it into an error result.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Failure extends RuntimeException {

        /**
         * The serial version of the exception.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the failure.
         *
         * @param message what failed, naming the record and the field
         */
        public Failure(@NotNull final String message) {
            super(message, null, false, false);
        }
    }

    /**
     * Builds the map of one encoded record field by field.
     *
     * @param <T> the data representation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Out<T> {

        /**
         * The operations of the data representation.
         */
        @NotNull
        private final DynamicOps<T> ops;

        /**
         * The record's name, for error messages.
         */
        @NotNull
        private final String owner;

        /**
         * The map built so far.
         */
        @NotNull
        private T map;

        /**
         * Starts an empty map.
         *
         * @param ops   the operations
         * @param owner the record's name
         */
        public Out(@NotNull final DynamicOps<T> ops, @NotNull final String owner) {
            this.ops = ops;
            this.owner = owner;
            this.map = ops.emptyMap();
        }

        /**
         * Writes a text.
         *
         * @param name  the field
         * @param value the text
         * @return this writer
         */
        @NotNull
        public Out<T> string(@NotNull final String name, @NotNull final String value) {
            this.map = this.ops.set(this.map, name, this.ops.createString(value));
            return this;
        }

        /**
         * Writes a text unless it is empty.
         *
         * @param name  the field
         * @param value the text
         * @return this writer
         */
        @NotNull
        public Out<T> nonEmpty(@NotNull final String name, @NotNull final String value) {
            return value.isEmpty() ? this : this.string(name, value);
        }

        /**
         * Writes a number.
         *
         * @param name  the field
         * @param value the number
         * @return this writer
         */
        @NotNull
        public Out<T> number(@NotNull final String name, final double value) {
            this.map = this.ops.set(this.map, name, this.ops.createDouble(value));
            return this;
        }

        /**
         * Writes a number unless it equals a default.
         *
         * @param name     the field
         * @param value    the number
         * @param fallback the default, left out
         * @return this writer
         */
        @NotNull
        public Out<T> number(@NotNull final String name, final double value, final double fallback) {
            return Double.compare(value, fallback) == 0 ? this : this.number(name, value);
        }

        /**
         * Writes a whole number.
         *
         * @param name  the field
         * @param value the number
         * @return this writer
         */
        @NotNull
        public Out<T> integer(@NotNull final String name, final long value) {
            this.map = this.ops.set(this.map, name, this.ops.createLong(value));
            return this;
        }

        /**
         * Writes a boolean unless it equals a default.
         *
         * @param name     the field
         * @param value    the boolean
         * @param fallback the default, left out
         * @return this writer
         */
        @NotNull
        public Out<T> bool(@NotNull final String name, final boolean value, final boolean fallback) {
            if (value != fallback) {
                this.map = this.ops.set(this.map, name, this.ops.createBoolean(value));
            }
            return this;
        }

        /**
         * Writes a value with its codec if it is present.
         *
         * @param <V>   the value's type
         * @param name  the field
         * @param value the value, or empty to leave the field out
         * @param codec the value's codec
         * @return this writer
         * @throws Failure if the codec cannot encode the value
         */
        @NotNull
        public <V> Out<T> optional(@NotNull final String name,
                                   @NotNull final Optional<V> value,
                                   @NotNull final Codec<V> codec) {
            if (value.isPresent()) {
                this.map = this.ops.set(this.map, name, this.encode(name, codec, value.get()));
            }
            return this;
        }

        /**
         * Writes a list with the codec of its elements unless it is empty.
         *
         * @param <V>    the elements' type
         * @param name   the field
         * @param values the elements
         * @param codec  the elements' codec
         * @return this writer
         * @throws Failure if the codec cannot encode an element
         */
        @NotNull
        public <V> Out<T> list(@NotNull final String name,
                               @NotNull final List<V> values,
                               @NotNull final Codec<V> codec) {
            if (!values.isEmpty()) {
                final List<T> encoded = new ArrayList<>(values.size());
                for (final V value : values) {
                    encoded.add(this.encode(name, codec, value));
                }
                this.map = this.ops.set(this.map, name, this.ops.createList(encoded.stream()));
            }
            return this;
        }

        /**
         * Writes numbers as a flat list unless there are none.
         *
         * @param name   the field
         * @param values the numbers
         * @return this writer
         */
        @NotNull
        public Out<T> numbers(@NotNull final String name, @NotNull final double[] values) {
            if (values.length > 0) {
                final List<T> encoded = new ArrayList<>(values.length);
                for (final double value : values) {
                    encoded.add(this.ops.createDouble(value));
                }
                this.map = this.ops.set(this.map, name, this.ops.createList(encoded.stream()));
            }
            return this;
        }

        /**
         * Returns the map.
         *
         * @return the encoded record
         */
        @NotNull
        public T build() {
            return this.map;
        }

        /**
         * Encodes one value with its codec.
         *
         * @param <V>   the value's type
         * @param name  the field, for the message
         * @param codec the codec
         * @param value the value
         * @return the encoded value
         * @throws Failure if the codec fails
         */
        @NotNull
        private <V> T encode(@NotNull final String name, @NotNull final Codec<V> codec, @NotNull final V value) {
            final DataResult<T> result = codec.encodeStart(this.ops, value);
            return result.result().orElseThrow(() -> new Failure(this.owner + "." + name + ": "
                    + result.error().orElse("cannot be encoded")));
        }
    }

    /**
     * Reads the fields of one encoded record.
     *
     * @param <T> the data representation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class In<T> {

        /**
         * The operations of the data representation.
         */
        @NotNull
        private final DynamicOps<T> ops;

        /**
         * The encoded record.
         */
        @NotNull
        private final T input;

        /**
         * The record's name, for error messages.
         */
        @NotNull
        private final String owner;

        /**
         * Starts reading a map.
         *
         * @param ops   the operations
         * @param input the encoded record
         * @param owner the record's name
         * @throws Failure if the input is not a map
         */
        public In(@NotNull final DynamicOps<T> ops, @NotNull final T input, @NotNull final String owner) {
            if (!ops.isMap(input)) {
                throw new Failure(owner + " must be a map");
            }
            this.ops = ops;
            this.input = input;
            this.owner = owner;
        }

        /**
         * Reads a text.
         *
         * @param name     the field
         * @param fallback the value of a missing field, or {@code null} if the field is required
         * @return the text
         * @throws Failure if the field is required and missing, or not a text
         */
        @NotNull
        public String string(@NotNull final String name, @Nullable final String fallback) {
            final T field = this.field(name, fallback == null);
            if (field == null) {
                return fallback;
            }
            return this.ops.getStringValue(field).result().orElseThrow(() -> this.failure(name, "not a text"));
        }

        /**
         * Reads a number.
         *
         * @param name     the field
         * @param fallback the value of a missing field, or {@code null} if the field is required
         * @return the number
         * @throws Failure if the field is required and missing, or not a finite number
         */
        public double number(@NotNull final String name, @Nullable final Double fallback) {
            final T field = this.field(name, fallback == null);
            if (field == null) {
                return fallback;
            }
            final double value = this.ops.getNumberValue(field).result()
                    .orElseThrow(() -> this.failure(name, "not a number")).doubleValue();
            if (!Double.isFinite(value)) {
                throw this.failure(name, "not a finite number");
            }
            return value;
        }

        /**
         * Reads a whole number.
         *
         * @param name     the field
         * @param fallback the value of a missing field, or {@code null} if the field is required
         * @param min      the least value allowed
         * @param max      the greatest value allowed
         * @return the number
         * @throws Failure if the field is required and missing, not a whole number, or out of range
         */
        public long integer(@NotNull final String name, @Nullable final Long fallback, final long min, final long max) {
            final T field = this.field(name, fallback == null);
            if (field == null) {
                return fallback;
            }
            final Number number = this.ops.getNumberValue(field).result()
                    .orElseThrow(() -> this.failure(name, "not a number"));
            final double asDouble = number.doubleValue();
            final long value = number.longValue();
            if (asDouble != value || value < min || value > max) {
                throw this.failure(name, "not a whole number from " + min + " to " + max);
            }
            return value;
        }

        /**
         * Reads a boolean.
         *
         * @param name     the field
         * @param fallback the value of a missing field
         * @return the boolean
         * @throws Failure if the field is not a boolean
         */
        public boolean bool(@NotNull final String name, final boolean fallback) {
            final T field = this.field(name, false);
            if (field == null) {
                return fallback;
            }
            if (!this.ops.isBoolean(field)) {
                throw this.failure(name, "not a boolean");
            }
            return this.ops.getBooleanValue(field).result().orElseThrow(() -> this.failure(name, "not a boolean"));
        }

        /**
         * Reads a value with its codec if the field is there.
         *
         * @param <V>   the value's type
         * @param name  the field
         * @param codec the value's codec
         * @return the value, or empty if the field is missing
         * @throws Failure if the codec cannot decode the field
         */
        @NotNull
        public <V> Optional<V> optional(@NotNull final String name, @NotNull final Codec<V> codec) {
            final T field = this.field(name, false);
            return field == null ? Optional.empty() : Optional.of(this.decode(name, codec, field));
        }

        /**
         * Reads a list with the codec of its elements.
         *
         * @param <V>   the elements' type
         * @param name  the field
         * @param codec the elements' codec
         * @return the elements, empty if the field is missing
         * @throws Failure if the field is not a list or an element cannot be decoded
         */
        @NotNull
        public <V> List<V> list(@NotNull final String name, @NotNull final Codec<V> codec) {
            final T field = this.field(name, false);
            if (field == null) {
                return List.of();
            }
            final List<V> values = new ArrayList<>();
            for (final T element : this.elements(name, field)) {
                values.add(this.decode(name, codec, element));
            }
            return values;
        }

        /**
         * Reads a flat list of numbers.
         *
         * @param name the field
         * @return the numbers, none if the field is missing
         * @throws Failure if the field is not a list of finite numbers
         */
        @NotNull
        public double[] numbers(@NotNull final String name) {
            final T field = this.field(name, false);
            if (field == null) {
                return new double[0];
            }
            final List<T> elements = this.elements(name, field);
            final double[] values = new double[elements.size()];
            for (int index = 0; index < values.length; index++) {
                final double value = this.ops.getNumberValue(elements.get(index)).result()
                        .orElseThrow(() -> this.failure(name, "not a list of numbers")).doubleValue();
                if (!Double.isFinite(value)) {
                    throw this.failure(name, "not a list of finite numbers");
                }
                values[index] = value;
            }
            return values;
        }

        /**
         * Returns the elements of a list field.
         *
         * @param name  the field
         * @param field the list
         * @return the elements
         * @throws Failure if the field is not a list
         */
        @NotNull
        private List<T> elements(@NotNull final String name, @NotNull final T field) {
            final DataResult<Stream<T>> list = this.ops.getList(field);
            return list.result().orElseThrow(() -> this.failure(name, "not a list")).toList();
        }

        /**
         * Returns a field.
         *
         * @param name     the field
         * @param required whether a missing field is an error
         * @return the field, or {@code null} if it is missing and not required
         * @throws Failure if it is required and missing
         */
        @Nullable
        private T field(@NotNull final String name, final boolean required) {
            final T field = this.ops.get(this.input, name);
            if (field == null && required) {
                throw this.failure(name, "missing");
            }
            return field;
        }

        /**
         * Decodes one value with its codec.
         *
         * @param <V>   the value's type
         * @param name  the field, for the message
         * @param codec the codec
         * @param field the encoded value
         * @return the value
         * @throws Failure if the codec fails
         */
        @NotNull
        private <V> V decode(@NotNull final String name, @NotNull final Codec<V> codec, @NotNull final T field) {
            final DataResult<V> result = codec.parse(this.ops, field);
            return result.result().orElseThrow(() -> this.failure(name, result.error().orElse("cannot be decoded")));
        }

        /**
         * Returns the failure of a field.
         *
         * @param name    the field
         * @param problem what is wrong
         * @return the failure
         */
        @NotNull
        private Failure failure(@NotNull final String name, @NotNull final String problem) {
            return new Failure(this.owner + "." + name + ": " + problem);
        }
    }
}
