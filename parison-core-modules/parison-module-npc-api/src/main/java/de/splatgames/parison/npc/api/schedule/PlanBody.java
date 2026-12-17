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

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.npc.api.internal.Checks;
import de.splatgames.parison.npc.api.internal.OneOf;
import de.splatgames.parison.npc.api.reference.PlanRef;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What a plan does: its own stops, or the stops of another plan.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface PlanBody permits PlanBody.Stops, PlanBody.Reuse {

    /**
     * The stored form: {@code {"stops": [...]}} with the stops in their record form, or {@code {"reuse": <plan>}}
     * with the plan reference, which a reference search finds.
     *
     * @since 0.1.0
     */
    @NotNull
    Codec<PlanBody> CODEC = OneOf.<PlanBody>of("A plan's body")
            .or("stops", Stops.class, RecordCodecs.derive(Stop.class).listOf().xmap(Stops::new, Stops::stops))
            .or("reuse", Reuse.class, PlanRef.CODEC.xmap(Reuse::new, Reuse::plan))
            .build();

    /**
     * The plan's own stops, in the order the character visits them.
     *
     * @param stops the stops, with distinct ids
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Stops(@NotNull @Unmodifiable List<Stop> stops) implements PlanBody {

        /**
         * Validates and copies the stops.
         *
         * @throws NullPointerException     if {@code stops} or an element is {@code null}
         * @throws IllegalArgumentException if two stops share an id
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Stops {
            stops = List.copyOf(stops);
            Checks.distinct(stops, Stop::id, "stops");
        }
    }

    /**
     * The stops of another plan, such as a rainy day that runs like a Sunday.
     *
     * @param plan the plan whose stops this one uses
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Reuse(@NotNull PlanRef plan) implements PlanBody {

        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code plan} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Reuse {
            Objects.requireNonNull(plan, "plan");
        }
    }
}
