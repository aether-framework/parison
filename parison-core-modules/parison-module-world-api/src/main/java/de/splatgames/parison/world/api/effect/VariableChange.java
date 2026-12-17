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

import de.splatgames.parison.world.api.declaration.VariableRef;
import de.splatgames.parison.world.api.declaration.VariableValue;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A variable of the world gets a value, or an amount is added to the one it has.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class VariableChange {

    /**
     * The variable.
     */
    @NotNull
    private final VariableRef variable;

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
     * @param variable the variable
     * @param change   whether the value is set or added
     * @param value    the value, or the amount to add
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if a text is added
     */
    VariableChange(@NotNull final VariableRef variable,
                   @NotNull final Effect.Change change,
                   @NotNull final VariableValue value) {
        this.variable = Objects.requireNonNull(variable, "variable");
        this.change = Objects.requireNonNull(change, "change");
        this.value = change.checked(value);
    }

    /**
     * Returns the variable.
     *
     * @return the variable
     */
    @NotNull
    public VariableRef variable() {
        return this.variable;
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
        return other instanceof final VariableChange that && this.variable.equals(that.variable)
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
        return Objects.hash(this.variable, this.change, this.value);
    }

    /**
     * Returns the change for messages.
     *
     * @return what changes and how
     */
    @NotNull
    @Override
    public String toString() {
        return this.variable + " " + this.change + " " + this.value;
    }
}
