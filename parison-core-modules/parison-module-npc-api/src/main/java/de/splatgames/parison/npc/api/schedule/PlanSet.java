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

package de.splatgames.parison.npc.api.schedule;

import de.splatgames.parison.npc.api.internal.Checks;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A group of plans that apply together, such as the plans of the summer; the first plan whose condition holds is the
 * one the character follows.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id       the plan set's stable id
 * @param name     the name people read; not blank
 * @param when     when the plan set applies
 * @param plans    the plans, in the order they are tried; distinct ids
 * @param onNoPlan where the character is when no plan applies
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PlanSet(@NotNull String id,
                      @NotNull String name,
                      @NotNull Condition when,
                      @NotNull @Unmodifiable List<Plan> plans,
                      @NotNull NoPlanOutcome onNoPlan) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or an element is {@code null}
     * @throws IllegalArgumentException if the id is not a stable id, the name is blank or two plans share an id
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PlanSet {
        Checks.stableId(id, "A plan set");
        Checks.name(name, "A plan set");
        Objects.requireNonNull(when, "when");
        plans = List.copyOf(plans);
        Objects.requireNonNull(onNoPlan, "onNoPlan");
        Checks.distinct(plans, Plan::id, "plans");
    }
}
