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

package de.splatgames.parison.npc.schedule.explain;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionProvider;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.WorldApi;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Explains why a character follows the plan it follows on a game day: {@link #EXPLAIN}.
 *
 * <p>The world and the maps come from the services of the call; without either the action fails, since no day can
 * be decided without the calendar and no way found without the maps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExplainAction implements ActionProvider<ExplainRequest, ExplainResult> {

    /**
     * Explains a character's day, a read the schedule editor runs for its "why this plan today" view. The same
     * request on the same project always answers the same.
     */
    @NotNull
    public static final ActionRef<ExplainRequest, ExplainResult> EXPLAIN = ActionRef.of(NpcApi.ID, "explain", 1,
            ExplainRequest.class, ExplainResult.class);

    /**
     * Creates the action.
     */
    public ExplainAction() {
        // Stateless.
    }

    /**
     * Declares the action on the characters module.
     *
     * @param module the module being declared
     */
    public static void define(@NotNull final ModuleSpec module) {
        module.action(EXPLAIN, new ExplainAction())
                .title("Explain a character's day")
                .intent(ToolIntent.READ)
                .documents(NpcApi.CHARACTER, NpcApi.ARCHETYPE);
    }

    /**
     * Explains the request's day.
     *
     * @param call the call with the request
     * @return the explanation as lines
     * @throws ActionFailure if the world or the maps are not available, or the request names something that is not a
     *                       character
     */
    @NotNull
    @Override
    public ExplainResult run(@NotNull final ActionCall<ExplainRequest> call) throws ActionFailure {
        final ExplainRequest request = call.input();
        final Optional<World> world = call.services().find(WorldApi.WORLD_SERVICE);
        final Optional<Maps> maps = call.services().find(MapApi.MAPS);
        if (world.isEmpty() || maps.isEmpty()) {
            throw new ActionFailure("Explaining a day needs the world and the maps modules");
        }
        final String invalid = "The character you asked about is not in this project (any more). Reload the page "
                + "and pick the character again.";
        final Optional<ExplainStep> step = ScheduleExplainer.of(call.documents(), world.get(), maps.get())
                .explain(request.character(), request.day(), request.assumptions());
        return ExplainResult.of(step.orElseThrow(() -> new ActionFailure(invalid)), request.language());
    }
}
