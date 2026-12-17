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

import java.util.Collection;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * The outcome of a condition: it holds, it does not, or it cannot be told.
 *
 * <p>A condition is unknown when a term cannot be decided: no active module provides it, its parameters are broken,
 * or the situation does not say what it asks, such as where a character is. Unknown is never taken for false. The
 * combinations follow three-valued logic: {@link #and(Truth)} is false as soon as one side is false and unknown only
 * when no side is false and one is unknown; {@link #or(Truth)} mirrors it; {@link #not()} keeps unknown unknown.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum Truth {

    /**
     * The condition holds.
     */
    TRUE,

    /**
     * The condition does not hold.
     */
    FALSE,

    /**
     * The condition cannot be decided in this situation.
     */
    UNKNOWN;

    /**
     * Returns the truth of a plain boolean.
     *
     * @param value the boolean
     * @return {@link #TRUE} or {@link #FALSE}
     */
    @NotNull
    @Contract(pure = true)
    public static Truth of(final boolean value) {
        return value ? TRUE : FALSE;
    }

    /**
     * Combines this truth with another as both must hold.
     *
     * @param other the other truth
     * @return false if either is false, otherwise unknown if either is unknown, otherwise true
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public Truth and(@NotNull final Truth other) {
        Objects.requireNonNull(other, "other");
        if (this == FALSE || other == FALSE) {
            return FALSE;
        }
        return this == UNKNOWN || other == UNKNOWN ? UNKNOWN : TRUE;
    }

    /**
     * Combines this truth with another as either may hold.
     *
     * @param other the other truth
     * @return true if either is true, otherwise unknown if either is unknown, otherwise false
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public Truth or(@NotNull final Truth other) {
        Objects.requireNonNull(other, "other");
        if (this == TRUE || other == TRUE) {
            return TRUE;
        }
        return this == UNKNOWN || other == UNKNOWN ? UNKNOWN : FALSE;
    }

    /**
     * Returns the opposite; unknown stays unknown.
     *
     * @return the negation
     */
    @NotNull
    @Contract(pure = true)
    public Truth not() {
        return switch (this) {
            case TRUE -> FALSE;
            case FALSE -> TRUE;
            case UNKNOWN -> UNKNOWN;
        };
    }

    /**
     * Combines truths as all must hold; no truth at all holds.
     *
     * @param truths the truths
     * @return their conjunction
     * @throws NullPointerException if {@code truths} or one of them is {@code null}
     */
    @NotNull
    public static Truth all(@NotNull final Collection<Truth> truths) {
        Truth result = TRUE;
        for (final Truth truth : Objects.requireNonNull(truths, "truths")) {
            result = result.and(truth);
        }
        return result;
    }

    /**
     * Combines truths as one must hold; no truth at all does not hold.
     *
     * @param truths the truths
     * @return their disjunction
     * @throws NullPointerException if {@code truths} or one of them is {@code null}
     */
    @NotNull
    public static Truth any(@NotNull final Collection<Truth> truths) {
        Truth result = FALSE;
        for (final Truth truth : Objects.requireNonNull(truths, "truths")) {
            result = result.or(truth);
        }
        return result;
    }
}
