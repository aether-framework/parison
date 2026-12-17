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

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.world.api.calendar.Calendar;
import de.splatgames.parison.world.api.calendar.DayWindow;
import de.splatgames.parison.world.api.calendar.Period;
import de.splatgames.parison.world.api.calendar.PeriodKind;
import de.splatgames.parison.world.api.calendar.Weekday;
import de.splatgames.parison.world.api.extension.CalendarPreset;
import de.splatgames.parison.world.api.settings.VariantBinding;
import de.splatgames.parison.world.api.settings.VariantSource;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The game calendar of a Glazz2D game, offered to the World module as a preset.
 *
 * <p>A Glazz2D game day starts at 05:00 and runs until 05:00 of the next morning, written 29:00: an hour after
 * midnight still belongs to the day before, so a character out at 01:00 is out on the same evening. The week runs
 * from Monday to Sunday under the keys the engine's conditions use ({@code mon} to {@code sun}), and the year has
 * four seasons of 28 days, spring, summer, fall and winter, under the keys the engine's season layers and weather
 * preview use.
 *
 * <p>A project picks the preset in the world settings; nothing here changes a project on its own. The season keys
 * are also the values of the {@value #SEASON_DIMENSION} variant dimension of Glazz2D maps, which is why
 * {@link #BINDINGS} binds that dimension to the season; the preset brings those bindings along.
 *
 * <p>The class holds constants only and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see WeatherTerm
 */
public final class Glazz2dCalendar {

    /**
     * The preset's name; the World module lists it as {@code core.glazz2d/glazz2d}.
     */
    @NotNull
    public static final String PRESET_NAME = "glazz2d";

    /**
     * The days of one season.
     */
    public static final int DAYS_PER_SEASON = 28;

    /**
     * The part of a day the engine runs through: from 05:00 to 29:00, which is 05:00 of the next morning.
     */
    @NotNull
    public static final DayWindow DAY = new DayWindow(5 * 60, 29 * 60);

    /**
     * How many real seconds one game minute lasts in the engine's clock.
     */
    public static final double SECONDS_PER_GAME_MINUTE = 1.0;

    /**
     * The variant dimension of Glazz2D maps that names the season, as the season collision reads it.
     */
    @NotNull
    public static final String SEASON_DIMENSION = "season";

    /**
     * The variant dimension that names the weather.
     */
    @NotNull
    public static final String WEATHER_DIMENSION = "weather";

    /**
     * The calendar: 05:00 to 29:00, Monday to Sunday, four seasons of {@value #DAYS_PER_SEASON} days, and a game
     * minute of {@value #SECONDS_PER_GAME_MINUTE} real second.
     */
    @NotNull
    public static final Calendar CALENDAR = new Calendar(DAY, List.of(
            new Weekday("mon", "Monday"),
            new Weekday("tue", "Tuesday"),
            new Weekday("wed", "Wednesday"),
            new Weekday("thu", "Thursday"),
            new Weekday("fri", "Friday"),
            new Weekday("sat", "Saturday"),
            new Weekday("sun", "Sunday")), PeriodKind.SEASONS, List.of(
            new Period("spring", "Spring", DAYS_PER_SEASON),
            new Period("summer", "Summer", DAYS_PER_SEASON),
            new Period("fall", "Fall", DAYS_PER_SEASON),
            new Period("winter", "Winter", DAYS_PER_SEASON)), Optional.of(SECONDS_PER_GAME_MINUTE));

    /**
     * The variant bindings a Glazz2D project uses: the {@value #SEASON_DIMENSION} dimension follows the season, and
     * the {@value #WEATHER_DIMENSION} dimension follows the weather picked in the time control.
     */
    @NotNull
    @Unmodifiable
    public static final List<VariantBinding> BINDINGS = List.of(
            new VariantBinding(SEASON_DIMENSION, VariantSource.PERIOD, Optional.empty()),
            new VariantBinding(WEATHER_DIMENSION, VariantSource.INPUT, Optional.of(WeatherTerm.INPUT_ID)));

    /**
     * The preset the World module offers in its calendar settings: the {@link #CALENDAR}, with the engine's clock,
     * and the {@link #BINDINGS}, which applying it adds where the project binds the dimension not yet.
     */
    @NotNull
    public static final CalendarPreset PRESET = new CalendarPreset(PRESET_NAME, LocalizedText.of("Glazz2D",
            Map.of("de", "Glazz2D", "ja", "Glazz2D")), CALENDAR, BINDINGS);

    /**
     * Not instantiable.
     */
    private Glazz2dCalendar() {
    }
}
