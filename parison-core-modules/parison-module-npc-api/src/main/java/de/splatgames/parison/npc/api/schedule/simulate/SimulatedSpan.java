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

import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.npc.api.reference.ActivityRef;
import de.splatgames.parison.npc.api.schedule.Facing;
import de.splatgames.parison.npc.api.schedule.day.Span;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The wire form of a {@link Span}: a visit or a walk, told apart by {@code walking}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param walking   whether the span is a walk
 * @param from      when it begins, on the game day's axis
 * @param until     when it ends
 * @param stop      the stop's id, or empty for a visit at home
 * @param place     a visit's location as {@code <map>#<object>}; empty for a walk
 * @param cell      a visit's cell; empty for a walk
 * @param facing    a visit's facing, or empty
 * @param activity  a visit's activity as {@code <cast>#<activity>}, or empty
 * @param late      a walk's lateness in minutes; 0 for a visit
 * @param cost      a walk's length in cells; 0 for a visit
 * @param stretches a walk's way; empty for a visit
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SimulatedSpan(boolean walking,
                            int from,
                            int until,
                            @NotNull Optional<String> stop,
                            @NotNull Optional<String> place,
                            @NotNull Optional<CellPoint> cell,
                            @NotNull Optional<Facing> facing,
                            @NotNull Optional<String> activity,
                            int late,
                            double cost,
                            @NotNull @Unmodifiable List<SimulatedStretch> stretches) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or a stretch is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SimulatedSpan {
        Objects.requireNonNull(stop, "stop");
        Objects.requireNonNull(place, "place");
        Objects.requireNonNull(cell, "cell");
        Objects.requireNonNull(facing, "facing");
        Objects.requireNonNull(activity, "activity");
        stretches = List.copyOf(stretches);
    }

    /**
     * Returns the wire form of a span.
     *
     * @param span the span
     * @return its wire form
     * @throws NullPointerException if {@code span} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static SimulatedSpan of(@NotNull final Span span) {
        return switch (Objects.requireNonNull(span, "span")) {
            case Span.Visit visit -> new SimulatedSpan(false, visit.from(), visit.until(), visit.stop(),
                    Optional.of(visit.place().target()), Optional.of(visit.cell()), visit.facing(),
                    visit.activity().map(ActivityRef::target), 0, 0.0, List.of());
            case Span.Walk walk -> new SimulatedSpan(true, walk.departure(), walk.arrival(), Optional.of(walk.stop()),
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), walk.late(), walk.cost(),
                    walk.stretches().stream().map(SimulatedStretch::of).toList());
        };
    }
}
