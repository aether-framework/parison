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
package de.splatgames.parison.glazz2d.world;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.object.Point;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartedContent;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * The smallest rectangle of tiles that holds everything drawn on a map: a painted tile, a painted cell of a data layer
 * or a placed object, as Tiled takes it when it writes an infinite map to a format of fixed size.
 *
 * <h2>What counts</h2>
 * <ul>
 *   <li>Every cell other than zero of every tile layer, groups' layers included, is its tile.</li>
 *   <li>Every cell other than zero of a data layer is the tile it lies in, by the layer's subdivision.</li>
 *   <li>Every object covers the tiles its bounds touch: a rectangle or ellipse from its position by its size, a tile
 *       object upward from its position, as Tiled draws it, a polygon or polyline the box of its points, and a point
 *       its position. Rotation is not followed, as the chunk split does not follow it either. An object whose
 *       position is not a finite number counts nowhere.</li>
 * </ul>
 * Layer offsets and parallax are not added: the rectangle is in the map's own tile coordinates.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param left   the first column, which may be negative
 * @param top    the first row, which may be negative
 * @param width  the columns, at least 1
 * @param height the rows, at least 1
 * @author Erik Pförtner
 * @since 0.1.0
 */
record ContentBounds(int left, int top, int width, int height) {

    /**
     * The layer name the cells of a grid are split under while their chunks are listed.
     */
    @NotNull
    private static final String GRID = "grid";

    /**
     * Validates the components.
     *
     * @throws IllegalArgumentException if the width or height is not positive
     */
    @SuppressWarnings("RequireJavadocComplete")
    ContentBounds {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("The bounds " + width + " by " + height + " are empty");
        }
    }

    /**
     * Finds the rectangle that holds everything drawn on a map.
     *
     * @param map the map
     * @return the rectangle, or empty if nothing is drawn on the map
     * @throws NullPointerException if {@code map} is {@code null}
     */
    @NotNull
    static Optional<ContentBounds> of(@NotNull final TileMap map) {
        Objects.requireNonNull(map, "map");
        final Extent extent = new Extent(map.head().tileWidth(), map.head().tileHeight());
        for (final Layer layer : map.head().allLayers()) {
            if (layer.kind() == LayerKind.TILES) {
                map.tilesOf(layer.id()).ifPresent(grid -> extent.addCells(grid, 1));
            } else if (layer.kind() == LayerKind.DATA) {
                final int subdivision = layer.spec().map(spec -> spec.subdivision()).orElse(1);
                map.dataOf(layer.id()).ifPresent(grid -> extent.addCells(grid, subdivision));
            } else if (layer.kind() == LayerKind.OBJECTS) {
                map.objectsOf(layer.id()).ifPresent(extent::addObjects);
            }
        }
        return extent.bounds();
    }

    /**
     * Returns the left edge in pixels.
     *
     * @param tileWidth the map's tile width
     * @return {@code left × tileWidth}
     */
    @Contract(pure = true)
    long pixelLeft(final int tileWidth) {
        return (long) this.left * tileWidth;
    }

    /**
     * Returns the top edge in pixels.
     *
     * @param tileHeight the map's tile height
     * @return {@code top × tileHeight}
     */
    @Contract(pure = true)
    long pixelTop(final int tileHeight) {
        return (long) this.top * tileHeight;
    }

    /**
     * The rectangle as it grows while a map's content is visited.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Extent {

        /**
         * The map's tile width in pixels.
         */
        private final int tileWidth;

        /**
         * The map's tile height in pixels.
         */
        private final int tileHeight;

        /**
         * The first column, or {@link Long#MAX_VALUE} while nothing was found.
         */
        private long left = Long.MAX_VALUE;

        /**
         * The first row.
         */
        private long top = Long.MAX_VALUE;

        /**
         * The last column.
         */
        private long right = Long.MIN_VALUE;

        /**
         * The last row.
         */
        private long bottom = Long.MIN_VALUE;

        /**
         * Creates an empty extent.
         *
         * @param tileWidth  the map's tile width in pixels
         * @param tileHeight the map's tile height in pixels
         */
        Extent(final int tileWidth, final int tileHeight) {
            this.tileWidth = Math.max(1, tileWidth);
            this.tileHeight = Math.max(1, tileHeight);
        }

        /**
         * Adds a tile.
         *
         * @param column the tile's column
         * @param row    the tile's row
         */
        void add(final long column, final long row) {
            this.left = Math.min(this.left, column);
            this.top = Math.min(this.top, row);
            this.right = Math.max(this.right, column);
            this.bottom = Math.max(this.bottom, row);
        }

        /**
         * Adds every cell other than zero of a grid.
         *
         * <p>The grid's chunks are listed by splitting it into parts, the one view of its chunks a grid gives; only
         * the cells of those chunks are read.
         *
         * @param grid        the grid
         * @param subdivision the cells per tile along each axis
         */
        void addCells(@NotNull final Grid grid, final int subdivision) {
            if (grid.isEmpty()) {
                return;
            }
            final PartedContent.Builder<String> parts = PartedContent.builder("");
            grid.toParts(parts, MapApi.TILES, GRID);
            for (final PartKey key : parts.build().keys()) {
                final int[] at = Grid.chunkOf(key, MapApi.TILES, GRID);
                if (at == null) {
                    continue;
                }
                for (int row = 0; row < GridChunk.SIZE; row++) {
                    for (int column = 0; column < GridChunk.SIZE; column++) {
                        final int x = at[0] * GridChunk.SIZE + column;
                        final int y = at[1] * GridChunk.SIZE + row;
                        if (grid.get(x, y) != 0) {
                            this.add(Math.floorDiv(x, subdivision), Math.floorDiv(y, subdivision));
                        }
                    }
                }
            }
        }

        /**
         * Adds the tiles every object of a layer touches.
         *
         * @param objects the layer's objects
         */
        void addObjects(@NotNull final ObjectSet<MapObject> objects) {
            for (final MapObject object : objects.objects().values()) {
                double left = object.x();
                double top = object.y();
                double right = object.x() + Math.max(0, object.width());
                double bottom = object.y() + Math.max(0, object.height());
                if (object.gid() != 0) {
                    top = object.y() - Math.max(0, object.height());
                    bottom = object.y();
                } else if ((object.shape() == ObjectShape.POLYGON || object.shape() == ObjectShape.POLYLINE)
                        && !object.points().isEmpty()) {
                    left = Double.POSITIVE_INFINITY;
                    top = Double.POSITIVE_INFINITY;
                    right = Double.NEGATIVE_INFINITY;
                    bottom = Double.NEGATIVE_INFINITY;
                    for (final Point point : object.points()) {
                        left = Math.min(left, object.x() + point.x());
                        top = Math.min(top, object.y() + point.y());
                        right = Math.max(right, object.x() + point.x());
                        bottom = Math.max(bottom, object.y() + point.y());
                    }
                }
                if (!Double.isFinite(left) || !Double.isFinite(top) || !Double.isFinite(right)
                        || !Double.isFinite(bottom)) {
                    continue;
                }
                final long firstColumn = (long) Math.floor(left / this.tileWidth);
                final long firstRow = (long) Math.floor(top / this.tileHeight);
                // A shape that ends on a tile line does not reach into the tile beyond it.
                final long lastColumn = Math.max(firstColumn, (long) Math.ceil(right / this.tileWidth) - 1);
                final long lastRow = Math.max(firstRow, (long) Math.ceil(bottom / this.tileHeight) - 1);
                this.add(firstColumn, firstRow);
                this.add(lastColumn, lastRow);
            }
        }

        /**
         * Returns the rectangle found.
         *
         * @return the rectangle, or empty if nothing was added
         * @throws IllegalArgumentException if the rectangle is too large to address
         */
        @NotNull
        Optional<ContentBounds> bounds() {
            if (this.left == Long.MAX_VALUE) {
                return Optional.empty();
            }
            final long width = this.right - this.left + 1;
            final long height = this.bottom - this.top + 1;
            if (this.left < Integer.MIN_VALUE || this.top < Integer.MIN_VALUE || width > Integer.MAX_VALUE
                    || height > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("The map's content spreads over " + width + " by " + height
                        + " tiles, more than a world can address");
            }
            return Optional.of(new ContentBounds((int) this.left, (int) this.top, (int) width, (int) height));
        }
    }
}
