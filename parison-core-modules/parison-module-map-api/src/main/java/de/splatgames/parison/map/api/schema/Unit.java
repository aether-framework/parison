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

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * The unit of a number field, which the inspector shows beside the value.
 *
 * <p>The unit never changes the stored text: a field in {@link #MILLISECONDS} stores milliseconds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SchemaField#unit()
 */
public enum Unit {

    /**
     * Pixels of the map.
     */
    PIXELS,

    /**
     * Cells of the map's grid.
     */
    CELLS,

    /**
     * Seconds.
     */
    SECONDS,

    /**
     * Milliseconds.
     */
    MILLISECONDS,

    /**
     * Degrees of an angle, clockwise as Tiled rotates.
     */
    DEGREES,

    /**
     * Percent, where 100 is the whole.
     */
    PERCENT;

    /**
     * Returns the name the JSON form of a schema uses for the unit.
     *
     * @return the lower-case name, such as {@code milliseconds}
     */
    @NotNull
    @Contract(pure = true)
    public String jsonName() {
        return this.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Returns the unit of a JSON name.
     *
     * @param name the name, as {@link #jsonName()} returns it
     * @return the unit, or empty if no unit has this name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public static Optional<Unit> ofJsonName(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        for (final Unit unit : values()) {
            if (unit.jsonName().equals(name)) {
                return Optional.of(unit);
            }
        }
        return Optional.empty();
    }
}
