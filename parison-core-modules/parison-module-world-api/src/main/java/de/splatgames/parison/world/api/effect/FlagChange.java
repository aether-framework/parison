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

import de.splatgames.parison.world.api.declaration.FlagRef;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A flag of the world is switched on or off.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FlagChange {

    /**
     * The flag.
     */
    @NotNull
    private final FlagRef flag;

    /**
     * The value the flag gets.
     */
    private final boolean value;

    /**
     * Creates the change.
     *
     * @param flag  the flag
     * @param value the value the flag gets
     * @throws NullPointerException if an argument is {@code null}
     */
    FlagChange(@NotNull final FlagRef flag, final boolean value) {
        this.flag = Objects.requireNonNull(flag, "flag");
        this.value = value;
    }

    /**
     * Returns the flag.
     *
     * @return the flag
     */
    @NotNull
    public FlagRef flag() {
        return this.flag;
    }

    /**
     * Returns the value the flag gets.
     *
     * @return the value the flag gets
     */
    public boolean value() {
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
        return other instanceof final FlagChange that && this.flag.equals(that.flag)
                && this.value == that.value;
    }

    /**
     * Returns the hash code of the change.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.flag, this.value);
    }

    /**
     * Returns the change for messages.
     *
     * @return what changes and how
     */
    @NotNull
    @Override
    public String toString() {
        return this.flag + " " + this.value;
    }
}
