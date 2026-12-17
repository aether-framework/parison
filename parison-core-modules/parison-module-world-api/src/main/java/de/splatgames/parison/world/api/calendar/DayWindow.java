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
 * The part of a day the game runs through, in minutes after midnight of the day it starts on.
 *
 * <p>A day may run past midnight: a game whose days run from 05:00 to 29:00 (05:00 of the next morning) has the
 * window {@code 300..1740}. A window is at most one whole day long.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param start the first minute of the game day, from 0 to 1439
 * @param end   the minute the game day ends, after {@code start} and at most one day after it
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DayWindow(int start, int end) {

    /**
     * The minutes of one day.
     */
    public static final int MINUTES_PER_DAY = 24 * 60;

    /**
     * The plain day from 00:00 to 24:00.
     */
    @NotNull
    public static final DayWindow WHOLE_DAY = new DayWindow(0, MINUTES_PER_DAY);

    /**
     * Validates the window.
     *
     * @throws IllegalArgumentException if {@code start} is not a minute of a day, or {@code end} is not after it or
     *                                  more than a day after it
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DayWindow {
        if (start < 0 || start >= MINUTES_PER_DAY) {
            throw new IllegalArgumentException("A game day starts at a minute from 0 to 1439, not at " + start);
        }
        if (end <= start || end - start > MINUTES_PER_DAY) {
            throw new IllegalArgumentException("A game day ends after it starts and within a day, unlike "
                    + start + ".." + end);
        }
    }

    /**
     * Tells whether a minute lies in the window.
     *
     * @param minute the minute after midnight of the day the window starts on
     * @return {@code true} if {@code start <= minute < end}
     */
    @Contract(pure = true)
    public boolean contains(final int minute) {
        return minute >= this.start && minute < this.end;
    }
}
