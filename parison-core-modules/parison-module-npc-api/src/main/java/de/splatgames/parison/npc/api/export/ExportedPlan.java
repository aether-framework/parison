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

import de.splatgames.parison.npc.api.reference.PlanRef;
import de.splatgames.parison.npc.api.schedule.day.NoPlanReason;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One plan of an exported schedule, with its stops resolved.
 *
 * <p>A plan that reuses another character's plan is exported with the stops it reaches, so a game needs no lookup:
 * {@link #reused()} lists the plans it went through, in order. When the chain ends in a loop or at a plan that no
 * longer exists, {@link #stops()} is empty and {@link #broken()} says why; on such a day the character falls back
 * to its plan set's outcome, as in the editor.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id     the plan's stable id
 * @param name   the plan's name
 * @param when   when the plan applies
 * @param stops  the stops of the day, after reuse
 * @param reused the plans this one reuses, in the order they were followed; empty for a plan of its own
 * @param broken why the stops could not be reached, or empty
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ExportedPlan(@NotNull String id,
                           @NotNull String name,
                           @NotNull Condition when,
                           @NotNull @Unmodifiable List<ExportedStop> stops,
                           @NotNull @Unmodifiable List<PlanRef> reused,
                           @NotNull Optional<NoPlanReason> broken) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ExportedPlan {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(when, "when");
        stops = List.copyOf(Objects.requireNonNull(stops, "stops"));
        reused = List.copyOf(Objects.requireNonNull(reused, "reused"));
        Objects.requireNonNull(broken, "broken");
    }
}
