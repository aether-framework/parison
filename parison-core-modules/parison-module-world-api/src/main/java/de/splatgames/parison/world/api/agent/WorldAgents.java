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


package de.splatgames.parison.world.api.agent;

import de.splatgames.parison.module.api.tool.ToolRef;
import de.splatgames.parison.world.api.WorldApi;
import org.jetbrains.annotations.NotNull;

/**
 * What the World module offers agents: reading the world's state and changing its flag and variable declarations.
 *
 * <p>{@link #STATE_READ} returns the calendar, the declared flags and variables, the situation inputs other modules
 * add, and the situation at the start of a game day. {@link #DECLARATIONS_CHANGE} replaces the declared flags or
 * variables; it names the declarations it replaces exactly as read, so it never lands on declarations the agent did
 * not see. Whether a change is stored at once or waits as a suggestion is decided by Parison, by the connection's mode
 * and the project's policy. The class only holds constants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WorldAgents {

    /**
     * Reads the calendar, the declarations and the situation at the start of a day, {@code core.world.state_read}.
     */
    @NotNull
    public static final ToolRef<ReadWorldState, WorldState> STATE_READ =
            ToolRef.of(WorldApi.ID, "state_read", 1, ReadWorldState.class, WorldState.class);

    /**
     * Replaces the declared flags or variables, {@code core.world.declarations_change}.
     */
    @NotNull
    public static final ToolRef<ChangeDeclarations, ChangedDeclarations> DECLARATIONS_CHANGE =
            ToolRef.of(WorldApi.ID, "declarations_change", 1, ChangeDeclarations.class, ChangedDeclarations.class);

    /**
     * Prevents instantiation; the class only holds constants.
     */
    private WorldAgents() {
    }
}
