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
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Where a character goes over the day: plan sets, the first of which whose condition holds is the one that applies.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param planSets the plan sets, in the order they are tried; distinct ids, and plan ids distinct across all of them
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Schedule(@NotNull @Unmodifiable List<PlanSet> planSets) {

    /**
     * The schedule without plans: the character stays at home.
     */
    @NotNull
    public static final Schedule EMPTY = new Schedule(List.of());

    /**
     * Validates and copies the plan sets.
     *
     * @throws NullPointerException     if {@code planSets} or an element is {@code null}
     * @throws IllegalArgumentException if two plan sets, or two plans of any of them, share an id
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Schedule {
        planSets = List.copyOf(planSets);
        Checks.distinct(planSets, PlanSet::id, "plan sets");
        Checks.distinct(planSets.stream().flatMap(set -> set.plans().stream()).toList(), Plan::id, "plans");
    }
}
