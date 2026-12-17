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

package de.splatgames.parison.npc.api.schedule.simulate;

import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.npc.api.NpcApi;
import org.jetbrains.annotations.NotNull;

/**
 * The actions the characters module offers for schedules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScheduleActions {

    /**
     * Simulates a game day for the project's characters, a read the browser runs for the who-is-where overlay and the
     * schedule editor's preview. It follows the contract of {@link de.splatgames.parison.npc.api.schedule.Schedules}:
     * the same request on the same project always answers the same.
     */
    @NotNull
    public static final ActionRef<SimulateRequest, SimulateResult> SIMULATE = ActionRef.of(NpcApi.ID, "simulate", 1,
            SimulateRequest.class, SimulateResult.class);

    /**
     * Prevents instantiation; the class only holds constants.
     */
    private ScheduleActions() {
    }
}
