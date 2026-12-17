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

import de.splatgames.parison.world.api.condition.Condition;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * An input of the situation gets a value, such as the weather of another module.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class InputChange {

    /**
     * The input, as {@code <module id>/<name>}.
     */
    @NotNull
    private final String input;

    /**
     * The value the input gets.
     */
    @NotNull
    private final String value;

    /**
     * Creates the change.
     *
     * @param input the input, as {@code <module id>/<name>}
     * @param value the value the input gets
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the input has another form
     */
    InputChange(@NotNull final String input, @NotNull final String value) {
        if (!Condition.Term.isValidId(Objects.requireNonNull(input, "input"))) {
            throw new IllegalArgumentException("An input is <module id>/<name>, unlike \"" + input + "\"");
        }
        this.input = input;
        this.value = Objects.requireNonNull(value, "value");
    }

    /**
     * Returns the input, as {@code <module id>/<name>}.
     *
     * @return the input, as {@code <module id>/<name>}
     */
    @NotNull
    public String input() {
        return this.input;
    }

    /**
     * Returns the value the input gets.
     *
     * @return the value the input gets
     */
    @NotNull
    public String value() {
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
        return other instanceof final InputChange that && this.input.equals(that.input)
                && this.value.equals(that.value);
    }

    /**
     * Returns the hash code of the change.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.input, this.value);
    }

    /**
     * Returns the change for messages.
     *
     * @return what changes and how
     */
    @NotNull
    @Override
    public String toString() {
        return this.input + " " + this.value;
    }
}
