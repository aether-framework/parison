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

package de.splatgames.parison.npc.schedule.explain;

import de.splatgames.parison.world.api.condition.Truth;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One step in the answer to "why this plan today": a plan set or plan that was weighed, a condition that decided it,
 * the plan followed or why none was, a place visited, a walk or a skipped stop.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param kind  what the step is about
 * @param truth for a plan set, plan or condition, whether it held; empty for the other kinds
 * @param text  the step in words, naming places and conditions
 * @param parts the steps it consists of, such as the conditions that decided a plan set
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ExplainStep(@NotNull Kind kind,
                          @NotNull Optional<Truth> truth,
                          @NotNull Words text,
                          @NotNull @Unmodifiable List<ExplainStep> parts) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ExplainStep {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(truth, "truth");
        Objects.requireNonNull(text, "text");
        parts = List.copyOf(parts);
    }

    /**
     * Returns a step without parts or truth.
     *
     * @param kind what the step is about
     * @param text the step in words
     * @return the step
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static ExplainStep of(@NotNull final Kind kind, @NotNull final Words text) {
        return new ExplainStep(kind, Optional.empty(), text, List.of());
    }

    /**
     * What a step is about.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {

        /**
         * The day as a whole: who, when and under which variant values.
         */
        DAY,

        /**
         * A plan set weighed in order.
         */
        PLAN_SET,

        /**
         * A plan of the chosen plan set weighed in order.
         */
        PLAN,

        /**
         * A condition, or one of its parts, and whether it held.
         */
        CONDITION,

        /**
         * A plan the chosen plan reuses.
         */
        REUSE,

        /**
         * What the character does: the plan it follows, or why there is none and where it is instead.
         */
        OUTCOME,

        /**
         * A place the character stays at.
         */
        VISIT,

        /**
         * A walk to a stop.
         */
        WALK,

        /**
         * A stop the character skips, and why.
         */
        MISS
    }
}
