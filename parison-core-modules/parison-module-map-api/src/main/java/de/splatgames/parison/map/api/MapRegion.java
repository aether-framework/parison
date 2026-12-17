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
import de.splatgames.parison.map.api.geometry.CellRect;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * An area of a map as {@link Maps#region(String, CellRect)} answers it: the cells of its tile and data layers and the
 * objects whose position lies in it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param map     the map document's id
 * @param area    the area
 * @param layers  the tile and data layers, in the map's order from the bottom
 * @param objects the objects whose position's cell lies in the area, by layer in the map's order, then by draw order
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record MapRegion(@NotNull String map,
                        @NotNull CellRect area,
                        @NotNull @Unmodifiable List<Cells> layers,
                        @NotNull @Unmodifiable List<Placed> objects) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MapRegion {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(area, "area");
        layers = List.copyOf(layers);
        objects = List.copyOf(objects);
    }

    /**
     * The cells of one tile or data layer in the area.
     *
     * <p>A tile layer's cell is a Tiled gid with its flip bits, a data layer's the value it holds; 0 is empty.
     * Instances
     * are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Cells {

        /**
         * The layer's stable id.
         */
        @NotNull
        private final String layer;

        /**
         * The layer's kind.
         */
        @NotNull
        private final LayerKind kind;

        /**
         * The area.
         */
        @NotNull
        private final CellRect area;

        /**
         * The cells, row by row.
         */
        @NotNull
        private final int[] values;

        /**
         * Creates the cells of a layer.
         *
         * @param layer  the layer's stable id
         * @param kind   {@link LayerKind#TILES} or {@link LayerKind#DATA}
         * @param area   the area
         * @param values the cells row by row, as unsigned 32-bit values; copied
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if the kind holds no cells or the values do not fill the area
         */
        public Cells(@NotNull final String layer,
                     @NotNull final LayerKind kind,
                     @NotNull final CellRect area,
                     @NotNull final int[] values) {
            this.layer = Objects.requireNonNull(layer, "layer");
            this.kind = Objects.requireNonNull(kind, "kind");
            this.area = Objects.requireNonNull(area, "area");
            if (kind != LayerKind.TILES && kind != LayerKind.DATA) {
                throw new IllegalArgumentException("Only tile and data layers hold cells, not " + kind);
            }
            if (Objects.requireNonNull(values, "values").length != area.cells()) {
                throw new IllegalArgumentException("The area " + area + " has " + area.cells() + " cells, not "
                        + values.length);
            }
            this.values = values.clone();
        }

        /**
         * Returns the layer's stable id.
         *
         * @return the id
         */
        @NotNull
        public String layer() {
            return this.layer;
        }

        /**
         * Returns the layer's kind.
         *
         * @return {@link LayerKind#TILES} or {@link LayerKind#DATA}
         */
        @NotNull
        public LayerKind kind() {
            return this.kind;
        }

        /**
         * Returns one cell.
         *
         * @param x the column, inside the area
         * @param y the row, inside the area
         * @return the cell as an unsigned 32-bit value
         * @throws IndexOutOfBoundsException if the cell lies outside the area
         */
        @Contract(pure = true)
        public long cell(final int x, final int y) {
            if (!this.area.contains(x, y)) {
                throw new IndexOutOfBoundsException("The cell " + x + "," + y + " lies outside " + this.area);
            }
            return Integer.toUnsignedLong(this.values[(y - this.area.y()) * this.area.width() + (x - this.area.x())]);
        }

        /**
         * Compares layer, kind, area and cells.
         *
         * @param other the other object
         * @return {@code true} if equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof final Cells cells && this.layer.equals(cells.layer) && this.kind == cells.kind
                    && this.area.equals(cells.area) && Arrays.equals(this.values, cells.values);
        }

        /**
         * Hashes layer and cells.
         *
         * @return the hash code
         */
        @Override
        public int hashCode() {
            return 31 * this.layer.hashCode() + Arrays.hashCode(this.values);
        }

        /**
         * Names the layer and the area.
         *
         * @return for example {@code Cells[ground 0,0 8x8]}
         */
        @NotNull
        @Override
        public String toString() {
            return "Cells[" + this.layer + " " + this.area + "]";
        }
    }

    /**
     * An object of the area.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param layer  the stable id of its object layer
     * @param id     its stable id
     * @param object the object as stored
     * @param cell   the cell under its position
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Placed(@NotNull String layer,
                         @NotNull String id,
                         @NotNull MapObject object,
                         @NotNull CellPoint cell) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Placed {
            Objects.requireNonNull(layer, "layer");
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(object, "object");
            Objects.requireNonNull(cell, "cell");
        }
    }
}
