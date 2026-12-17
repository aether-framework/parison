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

import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * A rectangle of cells: its first column and row and its size in cells.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param x      the first column
 * @param y      the first row
 * @param width  the columns, at least 1
 * @param height the rows, at least 1
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CellPoint
 */
public record CellRect(int x, int y, int width, int height) {

    /**
     * Validates the size.
     *
     * @throws IllegalArgumentException if the width or height is below 1, or the rectangle reaches beyond the range
     *                                  of {@code int}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CellRect {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("A rectangle of cells is at least 1 by 1, not " + width + " by "
                    + height);
        }
        if ((long) x + width - 1 > Integer.MAX_VALUE || (long) y + height - 1 > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("The rectangle at " + x + "," + y + " of " + width + " by " + height
                    + " reaches beyond the largest cell");
        }
    }

    /**
     * Returns the number of cells.
     *
     * @return width times height
     */
    @Contract(pure = true)
    public long cells() {
        return (long) this.width * this.height;
    }

    /**
     * Tells whether a cell lies inside the rectangle.
     *
     * @param column the column
     * @param row    the row
     * @return {@code true} if the cell is inside
     */
    @Contract(pure = true)
    public boolean contains(final int column, final int row) {
        return column >= this.x && row >= this.y && (long) column < (long) this.x + this.width
                && (long) row < (long) this.y + this.height;
    }

    /**
     * Tells whether a cell lies inside the rectangle.
     *
     * @param cell the cell
     * @return {@code true} if the cell is inside
     * @throws NullPointerException if {@code cell} is {@code null}
     */
    @Contract(pure = true)
    public boolean contains(@NotNull final CellPoint cell) {
        return this.contains(Objects.requireNonNull(cell, "cell").x(), cell.y());
    }

    /**
     * Writes the rectangle.
     *
     * @return for example {@code 0,0 32x32}
     */
    @NotNull
    @Override
    public String toString() {
        return this.x + "," + this.y + " " + this.width + "x" + this.height;
    }
}
