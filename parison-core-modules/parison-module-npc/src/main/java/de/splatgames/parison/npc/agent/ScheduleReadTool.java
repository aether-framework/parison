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


package de.splatgames.parison.npc.agent;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.agent.ReadSchedule;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.schedule.day.ScheduleDay;
import de.splatgames.parison.npc.api.schedule.simulate.SimulateRequest;
import de.splatgames.parison.npc.api.schedule.simulate.SimulateResult;
import de.splatgames.parison.npc.api.schedule.simulate.SimulatedDay;
import de.splatgames.parison.npc.schedule.ScheduleService;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.calendar.DayWindow;
import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.declaration.VariableDeclaration;
import de.splatgames.parison.world.api.declaration.VariableValue;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Simulates one game day of characters, as the day simulation of the character editor does.
 *
 * <p>Only characters the caller may read are simulated or named: an id of a character the caller does not see is
 * refused as unknown, and the schedules read only the documents the host hands the tool.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScheduleReadTool implements ToolProvider<ReadSchedule, SimulateResult> {

    /**
     * Creates the tool.
     */
    ScheduleReadTool() {
    }

    /**
     * Simulates the day.
     *
     * @param call the call
     * @return every character's day
     * @throws ToolFailure if a character is unknown, a variable value does not fit its type, or the world or the maps
     *                     module is missing
     */
    @NotNull
    @Override
    public ToolResult<SimulateResult> call(@NotNull final ToolCall<ReadSchedule> call) throws ToolFailure {
        final ReadSchedule input = call.input();
        final List<String> known = new ArrayList<>();
        for (final ProjectDocument<CharacterContent> character : call.documents().documents(NpcApi.CHARACTER)) {
            known.add(character.id());
        }
        for (final String id : input.characters()) {
            if (!known.contains(id)) {
                throw new ToolFailure("There is no character " + id + " you may read; list them with "
                        + "npc__characters_read");
            }
        }
        final Optional<World> world = call.services().find(WorldApi.WORLD_SERVICE);
        final Optional<Maps> maps = call.services().find(MapApi.MAPS);
        if (world.isEmpty() || maps.isEmpty()) {
            throw new ToolFailure("Simulating a day needs the World and the Maps modules");
        }
        final SimulateRequest request;
        try {
            request = new SimulateRequest(input.day(), input.flags(), variables(world.get(), input.variables()),
                    input.inputs(), input.characters());
        } catch (final IllegalArgumentException invalid) {
            throw new ToolFailure(String.valueOf(invalid.getMessage()));
        }
        final ScheduleService schedules = ScheduleService.of(call.documents(), world.get(), maps.get());
        final List<String> simulated = request.characters().isEmpty() ? schedules.characters()
                : request.characters();
        final List<ScheduleDay> days = schedules.days(simulated, request.day(), request.assumptions());
        final int start = world.get().settings().calendar().day().start();
        return ToolResult.of(new SimulateResult(request.day(), start, start + DayWindow.MINUTES_PER_DAY,
                world.get().variantValues(request.assumptions().over(world.get().situation(
                        new GameTime(request.day(), start)))).values(),
                days.stream().map(SimulatedDay::of).toList()));
    }

    /**
     * Reads the variable values the agent wrote as text, by the type each variable is declared with.
     *
     * @param world  the world
     * @param values the values as text by variable id
     * @return the values
     * @throws ToolFailure if a variable is not declared or a value does not fit its type
     */
    @NotNull
    private static Map<String, VariableValue> variables(@NotNull final World world,
                                                        @NotNull final Map<String, String> values)
            throws ToolFailure {
        final Map<String, VariableValue> read = new LinkedHashMap<>();
        for (final Map.Entry<String, String> value : values.entrySet()) {
            final VariableDeclaration declared = world.settings().variable(value.getKey()).orElseThrow(
                    () -> new ToolFailure("There is no variable " + value.getKey() + "; world__state_read lists "
                            + "them"));
            try {
                read.put(value.getKey(), switch (declared.type()) {
                    case INTEGER -> new VariableValue.IntegerValue(Long.parseLong(value.getValue().strip()));
                    case DECIMAL -> new VariableValue.DecimalValue(Double.parseDouble(value.getValue().strip()));
                    case TEXT -> new VariableValue.TextValue(value.getValue());
                });
            } catch (final IllegalArgumentException invalid) {
                throw new ToolFailure("The variable " + declared.key() + " holds " + declared.type().name()
                        .toLowerCase(Locale.ROOT) + " values, not \"" + value.getValue() + "\"");
            }
        }
        return read;
    }
}
