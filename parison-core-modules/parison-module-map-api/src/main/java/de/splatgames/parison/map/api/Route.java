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

package de.splatgames.parison.map.api;

import de.splatgames.parison.map.api.geometry.CellPoint;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A way from one cell to another, as {@link Maps#route(String, CellPoint, CellPoint, Walker)} finds it.
 *
 * <p>The cells run from the start to the goal, both included, each a neighbor of the one before for the map's
 * orientation. The cost counts a straight step as 1 and a diagonal step on an orthogonal or isometric map as the
 * square root of 2; a step on a staggered or hexagonal map costs 1.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param cells the cells from start to goal
 * @param cost  the cost of the way
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Route(@NotNull @Unmodifiable List<CellPoint> cells, double cost) {

    /**
     * Copies the cells.
     *
     * @throws NullPointerException if {@code cells} or a cell is {@code null}
     * @throws IllegalArgumentException if there is no cell, or the cost is negative or not finite
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Route {
        cells = List.copyOf(cells);
        if (cells.isEmpty()) {
            throw new IllegalArgumentException("A route has at least its start");
        }
        if (!(cost >= 0.0) || !Double.isFinite(cost)) {
            throw new IllegalArgumentException("A route's cost is a finite number of at least 0");
        }
    }

    /**
     * Returns the number of steps.
     *
     * @return the cells minus one
     */
    public int steps() {
        return this.cells.size() - 1;
    }
}
