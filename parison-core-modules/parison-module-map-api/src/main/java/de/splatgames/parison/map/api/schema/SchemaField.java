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

import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One field of a {@link PropertySchema}: a property's name, the type of its value, and what people see and may enter.
 *
 * <p>A field is usually made by {@link PropertySchema.Builder}, whose methods start a field and refine the last one;
 * {@link #builder(String, ValueType)} makes one on its own, such as the item of a list.
 *
 * <h2>Attributes and the types they apply to</h2>
 * <ul>
 *   <li>{@link #label()}, {@link #description()}, {@link #required()} and {@link #defaultValue()}: every type. The
 *       default is the text a new object gets and the value a missing property reads as; it must pass the field's own
 *       checks.</li>
 *   <li>{@link #unit()}, {@link #min()}, {@link #max()} and {@link #step()}: {@link ValueType#INT},
 *       {@link ValueType#FLOAT} and {@link ValueType#VECTOR} (each component). Steps count from the minimum, or from 0
 *       without one.</li>
 *   <li>{@link #pattern()} and {@link #maxLength()}: {@link ValueType#TEXT} and {@link ValueType#MULTILINE}. The
 *       pattern must match the whole text; keep to what Java and JavaScript read alike (classes, groups, quantifiers,
 *       anchors), since the browser checks it too. The length counts Unicode code points.</li>
 *   <li>{@link #values()}, {@link #flags()} and {@link #storage()}: {@link ValueType#ENUM}, which needs at least one
 *       value; a value is not blank and holds no comma.</li>
 *   <li>{@link #members()}: {@link ValueType#CLASS}, which needs it. {@link #item()}: {@link ValueType#LIST}, which
 *       needs it. {@link #arity()}: {@link ValueType#VECTOR}, from 2 to 4.</li>
 *   <li>{@link #reference()}: {@link ValueType#REFERENCE}, which needs it. {@link #kinds()}: {@link ValueType#OBJECT}
 *       and {@link ValueType#LOCATION}, the object kinds a person may pick; empty accepts any.</li>
 *   <li>{@link #propertyType()}: {@link ValueType#CLASS} and {@link ValueType#ENUM}, the name of the Tiled custom type
 *       written as the property's {@code propertytype}.</li>
 *   <li>{@link #codec()}: every type but {@link ValueType#CLASS} and {@link ValueType#LIST}.</li>
 * </ul>
 * An attribute set for a type it does not apply to is refused when the field is built.
 *
 * <p>Instances are immutable and thread-safe, as far as their codec is.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PropertySchema
 */
public final class SchemaField {

    /**
     * The longest name a field may have.
     */
    public static final int MAX_NAME_LENGTH = 128;

    /**
     * The types a range, a step and a unit apply to.
     */
    @NotNull
    private static final Set<ValueType> NUMERIC = EnumSet.of(ValueType.INT, ValueType.FLOAT, ValueType.VECTOR);

    /**
     * The types a pattern and a maximum length apply to.
     */
    @NotNull
    private static final Set<ValueType> TEXTUAL = EnumSet.of(ValueType.TEXT, ValueType.MULTILINE);

    /**
     * The field's name.
     */
    @NotNull
    private final String name;

    /**
     * The value's type.
     */
    @NotNull
    private final ValueType type;

    /**
     * The label people see, if any.
     */
    @Nullable
    private final LocalizedText label;

    /**
     * The longer explanation, if any.
     */
    @Nullable
    private final LocalizedText description;

    /**
     * Whether a value is required.
     */
    private final boolean required;

    /**
     * The default text, if any.
     */
    @Nullable
    private final String defaultValue;

    /**
     * The unit, if any.
     */
    @Nullable
    private final Unit unit;

    /**
     * The minimum, if any.
     */
    @Nullable
    private final Double min;

    /**
     * The maximum, if any.
     */
    @Nullable
    private final Double max;

    /**
     * The step, if any.
     */
    @Nullable
    private final Double step;

    /**
     * The pattern text, if any.
     */
    @Nullable
    private final String pattern;

    /**
     * The compiled pattern, if any.
     */
    @Nullable
    private final Pattern compiled;

    /**
     * The maximum length in code points, or 0 for none.
     */
    private final int maxLength;

    /**
     * The enum's values.
     */
    @NotNull
    @Unmodifiable
    private final List<String> values;

    /**
     * Whether the enum is a set of flags.
     */
    private final boolean flags;

    /**
     * How the enum is written.
     */
    @NotNull
    private final EnumStorage storage;

    /**
     * The members of a class, if any.
     */
    @Nullable
    private final PropertySchema members;

    /**
     * The item of a list, if any.
     */
    @Nullable
    private final SchemaField item;

    /**
     * The components of a vector, or 0.
     */
    private final int arity;

    /**
     * The reference kind's id, if any.
     */
    @Nullable
    private final String reference;

    /**
     * The object kinds a person may pick.
     */
    @NotNull
    @Unmodifiable
    private final List<String> kinds;

    /**
     * The Tiled custom type's name, if any.
     */
    @Nullable
    private final String propertyType;

    /**
     * The codec, if any.
     */
    @Nullable
    private final ValueCodec codec;

    /**
     * Creates a field from a checked builder.
     *
     * @param builder the builder
     */
    private SchemaField(@NotNull final Builder builder) {
        this.name = builder.name;
        this.type = builder.type;
        this.label = builder.label;
        this.description = builder.description;
        this.required = builder.required;
        this.defaultValue = builder.defaultValue;
        this.unit = builder.unit;
        this.min = builder.min;
        this.max = builder.max;
        this.step = builder.step;
        this.pattern = builder.pattern;
        this.compiled = builder.pattern == null ? null : Pattern.compile(builder.pattern);
        this.maxLength = builder.maxLength == null ? 0 : builder.maxLength;
        this.values = List.copyOf(builder.values);
        this.flags = builder.flags;
        this.storage = builder.storage;
        this.members = builder.members;
        this.item = builder.item;
        this.arity = builder.arity;
        this.reference = builder.reference;
        this.kinds = List.copyOf(builder.kinds);
        this.propertyType = builder.propertyType;
        this.codec = builder.codec;
    }

    /**
     * Starts a field on its own, such as the item of a list.
     *
     * @param name the property's name; the item of a list has the empty name
     * @param type the value's type
     * @return the builder
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Builder builder(@NotNull final String name, @NotNull final ValueType type) {
        return new Builder(Objects.requireNonNull(name, "name"), Objects.requireNonNull(type, "type"));
    }

    /**
     * Returns the property's name.
     *
     * @return the name, empty only for the item of a list
     */
    @NotNull
    public String name() {
        return this.name;
    }

    /**
     * Returns the value's type.
     *
     * @return the type
     */
    @NotNull
    public ValueType type() {
        return this.type;
    }

    /**
     * Returns the label people see instead of the name.
     *
     * @return the label, or empty to show the name
     */
    @NotNull
    public Optional<LocalizedText> label() {
        return Optional.ofNullable(this.label);
    }

    /**
     * Returns the explanation people see beside the field.
     *
     * @return the description, or empty
     */
    @NotNull
    public Optional<LocalizedText> description() {
        return Optional.ofNullable(this.description);
    }

    /**
     * Tells whether a value is required: a missing property or an empty text, when the field has no default, is a
     * {@code required} problem.
     *
     * @return {@code true} if a value is required
     */
    public boolean required() {
        return this.required;
    }

    /**
     * Returns the default text: what a new object gets and what a missing property reads as.
     *
     * @return the default, or empty
     */
    @NotNull
    public Optional<String> defaultValue() {
        return Optional.ofNullable(this.defaultValue);
    }

    /**
     * Returns the unit of a number.
     *
     * @return the unit, or empty
     */
    @NotNull
    public Optional<Unit> unit() {
        return Optional.ofNullable(this.unit);
    }

    /**
     * Returns the smallest allowed number.
     *
     * @return the minimum, or empty
     */
    @NotNull
    public OptionalDouble min() {
        return this.min == null ? OptionalDouble.empty() : OptionalDouble.of(this.min);
    }

    /**
     * Returns the largest allowed number.
     *
     * @return the maximum, or empty
     */
    @NotNull
    public OptionalDouble max() {
        return this.max == null ? OptionalDouble.empty() : OptionalDouble.of(this.max);
    }

    /**
     * Returns the step numbers keep from the minimum, or from 0 without one.
     *
     * @return the step, greater than 0, or empty
     */
    @NotNull
    public OptionalDouble step() {
        return this.step == null ? OptionalDouble.empty() : OptionalDouble.of(this.step);
    }

    /**
     * Returns the regular expression a text must match whole.
     *
     * @return the pattern, or empty
     */
    @NotNull
    public Optional<String> pattern() {
        return Optional.ofNullable(this.pattern);
    }

    /**
     * Returns the most code points a text may have.
     *
     * @return the maximum, or empty
     */
    @NotNull
    public OptionalInt maxLength() {
        return this.maxLength == 0 ? OptionalInt.empty() : OptionalInt.of(this.maxLength);
    }

    /**
     * Returns the values of an enum, in the order people see them and Tiled numbers them.
     *
     * @return the values, empty for other types
     */
    @NotNull
    @Unmodifiable
    public List<String> values() {
        return this.values;
    }

    /**
     * Tells whether an enum holds a set of its values rather than one.
     *
     * @return {@code true} for flags
     */
    public boolean flags() {
        return this.flags;
    }

    /**
     * Returns how an enum's value is written.
     *
     * @return the storage; {@link EnumStorage#STRING} for other types
     */
    @NotNull
    public EnumStorage storage() {
        return this.storage;
    }

    /**
     * Returns the members of a class.
     *
     * @return the member schema, or empty for other types
     */
    @NotNull
    public Optional<PropertySchema> members() {
        return Optional.ofNullable(this.members);
    }

    /**
     * Returns the item of a list.
     *
     * @return the item field, or empty for other types
     */
    @NotNull
    public Optional<SchemaField> item() {
        return Optional.ofNullable(this.item);
    }

    /**
     * Returns the number of a vector's components.
     *
     * @return 2 to 4 for a vector, 0 for other types
     */
    public int arity() {
        return this.arity;
    }

    /**
     * Returns the id of the reference kind a {@link ValueType#REFERENCE} field points with.
     *
     * @return the kind's id, such as {@code acme.items/item}, or empty for other types
     */
    @NotNull
    public Optional<String> reference() {
        return Optional.ofNullable(this.reference);
    }

    /**
     * Returns the object kinds a person may pick for an object or a location.
     *
     * @return the kinds' ids, such as {@code acme.npc:npc-spot}; empty accepts any
     */
    @NotNull
    @Unmodifiable
    public List<String> kinds() {
        return this.kinds;
    }

    /**
     * Returns the Tiled custom type a class or an enum is written with.
     *
     * @return the type's name, or empty
     */
    @NotNull
    public Optional<String> propertyType() {
        return Optional.ofNullable(this.propertyType);
    }

    /**
     * Returns the grammar the field's text follows.
     *
     * @return the codec, or empty
     */
    @NotNull
    public Optional<ValueCodec> codec() {
        return Optional.ofNullable(this.codec);
    }

    /**
     * Returns the Tiled property type the field is written as: {@code string} with a codec, {@code int} for an enum
     * stored as numbers, and {@link ValueType#tiledType()} otherwise.
     *
     * @return the Tiled type
     */
    @NotNull
    public String tiledType() {
        if (this.codec != null) {
            return "string";
        }
        if (this.type == ValueType.ENUM && this.storage == EnumStorage.INT) {
            return "int";
        }
        return this.type.tiledType();
    }

    /**
     * Returns the property this field writes for a text: named as the field, of the field's
     * {@linkplain #tiledType() Tiled type}, with the field's {@link #propertyType()} as its {@code propertytype}.
     *
     * <p>A class's property has no members yet and a list's no items; the text is not checked.
     *
     * @param value the text, as Tiled writes it
     * @return the property
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the field is the unnamed item of a list
     */
    @NotNull
    @Contract("_ -> new")
    public Property property(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        if (this.name.isEmpty()) {
            throw new IllegalArgumentException("The item of a list has no name and writes no property of its own");
        }
        return new Property(this.name, this.tiledType(), Optional.ofNullable(this.propertyType), value, List.of(),
                List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    /**
     * Returns the compiled pattern, for the checks.
     *
     * @return the pattern, or {@code null}
     */
    @Nullable
    Pattern compiledPattern() {
        return this.compiled;
    }

    /**
     * Compares all attributes; codecs are compared with their own {@code equals}.
     *
     * @param other the other object
     * @return {@code true} if {@code other} is a field with the same attributes
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof final SchemaField field)) {
            return false;
        }
        return this.name.equals(field.name) && this.type == field.type && Objects.equals(this.label, field.label)
                && Objects.equals(this.description, field.description) && this.required == field.required
                && Objects.equals(this.defaultValue, field.defaultValue) && this.unit == field.unit
                && Objects.equals(this.min, field.min) && Objects.equals(this.max, field.max)
                && Objects.equals(this.step, field.step) && Objects.equals(this.pattern, field.pattern)
                && this.maxLength == field.maxLength && this.values.equals(field.values) && this.flags == field.flags
                && this.storage == field.storage && Objects.equals(this.members, field.members)
                && Objects.equals(this.item, field.item) && this.arity == field.arity
                && Objects.equals(this.reference, field.reference) && this.kinds.equals(field.kinds)
                && Objects.equals(this.propertyType, field.propertyType) && Objects.equals(this.codec, field.codec);
    }

    /**
     * Hashes the name, the type and the nested schema.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.name, this.type, this.members, this.item, this.values);
    }

    /**
     * Names the field and its type.
     *
     * @return for example {@code SchemaField[radius int]}
     */
    @NotNull
    @Override
    public String toString() {
        return "SchemaField[" + this.name + " " + this.type.jsonName() + "]";
    }

    /**
     * Collects a field's attributes and checks them when the field is built.
     *
     * <p>Instances are not thread-safe; use one per field.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * The field's name.
         */
        @NotNull
        private final String name;

        /**
         * The value's type.
         */
        @NotNull
        private final ValueType type;

        /**
         * The label, if any.
         */
        @Nullable
        private LocalizedText label;

        /**
         * The description, if any.
         */
        @Nullable
        private LocalizedText description;

        /**
         * Whether a value is required.
         */
        private boolean required;

        /**
         * The default text, if any.
         */
        @Nullable
        private String defaultValue;

        /**
         * The unit, if any.
         */
        @Nullable
        private Unit unit;

        /**
         * The minimum, if any.
         */
        @Nullable
        private Double min;

        /**
         * The maximum, if any.
         */
        @Nullable
        private Double max;

        /**
         * The step, if any.
         */
        @Nullable
        private Double step;

        /**
         * The pattern, if any.
         */
        @Nullable
        private String pattern;

        /**
         * The maximum length, if any.
         */
        @Nullable
        private Integer maxLength;

        /**
         * The enum's values.
         */
        @NotNull
        private final List<String> values = new ArrayList<>();

        /**
         * Whether the enum holds flags.
         */
        private boolean flags;

        /**
         * How the enum is written.
         */
        @NotNull
        private EnumStorage storage = EnumStorage.STRING;

        /**
         * The members, if any.
         */
        @Nullable
        private PropertySchema members;

        /**
         * The item, if any.
         */
        @Nullable
        private SchemaField item;

        /**
         * The arity, or 0.
         */
        private int arity;

        /**
         * The reference kind's id, if any.
         */
        @Nullable
        private String reference;

        /**
         * The object kinds.
         */
        @NotNull
        private final List<String> kinds = new ArrayList<>();

        /**
         * The Tiled custom type, if any.
         */
        @Nullable
        private String propertyType;

        /**
         * The codec, if any.
         */
        @Nullable
        private ValueCodec codec;

        /**
         * Starts a field.
         *
         * @param name the name
         * @param type the type
         */
        private Builder(@NotNull final String name, @NotNull final ValueType type) {
            this.name = name;
            this.type = type;
        }

        /**
         * Sets the label people see instead of the name.
         *
         * @param text the label
         * @return this builder
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder label(@NotNull final LocalizedText text) {
            this.label = Objects.requireNonNull(text, "text");
            return this;
        }

        /**
         * Sets the explanation people see beside the field.
         *
         * @param text the description
         * @return this builder
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder description(@NotNull final LocalizedText text) {
            this.description = Objects.requireNonNull(text, "text");
            return this;
        }

        /**
         * Requires a value.
         *
         * @return this builder
         */
        @NotNull
        @Contract("-> this")
        public Builder required() {
            this.required = true;
            return this;
        }

        /**
         * Sets the default text.
         *
         * @param text the text a new object gets, as Tiled writes it
         * @return this builder
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder defaultValue(@NotNull final String text) {
            this.defaultValue = Objects.requireNonNull(text, "text");
            return this;
        }

        /**
         * Sets the unit of a number.
         *
         * @param value the unit
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder unit(@NotNull final Unit value) {
            this.unit = Objects.requireNonNull(value, "value");
            return this;
        }

        /**
         * Sets the smallest and the largest allowed number.
         *
         * @param minimum the minimum
         * @param maximum the maximum, at least the minimum
         * @return this builder
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder range(final double minimum, final double maximum) {
            this.min = minimum;
            this.max = maximum;
            return this;
        }

        /**
         * Sets the smallest allowed number.
         *
         * @param minimum the minimum
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder min(final double minimum) {
            this.min = minimum;
            return this;
        }

        /**
         * Sets the largest allowed number.
         *
         * @param maximum the maximum
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder max(final double maximum) {
            this.max = maximum;
            return this;
        }

        /**
         * Sets the step numbers keep from the minimum.
         *
         * @param value the step, greater than 0
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder step(final double value) {
            this.step = value;
            return this;
        }

        /**
         * Sets the regular expression a text must match whole.
         *
         * @param regex the pattern
         * @return this builder
         * @throws NullPointerException if {@code regex} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder pattern(@NotNull final String regex) {
            this.pattern = Objects.requireNonNull(regex, "regex");
            return this;
        }

        /**
         * Sets the most code points a text may have.
         *
         * @param codePoints the maximum, at least 1
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder maxLength(final int codePoints) {
            this.maxLength = codePoints;
            return this;
        }

        /**
         * Adds values to an enum.
         *
         * @param names the values, in order
         * @return this builder
         * @throws NullPointerException if {@code names} or one of them is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder values(@NotNull final String... names) {
            for (final String value : Objects.requireNonNull(names, "names")) {
                this.values.add(Objects.requireNonNull(value, "value"));
            }
            return this;
        }

        /**
         * Makes an enum hold a set of its values.
         *
         * @return this builder
         */
        @NotNull
        @Contract("-> this")
        public Builder flags() {
            this.flags = true;
            return this;
        }

        /**
         * Sets how an enum's value is written.
         *
         * @param value the storage
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder storage(@NotNull final EnumStorage value) {
            this.storage = Objects.requireNonNull(value, "value");
            return this;
        }

        /**
         * Sets the members of a class.
         *
         * @param schema the member schema
         * @return this builder
         * @throws NullPointerException if {@code schema} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder members(@NotNull final PropertySchema schema) {
            this.members = Objects.requireNonNull(schema, "schema");
            return this;
        }

        /**
         * Sets the item of a list.
         *
         * @param field the item field; its name is not used
         * @return this builder
         * @throws NullPointerException if {@code field} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder item(@NotNull final SchemaField field) {
            this.item = Objects.requireNonNull(field, "field");
            return this;
        }

        /**
         * Sets the number of a vector's components.
         *
         * @param components 2 to 4
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder arity(final int components) {
            this.arity = components;
            return this;
        }

        /**
         * Sets the reference kind a reference points with.
         *
         * @param kind the kind
         * @return this builder
         * @throws NullPointerException if {@code kind} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder reference(@NotNull final ReferenceKind kind) {
            this.reference = Objects.requireNonNull(kind, "kind").id();
            return this;
        }

        /**
         * Sets the reference kind a reference points with, by its id.
         *
         * @param kindId the kind's id, such as {@code acme.items/item}
         * @return this builder
         * @throws NullPointerException if {@code kindId} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder reference(@NotNull final String kindId) {
            this.reference = Objects.requireNonNull(kindId, "kindId");
            return this;
        }

        /**
         * Adds object kinds a person may pick for an object or a location.
         *
         * @param ids the kinds' ids, such as {@code acme.npc:npc-spot}
         * @return this builder
         * @throws NullPointerException if {@code ids} or one of them is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder kinds(@NotNull final String... ids) {
            for (final String id : Objects.requireNonNull(ids, "ids")) {
                this.kinds.add(Objects.requireNonNull(id, "id"));
            }
            return this;
        }

        /**
         * Sets the Tiled custom type a class or an enum is written with.
         *
         * @param typeName the type's name
         * @return this builder
         * @throws NullPointerException if {@code typeName} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder propertyType(@NotNull final String typeName) {
            this.propertyType = Objects.requireNonNull(typeName, "typeName");
            return this;
        }

        /**
         * Sets the grammar the text follows.
         *
         * @param value the codec
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder codec(@NotNull final ValueCodec value) {
            this.codec = Objects.requireNonNull(value, "value");
            return this;
        }

        /**
         * Checks the attributes and builds the field.
         *
         * @return the field
         * @throws IllegalArgumentException if the name is too long or holds a control character, an attribute is set
         *                                  for a type it does not apply to, a required attribute is missing, a number
         *                                  is not finite, the minimum exceeds the maximum, the step or the maximum
         *                                  length is not positive, the pattern does not compile, an enum value is
         *                                  blank, holds a comma or is named twice, the arity is outside 2 to 4, or the
         *                                  default does not pass the field's checks; the message names the field
         */
        @NotNull
        @Contract("-> new")
        public SchemaField build() {
            final String problem = this.problem();
            if (problem != null) {
                throw new IllegalArgumentException("The field \"" + this.name + "\" (" + this.type.jsonName() + "): "
                        + problem);
            }
            final SchemaField field = new SchemaField(this);
            if (this.defaultValue != null) {
                final List<SchemaProblem> problems = new ArrayList<>();
                SchemaChecks.checkText(field, this.name, this.defaultValue, problems);
                if (!problems.isEmpty()) {
                    throw new IllegalArgumentException("The field \"" + this.name + "\" (" + this.type.jsonName()
                            + "): the default \"" + this.defaultValue + "\" is not a valid value ("
                            + problems.getFirst().code() + ")");
                }
            }
            return field;
        }

        /**
         * Finds the first rule the attributes break.
         *
         * @return the problem as a phrase, or {@code null}
         */
        @Nullable
        private String problem() {
            if (this.name.length() > MAX_NAME_LENGTH || this.name.chars().anyMatch(Character::isISOControl)) {
                return "a name has at most " + MAX_NAME_LENGTH + " characters and no control characters";
            }
            final String scope = this.scopeProblem();
            if (scope != null) {
                return scope;
            }
            for (final Double number : new Double[] {this.min, this.max, this.step}) {
                if (number != null && !Double.isFinite(number)) {
                    return "ranges and steps are finite numbers";
                }
            }
            if (this.min != null && this.max != null && this.min > this.max) {
                return "the minimum " + this.min + " exceeds the maximum " + this.max;
            }
            if (this.step != null && this.step <= 0.0) {
                return "a step is greater than 0";
            }
            if (this.maxLength != null && this.maxLength < 1) {
                return "a maximum length is at least 1";
            }
            if (this.pattern != null) {
                try {
                    Pattern.compile(this.pattern);
                } catch (final PatternSyntaxException exception) {
                    return "the pattern does not compile: " + exception.getDescription();
                }
            }
            return this.shapeProblem();
        }

        /**
         * Finds an attribute set for a type it does not apply to.
         *
         * @return the problem as a phrase, or {@code null}
         */
        @Nullable
        private String scopeProblem() {
            if (!NUMERIC.contains(this.type) && (this.unit != null || this.min != null || this.max != null
                    || this.step != null)) {
                return "units, ranges and steps apply to int, float and vector fields";
            }
            if (!TEXTUAL.contains(this.type) && (this.pattern != null || this.maxLength != null)) {
                return "patterns and maximum lengths apply to text and multiline fields";
            }
            if (this.type != ValueType.ENUM && (!this.values.isEmpty() || this.flags
                    || this.storage != EnumStorage.STRING)) {
                return "values, flags and storage apply to enum fields";
            }
            if (this.type != ValueType.CLASS && this.members != null) {
                return "members apply to class fields";
            }
            if (this.type != ValueType.LIST && this.item != null) {
                return "an item applies to list fields";
            }
            if (this.type != ValueType.VECTOR && this.arity != 0) {
                return "an arity applies to vector fields";
            }
            if (this.type != ValueType.REFERENCE && this.reference != null) {
                return "a reference kind applies to reference fields";
            }
            if (this.type != ValueType.OBJECT && this.type != ValueType.LOCATION && !this.kinds.isEmpty()) {
                return "object kinds apply to object and location fields";
            }
            if (this.type != ValueType.CLASS && this.type != ValueType.ENUM && this.propertyType != null) {
                return "a property type applies to class and enum fields";
            }
            if ((this.type == ValueType.CLASS || this.type == ValueType.LIST) && this.codec != null) {
                return "class and list fields have no codec";
            }
            return null;
        }

        /**
         * Finds a missing or malformed attribute a type needs.
         *
         * @return the problem as a phrase, or {@code null}
         */
        @Nullable
        private String shapeProblem() {
            return switch (this.type) {
                case ENUM -> this.enumProblem();
                case CLASS -> this.members == null ? "a class field needs its members" : null;
                case LIST -> this.item == null ? "a list field needs its item" : null;
                case VECTOR -> this.arity < 2 || this.arity > 4 ? "a vector has 2 to 4 components, not "
                        + this.arity : null;
                case REFERENCE -> this.reference == null || this.reference.isBlank()
                        ? "a reference field needs its reference kind" : null;
                default -> null;
            };
        }

        /**
         * Finds a problem with an enum's values.
         *
         * @return the problem as a phrase, or {@code null}
         */
        @Nullable
        private String enumProblem() {
            if (this.values.isEmpty()) {
                return "an enum field needs at least one value";
            }
            final Set<String> seen = new HashSet<>();
            for (final String value : this.values) {
                if (value.isBlank() || value.contains(",")) {
                    return "an enum value is not blank and holds no comma, unlike \"" + value + "\"";
                }
                if (!seen.add(value)) {
                    return "the value \"" + value + "\" is named twice";
                }
            }
            if (this.flags && this.storage == EnumStorage.INT && this.values.size() > Integer.SIZE - 1) {
                return "flags stored as numbers have at most 31 values";
            }
            return null;
        }
    }
}
