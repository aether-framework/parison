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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CalendarNamesTest {

    @Test
    @DisplayName("the plain calendar's weekdays read in the person's language while they keep their stock names")
    void plainWeekdaysAreShownLocalized() {
        assertThat(Calendar.PLAIN.weekdays().stream().map(day -> CalendarNames.weekday(day, "de")).toList())
                .containsExactly("Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag", "Sonntag");
        assertThat(CalendarNames.weekday(Calendar.PLAIN.weekdays().get(0), "ja")).isEqualTo("月曜日");
        assertThat(CalendarNames.weekday(Calendar.PLAIN.weekdays().get(0), "en")).isEqualTo("Monday");
        assertThat(CalendarNames.weekday(new Weekday("sun", "Sunday"), "de-CH")).isEqualTo("Sonntag");
    }

    @Test
    @DisplayName("stock seasons read localized, months and other periods keep their names")
    void seasons() {
        assertThat(CalendarNames.period(new Period("spring", "Spring", 28), "de")).isEqualTo("Frühling");
        assertThat(CalendarNames.period(new Period("fall", "Fall", 28), "ja")).isEqualTo("秋");
        assertThat(CalendarNames.period(new Period("rain", "Rain", 10), "de")).isEqualTo("Rain");
    }

    @Test
    @DisplayName("a name the author set is never replaced, even an English one under another key")
    void authorNamesStay() {
        assertThat(CalendarNames.weekday(new Weekday("monday", "Moonday"), "de")).isEqualTo("Moonday");
        assertThat(CalendarNames.weekday(new Weekday("monday", "Montag"), "ja")).isEqualTo("Montag");
        assertThat(CalendarNames.weekday(new Weekday("first", "Monday"), "de")).isEqualTo("Monday");
        assertThat(CalendarNames.period(new Period("spring", "Lenz", 28), "de")).isEqualTo("Lenz");
        assertThat(CalendarNames.period(new Period("spring", "spring", 28), "de")).isEqualTo("spring");
    }
}
