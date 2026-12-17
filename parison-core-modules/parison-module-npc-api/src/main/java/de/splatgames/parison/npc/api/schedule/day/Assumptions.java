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

package de.splatgames.parison.npc.api.schedule.day;

import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.situation.Situation;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What a question about a day assumes beyond the world's start: flags, variables and situation inputs that differ
 * from their start values, such as "the bridge is repaired" or "it rains".
 *
 * <p>A flag, variable or input that is not named keeps the value the world starts with. The keys are the stable ids
 * of the world's flags and variables and the ids ({@code <module>/<name>}) of situation inputs.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param flags     flag values by flag id
 * @param variables variable values by variable id
 * @param inputs    chosen values by situation input id
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Assumptions(@NotNull @Unmodifiable Map<String, Boolean> flags,
                          @NotNull @Unmodifiable Map<String, VariableValue> variables,
                          @NotNull @Unmodifiable Map<String, String> inputs) {

    /**
     * Assumes nothing: every flag, variable and input at its start value.
     */
    @NotNull
    public static final Assumptions NONE = new Assumptions(Map.of(), Map.of(), Map.of());

    /**
     * Copies the maps, keeping their order.
     *
     * @throws NullPointerException if a map, a key or a value is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Assumptions {
        flags = copy(flags);
        variables = copy(variables);
        inputs = copy(inputs);
    }

    /**
     * Lays the assumptions over a situation: every named flag, variable and input replaces the situation's value.
     *
     * @param situation the situation, usually the world's situation at the start of a day
     * @return the situation with the assumptions applied
     * @throws NullPointerException if {@code situation} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public Situation over(@NotNull final Situation situation) {
        Objects.requireNonNull(situation, "situation");
        if (this.flags.isEmpty() && this.variables.isEmpty() && this.inputs.isEmpty()) {
            return situation;
        }
        final Map<String, Boolean> flagValues = new LinkedHashMap<>(situation.flags());
        flagValues.putAll(this.flags);
        final Map<String, VariableValue> variableValues = new LinkedHashMap<>(situation.variables());
        variableValues.putAll(this.variables);
        final Map<String, String> inputValues = new LinkedHashMap<>(situation.inputs());
        inputValues.putAll(this.inputs);
        return new Situation(situation.minute(), situation.weekday(), situation.period(), situation.dayOfPeriod(),
                flagValues, variableValues, inputValues);
    }

    /**
     * Copies a map, refusing {@code null} keys and values.
     *
     * @param map the map
     * @param <V> the value type
     * @return an unmodifiable copy in the map's order
     */
    @NotNull
    private static <V> Map<String, V> copy(@NotNull final Map<String, V> map) {
        final Map<String, V> copy = new LinkedHashMap<>();
        Objects.requireNonNull(map, "map").forEach((key, value) ->
                copy.put(Objects.requireNonNull(key, "key"), Objects.requireNonNull(value, "value")));
        return Collections.unmodifiableMap(copy);
    }
}
