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

package de.splatgames.parison.npc.check;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.schedule.explain.ExplainAction;
import de.splatgames.parison.world.api.WorldApi;
import org.jetbrains.annotations.NotNull;

/**
 * Declares the schedule checks and the explanation of a day on the characters module.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScheduleChecks {

    /**
     * Not instantiable.
     */
    private ScheduleChecks() {
    }

    /**
     * Declares the checks and the action.
     *
     * <p>The simulated checks run again when a character, an archetype, the world settings or a map changes; the
     * checks of the schedules as written also when a cast or a rig changes.
     *
     * @param module the module being declared
     */
    public static void define(@NotNull final ModuleSpec module) {
        module.check(new ScheduleCheck(), NpcApi.CHARACTER, NpcApi.ARCHETYPE, WorldApi.WORLD, MapApi.MAP,
                        MapApi.WORLD, MapApi.TILESET)
                .check(new PlanCheck(), NpcApi.CHARACTER, NpcApi.ARCHETYPE, NpcApi.CAST, NpcApi.RIG, WorldApi.WORLD,
                        MapApi.MAP);
        ExplainAction.define(module);
    }
}
