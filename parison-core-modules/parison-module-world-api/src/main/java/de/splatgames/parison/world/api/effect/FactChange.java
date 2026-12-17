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

package de.splatgames.parison.world.api.effect;

import de.splatgames.parison.world.api.declaration.VariableValue;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A fact of another module gets a value, or an amount is added to the one it has.
 *
 * <p>Adding to a count stops at zero, as {@link FactKey#count(String, String)} says.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FactChange {

    /**
     * The fact.
     */
    @NotNull
    private final FactKey fact;

    /**
     * Whether the value is set or added.
     */
    @NotNull
    private final Effect.Change change;

    /**
     * The value, or the amount to add.
     */
    @NotNull
    private final VariableValue value;

    /**
     * Creates the change.
     *
     * @param fact   the fact
     * @param change whether the value is set or added
     * @param value  the value, or the amount to add
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if a text is added, or a count gets a value it can never have
     */
    FactChange(@NotNull final FactKey fact, @NotNull final Effect.Change change, @NotNull final VariableValue value) {
        this.fact = Objects.requireNonNull(fact, "fact");
        this.change = Objects.requireNonNull(change, "change");
        this.value = change.checked(value);
        if (fact.counted() && !(value instanceof VariableValue.IntegerValue)) {
            throw new IllegalArgumentException("The count " + fact + " changes by whole numbers, not " + value);
        }
        if (change == Effect.Change.SET) {
            fact.checked(value);
        }
    }

    /**
     * Returns the fact.
     *
     * @return the fact
     */
    @NotNull
    public FactKey fact() {
        return this.fact;
    }

    /**
     * Returns whether the value is set or added.
     *
     * @return whether the value is set or added
     */
    @NotNull
    public Effect.Change change() {
        return this.change;
    }

    /**
     * Returns the value, or the amount to add.
     *
     * @return the value, or the amount to add
     */
    @NotNull
    public VariableValue value() {
        return this.value;
    }

    /**
     * Compares by what changes and how.
     *
     * @param other the other object
     * @return {@code true} if both are the same change
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final FactChange that && this.fact.equals(that.fact)
                && this.change.equals(that.change)
                && this.value.equals(that.value);
    }

    /**
     * Returns the hash code of the change.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.fact, this.change, this.value);
    }

    /**
     * Returns the change for messages.
     *
     * @return what changes and how
     */
    @NotNull
    @Override
    public String toString() {
        return this.fact + " " + this.change + " " + this.value;
    }
}
