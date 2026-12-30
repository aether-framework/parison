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

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.codec.Codecs;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.module.api.data.internal.Bounds;
import de.splatgames.parison.module.api.data.internal.RecordShape;
import de.splatgames.parison.module.api.data.internal.Shape;
import de.splatgames.parison.module.api.data.internal.TypeWalk;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Derives an Aether Datafixers {@link Codec} from a Java record, so a module can describe its data with plain records.
 *
 * <p>A derived codec encodes a record as a map with one field per record component, named like the component, in
 * declaration order. It decodes such a map by decoding every field and calling the canonical constructor, so the
 * constructor's validation applies to decoded data as well. A codec is derived once, when {@link #derive(Class)} is
 * called; a record that cannot be derived is rejected right there, with a message that names the component, not on
 * the first document that uses it.
 *
 * <h2>Supported component types</h2>
 * <ul>
 *   <li>{@code boolean}, {@code byte}, {@code short}, {@code int}, {@code long}, {@code float}, {@code double}, their
 *       wrapper classes, and {@link String};</li>
 *   <li>enums, encoded by constant name ({@link DataCodecs#enumByName(Class)});</li>
 *   <li>{@code List<T>} and {@code Map<String, T>} of any supported {@code T}; decoded lists and maps are
 *       unmodifiable and keep the order of the input;</li>
 *   <li>{@code Optional<T>} of any supported {@code T};</li>
 *   <li>other records, derived the same way, including records that contain themselves, such as a tree node with a
 *       list of child nodes;</li>
 *   <li>any class, record or not, that declares a {@code public static final} field named {@code CODEC} whose type
 *       is {@code Codec}: that codec is used as it is. This is how a hand-written codec takes over for one type
 *       while the rest stays derived.</li>
 * </ul>
 * Wildcards, type variables, arrays and other types are rejected with an {@link IllegalArgumentException}.
 *
 * <h2>Numbers</h2>
 * A derived codec reads any JSON number into a number component and converts it to the component's type as
 * {@link Number#intValue()} and its siblings do, so documents written by earlier versions, other clients or imports
 * keep loading. Tool input and output are stricter; see {@link #exact(MethodHandles.Lookup, Class)}.
 *
 * <h2>Missing and absent values</h2>
 * <ul>
 *   <li>An {@code Optional} component is optional: an empty optional is left out when encoding, and a missing field
 *       decodes to {@link Optional#empty()}.</li>
 *   <li>A missing {@code List} or {@code Map} field decodes to an empty list or map. A module can therefore add a
 *       collection component to a record without a data fix.</li>
 *   <li>Every other missing field fails decoding with an error naming the field and the record. A JSON {@code null}
 *       is not a missing field: it fails decoding for every component.</li>
 *   <li>Fields the record does not know are ignored when decoding. Data fixes, not codecs, decide what happens to
 *       fields a newer version no longer has.</li>
 *   <li>Encoding fails for a {@code null} component value, and so does decoding when the canonical constructor
 *       throws; the error carries the constructor's message.</li>
 * </ul>
 *
 * <h2>Tool records</h2>
 * {@link #exact(MethodHandles.Lookup, Class)} derives the codec Parison uses for tool input and output: numbers must
 * fit their type exactly (a {@code byte}, {@code short}, {@code int} or {@code long} takes {@code 3} or {@code 3.0},
 * never {@code 3.5} or a number out of its range), and the bounds of
 * {@link de.splatgames.parison.module.api.tool.ToolField} are checked in both directions. {@link RecordSchemas}
 * describes exactly what this codec accepts.
 *
 * <h2>Usage</h2>
 * A record declares its derived codec as a constant, so other code, and other records that contain it, use exactly
 * this codec:
 * {@snippet lang=java id=deriveRecordCodec :
 * public record Entry(String key, Map<String, String> values, Optional<String> note) {
 *     public static final Codec<Entry> CODEC = RecordCodecs.derive(Entry.class);
 * }
 * }
 *
 * <h2>Access</h2>
 * {@link #derive(Class)} reaches records through {@link MethodHandles#publicLookup()}, so the record and its nested
 * records must be public. A module that keeps a record package-private passes its own lookup to
 * {@link #derive(MethodHandles.Lookup, Class)}; the lookup is used for nested records as well.
 *
 * <h2>Thread safety and cost</h2>
 * The class is stateless and thread-safe; derived codecs are immutable and thread-safe. Deriving inspects the record
 * once by reflection; encoding and decoding then cost one method-handle call per component and no further reflection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DataCodecs
 * @see JsonNodeOps
 * @see RecordSchemas
 */
public final class RecordCodecs {

    /**
     * The name of the field that supplies a hand-written codec for a type.
     */
    public static final String CODEC_FIELD = TypeWalk.CODEC_FIELD;

    /**
     * Prevents instantiation; the class only offers static factories.
     */
    private RecordCodecs() {
    }

    /**
     * Derives the codec of a public record.
     *
     * @param <R>  the record type
     * @param type the record class
     * @return the derived codec
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code type} or a record it contains has a component of an unsupported type,
     *                                  or is not accessible to {@link MethodHandles#publicLookup()}; the message names
     *                                  the record and the component
     */
    @NotNull
    @Contract("_ -> new")
    public static <R extends Record> Codec<R> derive(@NotNull final Class<R> type) {
        return derive(MethodHandles.publicLookup(), type);
    }

    /**
     * Derives the codec of a record with the given lookup, for records that are not public.
     *
     * @param <R>    the record type
     * @param lookup the lookup used to reach the canonical constructor and the accessors of {@code type} and of every
     *               record it contains, usually {@code MethodHandles.lookup()} called in the record's package
     * @param type   the record class
     * @return the derived codec
     * @throws NullPointerException if {@code lookup} or {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code type} or a record it contains has a component of an unsupported type,
     *                                  or is not accessible to {@code lookup}; the message names the record and the
     *                                  component
     */
    @NotNull
    @Contract("_, _ -> new")
    public static <R extends Record> Codec<R> derive(@NotNull final MethodHandles.Lookup lookup,
                                                     @NotNull final Class<R> type) {
        Objects.requireNonNull(lookup, "lookup");
        Objects.requireNonNull(type, "type");
        return castCodec(new Builder(false).record(TypeWalk.walk(lookup, type, false)));
    }

    /**
     * Derives the exact codec of a public record, the one Parison decodes tool input and encodes tool output with.
     *
     * @param <R>  the record type
     * @param type the record class
     * @return the exact codec
     * @throws NullPointerException     if {@code type} is {@code null}
     * @throws IllegalArgumentException as {@link #derive(Class)}, and for a bound that cannot apply to its value
     */
    @NotNull
    @ApiStatus.Internal
    @Contract("_ -> new")
    public static <R extends Record> Codec<R> exact(@NotNull final Class<R> type) {
        return exact(MethodHandles.publicLookup(), type);
    }

    /**
     * Derives the exact codec of a record with the given lookup: numbers must fit their type, and the bounds of
     * {@link de.splatgames.parison.module.api.tool.ToolField} are checked when decoding and encoding. Its JSON Schema
     * is {@link RecordSchemas#derive(MethodHandles.Lookup, Class)}.
     *
     * @param <R>    the record type
     * @param lookup the lookup used to reach the record and the records it contains
     * @param type   the record class
     * @return the exact codec
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException as {@link #derive(MethodHandles.Lookup, Class)}, and for a bound that cannot
     *                                  apply to its value
     */
    @NotNull
    @ApiStatus.Internal
    @Contract("_, _ -> new")
    public static <R extends Record> Codec<R> exact(@NotNull final MethodHandles.Lookup lookup,
                                                    @NotNull final Class<R> type) {
        Objects.requireNonNull(lookup, "lookup");
        Objects.requireNonNull(type, "type");
        return castCodec(new Builder(true).record(TypeWalk.walk(lookup, type, true)));
    }

    /**
     * Builds the codec of one value of a walked shape, with the bounds of the component that holds it.
     *
     * <p>{@link RecordSchemas} uses it to check a field's example against the very codec that decodes the field.
     *
     * @param shape  the shape of the value
     * @param bounds the bounds of the component
     * @return the codec
     */
    @NotNull
    static Codec<Object> codecOf(@NotNull final Shape shape, @NotNull final Bounds bounds) {
        return new Builder(true).value(shape, bounds);
    }

    /**
     * Narrows an untyped codec to the type the caller knows it has.
     *
     * @param <A>   the value type
     * @param codec the codec built for that type
     * @return the same codec, typed
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static <A> Codec<A> castCodec(@NotNull final Codec<?> codec) {
        return (Codec<A>) codec;
    }

    /**
     * Builds the codecs of one walked record and remembers the records already built or in progress.
     *
     * <p>The memory is what makes self-containing records work: a record that is reached again while its own codec is
     * being built gets a {@link LazyCodec} that is completed once the record is done.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Builder {

        /**
         * The codec of every record built or being built.
         */
        @NotNull
        private final Map<RecordShape, LazyCodec> records = new HashMap<>();

        /**
         * Whether numbers must fit exactly and bounds are checked.
         */
        private final boolean exact;

        /**
         * Creates a builder.
         *
         * @param exact whether numbers must fit exactly and bounds are checked; otherwise numbers convert as
         *              {@link Number#intValue()} does
         */
        Builder(final boolean exact) {
            this.exact = exact;
        }

        /**
         * Returns the codec of a record shape, building it on first use.
         *
         * @param shape the record shape
         * @return the codec; it may still be incomplete while the record itself is being built
         */
        @NotNull
        Codec<Object> record(@NotNull final RecordShape shape) {
            final LazyCodec known = this.records.get(shape);
            if (known != null) {
                return known;
            }
            final LazyCodec lazy = new LazyCodec(shape.type().getName());
            this.records.put(shape, lazy);
            final List<ComponentCodec> fields = new ArrayList<>();
            for (final RecordShape.Component component : shape.components()) {
                fields.add(new ComponentCodec(component.name(), component.accessor(),
                        this.value(component.shape(), component.bounds()), component.kind()));
            }
            lazy.complete(new DerivedRecordCodec(shape.name(), List.copyOf(fields), shape.constructor()));
            return lazy;
        }

        /**
         * Returns the codec of a value.
         *
         * @param shape  the shape of the value
         * @param bounds the bounds of the component that holds the value
         * @return the codec
         */
        @NotNull
        Codec<Object> value(@NotNull final Shape shape, @NotNull final Bounds bounds) {
            return switch (shape) {
                case final Shape.Scalar scalar -> this.exact ? scalarCodec(scalar.kind(), bounds)
                        : lenientCodec(scalar.kind());
                case final Shape.EnumValues values -> castCodec(enumCodec(values.type()));
                case final Shape.ListOf list -> {
                    final Codec<Object> element = this.value(list.element(), bounds.elements());
                    if (!this.exact) {
                        yield castCodec(Codecs.list(element).xmap(List::copyOf, decoded -> decoded));
                    }
                    yield castCodec(Codecs.list(element).flatXmap(
                            decoded -> counted(List.copyOf(decoded), decoded.size(), bounds),
                            encoded -> counted(encoded, encoded.size(), bounds)));
                }
                case final Shape.MapOf map -> {
                    final Codec<Object> value = this.value(map.value(), bounds.elements());
                    if (!this.exact) {
                        yield castCodec(DataCodecs.stringMap(value));
                    }
                    yield castCodec(DataCodecs.stringMap(value).flatXmap(
                            decoded -> counted(decoded, decoded.size(), bounds),
                            encoded -> counted(encoded, encoded.size(), bounds)));
                }
                case final RecordShape record -> this.record(record);
                case final Shape.Declared declared -> castCodec(declared.codec());
            };
        }

        /**
         * Checks the size of a list or a map against its bound.
         *
         * @param <C>    the collection type
         * @param value  the list or map
         * @param size   its number of elements or entries
         * @param bounds the bounds of the component
         * @return the value, or an error if it has more elements than the bound allows
         */
        @NotNull
        private static <C> DataResult<C> counted(@NotNull final C value, final int size,
                                                 @NotNull final Bounds bounds) {
            if (bounds.tooMany(size)) {
                return DataResult.error("has " + size + " elements; the most are " + bounds.maxItems());
            }
            return DataResult.success(value);
        }

        /**
         * Returns the codec of an enum class.
         *
         * @param type the enum class
         * @return the codec by constant name
         */
        @NotNull
        @SuppressWarnings({"unchecked", "rawtypes"})
        private static Codec<?> enumCodec(@NotNull final Class<?> type) {
            return DataCodecs.enumByName((Class) type);
        }

        /**
         * Returns the codec of a scalar for stored documents: any number converts to the type, as before.
         *
         * @param kind the scalar type
         * @return the codec
         */
        @NotNull
        private static Codec<Object> lenientCodec(@NotNull final Shape.ScalarKind kind) {
            return switch (kind) {
                case BOOLEAN -> castCodec(Codecs.BOOL);
                case STRING -> castCodec(Codecs.STRING);
                default -> new LenientNumberCodec(kind);
            };
        }

        /**
         * Returns the exact codec of a scalar.
         *
         * @param kind   the scalar type
         * @param bounds the bounds of the component
         * @return the codec
         */
        @NotNull
        private static Codec<Object> scalarCodec(@NotNull final Shape.ScalarKind kind, @NotNull final Bounds bounds) {
            return switch (kind) {
                case BOOLEAN -> castCodec(Codecs.BOOL);
                case STRING -> bounds.maxLength() < 0 ? castCodec(Codecs.STRING) : new TextCodec(bounds);
                default -> new NumberCodec(kind, bounds);
            };
        }
    }

    /**
     * The codec of one record component.
     *
     * @param name     the field name, equal to the component name
     * @param accessor the accessor of the component
     * @param codec    the codec of the value; for an {@code Optional} component the codec of its content
     * @param kind     how a missing field is treated
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ComponentCodec(@NotNull String name,
                                  @NotNull MethodHandle accessor,
                                  @NotNull Codec<Object> codec,
                                  @NotNull RecordShape.FieldKind kind) {
    }

    /**
     * Encodes and decodes a number of a stored document: any JSON number converts to the Java type as
     * {@link Number#intValue()} and its siblings do, so a fraction is cut and a number outside the type's range wraps,
     * as documents written by earlier versions expect. The number codecs of Aether Datafixers refuse both, which would
     * leave such documents unreadable.
     *
     * @param kind the number type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LenientNumberCodec(@NotNull Shape.ScalarKind kind) implements Codec<Object> {

        /**
         * Encodes a number in the Java type.
         *
         * @param <T>    the data representation
         * @param input  the number
         * @param ops    the operations of the data representation
         * @param prefix ignored, as for every complete value
         * @return the encoded number, or an error if the input is no number
         */
        @NotNull
        @Override
        public <T> DataResult<T> encode(@NotNull final Object input,
                                        @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            if (!(input instanceof final Number number)) {
                return DataResult.error("Not a number: " + input);
            }
            return DataResult.success(switch (this.kind) {
                case BYTE -> ops.createByte(number.byteValue());
                case SHORT -> ops.createShort(number.shortValue());
                case INT -> ops.createInt(number.intValue());
                case LONG -> ops.createLong(number.longValue());
                case FLOAT -> ops.createFloat(number.floatValue());
                default -> ops.createDouble(number.doubleValue());
            });
        }

        /**
         * Decodes any number and converts it to the Java type.
         *
         * @param <T>   the data representation
         * @param ops   the operations of the data representation
         * @param input the encoded number
         * @return the number in the Java type, or an error if the input is no number
         */
        @NotNull
        @Override
        public <T> DataResult<Pair<Object, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
            final DataResult<Number> read = ops.getNumberValue(input);
            if (read.isError()) {
                return DataResult.error(read.error().orElse("Not a number"));
            }
            final Number number = read.result().orElseThrow();
            final Object converted = switch (this.kind) {
                case BYTE -> number.byteValue();
                case SHORT -> number.shortValue();
                case INT -> number.intValue();
                case LONG -> number.longValue();
                case FLOAT -> number.floatValue();
                default -> number.doubleValue();
            };
            return DataResult.success(Pair.of(converted, ops.empty()));
        }
    }

    /**
     * Encodes and decodes a number exactly: the JSON number must fit the Java type and the component's bounds.
     *
     * @param kind   the number type
     * @param bounds the bounds of the component
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record NumberCodec(@NotNull Shape.ScalarKind kind, @NotNull Bounds bounds) implements Codec<Object> {

        /**
         * Encodes a number after checking it.
         *
         * @param <T>    the data representation
         * @param input  the number
         * @param ops    the operations of the data representation
         * @param prefix ignored, as for every complete value
         * @return the encoded number, or an error if it does not fit
         */
        @NotNull
        @Override
        public <T> DataResult<T> encode(@NotNull final Object input,
                                        @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            if (!(input instanceof final Number number)) {
                return DataResult.error("Not a number: " + input);
            }
            final DataResult<BigDecimal> checked = this.check(number);
            if (checked.isError()) {
                return DataResult.error(checked.error().orElse(""));
            }
            return DataResult.success(switch (this.kind) {
                case BYTE -> ops.createByte(number.byteValue());
                case SHORT -> ops.createShort(number.shortValue());
                case INT -> ops.createInt(number.intValue());
                case LONG -> ops.createLong(number.longValue());
                case FLOAT -> ops.createFloat(number.floatValue());
                default -> ops.createDouble(number.doubleValue());
            });
        }

        /**
         * Decodes a number after checking it.
         *
         * @param <T>   the data representation
         * @param ops   the operations of the data representation
         * @param input the encoded number
         * @return the number in the Java type, or an error if it is not a number or does not fit
         */
        @NotNull
        @Override
        public <T> DataResult<Pair<Object, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
            final DataResult<Number> read = ops.getNumberValue(input);
            if (read.isError()) {
                return DataResult.error(read.error().orElse("Not a number"));
            }
            final DataResult<BigDecimal> checked = this.check(read.result().orElseThrow());
            if (checked.isError()) {
                return DataResult.error(checked.error().orElse(""));
            }
            final BigDecimal value = checked.result().orElseThrow();
            final Object converted = switch (this.kind) {
                case BYTE -> value.byteValueExact();
                case SHORT -> value.shortValueExact();
                case INT -> value.intValueExact();
                case LONG -> value.longValueExact();
                case FLOAT -> value.floatValue();
                default -> value.doubleValue();
            };
            return DataResult.success(Pair.of(converted, ops.empty()));
        }

        /**
         * Checks that a number fits the type and the bounds.
         *
         * @param number the number
         * @return the number as an exact decimal, or an error naming what does not fit
         */
        @NotNull
        private DataResult<BigDecimal> check(@NotNull final Number number) {
            final BigDecimal value = exact(number);
            if (value == null) {
                return DataResult.error(number + " is not a finite number");
            }
            final String type = this.kind.name().toLowerCase(Locale.ROOT);
            if (this.kind.integral() && value.signum() != 0 && value.stripTrailingZeros().scale() > 0) {
                return DataResult.error(value + " is not a whole number, as an " + type + " needs");
            }
            if ((this.kind.min() != null && value.compareTo(this.kind.min()) < 0)
                    || (this.kind.max() != null && value.compareTo(this.kind.max()) > 0)) {
                return DataResult.error(value + " is outside the range of " + type);
            }
            if (this.bounds.min() != null && value.compareTo(this.bounds.min()) < 0) {
                return DataResult.error(value + " is below the least value " + this.bounds.min());
            }
            if (this.bounds.max() != null && value.compareTo(this.bounds.max()) > 0) {
                return DataResult.error(value + " is above the greatest value " + this.bounds.max());
            }
            return DataResult.success(value);
        }

        /**
         * Returns a number as a decimal: exactly for whole numbers and decimals, and for a {@code float} or
         * {@code double} as the shortest decimal that reads back as it, which is the value JSON shows and JSON Schema
         * validators compare.
         *
         * @param number the number, of any {@link Number} type a data representation reads
         * @return the decimal, or {@code null} if the number is not finite
         */
        @Nullable
        private static BigDecimal exact(@NotNull final Number number) {
            return switch (number) {
                case final BigDecimal decimal -> decimal;
                case final BigInteger integer -> new BigDecimal(integer);
                case final Double real -> Double.isFinite(real) ? BigDecimal.valueOf(real) : null;
                case final Float real -> Float.isFinite(real) ? BigDecimal.valueOf(real.doubleValue()) : null;
                case final Long whole -> BigDecimal.valueOf(whole);
                case final Integer whole -> BigDecimal.valueOf(whole);
                case final Short whole -> BigDecimal.valueOf(whole);
                case final Byte whole -> BigDecimal.valueOf(whole);
                default -> {
                    final double real = number.doubleValue();
                    yield Double.isFinite(real) ? new BigDecimal(number.toString()) : null;
                }
            };
        }
    }

    /**
     * Encodes and decodes a text with a bound on its length.
     *
     * @param bounds the bounds of the component
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TextCodec(@NotNull Bounds bounds) implements Codec<Object> {

        /**
         * Encodes a text after checking its length.
         *
         * @param <T>    the data representation
         * @param input  the text
         * @param ops    the operations of the data representation
         * @param prefix ignored, as for every complete value
         * @return the encoded text, or an error if it is too long
         */
        @NotNull
        @Override
        public <T> DataResult<T> encode(@NotNull final Object input,
                                        @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            if (!(input instanceof final String text)) {
                return DataResult.error("Not a string: " + input);
            }
            if (this.bounds.tooLong(text)) {
                return DataResult.error(this.tooLong(text));
            }
            return DataResult.success(ops.createString(text));
        }

        /**
         * Decodes a text and checks its length.
         *
         * @param <T>   the data representation
         * @param ops   the operations of the data representation
         * @param input the encoded text
         * @return the text, or an error if it is not a text or is too long
         */
        @NotNull
        @Override
        public <T> DataResult<Pair<Object, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
            final DataResult<String> read = ops.getStringValue(input);
            if (read.isError()) {
                return DataResult.error(read.error().orElse("Not a string"));
            }
            final String text = read.result().orElseThrow();
            if (this.bounds.tooLong(text)) {
                return DataResult.error(this.tooLong(text));
            }
            return DataResult.success(Pair.of(text, ops.empty()));
        }

        /**
         * Describes a text that is too long.
         *
         * @param text the text
         * @return the message
         */
        @NotNull
        private String tooLong(@NotNull final String text) {
            return "has " + text.codePointCount(0, text.length()) + " characters; the most are "
                    + this.bounds.maxLength();
        }
    }

    /**
     * Encodes and decodes one record type from its component codecs.
     *
     * @param recordName  the simple name of the record, for error messages
     * @param components  the component codecs in declaration order
     * @param constructor the canonical constructor
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DerivedRecordCodec(@NotNull String recordName,
                                      @NotNull List<ComponentCodec> components,
                                      @NotNull MethodHandle constructor) implements Codec<Object> {

        /**
         * Encodes the record as a map with one field per component.
         *
         * @param <T>    the data representation
         * @param input  the record to encode
         * @param ops    the operations of the data representation
         * @param prefix ignored, as for every complete value
         * @return the encoded map, or the first error with the component name
         */
        @NotNull
        @Override
        public <T> DataResult<T> encode(@NotNull final Object input,
                                        @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            T result = ops.emptyMap();
            for (final ComponentCodec component : this.components) {
                final Object value;
                try {
                    value = component.accessor().invoke(input);
                } catch (final Throwable throwable) {
                    return rethrowOrError(throwable, "Accessor of " + this.recordName + "." + component.name()
                            + " failed");
                }
                if (value == null) {
                    return DataResult.error("Component '" + component.name() + "' of " + this.recordName
                            + " is null");
                }
                final Object content;
                if (component.kind() == RecordShape.FieldKind.OPTIONAL) {
                    final Optional<?> optional = (Optional<?>) value;
                    if (optional.isEmpty()) {
                        continue;
                    }
                    content = optional.orElseThrow();
                } else {
                    content = value;
                }
                final DataResult<T> encoded = component.codec().encodeStart(ops, content);
                if (encoded.isError()) {
                    return DataResult.error(this.recordName + "." + component.name() + ": "
                            + encoded.error().orElse(""));
                }
                final DataResult<T> merged = ops.mergeToMap(result, ops.createString(component.name()),
                        encoded.result().orElseThrow());
                if (merged.isError()) {
                    return merged;
                }
                result = merged.result().orElseThrow();
            }
            return DataResult.success(result);
        }

        /**
         * Decodes every component field and calls the canonical constructor.
         *
         * @param <T>   the data representation
         * @param ops   the operations of the data representation
         * @param input the encoded map
         * @return the record paired with the representation's empty value, or the first error with the field name
         */
        @NotNull
        @Override
        public <T> DataResult<Pair<Object, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
            if (!ops.isMap(input)) {
                return DataResult.error(this.recordName + " must be a map");
            }
            final Object[] arguments = new Object[this.components.size()];
            for (int index = 0; index < arguments.length; index++) {
                final ComponentCodec component = this.components.get(index);
                final T field = ops.get(input, component.name());
                if (field == null) {
                    switch (component.kind()) {
                        case OPTIONAL -> arguments[index] = Optional.empty();
                        case LIST -> arguments[index] = List.of();
                        case MAP -> arguments[index] = Map.of();
                        case REQUIRED -> {
                            return DataResult.error("Missing field '" + component.name() + "' of "
                                    + this.recordName);
                        }
                    }
                    continue;
                }
                final DataResult<Object> decoded = component.codec().parse(ops, field);
                if (decoded.isError()) {
                    return DataResult.error(this.recordName + "." + component.name() + ": "
                            + decoded.error().orElse(""));
                }
                final Object value = decoded.result().orElseThrow();
                arguments[index] = component.kind() == RecordShape.FieldKind.OPTIONAL ? Optional.of(value) : value;
            }
            try {
                return DataResult.success(Pair.of(this.constructor.invokeWithArguments(arguments), ops.empty()));
            } catch (final Throwable throwable) {
                return rethrowOrError(throwable, this.recordName + " rejected the decoded values");
            }
        }

        /**
         * Turns an exception thrown by a record into an error result, and rethrows JVM errors.
         *
         * @param <A>       the result type
         * @param throwable what the record threw
         * @param context   what was being done, for the message
         * @return the error result with the exception's message
         */
        @NotNull
        private static <A> DataResult<A> rethrowOrError(@NotNull final Throwable throwable,
                                                        @NotNull final String context) {
            if (throwable instanceof final Error error) {
                throw error;
            }
            return DataResult.error(context + ": " + throwable.getMessage());
        }
    }

    /**
     * Stands in for the codec of a record while that record is still being derived.
     *
     * <p>Only self-containing records ever use the codec before it is complete, and they only do so when encoding or
     * decoding, which happens after {@link RecordCodecs#derive} has returned.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LazyCodec implements Codec<Object> {

        /**
         * The record name, for the error if the codec is used too early.
         */
        @NotNull
        private final String recordName;

        /**
         * The finished codec, set once by {@link #complete(Codec)}.
         */
        @Nullable
        private volatile Codec<Object> delegate;

        /**
         * Creates an incomplete codec.
         *
         * @param recordName the record name
         */
        LazyCodec(@NotNull final String recordName) {
            this.recordName = recordName;
        }

        /**
         * Sets the finished codec.
         *
         * @param codec the finished codec
         */
        void complete(@NotNull final Codec<Object> codec) {
            this.delegate = codec;
        }

        /**
         * Delegates to the finished codec.
         *
         * @param <T>    the data representation
         * @param input  the value to encode
         * @param ops    the operations of the data representation
         * @param prefix passed on
         * @return the delegate's result
         * @throws IllegalStateException if the codec is not complete yet
         */
        @NotNull
        @Override
        public <T> DataResult<T> encode(@NotNull final Object input,
                                        @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            return this.requireDelegate().encode(input, ops, prefix);
        }

        /**
         * Delegates to the finished codec.
         *
         * @param <T>   the data representation
         * @param ops   the operations of the data representation
         * @param input the value to decode
         * @return the delegate's result
         * @throws IllegalStateException if the codec is not complete yet
         */
        @NotNull
        @Override
        public <T> DataResult<Pair<Object, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
            return this.requireDelegate().decode(ops, input);
        }

        /**
         * Returns the finished codec.
         *
         * @return the finished codec
         * @throws IllegalStateException if the codec is not complete yet
         */
        @NotNull
        private Codec<Object> requireDelegate() {
            final Codec<Object> codec = this.delegate;
            if (codec == null) {
                throw new IllegalStateException("The codec of " + this.recordName + " is used before its derivation "
                        + "has finished");
            }
            return codec;
        }
    }
}
