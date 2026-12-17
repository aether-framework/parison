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


package de.splatgames.parison.npc.api.agent;

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What {@link NpcAgents#SCHEDULE_READ} simulates: a game day, what it assumes beyond the world's start, and for which
 * characters.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param day        the game day, counted from 0
 * @param flags      flag values by flag id that differ from their start values
 * @param variables  variable values by variable id that differ from their start values, as text
 * @param inputs     chosen values by situation input id
 * @param characters the ids of the characters to simulate; empty for every character
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ReadSchedule(
        @ToolField(value = "The game day, counted from 0", min = 0) long day,
        @ToolField("Flag values by flag id that differ from their start values, as world.state_read lists them")
        @NotNull @Unmodifiable Map<String, Boolean> flags,
        @ToolField("Variable values by variable id that differ from their start values, written as text such as 3, "
                + "2.5 or rain") @NotNull @Unmodifiable Map<String, String> variables,
        @ToolField("Chosen values by situation input id, such as core.map/region")
        @NotNull @Unmodifiable Map<String, String> inputs,
        @ToolField(value = "Ids of the characters to simulate; empty for every character", maxItems = 50)
        @NotNull @Unmodifiable List<String> characters) {

    /**
     * Validates the components and copies the collections.
     *
     * @throws NullPointerException     if a component or an element is {@code null}
     * @throws IllegalArgumentException if the day is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ReadSchedule {
        if (day < 0) {
            throw new IllegalArgumentException("day must not be negative: " + day);
        }
        flags = Map.copyOf(flags);
        variables = Map.copyOf(variables);
        inputs = Map.copyOf(inputs);
        characters = List.copyOf(characters);
    }
}
