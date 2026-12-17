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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.testing.Seeds;
import java.util.List;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class GameTimeTest {

    private static final DayWindow LATE = new DayWindow(5 * 60, 29 * 60);

    @NotNull
    static LongStream seeds() {
        return Seeds.of(20, LongStream.range(1, 501).toArray());
    }

    @Test
    @DisplayName("01:00 belongs to the previous game day when the day runs from 05:00 to 29:00")
    void earlyMorningBelongsToThePreviousDay() {
        final GameTime time = GameTime.of(LATE, 3, 60);

        assertThat(time).isEqualTo(new GameTime(2, 25 * 60));
        assertThat(GameTime.of(LATE, 3, 5 * 60)).isEqualTo(new GameTime(3, 5 * 60));
        assertThat(GameTime.of(LATE, 3, 5 * 60 - 1)).isEqualTo(new GameTime(2, 29 * 60 - 1));
        assertThat(GameTime.of(DayWindow.WHOLE_DAY, 3, 60)).isEqualTo(new GameTime(3, 60));
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a clock time maps to one game time that keeps the absolute minute and lies from the day's start")
    void clockTimesKeepTheirAbsoluteMinute(final long seed) {
        final Random random = new Random(seed);
        final int start = random.nextInt(DayWindow.MINUTES_PER_DAY);
        final DayWindow window = new DayWindow(start, start + 1 + random.nextInt(DayWindow.MINUTES_PER_DAY));
        for (int round = 0; round < 200; round++) {
            final long clockDay = random.nextInt(2_000_001) - 1_000_000L;
            final int clockMinute = random.nextInt(DayWindow.MINUTES_PER_DAY);

            final GameTime time = GameTime.of(window, clockDay, clockMinute);

            assertThat(time.absoluteMinute()).isEqualTo(clockDay * DayWindow.MINUTES_PER_DAY + clockMinute);
            assertThat(time.minute()).isBetween(window.start(), window.start() + DayWindow.MINUTES_PER_DAY - 1);
            assertThat(time.clockMinute()).isEqualTo(clockMinute);
            assertThat(time.day()).isIn(clockDay, clockDay - 1);
        }
    }

    @Test
    @DisplayName("a game time refuses a minute outside two days")
    void refusesMinutesOutsideTwoDays() {
        assertThatThrownBy(() -> new GameTime(0, -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GameTime(0, 2 * DayWindow.MINUTES_PER_DAY))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("the date of a game day cycles weekdays and walks the periods, before day 0 as well")
    void datesCycle() {
        final Calendar calendar = new Calendar(LATE, List.of(new Weekday("sun", "Sun"), new Weekday("moon", "Moon")),
                PeriodKind.SEASONS, List.of(new Period("spring", "Spring", 3), new Period("summer", "Summer", 2)));

        assertThat(calendar.date(0)).isEqualTo(new GameDate(0, "sun", java.util.Optional.of("spring"), 1));
        assertThat(calendar.date(3)).isEqualTo(new GameDate(3, "moon", java.util.Optional.of("summer"), 1));
        assertThat(calendar.date(4)).isEqualTo(new GameDate(4, "sun", java.util.Optional.of("summer"), 2));
        assertThat(calendar.date(5)).isEqualTo(new GameDate(5, "moon", java.util.Optional.of("spring"), 1));
        assertThat(calendar.date(-1)).isEqualTo(new GameDate(-1, "moon", java.util.Optional.of("summer"), 2));
        assertThat(Calendar.PLAIN.date(-8).period()).isEmpty();
        assertThat(Calendar.PLAIN.date(-8).dayOfPeriod()).isEqualTo(1);
        assertThat(Calendar.PLAIN.date(7).weekday()).isEqualTo(Calendar.PLAIN.date(0).weekday());
    }
}
