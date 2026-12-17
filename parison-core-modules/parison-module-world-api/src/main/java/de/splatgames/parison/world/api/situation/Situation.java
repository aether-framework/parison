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

package de.splatgames.parison.world.api.situation;

import de.splatgames.parison.world.api.calendar.CalendarKeys;
import de.splatgames.parison.world.api.calendar.DayWindow;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.declaration.VariableValue;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A moment of the game a {@link Condition} is evaluated in: the time of day, the weekday, the period of the year, the
 * flags and variables, and the values modules add, such as the weather.
 *
 * <p>The time control of the editor builds one from what a person picks; a preview of a schedule asks it where a
 * character is. Flags and variables a situation does not name have their start values.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param minute      the minute after midnight of the day the game day starts on, from 0 to 2879
 * @param weekday     the key of the weekday
 * @param period      the key of the period of the year, or empty for a year without periods
 * @param dayOfPeriod the day of the period, from 1; 1 for a year without periods
 * @param flags       the values of flags by their stable id
 * @param variables   the values of variables by their stable id
 * @param inputs      the chosen values of situation inputs by {@code <module id>/<input name>}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Situation(int minute,
                        @NotNull String weekday,
                        @NotNull Optional<String> period,
                        int dayOfPeriod,
                        @NotNull @Unmodifiable Map<String, Boolean> flags,
                        @NotNull @Unmodifiable Map<String, VariableValue> variables,
                        @NotNull @Unmodifiable Map<String, String> inputs) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or a key or value of a map is {@code null}
     * @throws IllegalArgumentException if the minute is out of range, a key is not valid, or the day of the period
     *                                  is below 1
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Situation {
        if (minute < 0 || minute >= 2 * DayWindow.MINUTES_PER_DAY) {
            throw new IllegalArgumentException("A situation's minute is from 0 to 2879, not " + minute);
        }
        requireKey(Objects.requireNonNull(weekday, "weekday"), "weekday");
        Objects.requireNonNull(period, "period").ifPresent(key -> requireKey(key, "period"));
        if (dayOfPeriod < 1) {
            throw new IllegalArgumentException("The day of a period counts from 1, not " + dayOfPeriod);
        }
        flags = copy(flags);
        variables = copy(variables);
        inputs = copy(inputs);
    }

    /**
     * Checks a calendar key.
     *
     * @param key  the key
     * @param what what it names, for the message
     * @throws IllegalArgumentException if the key is not valid
     */
    private static void requireKey(@NotNull final String key, @NotNull final String what) {
        if (!CalendarKeys.isValid(key)) {
            throw new IllegalArgumentException("Not a " + what + " key: \"" + key + "\"");
        }
    }

    /**
     * Copies a map, keeping its order and rejecting {@code null} and empty keys and {@code null} values.
     *
     * @param <V> the value type
     * @param map the map
     * @return the unmodifiable copy
     * @throws NullPointerException     if the map, a key or a value is {@code null}
     * @throws IllegalArgumentException if a key is empty
     */
    @NotNull
    private static <V> Map<String, V> copy(@NotNull final Map<String, V> map) {
        final Map<String, V> copy = new LinkedHashMap<>();
        Objects.requireNonNull(map, "map").forEach((key, value) -> {
            if (Objects.requireNonNull(key, "key").isEmpty()) {
                throw new IllegalArgumentException("A situation's key is not empty");
            }
            copy.put(key, Objects.requireNonNull(value, "value"));
        });
        return Collections.unmodifiableMap(copy);
    }
}
