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

package de.splatgames.parison.npc.schedule;

import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.character.Home;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.calendar.Calendar;
import de.splatgames.parison.world.api.calendar.DayWindow;
import de.splatgames.parison.world.api.calendar.Period;
import de.splatgames.parison.world.api.calendar.PeriodKind;
import de.splatgames.parison.world.api.calendar.Weekday;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.settings.VariantBinding;
import de.splatgames.parison.world.api.settings.VariantSource;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.service.WorldService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.SequencedMap;
import org.jetbrains.annotations.NotNull;

/**
 * Builds the worlds, characters and archetypes the schedule tests simulate.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScheduleFixtures {

    /**
     * The weekday keys of every test calendar.
     */
    static final List<String> WEEKDAYS = List.of("mon", "tue", "wed");

    /**
     * Not instantiable.
     */
    private ScheduleFixtures() {
    }

    /**
     * Returns a stable id from a number.
     *
     * @param number the number
     * @return the id
     */
    @NotNull
    static String id(final long number) {
        return String.format("019a4f6e-8b2c-7d31-9f0e-%012x", number);
    }

    /**
     * Returns a world whose seasons are bound to the season dimension.
     *
     * @param start   the minute the game day starts
     * @param seasons the seasons' keys and lengths in days, in calendar order
     * @param flags   the flags' ids and start values
     * @return the world
     */
    @NotNull
    static World world(final int start, @NotNull final SequencedMap<String, Integer> seasons,
                       @NotNull final SequencedMap<String, Boolean> flags) {
        return world(start, seasons, flags, Optional.empty());
    }

    /**
     * Returns a world whose seasons are bound to the season dimension and whose clock runs at a rate.
     *
     * @param start            the minute the game day starts
     * @param seasons          the seasons' keys and lengths in days, in calendar order
     * @param flags            the flags' ids and start values
     * @param secondsPerMinute the real seconds of a game minute; empty for the default
     * @return the world
     */
    @NotNull
    static World world(final int start, @NotNull final SequencedMap<String, Integer> seasons,
                       @NotNull final SequencedMap<String, Boolean> flags,
                       @NotNull final Optional<Double> secondsPerMinute) {
        final List<Period> periods = new ArrayList<>();
        seasons.forEach((key, days) -> periods.add(new Period(key, key, days)));
        final List<Weekday> weekdays = WEEKDAYS.stream().map(key -> new Weekday(key, key)).toList();
        final Calendar calendar = new Calendar(new DayWindow(start, start + DayWindow.MINUTES_PER_DAY), weekdays,
                PeriodKind.SEASONS, periods, secondsPerMinute);
        final List<FlagDeclaration> declarations = new ArrayList<>();
        int index = 0;
        for (final Map.Entry<String, Boolean> flag : flags.entrySet()) {
            declarations.add(new FlagDeclaration(flag.getKey(), "flag_" + index++, "", flag.getValue()));
        }
        return WorldService.of(new WorldSettings(calendar, declarations, List.of(),
                List.of(new VariantBinding(GridMaps.SEASON, VariantSource.PERIOD, Optional.empty()))),
                Extensions.none());
    }

    /**
     * Returns entries as a map that keeps their order. A world's calendar takes its seasons in the order of its map,
     * so a fixture never hands it a map whose iteration order is unspecified, such as one from {@code Map.of}.
     *
     * @param entries the entries, in order
     * @param <V>     the type of the values
     * @return the map, in the order of the entries
     */
    @NotNull
    @SafeVarargs
    static <V> SequencedMap<String, V> ordered(@NotNull final Map.Entry<String, V>... entries) {
        final SequencedMap<String, V> map = new LinkedHashMap<>();
        for (final Map.Entry<String, V> entry : entries) {
            map.put(entry.getKey(), entry.getValue());
        }
        return map;
    }

    /**
     * Returns character or archetype content with homes, a schedule and a walk speed.
     *
     * @param key       the key
     * @param inherits  the archetype it inherits from, or empty
     * @param homes     the homes, or empty to inherit them
     * @param schedule  the schedule, or empty to inherit it
     * @param walkSpeed the walk speed, or empty
     * @return the content
     */
    @NotNull
    static CharacterContent content(@NotNull final String key, @NotNull final Optional<String> inherits,
                                    @NotNull final Optional<List<Home>> homes,
                                    @NotNull final Optional<Schedule> schedule,
                                    @NotNull final Optional<Double> walkSpeed) {
        final CharacterValues values = new CharacterValues(Optional.empty(), Optional.empty(), Optional.empty(), homes,
                Optional.empty(), Optional.empty(), schedule, Optional.empty(), Optional.empty(), walkSpeed);
        return new CharacterContent(key, List.of(), inherits.map(ArchetypeRef::of), values, List.of(), Map.of(),
                OptionalInt.empty());
    }

    /**
     * Returns a character document.
     *
     * @param id      the document id
     * @param content the content
     * @return the document
     */
    @NotNull
    static ProjectDocument<CharacterContent> character(@NotNull final String id,
                                                       @NotNull final CharacterContent content) {
        return new ProjectDocument<>(NpcApi.CHARACTER, id, content.key(), content);
    }

    /**
     * Returns an archetype document.
     *
     * @param id      the document id
     * @param content the content
     * @return the document
     */
    @NotNull
    static ProjectDocument<CharacterContent> archetype(@NotNull final String id,
                                                       @NotNull final CharacterContent content) {
        return new ProjectDocument<>(NpcApi.ARCHETYPE, id, content.key(), content);
    }
}
