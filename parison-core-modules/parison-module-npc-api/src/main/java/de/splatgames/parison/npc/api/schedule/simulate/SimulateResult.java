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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What {@link ScheduleActions#SIMULATE} answers: the simulated day of each character asked for.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param day        the game day
 * @param from       the minute the game day starts, on the game day's axis
 * @param until      the minute the next game day starts: {@code from + 1440}
 * @param values     the variant values every way of the day was found under, by dimension
 * @param characters the characters' days, in the order of the project's characters
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SimulateResult(long day,
                             int from,
                             int until,
                             @NotNull @Unmodifiable Map<String, String> values,
                             @NotNull @Unmodifiable List<SimulatedDay> characters) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component, key, value or day is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SimulateResult {
        final Map<String, String> copy = new LinkedHashMap<>();
        Objects.requireNonNull(values, "values").forEach((dimension, value) ->
                copy.put(Objects.requireNonNull(dimension, "dimension"), Objects.requireNonNull(value, "value")));
        values = Collections.unmodifiableMap(copy);
        characters = List.copyOf(characters);
    }
}
