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
 * A day of the game's week.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key  the key conditions and exports name the day by, valid by {@link CalendarKeys#isValid(String)}
 * @param name the name people read, such as {@code Monday}; not blank
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Weekday(@NotNull String key, @NotNull String name) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the key is not valid or the name is blank
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Weekday {
        CalendarKeys.require(Objects.requireNonNull(key, "key"), "weekday");
        if (Objects.requireNonNull(name, "name").isBlank()) {
            throw new IllegalArgumentException("A weekday has a name");
        }
    }
}
