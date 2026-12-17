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

package de.splatgames.parison.map.api.geometry;

import org.jetbrains.annotations.NotNull;

/**
 * A cell of a map's grid, by column and row as Tiled numbers them for the map's orientation.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param x the column; negative on an infinite map left of its origin
 * @param y the row; negative on an infinite map above its origin
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CellRect
 */
public record CellPoint(int x, int y) {

    /**
     * Writes the cell as its coordinates.
     *
     * @return for example {@code 3,4}
     */
    @NotNull
    @Override
    public String toString() {
        return this.x + "," + this.y;
    }
}
