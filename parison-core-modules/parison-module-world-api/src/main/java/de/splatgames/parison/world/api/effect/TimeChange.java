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

import de.splatgames.parison.world.api.calendar.DayWindow;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The clock shows another time of the same game day.
 *
 * <p>The day stays, so the weekday and the period of the year stay known without a calendar.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TimeChange {

    /**
     * The minute after midnight of the day the game day starts on, from 0 to 2879.
     */
    private final int minute;

    /**
     * Creates the change.
     *
     * @param minute the minute after midnight of the day the game day starts on, from 0 to 2879
     * @throws IllegalArgumentException if the minute is out of range
     */
    TimeChange(final int minute) {
        if (minute < 0 || minute >= 2 * DayWindow.MINUTES_PER_DAY) {
            throw new IllegalArgumentException("A time of a game day is from 0 to 2879 minutes, not " + minute);
        }
        this.minute = minute;
    }

    /**
     * Returns the minute after midnight of the day the game day starts on, from 0 to 2879.
     *
     * @return the minute after midnight of the day the game day starts on, from 0 to 2879
     */
    public int minute() {
        return this.minute;
    }

    /**
     * Compares by what changes and how.
     *
     * @param other the other object
     * @return {@code true} if both are the same change
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final TimeChange that && this.minute == that.minute;
    }

    /**
     * Returns the hash code of the change.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.minute);
    }

    /**
     * Returns the change for messages.
     *
     * @return what changes and how
     */
    @NotNull
    @Override
    public String toString() {
        return "minute " + this.minute;
    }
}
