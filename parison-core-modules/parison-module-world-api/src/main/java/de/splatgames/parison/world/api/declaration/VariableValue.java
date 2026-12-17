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

package de.splatgames.parison.world.api.declaration;

import de.splatgames.aether.datafixers.api.codec.Codec;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * A value of a variable, of one of the {@link VariableType}s.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface VariableValue
        permits VariableValue.IntegerValue, VariableValue.DecimalValue, VariableValue.TextValue {

    /**
     * The codec of stored values: {@code {"integer": 3}}, {@code {"decimal": 2.5}} or {@code {"text": "a"}}.
     */
    @NotNull
    Codec<VariableValue> CODEC = new VariableValueJson();

    /**
     * The JSON Schema of the form {@link #CODEC} reads, for tools that send values as JSON.
     */
    @NotNull
    JsonNode SCHEMA = VariableValueJson.schema();


    /**
     * Returns the type of the value.
     *
     * @return the type
     */
    @NotNull
    VariableType type();

    /**
     * A whole number.
     *
     * @param value the number
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record IntegerValue(long value) implements VariableValue {

        /**
         * Returns {@link VariableType#INTEGER}.
         *
         * @return the type
         */
        @NotNull
        @Override
        public VariableType type() {
            return VariableType.INTEGER;
        }
    }

    /**
     * A decimal number.
     *
     * @param value the number, finite
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record DecimalValue(double value) implements VariableValue {

        /**
         * Validates the number.
         *
         * @throws IllegalArgumentException if the number is not finite
         */
        @SuppressWarnings("RequireJavadocComplete")
        public DecimalValue {
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("A decimal value is finite, not " + value);
            }
        }

        /**
         * Returns {@link VariableType#DECIMAL}.
         *
         * @return the type
         */
        @NotNull
        @Override
        public VariableType type() {
            return VariableType.DECIMAL;
        }
    }

    /**
     * A text.
     *
     * @param value the text; may be empty
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record TextValue(@NotNull String value) implements VariableValue {

        /**
         * Validates the text.
         *
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public TextValue {
            Objects.requireNonNull(value, "value");
        }

        /**
         * Returns {@link VariableType#TEXT}.
         *
         * @return the type
         */
        @NotNull
        @Override
        public VariableType type() {
            return VariableType.TEXT;
        }
    }
}
