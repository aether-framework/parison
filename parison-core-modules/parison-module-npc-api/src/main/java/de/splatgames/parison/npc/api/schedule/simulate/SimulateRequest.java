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

import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.npc.api.schedule.day.Assumptions;
import de.splatgames.parison.world.api.declaration.VariableValue;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What {@link ScheduleActions#SIMULATE} simulates: a game day, what it assumes beyond the world's start, and for which
 * characters.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param day        the game day
 * @param flags      flag values by flag id that differ from their start values
 * @param variables  variable values by variable id that differ from their start values
 * @param inputs     chosen values by situation input id ({@code <module>/<name>})
 * @param characters the ids of the character documents to simulate, at most {@value #MAX_CHARACTERS}; empty for every
 *                   character of the project
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SimulateRequest(long day,
                              @NotNull @Unmodifiable Map<String, Boolean> flags,
                              @NotNull @Unmodifiable Map<String, VariableValue> variables,
                              @NotNull @Unmodifiable Map<String, String> inputs,
                              @ToolField(value = "The character document ids to simulate; empty for all of them",
                                      maxItems = MAX_CHARACTERS)
                              @NotNull @Unmodifiable List<String> characters) {

    /**
     * The most characters one request names.
     */
    public static final int MAX_CHARACTERS = 500;

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component, key, value or id is {@code null}
     * @throws IllegalArgumentException if more than {@value #MAX_CHARACTERS} characters are named
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SimulateRequest {
        final Assumptions checked = new Assumptions(flags, variables, inputs);
        flags = checked.flags();
        variables = checked.variables();
        inputs = checked.inputs();
        characters = List.copyOf(characters);
        if (characters.size() > MAX_CHARACTERS) {
            throw new IllegalArgumentException("A simulation names at most " + MAX_CHARACTERS + " characters");
        }
    }

    /**
     * Returns a request for every character on a day, assuming nothing.
     *
     * @param day the game day
     * @return the request
     */
    @NotNull
    @Contract("_ -> new")
    public static SimulateRequest of(final long day) {
        return new SimulateRequest(day, Map.of(), Map.of(), Map.of(), List.of());
    }

    /**
     * Returns the request's assumptions.
     *
     * @return the flags, variables and inputs as assumptions
     */
    @NotNull
    @Contract(pure = true)
    public Assumptions assumptions() {
        return new Assumptions(this.flags, this.variables, this.inputs);
    }

    /**
     * Returns the same request for the named characters only.
     *
     * @param ids the character document ids
     * @return the narrowed request
     * @throws NullPointerException if {@code ids} or an id is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public SimulateRequest only(@NotNull final List<String> ids) {
        return new SimulateRequest(this.day, this.flags, this.variables, this.inputs,
                Objects.requireNonNull(ids, "ids"));
    }
}
