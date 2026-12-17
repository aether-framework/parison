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

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What {@link WorldAgents#STATE_READ} returns: the world's settings and the situation at the start of a day.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param document  the id of the world document, absent while the project has none the caller may read
 * @param calendar  the calendar as JSON text
 * @param flags     the declared flags as JSON text; pass it as {@code replacesFlags} when changing them
 * @param variables the declared variables as JSON text; pass it as {@code replacesVariables} when changing them
 * @param day       the game day described
 * @param weekday   the key of its weekday
 * @param period    the key of its period of the year, if the year has periods
 * @param values    the flag and variable values at the day's start by key, as text
 * @param inputs    the situation inputs other modules add by id, with their choices in words
 * @param terms     the condition tests by id, each with the params it takes and an example condition
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record WorldState(
        @ToolField("Id of the world document") @NotNull Optional<String> document,
        @ToolField("The calendar as JSON text") @NotNull String calendar,
        @ToolField("The declared flags as JSON text") @NotNull String flags,
        @ToolField("The declared variables as JSON text") @NotNull String variables,
        @ToolField("The game day described") long day,
        @ToolField("Key of its weekday") @NotNull String weekday,
        @ToolField("Key of its period of the year") @NotNull Optional<String> period,
        @ToolField("Flag and variable values at the day's start by key, as text")
        @NotNull @Unmodifiable Map<String, String> values,
        @ToolField("Situation inputs by id, with their choices") @NotNull @Unmodifiable Map<String, String> inputs,
        @ToolField("Condition tests by id: what each asks, the params it takes, and an example condition")
        @NotNull @Unmodifiable Map<String, String> terms) {

    /**
     * Validates the components and copies the maps.
     *
     * @throws NullPointerException if a component or an entry is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public WorldState {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(calendar, "calendar");
        Objects.requireNonNull(flags, "flags");
        Objects.requireNonNull(variables, "variables");
        Objects.requireNonNull(weekday, "weekday");
        Objects.requireNonNull(period, "period");
        values = Map.copyOf(values);
        inputs = Map.copyOf(inputs);
        terms = Map.copyOf(terms);
    }
}
