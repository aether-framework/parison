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

package de.splatgames.parison.npc.api.export;

import de.splatgames.parison.npc.api.schedule.NoPlanOutcome;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One plan set of an exported schedule: the first set whose condition holds picks the day's plan from its plans, in
 * order, and when none holds the character does what {@link #onNoPlan()} says.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id       the set's stable id
 * @param name     the set's name
 * @param when     when the set applies
 * @param plans    the plans, in the order they are tried
 * @param onNoPlan what the character does on a day none of the plans applies
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ExportedPlanSet(@NotNull String id,
                              @NotNull String name,
                              @NotNull Condition when,
                              @NotNull @Unmodifiable List<ExportedPlan> plans,
                              @NotNull NoPlanOutcome onNoPlan) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or a plan is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ExportedPlanSet {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(when, "when");
        plans = List.copyOf(Objects.requireNonNull(plans, "plans"));
        Objects.requireNonNull(onNoPlan, "onNoPlan");
    }
}
