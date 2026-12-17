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

package de.splatgames.parison.module.api.data.internal;

import de.splatgames.aether.datafixers.api.codec.Codec;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * What a value of a supported type looks like, as the type walk found it: a scalar, an enum, a list, a map, a record or
 * a type with its own codec.
 *
 * <p>Shapes are immutable and thread-safe, except that a {@link RecordShape} gets its components once, right after it
 * is created, so that records that contain themselves can refer to their own shape.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TypeWalk
 */
@ApiStatus.Internal
public sealed interface Shape permits Shape.Scalar, Shape.EnumValues, Shape.ListOf, Shape.MapOf, Shape.Declared,
        RecordShape {

    /**
     * The scalar types: the primitives, their wrappers and {@link String}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum ScalarKind {

        /**
         * {@code boolean} and {@link Boolean}.
         */
        BOOLEAN(null, null),

        /**
         * {@code byte} and {@link Byte}.
         */
        BYTE(BigDecimal.valueOf(Byte.MIN_VALUE), BigDecimal.valueOf(Byte.MAX_VALUE)),

        /**
         * {@code short} and {@link Short}.
         */
        SHORT(BigDecimal.valueOf(Short.MIN_VALUE), BigDecimal.valueOf(Short.MAX_VALUE)),

        /**
         * {@code int} and {@link Integer}.
         */
        INT(BigDecimal.valueOf(Integer.MIN_VALUE), BigDecimal.valueOf(Integer.MAX_VALUE)),

        /**
         * {@code long} and {@link Long}.
         */
        LONG(BigDecimal.valueOf(Long.MIN_VALUE), BigDecimal.valueOf(Long.MAX_VALUE)),

        /**
         * {@code float} and {@link Float}; its range is that of the largest finite {@code float}, written as the
         * shortest decimal that reads back as it.
         */
        FLOAT(BigDecimal.valueOf(-(double) Float.MAX_VALUE), BigDecimal.valueOf((double) Float.MAX_VALUE)),

        /**
         * {@code double} and {@link Double}; its range is that of the largest finite {@code double}, written as the
         * shortest decimal that reads back as it.
         */
        DOUBLE(BigDecimal.valueOf(-Double.MAX_VALUE), BigDecimal.valueOf(Double.MAX_VALUE)),

        /**
         * {@link String}.
         */
        STRING(null, null);

        /**
         * The smallest value of the type, or {@code null} if the type is not bounded below.
         */
        @Nullable
        private final BigDecimal min;

        /**
         * The largest value of the type, or {@code null} if the type is not bounded above.
         */
        @Nullable
        private final BigDecimal max;

        /**
         * Creates a kind with its range.
         *
         * @param min the smallest value, or {@code null}
         * @param max the largest value, or {@code null}
         */
        ScalarKind(@Nullable final BigDecimal min, @Nullable final BigDecimal max) {
            this.min = min;
            this.max = max;
        }

        /**
         * Returns the kind of a class.
         *
         * @param type the class
         * @return the kind, or {@code null} if {@code type} is not a scalar type
         */
        @Nullable
        @Contract(pure = true)
        public static ScalarKind of(@NotNull final Class<?> type) {
            if (type == boolean.class || type == Boolean.class) {
                return BOOLEAN;
            }
            if (type == byte.class || type == Byte.class) {
                return BYTE;
            }
            if (type == short.class || type == Short.class) {
                return SHORT;
            }
            if (type == int.class || type == Integer.class) {
                return INT;
            }
            if (type == long.class || type == Long.class) {
                return LONG;
            }
            if (type == float.class || type == Float.class) {
                return FLOAT;
            }
            if (type == double.class || type == Double.class) {
                return DOUBLE;
            }
            return type == String.class ? STRING : null;
        }

        /**
         * Returns whether values of the kind are numbers.
         *
         * @return {@code true} for the six number kinds
         */
        @Contract(pure = true)
        public boolean numeric() {
            return this != BOOLEAN && this != STRING;
        }

        /**
         * Returns whether values of the kind are whole numbers.
         *
         * @return {@code true} for {@code byte}, {@code short}, {@code int} and {@code long}
         */
        @Contract(pure = true)
        public boolean integral() {
            return this == BYTE || this == SHORT || this == INT || this == LONG;
        }

        /**
         * Returns the smallest value of the type.
         *
         * @return the bound, or {@code null} if the type is not bounded below
         */
        @Nullable
        @Contract(pure = true)
        public BigDecimal min() {
            return this.min;
        }

        /**
         * Returns the largest value of the type.
         *
         * @return the bound, or {@code null} if the type is not bounded above
         */
        @Nullable
        @Contract(pure = true)
        public BigDecimal max() {
            return this.max;
        }
    }

    /**
     * A boolean, a number or a string.
     *
     * @param kind the scalar type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Scalar(@NotNull ScalarKind kind) implements Shape {

        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code kind} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Scalar {
            Objects.requireNonNull(kind, "kind");
        }
    }

    /**
     * An enum, written as the name of its constant.
     *
     * @param type  the enum class
     * @param names the constant names in declaration order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record EnumValues(@NotNull Class<?> type, @NotNull @Unmodifiable List<String> names) implements Shape {

        /**
         * Validates the components and copies the names.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public EnumValues {
            Objects.requireNonNull(type, "type");
            names = List.copyOf(names);
        }
    }

    /**
     * A {@code List<T>}.
     *
     * @param element the shape of the elements
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ListOf(@NotNull Shape element) implements Shape {

        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code element} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ListOf {
            Objects.requireNonNull(element, "element");
        }
    }

    /**
     * A {@code Map<String, T>}.
     *
     * @param value the shape of the values
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record MapOf(@NotNull Shape value) implements Shape {

        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public MapOf {
            Objects.requireNonNull(value, "value");
        }
    }

    /**
     * A type with its own {@code public static final Codec CODEC}, and optionally its own
     * {@code public static final JsonNode SCHEMA} that describes what the codec reads.
     *
     * @param type   the class
     * @param codec  the declared codec
     * @param schema the declared schema, or {@code null} if the type declares none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Declared(@NotNull Class<?> type, @NotNull Codec<?> codec, @Nullable JsonNode schema) implements Shape {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code type} or {@code codec} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Declared {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(codec, "codec");
        }
    }
}
