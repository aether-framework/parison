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

package de.splatgames.parison.world.api.evaluation;

import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.declaration.VariableValue;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The input of the action {@link de.splatgames.parison.world.api.WorldApi#EVALUATE}: a condition and the moment of
 * the game to evaluate it in.
 *
 * <p>The moment starts from the world's own situation at {@code time} - the date of the calendar, every flag and
 * variable at its start value, every situation input at its initial choice - and the three maps then set single
 * values over it. Nobody in particular asks: terms about where a subject is cannot be decided here and come out
 * unknown. A caller that knows the places asks the {@link de.splatgames.parison.world.api.World} service instead.
 *
 * {@snippet lang=java :
 * new EvaluateRequest(Terms.flag(festival), Optional.of(new GameTime(12, 20 * 60)),
 *         Map.of(festival.flag(), true), Map.of(), Map.of());
 * }
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param condition the condition
 * @param time      the moment of the game; empty for the start of the first day
 * @param flags     flag values by flag id that differ from their start values
 * @param variables variable values by variable id that differ from their start values
 * @param inputs    chosen values by situation input id, such as {@code "acme.weather/weather"}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record EvaluateRequest(@NotNull Condition condition,
                              @NotNull Optional<GameTime> time,
                              @NotNull @Unmodifiable Map<String, Boolean> flags,
                              @NotNull @Unmodifiable Map<String, VariableValue> variables,
                              @NotNull @Unmodifiable Map<String, String> inputs) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or a key or value of a map is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public EvaluateRequest {
        Objects.requireNonNull(condition, "condition");
        Objects.requireNonNull(time, "time");
        flags = Map.copyOf(Objects.requireNonNull(flags, "flags"));
        variables = Map.copyOf(Objects.requireNonNull(variables, "variables"));
        inputs = Map.copyOf(Objects.requireNonNull(inputs, "inputs"));
    }

    /**
     * Creates a request for the start of the first day with every value at its start.
     *
     * @param condition the condition
     * @return the request
     * @throws NullPointerException if {@code condition} is {@code null}
     */
    @NotNull
    public static EvaluateRequest of(@NotNull final Condition condition) {
        return new EvaluateRequest(condition, Optional.empty(), Map.of(), Map.of(), Map.of());
    }
}
