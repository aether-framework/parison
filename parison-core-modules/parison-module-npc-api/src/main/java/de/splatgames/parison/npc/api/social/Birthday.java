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

package de.splatgames.parison.npc.api.social;

import de.splatgames.parison.world.api.calendar.CalendarKeys;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A character's birthday: a day of a period of the game's year, such as the 14th of spring.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param period the key of the period, valid by {@link CalendarKeys#isValid(String)}
 * @param day    the day of the period, from 1
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Birthday(@NotNull String period, int day) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if {@code period} is {@code null}
     * @throws IllegalArgumentException if the period key is not valid or the day is below 1
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Birthday {
        if (!CalendarKeys.isValid(Objects.requireNonNull(period, "period"))) {
            throw new IllegalArgumentException("Not a period key: \"" + period + "\"");
        }
        if (day < 1) {
            throw new IllegalArgumentException("The day of a birthday counts from 1, not " + day);
        }
    }
}
