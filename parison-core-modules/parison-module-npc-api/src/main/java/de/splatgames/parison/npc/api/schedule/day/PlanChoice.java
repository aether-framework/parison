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

import de.splatgames.parison.npc.api.reference.PlanRef;
import de.splatgames.parison.npc.api.schedule.NoPlanOutcome;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Which plan a character follows on a day, or why it follows none.
 *
 * <p>The plan sets are tried in order and the first whose condition holds applies; its plans are tried in order and the
 * first whose condition holds is followed. A condition that is unknown, such as one naming a flag the world no longer
 * declares, does not hold. A plan that reuses another plan takes that plan's stops, whatever that plan's own condition
 * says.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface PlanChoice permits PlanChoice.Planned, PlanChoice.NoPlan {

    /**
     * The character follows a plan.
     *
     * @param planSet the id of the plan set that applies
     * @param plan    the id of the plan whose condition holds
     * @param reused  the plans whose stops the plan takes, in the order they were followed; empty if the plan has its
     *                own stops
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Planned(@NotNull String planSet, @NotNull String plan, @NotNull @Unmodifiable List<PlanRef> reused)
            implements PlanChoice {

        /**
         * Validates and copies the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Planned {
            Objects.requireNonNull(planSet, "planSet");
            Objects.requireNonNull(plan, "plan");
            reused = List.copyOf(reused);
        }
    }

    /**
     * The character follows no plan; where it is follows from the outcome.
     *
     * @param planSet the id of the plan set that applies, or empty if none applies
     * @param plan    the id of the plan whose condition holds but whose reuse is broken, or empty
     * @param reason  why there is no plan
     * @param outcome where the character is instead: at home, or not in the world
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record NoPlan(@NotNull Optional<String> planSet,
                  @NotNull Optional<String> plan,
                  @NotNull NoPlanReason reason,
                  @NotNull NoPlanOutcome outcome) implements PlanChoice {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public NoPlan {
            Objects.requireNonNull(planSet, "planSet");
            Objects.requireNonNull(plan, "plan");
            Objects.requireNonNull(reason, "reason");
            Objects.requireNonNull(outcome, "outcome");
        }
    }
}
