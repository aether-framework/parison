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

package de.splatgames.parison.npc.api.schedule;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.codec.Codecs;
import de.splatgames.parison.npc.api.internal.OneOf;
import de.splatgames.parison.world.api.calendar.DayWindow;
import org.jetbrains.annotations.NotNull;

/**
 * When a character moves on at a stop: it leaves at a time, or it sets out early enough to arrive by a time.
 *
 * <p>Times are minutes after midnight of the day the game day starts on, from 0 to 2879, so a game day that runs past
 * midnight can name 01:00 of the next morning as 1500.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface StopTime permits StopTime.LeaveAt, StopTime.ArriveBy {

    /**
     * The stored form: {@code {"leaveAt": 480}} or {@code {"arriveBy": 540}}, the minute as a whole number.
     *
     * @since 0.1.0
     */
    @NotNull
    Codec<StopTime> CODEC = OneOf.<StopTime>of("A stop's time")
            .or("leaveAt", LeaveAt.class, Codecs.INT.xmap(LeaveAt::new, LeaveAt::minute))
            .or("arriveBy", ArriveBy.class, Codecs.INT.xmap(ArriveBy::new, ArriveBy::minute))
            .build();

    /**
     * Returns the minute the time names.
     *
     * @return the minute, from 0 to 2879
     */
    int minute();

    /**
     * Checks a minute.
     *
     * @param minute the minute
     * @throws IllegalArgumentException if it is out of range
     */
    private static void check(final int minute) {
        if (minute < 0 || minute >= 2 * DayWindow.MINUTES_PER_DAY) {
            throw new IllegalArgumentException("A stop's time is a minute from 0 to 2879, not " + minute);
        }
    }

    /**
     * The character leaves the previous stop at the time.
     *
     * @param minute the minute
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record LeaveAt(int minute) implements StopTime {

        /**
         * Validates the minute.
         *
         * @throws IllegalArgumentException if it is out of range
         */
        @SuppressWarnings("RequireJavadocComplete")
        public LeaveAt {
            StopTime.check(minute);
        }
    }

    /**
     * The character arrives at the stop by the time, setting out as early as the way takes.
     *
     * @param minute the minute
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ArriveBy(int minute) implements StopTime {

        /**
         * Validates the minute.
         *
         * @throws IllegalArgumentException if it is out of range
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ArriveBy {
            StopTime.check(minute);
        }
    }
}
