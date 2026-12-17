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

import de.splatgames.parison.npc.api.reference.PlanRef;
import de.splatgames.parison.npc.api.schedule.NoPlanOutcome;
import de.splatgames.parison.npc.api.schedule.day.Miss;
import de.splatgames.parison.npc.api.schedule.day.NoPlanReason;
import de.splatgames.parison.npc.api.schedule.day.PlanChoice;
import de.splatgames.parison.npc.api.schedule.day.ScheduleDay;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The wire form of a {@link ScheduleDay}: one character's simulated day.
 *
 * <p>A day with a plan names its plan set and plan and has no reason; a day without one names the reason and the
 * outcome, and the plan set (and plan) where one applied.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param character the character document's id
 * @param planSet   the id of the plan set that applies, or empty
 * @param plan      the id of the plan whose condition holds, or empty
 * @param reused    the plans whose stops the plan takes, as {@code <document>#<plan>}, in the order followed
 * @param noPlan    why the character follows no plan, or empty if it follows one
 * @param outcome   where it is without a plan, or empty if it follows one
 * @param spans     where it stays and walks, in time order
 * @param misses    the places it does not get to
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SimulatedDay(@NotNull String character,
                           @NotNull Optional<String> planSet,
                           @NotNull Optional<String> plan,
                           @NotNull @Unmodifiable List<String> reused,
                           @NotNull Optional<NoPlanReason> noPlan,
                           @NotNull Optional<NoPlanOutcome> outcome,
                           @NotNull @Unmodifiable List<SimulatedSpan> spans,
                           @NotNull @Unmodifiable List<Miss> misses) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SimulatedDay {
        Objects.requireNonNull(character, "character");
        Objects.requireNonNull(planSet, "planSet");
        Objects.requireNonNull(plan, "plan");
        reused = List.copyOf(reused);
        Objects.requireNonNull(noPlan, "noPlan");
        Objects.requireNonNull(outcome, "outcome");
        spans = List.copyOf(spans);
        misses = List.copyOf(misses);
    }

    /**
     * Returns the wire form of a day.
     *
     * @param day the day
     * @return its wire form
     * @throws NullPointerException if {@code day} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static SimulatedDay of(@NotNull final ScheduleDay day) {
        final List<SimulatedSpan> spans = Objects.requireNonNull(day, "day").spans().stream()
                .map(SimulatedSpan::of)
                .toList();
        final String character = day.character().character().id();
        return switch (day.choice()) {
            case PlanChoice.Planned planned -> new SimulatedDay(character, Optional.of(planned.planSet()),
                    Optional.of(planned.plan()), planned.reused().stream().map(PlanRef::target).toList(),
                    Optional.empty(), Optional.empty(), spans, day.misses());
            case PlanChoice.NoPlan none -> new SimulatedDay(character, none.planSet(), none.plan(), List.of(),
                    Optional.of(none.reason()), Optional.of(none.outcome()), spans, day.misses());
        };
    }
}
