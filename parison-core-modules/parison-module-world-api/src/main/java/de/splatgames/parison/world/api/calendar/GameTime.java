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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * A moment of the game counted in game days: which game day it belongs to and the minute after midnight of the
 * day that game day starts on.
 *
 * <p>A game day starts at the start of the calendar's {@link DayWindow}. A clock time before that start still belongs
 * to the game day of the evening before: under a day from 05:00 to 29:00, 01:00 of the fifth morning is minute
 * {@code 1500} of the fourth game day, the "25:00" of a game whose nights run past midnight. {@link #of(DayWindow,
 * long, int)} makes that turn; it never loses or adds a minute, so {@link #absoluteMinute()} equals the clock's minute
 * count.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param day    the game day, counted from 0 for the first; earlier moments have negative days
 * @param minute the minute after midnight of the day the game day starts on, from 0 to 2879
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record GameTime(long day, int minute) {

    /**
     * Validates the minute.
     *
     * @throws IllegalArgumentException if {@code minute} is outside 0 to 2879
     */
    @SuppressWarnings("RequireJavadocComplete")
    public GameTime {
        if (minute < 0 || minute >= 2 * DayWindow.MINUTES_PER_DAY) {
            throw new IllegalArgumentException("A game time's minute is from 0 to 2879, not " + minute);
        }
    }

    /**
     * Turns a clock time into the game day it belongs to.
     *
     * <p>A clock minute before the window's start belongs to the game day before, with one day's minutes added;
     * every other minute belongs to the clock's own day.
     *
     * @param window      the calendar's day window
     * @param clockDay    the day on the clock, counted like {@link #day()}
     * @param clockMinute the minute after midnight on the clock, from 0 to 1439
     * @return the game time
     * @throws NullPointerException     if {@code window} is {@code null}
     * @throws IllegalArgumentException if {@code clockMinute} is outside 0 to 1439
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static GameTime of(@NotNull final DayWindow window, final long clockDay, final int clockMinute) {
        if (clockMinute < 0 || clockMinute >= DayWindow.MINUTES_PER_DAY) {
            throw new IllegalArgumentException("A clock minute is from 0 to 1439, not " + clockMinute);
        }
        if (clockMinute < window.start()) {
            return new GameTime(clockDay - 1, clockMinute + DayWindow.MINUTES_PER_DAY);
        }
        return new GameTime(clockDay, clockMinute);
    }

    /**
     * Returns the minute on the clock, after midnight of the clock's day.
     *
     * @return the clock minute, from 0 to 1439
     */
    @Contract(pure = true)
    public int clockMinute() {
        return this.minute % DayWindow.MINUTES_PER_DAY;
    }

    /**
     * Returns the minutes since midnight of the clock's day 0, the same count the clock gives.
     *
     * @return the minutes, negative before day 0
     */
    @Contract(pure = true)
    public long absoluteMinute() {
        return this.day * DayWindow.MINUTES_PER_DAY + this.minute;
    }
}
