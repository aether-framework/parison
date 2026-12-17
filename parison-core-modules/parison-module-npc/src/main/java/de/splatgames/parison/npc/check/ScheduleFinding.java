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

import de.splatgames.parison.map.api.VariantValues;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One thing the simulated days show to be wrong with a character's schedule, gathered over all checked days: the
 * variant values it happened under and the days it happened on.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param character the character's document id
 * @param kind      what is wrong
 * @param subject   the stop's id for a stop, the plan set's id for a day without a plan (empty when no plan set
 *                  applies), the chosen plan's id for a broken reuse, empty for a missing home
 * @param values    the distinct variant values of the days it happened on, in the order first met
 * @param days      the checked days it happened on, in the order checked; never empty
 * @param late      for an overlap, by how many minutes the character sets out late at most; 0 otherwise
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ScheduleFinding(@NotNull String character,
                              @NotNull FindingKind kind,
                              @NotNull Optional<String> subject,
                              @NotNull @Unmodifiable List<VariantValues> values,
                              @NotNull @Unmodifiable List<CheckDay> days,
                              int late) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if there are no days or values, or {@code late} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ScheduleFinding {
        Objects.requireNonNull(character, "character");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(subject, "subject");
        values = List.copyOf(values);
        days = List.copyOf(days);
        if (days.isEmpty() || values.isEmpty()) {
            throw new IllegalArgumentException("A finding happened on at least one day");
        }
        if (late < 0) {
            throw new IllegalArgumentException("A finding is late by 0 minutes or more, not " + late);
        }
    }
}
