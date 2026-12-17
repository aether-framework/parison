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

package de.splatgames.parison.world.api.condition;

import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * How the variable term compares a variable with a value.
 *
 * <p>Numbers compare by value, an integer with a decimal as well. Text compares for equality only: {@link #EQUALS}
 * and {@link #NOT_EQUALS}. In stored conditions a comparison is written in lower case, such as {@code "at-least"}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum Comparison {

    /**
     * The variable equals the value.
     */
    EQUALS("equals"),

    /**
     * The variable differs from the value.
     */
    NOT_EQUALS("not-equals"),

    /**
     * The variable is less than the value.
     */
    LESS("less"),

    /**
     * The variable is at most the value.
     */
    AT_MOST("at-most"),

    /**
     * The variable is greater than the value.
     */
    GREATER("greater"),

    /**
     * The variable is at least the value.
     */
    AT_LEAST("at-least");

    /**
     * The stored name.
     */
    @NotNull
    private final String wire;

    /**
     * Creates a constant.
     *
     * @param wire the stored name
     */
    Comparison(@NotNull final String wire) {
        this.wire = wire;
    }

    /**
     * Returns the name a stored condition uses.
     *
     * @return the stored name
     */
    @NotNull
    @Contract(pure = true)
    public String wire() {
        return this.wire;
    }

    /**
     * Returns whether a comparison result fits: {@code order} is negative, zero or positive as the variable is less
     * than, equal to or greater than the value.
     *
     * @param order the comparison result
     * @return whether it fits
     */
    @Contract(pure = true)
    public boolean test(final int order) {
        return switch (this) {
            case EQUALS -> order == 0;
            case NOT_EQUALS -> order != 0;
            case LESS -> order < 0;
            case AT_MOST -> order <= 0;
            case GREATER -> order > 0;
            case AT_LEAST -> order >= 0;
        };
    }

    /**
     * Returns whether the comparison asks for an order, which text has not.
     *
     * @return whether it is one of less, at most, greater, at least
     */
    @Contract(pure = true)
    public boolean ordered() {
        return this != EQUALS && this != NOT_EQUALS;
    }

    /**
     * Finds a comparison by its stored name.
     *
     * @param wire the stored name
     * @return the comparison, or empty
     * @throws NullPointerException if {@code wire} is {@code null}
     */
    @NotNull
    public static Optional<Comparison> fromWire(@NotNull final String wire) {
        Objects.requireNonNull(wire, "wire");
        for (final Comparison comparison : values()) {
            if (comparison.wire.equals(wire)) {
                return Optional.of(comparison);
            }
        }
        return Optional.empty();
    }
}
