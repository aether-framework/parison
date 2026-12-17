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

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.map.api.property.ProjectTypes;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The typed fields of a set of properties: what an object kind, a map or layer contract, a custom tile datum or a
 * project's Tiled class holds, with types, units, ranges, references and grammars.
 *
 * <p>One schema model serves everything typed on a map. Values stay the text Tiled writes in each
 * {@link Property}; a schema says how to read, check, show and write that text, so a map keeps its files byte for byte
 * while people see typed fields. A schema is open by default: properties it has no field for are allowed, as Tiled
 * allows them; {@link Builder#closed()} reports them.
 *
 * <h2>Usage</h2>
 * The builder's type methods start a field; the methods after one refine it:
 * {@snippet lang=java id=propertySchema :
 * final PropertySchema spot = PropertySchema.builder()
 *         .enumeration("face", "down", "up", "left", "right").defaultValue("down")
 *         .label(LocalizedText.of("Facing", Map.of("de", "Blickrichtung", "ja", "向き")))
 *         .number("radius").unit(Unit.PIXELS).range(0, 1024)
 *         .location("home").kinds("acme.npc:npc-spot")
 *         .build();
 * }
 *
 * <h2>Checks</h2>
 * {@link #check(List)} reports what breaks the schema as {@link SchemaProblem}s; it never throws for bad data. Live
 * edits are never refused by a schema: Tiled allows any property, the inspector keeps values typed, and the map's
 * checks report the problems.
 *
 * <h2>Tiled</h2>
 * {@link SchemaField#tiledType()} names the Tiled type each field is written as, and
 * {@link SchemaField#property(String)} makes the property; {@link #of(ProjectTypes, String)} reads a project's
 * Tiled class as a schema, and {@link #defaults()} gives a new object its properties.
 *
 * <h2>JSON</h2>
 * {@link #CODEC} writes the form the browser reads: {@code {"closed": false, "fields": [...]}}, each field with its
 * {@code name} and {@code type} and only the keys it needs, localized texts as {@code {"en": ..., "de": ...}}. A
 * field's codec is written as its id and is not read back.
 *
 * <p>Instances are immutable and thread-safe, as far as the fields' codecs are.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SchemaField
 * @see ValueType
 * @see PropertyFields
 */
public final class PropertySchema {

    /**
     * The JSON form of a schema, which the browser reads; see the class comment.
     */
    @NotNull
    public static final Codec<PropertySchema> CODEC = new SchemaJson();

    /**
     * The open schema without fields: every property is allowed and nothing is typed.
     */
    @NotNull
    public static final PropertySchema EMPTY = new PropertySchema(List.of(), false);

    /**
     * The fields, in order.
     */
    @NotNull
    @Unmodifiable
    private final List<SchemaField> fields;

    /**
     * The fields by name.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, SchemaField> byName;

    /**
     * Whether properties without a field are reported.
     */
    private final boolean closed;

    /**
     * Creates a schema.
     *
     * @param fields the fields, names unique
     * @param closed whether properties without a field are reported
     */
    private PropertySchema(@NotNull final List<SchemaField> fields, final boolean closed) {
        this.fields = List.copyOf(fields);
        final Map<String, SchemaField> named = new LinkedHashMap<>();
        for (final SchemaField field : this.fields) {
            named.put(field.name(), field);
        }
        this.byName = Collections.unmodifiableMap(named);
        this.closed = closed;
    }

    /**
     * Starts a schema.
     *
     * @return the builder
     */
    @NotNull
    @Contract("-> new")
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the schema of a project's Tiled class.
     *
     * <p>Each member becomes a field of its Tiled type: {@code string}, {@code int}, {@code float}, {@code bool},
     * {@code color}, {@code file} and {@code object} the matching {@link ValueType}, a {@code class} member a
     * {@link ValueType#CLASS} with that class's members, a member whose {@code propertytype} names an enum an
     * {@link ValueType#ENUM} with the enum's values, flags and storage, and a {@code list} a list of text. A member's
     * value becomes the field's default where it is a valid value. The schema is open, since Tiled allows properties
     * beside a class's members.
     *
     * <p>A class that contains itself ends in an empty schema where it repeats. A class whose schema would hold more
     * than 4,096 fields at every depth together, or nest classes more than 32 levels deep, has no schema, so the
     * cost of the conversion stays bounded whatever the project's types hold.
     *
     * @param types     the project's types
     * @param className the class's name
     * @return the schema, or empty if the types hold no class of this name or its schema goes past those bounds
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Optional<PropertySchema> of(@NotNull final ProjectTypes types, @NotNull final String className) {
        return ProjectTypeSchemas.of(Objects.requireNonNull(types, "types"),
                Objects.requireNonNull(className, "className"));
    }

    /**
     * Returns the fields.
     *
     * @return the fields, in the order people see them
     */
    @NotNull
    @Unmodifiable
    public List<SchemaField> fields() {
        return this.fields;
    }

    /**
     * Returns one field.
     *
     * @param name the property's name
     * @return the field, or empty if the schema has none of this name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public Optional<SchemaField> field(@NotNull final String name) {
        return Optional.ofNullable(this.byName.get(Objects.requireNonNull(name, "name")));
    }

    /**
     * Tells whether properties the schema has no field for are reported as {@code unknown}.
     *
     * @return {@code true} for a closed schema
     */
    public boolean closed() {
        return this.closed;
    }

    /**
     * Checks properties against the schema.
     *
     * <p>Each property is checked against the field of its name: its Tiled type, then its text against the field's
     * value type, range, step, pattern, length, enum values and codec; a class's members against its member schema and
     * a list's items against its item, with paths such as {@code light.radius} and {@code tags[2]}. An empty text
     * counts as no value. A field without a property is a problem only when it is required and has no default; a
     * property without a field only in a closed schema. Of two properties with one name, the first is checked.
     *
     * @param properties the properties, as a map, layer, object or tile holds them
     * @return the problems, in field order; empty if the properties fit
     * @throws NullPointerException if {@code properties} or one of them is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<SchemaProblem> check(@NotNull final List<Property> properties) {
        final List<Property> copy = List.copyOf(Objects.requireNonNull(properties, "properties"));
        final List<SchemaProblem> problems = new ArrayList<>();
        SchemaChecks.checkProperties(this, "", copy, problems);
        return List.copyOf(problems);
    }

    /**
     * Returns properties with the texts of fields that have a codec in the codec's canonical form; texts the codec
     * refuses, and every other property, stay as they are.
     *
     * @param properties the properties
     * @return the properties in the same order
     * @throws NullPointerException if {@code properties} or one of them is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Property> normalized(@NotNull final List<Property> properties) {
        final List<Property> result = new ArrayList<>();
        for (final Property property : Objects.requireNonNull(properties, "properties")) {
            final SchemaField field = this.byName.get(Objects.requireNonNull(property, "property").name());
            final ValueCodec codec = field == null ? null : field.codec().orElse(null);
            if (codec == null || property.value().isEmpty() || codec.check(property.value()).isPresent()) {
                result.add(property);
            } else {
                result.add(property.withValue(codec.normalize(property.value())));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Returns the properties a new object gets: one per field with a default, typed as the field is written.
     *
     * @return the properties, in field order
     */
    @NotNull
    @Unmodifiable
    public List<Property> defaults() {
        final List<Property> result = new ArrayList<>();
        for (final SchemaField field : this.fields) {
            field.defaultValue().ifPresent(value -> result.add(field.property(value)));
        }
        return List.copyOf(result);
    }

    /**
     * Compares fields and openness.
     *
     * @param other the other object
     * @return {@code true} if {@code other} is a schema with equal fields in the same order and the same openness
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final PropertySchema schema && this.closed == schema.closed
                && this.fields.equals(schema.fields);
    }

    /**
     * Hashes fields and openness.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return 31 * this.fields.hashCode() + Boolean.hashCode(this.closed);
    }

    /**
     * Names the fields.
     *
     * @return for example {@code PropertySchema[face, radius, home]}, with {@code closed} for a closed schema
     */
    @NotNull
    @Override
    public String toString() {
        final List<String> names = this.fields.stream().map(SchemaField::name).toList();
        return "PropertySchema" + names + (this.closed ? " closed" : "");
    }

    /**
     * Builds a schema: each type method starts a field, and the methods after it refine that field.
     *
     * <p>A refining method called before any field throws an {@link IllegalStateException}; one that does not apply to
     * the field's type, and a name used twice, are refused by {@link #build()}. See {@link SchemaField} for which
     * attribute applies to which type.
     *
     * <p>Instances are not thread-safe; use one per schema.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * The fields started so far, each still open to refinement.
         */
        @NotNull
        private final List<Object> fields = new ArrayList<>();

        /**
         * Whether properties without a field are reported.
         */
        private boolean closed;

        /**
         * Creates an empty builder.
         */
        private Builder() {
        }

        /**
         * Starts a field of one line of text.
         *
         * @param name the property's name
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder text(@NotNull final String name) {
            return this.start(name, ValueType.TEXT);
        }

        /**
         * Starts a field of text of several lines.
         *
         * @param name the property's name
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder multiline(@NotNull final String name) {
            return this.start(name, ValueType.MULTILINE);
        }

        /**
         * Starts a field of a whole number.
         *
         * @param name the property's name
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder integer(@NotNull final String name) {
            return this.start(name, ValueType.INT);
        }

        /**
         * Starts a field of a floating-point number.
         *
         * @param name the property's name
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder number(@NotNull final String name) {
            return this.start(name, ValueType.FLOAT);
        }

        /**
         * Starts a field of a truth value.
         *
         * @param name the property's name
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder bool(@NotNull final String name) {
            return this.start(name, ValueType.BOOL);
        }

        /**
         * Starts a field of a color.
         *
         * @param name the property's name
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder color(@NotNull final String name) {
            return this.start(name, ValueType.COLOR);
        }

        /**
         * Starts a field of one of some named values.
         *
         * @param name   the property's name
         * @param values the values, in order
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder enumeration(@NotNull final String name, @NotNull final String... values) {
            this.start(name, ValueType.ENUM);
            this.current().values(values);
            return this;
        }

        /**
         * Starts a field of one of a Java enum's constants, named in lower case.
         *
         * @param name   the property's name
         * @param values the enum, whose constants {@code DOWN} and {@code UP} become the values {@code down} and
         *               {@code up}
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder enumeration(@NotNull final String name, @NotNull final Class<? extends Enum<?>> values) {
            final List<String> names = new ArrayList<>();
            for (final Enum<?> constant : Objects.requireNonNull(values, "values").getEnumConstants()) {
                names.add(constant.name().toLowerCase(Locale.ROOT));
            }
            return this.enumeration(name, names.toArray(String[]::new));
        }

        /**
         * Starts a field of a set of some named values.
         *
         * @param name   the property's name
         * @param values the values, in order
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder flags(@NotNull final String name, @NotNull final String... values) {
            this.enumeration(name, values);
            this.current().flags();
            return this;
        }

        /**
         * Starts a field of a few numbers.
         *
         * @param name  the property's name
         * @param arity the number of components, 2 to 4
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder vector(@NotNull final String name, final int arity) {
            this.start(name, ValueType.VECTOR);
            this.current().arity(arity);
            return this;
        }

        /**
         * Starts a field of a list of values of one type, without further rules for the items.
         *
         * @param name     the property's name
         * @param itemType the items' type; not a class, a list, an enum, a vector or a reference, which need more and
         *                 are given with {@link #list(String, SchemaField)}
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder list(@NotNull final String name, @NotNull final ValueType itemType) {
            return this.list(name, SchemaField.builder("", Objects.requireNonNull(itemType, "itemType")).build());
        }

        /**
         * Starts a field of a list.
         *
         * @param name the property's name
         * @param item the items' field
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder list(@NotNull final String name, @NotNull final SchemaField item) {
            this.start(name, ValueType.LIST);
            this.current().item(item);
            return this;
        }

        /**
         * Starts a field of a structure, a Tiled class.
         *
         * @param name    the property's name
         * @param members the members
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder structure(@NotNull final String name, @NotNull final PropertySchema members) {
            this.start(name, ValueType.CLASS);
            this.current().members(members);
            return this;
        }

        /**
         * Starts a field of a file or document path.
         *
         * @param name the property's name
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder file(@NotNull final String name) {
            return this.start(name, ValueType.FILE);
        }

        /**
         * Starts a field of another object of the same map.
         *
         * @param name the property's name
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder object(@NotNull final String name) {
            return this.start(name, ValueType.OBJECT);
        }

        /**
         * Starts a field of a location on any map.
         *
         * @param name the property's name
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder location(@NotNull final String name) {
            return this.start(name, ValueType.LOCATION);
        }

        /**
         * Starts a field of a map.
         *
         * @param name the property's name
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder map(@NotNull final String name) {
            return this.start(name, ValueType.MAP);
        }

        /**
         * Starts a field of something another module defines.
         *
         * @param name the property's name
         * @param kind the reference kind the value points with
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder reference(@NotNull final String name, @NotNull final ReferenceKind kind) {
            this.start(name, ValueType.REFERENCE);
            this.current().reference(kind);
            return this;
        }

        /**
         * Adds a field built on its own.
         *
         * @param field the field
         * @return this builder
         * @throws NullPointerException if {@code field} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder field(@NotNull final SchemaField field) {
            this.fields.add(Objects.requireNonNull(field, "field"));
            return this;
        }

        /**
         * Sets the label people see instead of the last field's name.
         *
         * @param text the label
         * @return this builder
         * @throws NullPointerException if {@code text} is {@code null}
         * @throws IllegalStateException if no field was started, or the last was added built
         */
        @NotNull
        @Contract("_ -> this")
        public Builder label(@NotNull final LocalizedText text) {
            this.current().label(text);
            return this;
        }

        /**
         * Sets the explanation of the last field.
         *
         * @param text the description
         * @return this builder
         * @throws NullPointerException if {@code text} is {@code null}
         * @throws IllegalStateException if no field was started, or the last was added built
         */
        @NotNull
        @Contract("_ -> this")
        public Builder description(@NotNull final LocalizedText text) {
            this.current().description(text);
            return this;
        }

        /**
         * Requires a value for the last field.
         *
         * @return this builder
         * @throws IllegalStateException if no field was started, or the last was added built
         */
        @NotNull
        @Contract("-> this")
        public Builder required() {
            this.current().required();
            return this;
        }

        /**
         * Sets the last field's default text.
         *
         * @param text the text a new object gets, as Tiled writes it
         * @return this builder
         * @throws NullPointerException if {@code text} is {@code null}
         * @throws IllegalStateException if no field was started, or the last was added built
         */
        @NotNull
        @Contract("_ -> this")
        public Builder defaultValue(@NotNull final String text) {
            this.current().defaultValue(text);
            return this;
        }

        /**
         * Sets the last field's default to a number, written without a fraction when it is whole.
         *
         * @param number the number
         * @return this builder
         * @throws IllegalStateException if no field was started, or the last was added built
         */
        @NotNull
        @Contract("_ -> this")
        public Builder defaultValue(final double number) {
            this.current().defaultValue(SchemaChecks.number(number));
            return this;
        }

        /**
         * Sets the last field's default to a truth value.
         *
         * @param value the value
         * @return this builder
         * @throws IllegalStateException if no field was started, or the last was added built
         */
        @NotNull
        @Contract("_ -> this")
        public Builder defaultValue(final boolean value) {
            this.current().defaultValue(Boolean.toString(value));
            return this;
        }

        /**
         * Sets the unit of the last field.
         *
         * @param value the unit
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         * @throws IllegalStateException if no field was started, or the last was added built
         */
        @NotNull
        @Contract("_ -> this")
        public Builder unit(@NotNull final Unit value) {
            this.current().unit(value);
            return this;
        }

        /**
         * Sets the range of the last field.
         *
         * @param minimum the minimum
         * @param maximum the maximum
         * @return this builder
         * @throws IllegalStateException if no field was started, or the last was added built
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder range(final double minimum, final double maximum) {
            this.current().range(minimum, maximum);
            return this;
        }

        /**
         * Sets the minimum of the last field.
         *
         * @param minimum the minimum
         * @return this builder
         * @throws IllegalStateException if no field was started, or the last was added built
         */
        @NotNull
        @Contract("_ -> this")
        public Builder min(final double minimum) {
            this.current().min(minimum);
            return this;
        }

        /**
         * Sets the maximum of the last field.
         *
         * @param maximum the maximum
         * @return this builder
         * @throws IllegalStateException if no field was started, or the last was added built
         */
        @NotNull
        @Contract("_ -> this")
        public Builder max(final double maximum) {
            this.current().max(maximum);
            return this;
        }

        /**
         * Sets the step of the last field.
         *
         * @param value the step
         * @return this builder
         * @throws IllegalStateException if no field was started, or the last was added built
         */
        @NotNull
        @Contract("_ -> this")
        public Builder step(final double value) {
            this.current().step(value);
            return this;
        }

        /**
         * Sets the pattern of the last field.
         *
         * @param regex the pattern its text must match whole
         * @return this builder
         * @throws NullPointerException if {@code regex} is {@code null}
         * @throws IllegalStateException if no field was started, or the last was added built
         */
        @NotNull
        @Contract("_ -> this")
        public Builder pattern(@NotNull final String regex) {
            this.current().pattern(regex);
            return this;
        }

        /**
         * Sets the maximum length of the last field.
         *
         * @param codePoints the most code points
         * @return this builder
         * @throws IllegalStateException if no field was started, or the last was added built
         */
        @NotNull
        @Contract("_ -> this")
        public Builder maxLength(final int codePoints) {
            this.current().maxLength(codePoints);
            return this;
        }

        /**
         * Sets how the last field, an enum, is written.
         *
         * @param value the storage
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         * @throws IllegalStateException if no field was started, or the last was added built
         */
        @NotNull
        @Contract("_ -> this")
        public Builder storage(@NotNull final EnumStorage value) {
            this.current().storage(value);
            return this;
        }

        /**
         * Sets the object kinds a person may pick for the last field, an object or a location.
         *
         * @param ids the kinds' ids
         * @return this builder
         * @throws NullPointerException if {@code ids} or one of them is {@code null}
         * @throws IllegalStateException if no field was started, or the last was added built
         */
        @NotNull
        @Contract("_ -> this")
        public Builder kinds(@NotNull final String... ids) {
            this.current().kinds(ids);
            return this;
        }

        /**
         * Sets the Tiled custom type the last field, a class or an enum, is written with.
         *
         * @param typeName the type's name
         * @return this builder
         * @throws NullPointerException if {@code typeName} is {@code null}
         * @throws IllegalStateException if no field was started, or the last was added built
         */
        @NotNull
        @Contract("_ -> this")
        public Builder propertyType(@NotNull final String typeName) {
            this.current().propertyType(typeName);
            return this;
        }

        /**
         * Sets the grammar of the last field's text.
         *
         * @param value the codec
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         * @throws IllegalStateException if no field was started, or the last was added built
         */
        @NotNull
        @Contract("_ -> this")
        public Builder codec(@NotNull final ValueCodec value) {
            this.current().codec(value);
            return this;
        }

        /**
         * Makes the schema report properties it has no field for.
         *
         * @return this builder
         */
        @NotNull
        @Contract("-> this")
        public Builder closed() {
            this.closed = true;
            return this;
        }

        /**
         * Builds the schema.
         *
         * @return the schema
         * @throws IllegalArgumentException if a field breaks the rules of {@link SchemaField.Builder#build()}, or two
         *                                  fields share a name
         */
        @NotNull
        @Contract("-> new")
        public PropertySchema build() {
            final List<SchemaField> built = new ArrayList<>();
            final Set<String> names = new HashSet<>();
            for (final Object field : this.fields) {
                final SchemaField done = field instanceof final SchemaField.Builder open ? open.build()
                        : (SchemaField) field;
                if (!names.add(done.name())) {
                    throw new IllegalArgumentException("Two fields are named \"" + done.name() + "\"; each field has a "
                            + "name of its own");
                }
                built.add(done);
            }
            return new PropertySchema(built, this.closed);
        }

        /**
         * Starts a field.
         *
         * @param name the name
         * @param type the type
         * @return this builder
         */
        @NotNull
        private Builder start(@NotNull final String name, @NotNull final ValueType type) {
            this.fields.add(SchemaField.builder(name, type));
            return this;
        }

        /**
         * Returns the last field started.
         *
         * @return its builder
         * @throws IllegalStateException if no field was started, or the last was added built
         */
        @NotNull
        private SchemaField.Builder current() {
            if (this.fields.isEmpty() || !(this.fields.getLast() instanceof final SchemaField.Builder open)) {
                throw new IllegalStateException("Start a field before refining it, for example with text(\"name\"); "
                        + "a field added with field(...) is complete");
            }
            return open;
        }
    }
}
