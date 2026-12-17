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

package de.splatgames.parison.world.api.calendar;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A season or a month of the game's year, with its length in days.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key  the key conditions and exports name the period by, valid by {@link CalendarKeys#isValid(String)}
 * @param name the name people read, such as {@code Spring}; not blank
 * @param days the period's length in game days, at least 1
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Calendar#periods()
 */
public record Period(@NotNull String key, @NotNull String name, int days) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the key is not valid, the name is blank or the period has no day
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Period {
        CalendarKeys.require(Objects.requireNonNull(key, "key"), "period");
        if (Objects.requireNonNull(name, "name").isBlank()) {
            throw new IllegalArgumentException("A period has a name");
        }
        if (days < 1) {
            throw new IllegalArgumentException("A period has at least one day, not " + days);
        }
    }
}
