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

import de.splatgames.parison.map.api.form.JsonValue;
import de.splatgames.parison.map.api.property.ProjectTypes;
import de.splatgames.parison.map.api.property.PropertyType;
import de.splatgames.parison.map.api.property.TypeMember;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Turns Tiled's custom classes into schemas, for {@link PropertySchema#of(ProjectTypes, String)}.
 *
 * <p>A member becomes a field of the type its Tiled type names: {@code string} a {@link ValueType#TEXT}, {@code int}
 * an {@link ValueType#INT}, {@code float}, {@code bool}, {@code color}, {@code file} and {@code object} their own,
 * {@code class} a {@link ValueType#CLASS} with the members of the class its {@code propertytype} names, {@code list}
 * a {@link ValueType#LIST} of text. A {@code string} or {@code int} member whose {@code propertytype} names an enum
 * becomes an {@link ValueType#ENUM} with the enum's values, flags and storage. The member's value becomes the default
 * when it is a valid value of the field, and is left out otherwise, as Tiled shows such a value but people cannot pick
 * it again. A class that contains itself, directly or through others, gets an empty open schema where it repeats. The
 * schema of a class is open, since Tiled allows properties beside a class's members.
 *
 * <p>Classes without a cycle can still expand without bound, two members of the next class on each of thirty levels
 * making a billion fields. A class whose schema would hold more than {@value #MAX_FIELDS} fields, counted at every
 * depth, or nest classes deeper than {@value #MAX_DEPTH} levels, has no schema: the conversion stops at the budget, so
 * its cost is bounded whatever the types hold.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProjectTypeSchemas {

    /**
     * Prevents instantiation; the class only holds the conversion.
     */
    private ProjectTypeSchemas() {
    }

    /**
     * The most fields a class's schema holds, nested ones included.
     */
    static final int MAX_FIELDS = 4096;

    /**
     * The most levels of nested classes a class's schema holds.
     */
    static final int MAX_DEPTH = 32;

    /**
     * Returns the schema of a class.
     *
     * @param types     the project's types
     * @param className the class's name
     * @return the schema, or empty if the types hold no class of this name
     */
    @NotNull
    static Optional<PropertySchema> of(@NotNull final ProjectTypes types, @NotNull final String className) {
        final Optional<PropertyType> type = types.type(className).filter(PropertyType::isClass);
        if (type.isEmpty()) {
            return Optional.empty();
        }
        final Budget budget = new Budget();
        try {
            return Optional.of(schema(types, type.get(), new HashSet<>(), budget));
        } catch (final Budget.Spent spent) {
            return Optional.empty();
        }
    }

    /**
     * Converts a class.
     *
     * @param types  the project's types
     * @param type   the class
     * @param inside the names of the classes being converted around this one
     * @param budget the fields this conversion may still make
     * @return the schema
     * @throws Budget.Spent if the schema goes past {@link #MAX_FIELDS} fields or {@link #MAX_DEPTH} levels
     */
    @NotNull
    private static PropertySchema schema(@NotNull final ProjectTypes types,
                                         @NotNull final PropertyType type,
                                         @NotNull final Set<String> inside,
                                         @NotNull final Budget budget) {
        final PropertySchema.Builder builder = PropertySchema.builder();
        if (!inside.add(type.name())) {
            return builder.build();
        }
        if (inside.size() > MAX_DEPTH) {
            throw new Budget.Spent();
        }
        final Set<String> names = new HashSet<>();
        for (final TypeMember member : type.members()) {
            if (member.name().isEmpty() || member.name().length() > SchemaField.MAX_NAME_LENGTH
                    || !names.add(member.name())) {
                continue;
            }
            budget.spend();
            final SchemaField field = field(types, member, inside, budget);
            if (field != null) {
                builder.field(field);
            }
        }
        inside.remove(type.name());
        return builder.build();
    }

    /**
     * Converts a member.
     *
     * @param types  the project's types
     * @param member the member
     * @param inside the names of the classes being converted around it
     * @param budget the fields this conversion may still make
     * @return the field, or {@code null} if the member's name holds a control character
     * @throws Budget.Spent if a nested class's schema goes past the budget
     */
    @Nullable
    private static SchemaField field(@NotNull final ProjectTypes types,
                                     @NotNull final TypeMember member,
                                     @NotNull final Set<String> inside,
                                     @NotNull final Budget budget) {
        if (member.name().chars().anyMatch(Character::isISOControl)) {
            return null;
        }
        final PropertyType named = member.propertyType().flatMap(types::type).orElse(null);
        final SchemaField.Builder field;
        if (named != null && named.isEnum() && !named.values().isEmpty() && validValues(named)) {
            field = SchemaField.builder(member.name(), ValueType.ENUM)
                    .values(named.values().toArray(String[]::new))
                    .propertyType(named.name());
            if (named.valuesAsFlags().orElse(false)) {
                field.flags();
            }
            if ("int".equals(named.storageType().orElse(member.type()))) {
                field.storage(EnumStorage.INT);
            }
        } else if ("class".equals(member.type())) {
            field = SchemaField.builder(member.name(), ValueType.CLASS)
                    .members(named != null && named.isClass() ? schema(types, named, inside, budget)
                            : PropertySchema.builder().build());
            member.propertyType().ifPresent(field::propertyType);
            return field.build();
        } else if ("list".equals(member.type())) {
            return SchemaField.builder(member.name(), ValueType.LIST)
                    .item(SchemaField.builder("", ValueType.TEXT).build()).build();
        } else {
            field = SchemaField.builder(member.name(), scalar(member.type()));
        }
        final SchemaField plain = field.build();
        final String text = defaultText(member.value());
        if (text == null || text.isEmpty()) {
            return plain;
        }
        try {
            return field.defaultValue(text).build();
        } catch (final IllegalArgumentException invalid) {
            // Tiled shows a value its enum no longer names, but nobody can pick it again: the field has no default.
            return plain;
        }
    }

    /**
     * Tells whether an enum's values are valid enum values of a schema.
     *
     * @param type the enum
     * @return {@code true} if every value is non-blank, without a comma, and named once
     */
    private static boolean validValues(@NotNull final PropertyType type) {
        final Set<String> seen = new HashSet<>();
        for (final String value : type.values()) {
            if (value.isBlank() || value.contains(",") || !seen.add(value)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the value type of a Tiled scalar type.
     *
     * @param tiledType the Tiled type
     * @return the value type; {@link ValueType#TEXT} for a type it does not know
     */
    @NotNull
    private static ValueType scalar(@NotNull final String tiledType) {
        return switch (tiledType) {
            case "int" -> ValueType.INT;
            case "float" -> ValueType.FLOAT;
            case "bool" -> ValueType.BOOL;
            case "color" -> ValueType.COLOR;
            case "file" -> ValueType.FILE;
            case "object" -> ValueType.OBJECT;
            default -> ValueType.TEXT;
        };
    }

    /**
     * Returns the text of a member's value.
     *
     * @param value the value as the project file holds it
     * @return the text, or {@code null} for objects, arrays and null
     */
    @Nullable
    private static String defaultText(@NotNull final JsonValue value) {
        return switch (value.kind()) {
            case "string", "number", "boolean" -> value.text();
            default -> null;
        };
    }

    /**
     * Counts the fields one conversion makes, and stops it at {@link #MAX_FIELDS}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Budget {

        /**
         * The fields made so far.
         */
        private int fields;

        /**
         * Creates a budget with no field spent.
         */
        Budget() {
            // Counts up from 0.
        }

        /**
         * Counts one more field.
         *
         * @throws Spent if the schema would hold more than {@link #MAX_FIELDS} fields
         */
        void spend() {
            this.fields++;
            if (this.fields > MAX_FIELDS) {
                throw new Spent();
            }
        }

        /**
         * Ends a conversion that went past its budget; caught where the conversion started.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        static final class Spent extends RuntimeException {

            /**
             * The version of the serialized form.
             */
            private static final long serialVersionUID = 1L;

            /**
             * Creates the signal, without a stack trace, since it is caught at once.
             */
            Spent() {
                super("The class's schema goes past its budget", null, false, false);
            }
        }
    }
}
