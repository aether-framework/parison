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
package de.splatgames.parison.glazz2d.calendar;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.world.api.calendar.DayWindow;
import de.splatgames.parison.world.api.calendar.GameDate;
import de.splatgames.parison.world.api.extension.CalendarPreset;
import de.splatgames.parison.world.api.settings.VariantSource;
import de.splatgames.parison.world.api.settings.WorldSettings;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the Glazz2D calendar preset: its stored form, its dates and its variant bindings.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class Glazz2dCalendarTest {

    @Test
    @DisplayName("the preset is written exactly as the golden file and reads back equal")
    void golden() throws IOException {
        final Codec<CalendarPreset> codec = RecordCodecs.derive(CalendarPreset.class);
        final JsonMapper mapper = JsonMapper.builder().build();
        final JsonNode stored;
        try (InputStream in = Objects.requireNonNull(Glazz2dCalendarTest.class.getResourceAsStream(
                "/golden/glazz2d-calendar-preset.json"), "golden")) {
            stored = mapper.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }

        final JsonNode written = codec.encodeStart(JsonNodeOps.INSTANCE, Glazz2dCalendar.PRESET).result()
                .orElseThrow();

        assertThat(mapper.readTree(written.toString())).isEqualTo(stored);
        assertThat(codec.parse(JsonNodeOps.INSTANCE, stored).result()).contains(Glazz2dCalendar.PRESET);
    }

    @Test
    @DisplayName("a world set to the preset stores its calendar and bindings and reads them back unchanged")
    void worldSettingsRoundTrip() {
        final Codec<WorldSettings> codec = RecordCodecs.derive(WorldSettings.class);
        final WorldSettings settings = new WorldSettings(Glazz2dCalendar.CALENDAR, List.of(), List.of(),
                Glazz2dCalendar.BINDINGS);

        final JsonNode stored = codec.encodeStart(JsonNodeOps.INSTANCE, settings).result().orElseThrow();

        assertThat(codec.parse(JsonNodeOps.INSTANCE, stored).result()).contains(settings);
    }

    @Test
    @DisplayName("the day runs from 05:00 to 29:00 and the year has four seasons of 28 days")
    void dayAndYear() {
        assertThat(Glazz2dCalendar.CALENDAR.day()).isEqualTo(new DayWindow(5 * 60, 29 * 60));
        assertThat(Glazz2dCalendar.CALENDAR.daysPerYear()).isEqualTo(112);
        assertThat(Glazz2dCalendar.CALENDAR.periods()).extracting(period -> period.key())
                .containsExactly("spring", "summer", "fall", "winter");
        assertThat(Glazz2dCalendar.CALENDAR.weekdays()).extracting(weekday -> weekday.key())
                .containsExactly("mon", "tue", "wed", "thu", "fri", "sat", "sun");
    }

    @Test
    @DisplayName("day 28 is the first of summer and day 112 the first spring day of the next year")
    void dates() {
        final GameDate first = Glazz2dCalendar.CALENDAR.date(0);
        final GameDate lastOfSpring = Glazz2dCalendar.CALENDAR.date(27);
        final GameDate summer = Glazz2dCalendar.CALENDAR.date(28);
        final GameDate nextYear = Glazz2dCalendar.CALENDAR.date(112);

        assertThat(first.period()).contains("spring");
        assertThat(first.weekday()).isEqualTo("mon");
        assertThat(lastOfSpring.period()).contains("spring");
        assertThat(summer.period()).contains("summer");
        assertThat(summer.dayOfPeriod()).isEqualTo(first.dayOfPeriod());
        assertThat(nextYear.period()).contains("spring");
        assertThat(nextYear.dayOfPeriod()).isEqualTo(first.dayOfPeriod());
    }

    @Test
    @DisplayName("the season dimension follows the period and the weather dimension the weather input")
    void bindings() {
        assertThat(Glazz2dCalendar.BINDINGS).hasSize(2);
        assertThat(Glazz2dCalendar.BINDINGS.get(0).dimension()).isEqualTo(Glazz2dCalendar.SEASON_DIMENSION);
        assertThat(Glazz2dCalendar.BINDINGS.get(0).source()).isEqualTo(VariantSource.PERIOD);
        assertThat(Glazz2dCalendar.BINDINGS.get(1).dimension()).isEqualTo(Glazz2dCalendar.WEATHER_DIMENSION);
        assertThat(Glazz2dCalendar.BINDINGS.get(1).source()).isEqualTo(VariantSource.INPUT);
        assertThat(Glazz2dCalendar.BINDINGS.get(1).name()).isEqualTo(Optional.of(WeatherTerm.INPUT_ID));
    }

    @Test
    @DisplayName("the preset brings the bindings and the engine's clock of one second per game minute")
    void presetBringsBindingsAndClock() {
        assertThat(Glazz2dCalendar.PRESET.bindings()).isEqualTo(Glazz2dCalendar.BINDINGS);
        assertThat(Glazz2dCalendar.PRESET.calendar().secondsPerGameMinute())
                .isEqualTo(Glazz2dCalendar.SECONDS_PER_GAME_MINUTE);
        assertThat(Glazz2dCalendar.CALENDAR.secondsPerMinute()).contains(Glazz2dCalendar.SECONDS_PER_GAME_MINUTE);
    }
}
