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

package de.splatgames.parison.cutscene.replay.fold;

import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.map.api.object.Point;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The maps under a scene, as far as the person who asks may see them.
 *
 * <p>The same question always has the same answer while one scene is worked out.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface Ground {

    /**
     * No map at all: no place is known and nobody can walk.
     */
    @NotNull
    Ground NONE = new NoGround();

    /**
     * Tells whether there is a map.
     *
     * @param map the map
     * @return whether it is there and may be seen
     */
    boolean knows(@NotNull final DocumentRef map);

    /**
     * Tells whether it is known how the cells of a map lie, without which nobody has a point on it.
     *
     * @param map the map
     * @return whether places on it can be measured; {@code false} also for a map the person may not see
     */
    boolean isMeasured(@NotNull final DocumentRef map);

    /**
     * Returns where a place is on its map.
     *
     * @param spot the place, not one near somebody
     * @return the position, or empty when the map or the place is gone or may not be seen
     */
    @NotNull
    Optional<Position> position(@NotNull final Spot spot);

    /**
     * Returns the way somebody walks from one place to another of the same map.
     *
     * @param from    the start
     * @param to      the goal
     * @param variant which variant of the map they walk on
     * @return the way
     */
    @NotNull
    Way way(@NotNull final Position from, @NotNull final Position to, @NotNull final VariantValues variant);

    /**
     * Tells whether somebody can stand on a cell.
     *
     * @param map     the map
     * @param cellX   the column
     * @param cellY   the row
     * @param variant which variant of the map they stand on
     * @return whether the cell is on the map and nothing is in the way; {@code false} when the map may not be seen
     */
    boolean isFree(@NotNull final DocumentRef map, final int cellX, final int cellY,
                   @NotNull final VariantValues variant);

    /**
     * Returns how fast people walk where a scene does not say it.
     *
     * @param map the map they walk on
     * @return the pace in map pixels per second, more than 0
     */
    double usualPace(@NotNull final DocumentRef map);

    /**
     * A place on a map.
     *
     * @param map   the map
     * @param point the place in the map's pixels
     * @param cellX the column of its cell
     * @param cellY the row of its cell
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Position(@NotNull DocumentRef map, @NotNull Point point, int cellX, int cellY) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Position {
            Objects.requireNonNull(map, "map");
            Objects.requireNonNull(point, "point");
        }
    }

    /**
     * The way from one place to another.
     *
     * @param open     whether it leads to the goal
     * @param points   its points in the map's pixels, from the start; empty when no way leads to the goal
     * @param length   how long it is, in pixels
     * @param blocked  the place closest to the goal somebody can walk to, when no way leads there and it is known
     * @param searched whether the map was searched at all; {@code false} when that would take too long
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Way(boolean open, @NotNull List<Point> points, double length, @NotNull Optional<Point> blocked,
               boolean searched) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Way {
            points = List.copyOf(Objects.requireNonNull(points, "points"));
            Objects.requireNonNull(blocked, "blocked");
        }

        /**
         * Creates a way that was looked for.
         *
         * @param open    whether it leads to the goal
         * @param points  its points in the map's pixels
         * @param length  how long it is, in pixels
         * @param blocked the place closest to the goal, when no way leads there and it is known
         * @throws NullPointerException if a parameter is {@code null}
         */
        public Way(final boolean open, @NotNull final List<Point> points, final double length,
                   @NotNull final Optional<Point> blocked) {
            this(open, points, length, blocked, true);
        }
    }
}
