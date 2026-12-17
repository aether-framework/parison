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

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.npc.api.Attendance;
import de.splatgames.parison.npc.api.Whereabout;
import de.splatgames.parison.npc.api.Whereabouts;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.schedule.NoPlanOutcome;
import de.splatgames.parison.npc.api.schedule.day.Assumptions;
import de.splatgames.parison.npc.api.schedule.day.MissReason;
import de.splatgames.parison.npc.api.schedule.day.NoPlanReason;
import de.splatgames.parison.npc.api.schedule.day.PlanChoice;
import de.splatgames.parison.npc.api.schedule.day.Presence;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.calendar.GameTime;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The {@link Whereabouts} service for one call: it asks the simulated schedules and says why a character has no
 * position.
 *
 * <p>Both questions are answered by {@link #answer}, so they cannot disagree.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WhereaboutsService implements Whereabouts {

    /**
     * The simulated schedules.
     */
    @NotNull
    private final ScheduleService schedules;

    /**
     * The maps the characters walk.
     */
    @NotNull
    private final Maps maps;

    /**
     * Creates the service.
     *
     * @param schedules the project's schedules
     * @param maps      the maps the schedules were made with
     * @throws NullPointerException if an argument is {@code null}
     */
    WhereaboutsService(@NotNull final ScheduleService schedules, @NotNull final Maps maps) {
        this.schedules = Objects.requireNonNull(schedules, "schedules");
        this.maps = Objects.requireNonNull(maps, "maps");
    }

    /**
     * Opens the service for a call; the module declares this as the service's provider.
     *
     * @param call the call
     * @return the service
     * @throws NullPointerException             if {@code call} is {@code null}
     * @throws java.util.NoSuchElementException if the world or the maps, which the module requires, do not answer;
     *                                          the caller then gets no service
     */
    @NotNull
    public static Whereabouts open(@NotNull final ServiceCall call) {
        Objects.requireNonNull(call, "call");
        final World world = call.services().find(WorldApi.WORLD_SERVICE).orElseThrow();
        final Maps maps = call.services().find(MapApi.MAPS).orElseThrow();
        return new WhereaboutsService(ScheduleService.of(call.documents(), world, maps), maps);
    }

    /**
     * Returns where a character is at a moment, or why that is not known.
     *
     * @param character   the character
     * @param time        the moment
     * @param assumptions what differs from the world's start values
     * @return the answer
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Whereabout at(@NotNull final CharacterRef character, @NotNull final GameTime time,
                         @NotNull final Assumptions assumptions) {
        Objects.requireNonNull(character, "character");
        final ScheduleService.Moment moment = this.schedules.moment(time);
        return this.schedules.simulate(List.of(character.character().id()), moment.day(), assumptions).stream()
                .findFirst()
                .map(simulated -> answer(simulated, moment.minute()))
                .orElseGet(() -> new Whereabout.Nowhere(Whereabout.Reason.CHARACTER_MISSING, List.of()));
    }

    /**
     * Returns who is on a map at a moment, and whose position is not known.
     *
     * @param map         the map
     * @param time        the moment
     * @param assumptions what differs from the world's start values
     * @return the attendance
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Attendance on(@NotNull final DocumentRef map, @NotNull final GameTime time,
                         @NotNull final Assumptions assumptions) {
        final Attendance.Builder attendance = Attendance.builder()
                .mapFound(this.maps.map(Objects.requireNonNull(map, "map").id()).isPresent());
        final ScheduleService.Moment moment = this.schedules.moment(time);
        for (final ScheduleService.Simulated simulated
                : this.schedules.simulate(this.schedules.characters(), moment.day(), assumptions)) {
            final CharacterRef character = simulated.day().character();
            switch (answer(simulated, moment.minute())) {
                case Whereabout.Here here when here.position().map().equals(map) ->
                        attendance.present(new Presence(character, here.position()));
                case Whereabout.Here ignored -> {
                    // On another map.
                }
                case Whereabout.Nowhere nowhere -> attendance.unknown(character, nowhere);
            }
        }
        return attendance.build();
    }

    /**
     * Returns where a simulated day has its character at a minute, or why nowhere.
     *
     * @param simulated the day
     * @param minute    the minute on the day's axis
     * @return the answer
     */
    @NotNull
    private static Whereabout answer(@NotNull final ScheduleService.Simulated simulated, final int minute) {
        if (simulated.guessed()) {
            return new Whereabout.Nowhere(Whereabout.Reason.NOT_READABLE, List.of());
        }
        return simulated.day().positionAt(minute).<Whereabout>map(Whereabout.Here::new)
                .orElseGet(() -> new Whereabout.Nowhere(reason(simulated), simulated.day().misses()));
    }

    /**
     * Returns why a day keeps its character out of the world.
     *
     * @param simulated a day without spans
     * @return the reason
     */
    @NotNull
    private static Whereabout.Reason reason(@NotNull final ScheduleService.Simulated simulated) {
        final PlanChoice choice = simulated.day().choice();
        if (choice instanceof final PlanChoice.NoPlan none && none.outcome() == NoPlanOutcome.ABSENT) {
            return Whereabout.Reason.NO_PLAN;
        }
        if (simulated.homeLost() || simulated.day().misses().stream().anyMatch(miss ->
                miss.reason() == MissReason.PLACE_MISSING || miss.reason() == MissReason.NOT_A_PLACE)) {
            return Whereabout.Reason.PLACE_MISSING;
        }
        return choice instanceof final PlanChoice.NoPlan none && none.reason() == NoPlanReason.NO_PLAN_SET
                ? Whereabout.Reason.NO_PLAN_SET : Whereabout.Reason.NO_HOME;
    }
}
