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
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Where a game day falls in the calendar: its weekday, its period of the year and its day in that period.
 *
 * <p>{@link Calendar#date(long)} computes it. Instances are immutable and thread-safe.
 *
 * @param day         the game day, counted from 0
 * @param weekday     the key of its weekday
 * @param period      the key of its period, or empty for a year without periods
 * @param dayOfPeriod its day in the period, from 1; 1 for a year without periods
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record GameDate(long day, @NotNull String weekday, @NotNull Optional<String> period, int dayOfPeriod) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if {@code weekday} or {@code period} is {@code null}
     * @throws IllegalArgumentException if {@code dayOfPeriod} is less than 1
     */
    @SuppressWarnings("RequireJavadocComplete")
    public GameDate {
        Objects.requireNonNull(weekday, "weekday");
        Objects.requireNonNull(period, "period");
        if (dayOfPeriod < 1) {
            throw new IllegalArgumentException("The day of a period counts from 1, not " + dayOfPeriod);
        }
    }
}
