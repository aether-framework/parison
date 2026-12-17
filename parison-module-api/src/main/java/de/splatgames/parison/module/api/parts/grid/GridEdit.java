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

package de.splatgames.parison.module.api.parts.grid;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One live edit of a grid layer, as a {@link GridRule} sees it before it is applied: where it writes and which values.
 *
 * <p>The bounding box spans every cell the edit writes; a fill or a clear writes every cell of its rectangle. A clear
 * writes the single value zero.
 *
 * @param layer  the layer written
 * @param minX   the leftmost column written
 * @param minY   the top row written
 * @param maxX   the rightmost column written
 * @param maxY   the bottom row written
 * @param cells  the number of cells written
 * @param values the distinct values written, as unsigned 32-bit numbers in ascending order
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GridRule
 */
public record GridEdit(@NotNull String layer,
                       int minX,
                       int minY,
                       int maxX,
                       int maxY,
                       int cells,
                       @NotNull @Unmodifiable List<Long> values) {

    /**
     * Checks the components and copies the values.
     *
     * @throws NullPointerException     if {@code layer}, {@code values} or a value is {@code null}
     * @throws IllegalArgumentException if the box is inverted or the count is not positive
     */
    @SuppressWarnings("RequireJavadocComplete")
    public GridEdit {
        Objects.requireNonNull(layer, "layer");
        values = List.copyOf(values);
        if (maxX < minX || maxY < minY || cells < 1) {
            throw new IllegalArgumentException("A grid edit writes at least one cell inside its box");
        }
    }

    /**
     * Tells whether every cell written lies inside a rectangle, such as the bounds of a finite map.
     *
     * @param x      the rectangle's leftmost column
     * @param y      the rectangle's top row
     * @param width  the rectangle's columns
     * @param height the rectangle's rows
     * @return {@code true} if the bounding box lies inside it
     */
    @Contract(pure = true)
    public boolean within(final int x, final int y, final int width, final int height) {
        return this.minX >= x && this.minY >= y && (long) this.maxX < (long) x + width
                && (long) this.maxY < (long) y + height;
    }
}
