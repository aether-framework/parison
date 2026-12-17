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

import de.splatgames.parison.map.api.geometry.CellRect;
import java.util.BitSet;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Which cells of an area a walker cannot enter, as {@link Maps#walkability(String, CellRect, Walker)} answers.
 *
 * <p>A cell outside the area counts as blocked, so a route never leaves what was asked.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Maps#walkability(String, CellRect, Walker)
 */
public final class Walkability {

    /**
     * The area.
     */
    @NotNull
    private final CellRect area;

    /**
     * The blocked cells, row by row from the area's first cell.
     */
    @NotNull
    private final BitSet blocked;

    /**
     * Creates the walkability of an area.
     *
     * @param area    the area
     * @param blocked the blocked cells, bit {@code (y - area.y) * area.width + (x - area.x)} per cell; copied
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the area holds more than {@link Integer#MAX_VALUE} cells
     */
    public Walkability(@NotNull final CellRect area, @NotNull final BitSet blocked) {
        this.area = Objects.requireNonNull(area, "area");
        if (area.cells() > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("An area of walkability holds at most " + Integer.MAX_VALUE
                    + " cells");
        }
        this.blocked = (BitSet) Objects.requireNonNull(blocked, "blocked").clone();
        if (this.blocked.length() > area.cells()) {
            this.blocked.clear((int) area.cells(), this.blocked.length());
        }
    }

    /**
     * Returns the area.
     *
     * @return the area
     */
    @NotNull
    public CellRect area() {
        return this.area;
    }

    /**
     * Tells whether a walker cannot enter a cell.
     *
     * @param x the column
     * @param y the row
     * @return {@code true} if the cell is blocked or lies outside the area
     */
    @Contract(pure = true)
    public boolean blocked(final int x, final int y) {
        if (!this.area.contains(x, y)) {
            return true;
        }
        return this.blocked.get((y - this.area.y()) * this.area.width() + (x - this.area.x()));
    }

    /**
     * Returns the number of blocked cells inside the area.
     *
     * @return the count
     */
    @Contract(pure = true)
    public int blockedCount() {
        return this.blocked.cardinality();
    }

    /**
     * Compares area and cells.
     *
     * @param other the other object
     * @return {@code true} if {@code other} blocks the same cells of the same area
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final Walkability walkability && this.area.equals(walkability.area)
                && this.blocked.equals(walkability.blocked);
    }

    /**
     * Hashes area and cells.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return 31 * this.area.hashCode() + this.blocked.hashCode();
    }

    /**
     * Names the area and the count of blocked cells.
     *
     * @return for example {@code Walkability[0,0 32x32, 12 blocked]}
     */
    @NotNull
    @Override
    public String toString() {
        return "Walkability[" + this.area + ", " + this.blockedCount() + " blocked]";
    }
}
