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


package de.splatgames.parison.world.agent;

import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.agent.ReadWorldState;
import de.splatgames.parison.world.api.agent.WorldState;
import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.declaration.VariableDeclaration;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.extension.SituationInput;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.api.situation.Situation;
import de.splatgames.parison.world.service.WorldService;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * Reads the world's calendar, its declarations, the situation inputs other modules add, and the situation at the
 * start of a game day.
 *
 * <p>The settings come from the world document the host hands the tool, so a caller who may not read it is refused.
 * The situation is computed by the world service, which knows the inputs of the active modules; without it, by the
 * world's own rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StateReadTool implements ToolProvider<ReadWorldState, WorldState> {

    /**
     * Creates the tool.
     */
    StateReadTool() {
    }

    /**
     * Reads the world.
     *
     * @param call the call
     * @return the world's state
     * @throws ToolFailure if the caller may read no world
     */
    @NotNull
    @Override
    public ToolResult<WorldState> call(@NotNull final ToolCall<ReadWorldState> call) throws ToolFailure {
        final ProjectDocument<WorldSettings> document = WorldAgent.world(call);
        final WorldSettings settings = document.content();
        final World world = call.services().find(WorldApi.WORLD_SERVICE)
                .orElseGet(() -> WorldService.of(settings, Extensions.none()));
        final long day = call.input().day().orElse(0L);
        final Situation situation = world.situation(new GameTime(day, settings.calendar().day().start()));
        final Map<String, String> values = new LinkedHashMap<>();
        for (final FlagDeclaration flag : settings.flags()) {
            values.put(flag.key(), String.valueOf(situation.flags().getOrDefault(flag.id(), flag.start())));
        }
        for (final VariableDeclaration variable : settings.variables()) {
            values.put(variable.key(), text(situation.variables().getOrDefault(variable.id(), variable.start())));
        }
        final Map<String, String> inputs = new LinkedHashMap<>();
        for (final Map.Entry<String, SituationInput> input : world.inputs().entrySet()) {
            inputs.put(input.getKey(), input.getValue().title().text() + ": one of "
                    + String.join(", ", input.getValue().choices().keySet()) + "; "
                    + situation.inputs().getOrDefault(input.getKey(), input.getValue().initial()) + " at the start");
        }
        final JsonNode json = WorldAgent.encode(settings);
        return ToolResult.of(new WorldState(Optional.of(document.id()), json.path("calendar").toString(),
                json.path("flags").toString(), json.path("variables").toString(), day, situation.weekday(),
                situation.period(), values, inputs, TermDocs.of(world.terms())));
    }

    /**
     * Writes a variable value as text.
     *
     * @param value the value
     * @return the text
     */
    @NotNull
    private static String text(@NotNull final VariableValue value) {
        return switch (value) {
            case VariableValue.IntegerValue integer -> Long.toString(integer.value());
            case VariableValue.DecimalValue decimal -> Double.toString(decimal.value());
            case VariableValue.TextValue text -> text.value();
        };
    }
}
