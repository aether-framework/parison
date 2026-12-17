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

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A project's game calendar: when a game day starts and ends, the days of its week, and the seasons or months of its
 * year.
 *
 * <p>The default is {@link #PLAIN}: a day from 00:00 to 24:00, a week from Monday to Sunday, and a year without
 * periods. A game that has seasons lists them in {@link #periods()}; a module can offer a whole calendar as a preset.
 *
 * <p>The clock rate says how many real seconds one game minute lasts in the game, so a simulation of the world, such
 * as a character walking from one stop to the next, takes as long as it does in the game. A calendar that states no
 * rate runs at {@link #DEFAULT_SECONDS_PER_MINUTE}; {@link #secondsPerGameMinute()} answers either way:
 * {@snippet lang=java :
 * Calendar engine = new Calendar(DayWindow.WHOLE_DAY, Calendar.PLAIN.weekdays(), PeriodKind.SEASONS, List.of(),
 *         Optional.of(1.0));
 * double seconds = engine.secondsPerGameMinute(); // 1.0
 * }
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param day        the part of a day the game runs through
 * @param weekdays   the days of the week in order, at least one, with distinct keys
 * @param periodKind whether the periods are seasons or months
 * @param periods    the periods of the year in order, with distinct keys; empty for a year without periods
 * @param secondsPerMinute the real seconds one game minute lasts, positive and at most
 *                   {@link #MAX_SECONDS_PER_MINUTE}; empty for {@link #DEFAULT_SECONDS_PER_MINUTE}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Calendar(@NotNull DayWindow day,
                       @NotNull @Unmodifiable List<Weekday> weekdays,
                       @NotNull PeriodKind periodKind,
                       @NotNull @Unmodifiable List<Period> periods,
                       @NotNull Optional<Double> secondsPerMinute) {

    /**
     * The real seconds a game minute lasts when a calendar states no rate: 0.7, so a game day of 24 hours passes in
     * a little under 17 real minutes.
     */
    public static final double DEFAULT_SECONDS_PER_MINUTE = 0.7;

    /**
     * The longest a game minute may last, in real seconds: a real minute, for a game that runs in real time.
     */
    public static final double MAX_SECONDS_PER_MINUTE = 60.0;

    /**
     * The plain calendar: 00:00 to 24:00, Monday to Sunday, no seasons.
     */
    @NotNull
    public static final Calendar PLAIN = new Calendar(DayWindow.WHOLE_DAY, List.of(
            new Weekday("monday", "Monday"),
            new Weekday("tuesday", "Tuesday"),
            new Weekday("wednesday", "Wednesday"),
            new Weekday("thursday", "Thursday"),
            new Weekday("friday", "Friday"),
            new Weekday("saturday", "Saturday"),
            new Weekday("sunday", "Sunday")), PeriodKind.SEASONS, List.of());

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or an element of one is {@code null}
     * @throws IllegalArgumentException if there is no weekday, two weekdays or two periods share a key, or the clock
     *                                  rate is not a finite number above 0 and at most
     *                                  {@link #MAX_SECONDS_PER_MINUTE}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Calendar {
        Objects.requireNonNull(day, "day");
        weekdays = List.copyOf(weekdays);
        Objects.requireNonNull(periodKind, "periodKind");
        periods = List.copyOf(periods);
        Objects.requireNonNull(secondsPerMinute, "secondsPerMinute");
        if (secondsPerMinute.isPresent()) {
            final double rate = secondsPerMinute.get();
            if (!Double.isFinite(rate) || rate <= 0.0 || rate > MAX_SECONDS_PER_MINUTE) {
                throw new IllegalArgumentException("A game minute lasts more than 0 and at most "
                        + MAX_SECONDS_PER_MINUTE + " real seconds, unlike " + rate);
            }
        }
        if (weekdays.isEmpty()) {
            throw new IllegalArgumentException("A week has at least one day");
        }
        CalendarKeys.requireDistinct(weekdays, Weekday::key, "weekdays");
        CalendarKeys.requireDistinct(periods, Period::key, "periods");
    }

    /**
     * Creates a calendar that states no clock rate and so runs at {@link #DEFAULT_SECONDS_PER_MINUTE}.
     *
     * @param day        the part of a day the game runs through
     * @param weekdays   the days of the week in order, at least one, with distinct keys
     * @param periodKind whether the periods are seasons or months
     * @param periods    the periods of the year in order, with distinct keys; empty for a year without periods
     * @throws NullPointerException     if an argument or an element of one is {@code null}
     * @throws IllegalArgumentException if there is no weekday, or two weekdays or two periods share a key
     * @since 0.1.0
     */
    public Calendar(@NotNull final DayWindow day,
                    @NotNull final List<Weekday> weekdays,
                    @NotNull final PeriodKind periodKind,
                    @NotNull final List<Period> periods) {
        this(day, weekdays, periodKind, periods, Optional.empty());
    }

    /**
     * Returns how many real seconds one game minute lasts: the stated rate, or {@link #DEFAULT_SECONDS_PER_MINUTE}.
     *
     * @return the real seconds of a game minute, above 0
     * @since 0.1.0
     */
    public double secondsPerGameMinute() {
        return this.secondsPerMinute.orElse(DEFAULT_SECONDS_PER_MINUTE);
    }

    /**
     * Returns the days of a year: the sum of the periods' days, or 0 for a year without periods.
     *
     * @return the days of a year
     */
    public int daysPerYear() {
        return this.periods.stream().mapToInt(Period::days).sum();
    }

    /**
     * Returns where a game day falls: the week repeats from the first weekday on day 0, the year from the first day
     * of the first period.
     *
     * @param day the game day, counted from 0; earlier days count backwards through the week and the year
     * @return the date
     */
    @NotNull
    public GameDate date(final long day) {
        final String weekday = this.weekdays.get((int) Math.floorMod(day, (long) this.weekdays.size())).key();
        if (this.periods.isEmpty()) {
            return new GameDate(day, weekday, Optional.empty(), 1);
        }
        long rest = Math.floorMod(day, this.periods.stream().mapToLong(Period::days).sum());
        for (final Period period : this.periods) {
            if (rest < period.days()) {
                return new GameDate(day, weekday, Optional.of(period.key()), (int) rest + 1);
            }
            rest -= period.days();
        }
        throw new IllegalStateException("A day of the year lies in one of its periods");
    }
}
