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

import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.npc.api.reference.ActivityRef;
import de.splatgames.parison.npc.api.schedule.Facing;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A stretch of a character's day: staying at a place, or walking to the next stop.
 *
 * <p>Times are minutes on the game day's axis, as stop times count them: minutes after midnight of the day the game
 * day starts on, so 01:00 of the next morning is 1500. A span covers {@code from} up to, not including,
 * {@code until}; a span whose two times are equal covers no moment.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface Span permits Span.Visit, Span.Walk {

    /**
     * Returns when the span begins.
     *
     * @return the first minute it covers
     */
    int from();

    /**
     * Returns when the span ends.
     *
     * @return the first minute it no longer covers, at least {@link #from()}
     */
    int until();

    /**
     * The character stays at a place: at home, or at a stop after arriving there.
     *
     * @param place    the location
     * @param cell     the location's cell on its map
     * @param from     when it arrives, or the start of the day
     * @param until    when it sets out again, or the start of the next day
     * @param stop     the stop's id, or empty at home
     * @param facing   the direction the stop names, or empty
     * @param activity what it does there, or empty for standing
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Visit(@NotNull LocationRef place,
                 @NotNull CellPoint cell,
                 int from,
                 int until,
                 @NotNull Optional<String> stop,
                 @NotNull Optional<Facing> facing,
                 @NotNull Optional<ActivityRef> activity) implements Span {

        /**
         * Validates the components.
         *
         * @throws NullPointerException     if a component is {@code null}
         * @throws IllegalArgumentException if the visit ends before it begins
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Visit {
            Objects.requireNonNull(place, "place");
            Objects.requireNonNull(cell, "cell");
            Objects.requireNonNull(stop, "stop");
            Objects.requireNonNull(facing, "facing");
            Objects.requireNonNull(activity, "activity");
            if (until < from) {
                throw new IllegalArgumentException("A visit ends no earlier than it begins, unlike " + from + ".."
                        + until);
            }
        }
    }

    /**
     * The character walks to a stop, across maps through passages where the way leads.
     *
     * @param stop      the id of the stop it walks to
     * @param departure when it sets out
     * @param arrival   when it arrives
     * @param late      by how many minutes it sets out later than the stop's time asks, because it arrived at the
     *                  previous place too late; 0 if on time
     * @param cost      the length of the way in cells, a passage counting as one
     * @param stretches the way, one stretch per map in walking order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Walk(@NotNull String stop,
                int departure,
                int arrival,
                int late,
                double cost,
                @NotNull @Unmodifiable List<Stretch> stretches) implements Span {

        /**
         * Validates and copies the components.
         *
         * @throws NullPointerException     if a component is {@code null}
         * @throws IllegalArgumentException if the walk ends before it begins, is late by a negative time, has a
         *                                  negative or infinite cost or no stretch
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Walk {
            Objects.requireNonNull(stop, "stop");
            stretches = List.copyOf(stretches);
            if (arrival < departure) {
                throw new IllegalArgumentException("A walk arrives no earlier than it sets out, unlike " + departure
                        + ".." + arrival);
            }
            if (late < 0) {
                throw new IllegalArgumentException("A walk is late by 0 minutes or more, not " + late);
            }
            if (!(cost >= 0.0) || !Double.isFinite(cost)) {
                throw new IllegalArgumentException("A walk's cost is a finite number of at least 0");
            }
            if (stretches.isEmpty()) {
                throw new IllegalArgumentException("A walk has at least one stretch");
            }
        }

        /**
         * Returns when the walk sets out.
         *
         * @return the departure
         */
        @Override
        public int from() {
            return this.departure;
        }

        /**
         * Returns when the walk arrives.
         *
         * @return the arrival
         */
        @Override
        public int until() {
            return this.arrival;
        }
    }
}
