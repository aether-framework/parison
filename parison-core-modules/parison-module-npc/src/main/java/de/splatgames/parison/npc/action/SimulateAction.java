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

package de.splatgames.parison.npc.action;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionProvider;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.schedule.day.ScheduleDay;
import de.splatgames.parison.npc.api.schedule.simulate.ScheduleActions;
import de.splatgames.parison.npc.api.schedule.simulate.SimulateRequest;
import de.splatgames.parison.npc.api.schedule.simulate.SimulateResult;
import de.splatgames.parison.npc.api.schedule.simulate.SimulatedDay;
import de.splatgames.parison.npc.schedule.ScheduleService;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.calendar.DayWindow;
import de.splatgames.parison.world.api.calendar.GameTime;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Simulates a game day for the project's characters: {@link ScheduleActions#SIMULATE}.
 *
 * <p>The world and the maps come from the services of the call; without either the action fails, since no day can
 * be decided without the calendar and no way found without the maps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SimulateAction implements ActionProvider<SimulateRequest, SimulateResult> {

    /**
     * Creates the action.
     */
    public SimulateAction() {
        // Stateless.
    }

    /**
     * Declares the action on the characters module.
     *
     * @param module the module being declared
     */
    public static void define(@NotNull final ModuleSpec module) {
        module.action(ScheduleActions.SIMULATE, new SimulateAction())
                .title("Simulate a day")
                .intent(ToolIntent.READ)
                .documents(NpcApi.CHARACTER, NpcApi.ARCHETYPE);
    }

    /**
     * Simulates the request's day.
     *
     * @param call the call with the request
     * @return the characters' days
     * @throws ActionFailure if the world or the maps are not available, or the request names something that is not a
     *                       character
     */
    @NotNull
    @Override
    public SimulateResult run(@NotNull final ActionCall<SimulateRequest> call) throws ActionFailure {
        final SimulateRequest request = call.input();
        final Optional<World> world = call.services().find(WorldApi.WORLD_SERVICE);
        final Optional<Maps> maps = call.services().find(MapApi.MAPS);
        if (world.isEmpty() || maps.isEmpty()) {
            throw new ActionFailure("Simulating a day needs the world and the maps modules");
        }
        final ScheduleService schedules = ScheduleService.of(call.documents(), world.get(), maps.get());
        final List<String> known = schedules.characters();
        for (final String id : request.characters()) {
            if (!known.contains(id)) {
                throw new ActionFailure("A character you asked about is not in this project (any more). Reload the "
                        + "page and pick the character again.");
            }
        }
        final List<ScheduleDay> days = schedules.days(request.characters().isEmpty() ? known
                : request.characters(), request.day(), request.assumptions());
        final int start = world.get().settings().calendar().day().start();
        return new SimulateResult(request.day(), start, start + DayWindow.MINUTES_PER_DAY,
                world.get().variantValues(request.assumptions().over(world.get().situation(
                        new GameTime(request.day(), start)))).values(),
                days.stream().map(SimulatedDay::of).toList());
    }
}
