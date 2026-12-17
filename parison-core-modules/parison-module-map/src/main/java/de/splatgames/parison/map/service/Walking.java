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

package de.splatgames.parison.map.service;

import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.Route;
import de.splatgames.parison.map.api.Walkability;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.map.api.Walker;
import de.splatgames.parison.map.api.extension.BlockedCells;
import de.splatgames.parison.map.api.extension.LayerRole;
import de.splatgames.parison.map.api.extension.WalkabilitySource;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.geometry.CellRect;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.Tile;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Walkability and routes on one map for one walker: the built-in sources, the contributed ones, and A* over them.
 *
 * <h2>Built-in sources</h2>
 * <ul>
 *   <li>A cell of a visible tile layer whose tile has collision shapes in its tileset is blocked; the tile's shapes
 *       are not looked at in detail, so a tile with any shape blocks its whole cell.</li>
 *   <li>Layers with the built-in role {@link LayerRole#COLLISION}, visible or not: every cell an object's bounds
 *       overlap with a positive area, every non-zero tile cell, and every tile cell with a non-zero data cell in it is
 *       blocked.</li>
 * </ul>
 *
 * <h2>Areas</h2>
 * The sources are asked area by area; a route asks for the chunk of 32 by 32 cells around each cell it reaches, once.
 * The objects of collision layers are indexed once per instance by the chunks they cover, and an area marks only the
 * cells it holds of the objects whose chunks it meets, so an object far larger than the map costs no more than the
 * cells asked about.
 *
 * <h2>Bounds</h2>
 * Cells outside the grid's range, {@code [-Grid.MAX_COORDINATE, Grid.MAX_COORDINATE)}, are blocked, so a route never
 * leaves the range; subdivided data cells beyond it hold nothing. A route keeps its search state in arrays only when
 * the map's bounds hold no more cells than its visit budget, and in a hash table otherwise, so a short route on a large
 * map allocates for the cells it visits, not for the map.
 *
 * <p>Instances are confined to the use of the service that made them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Walking {

    /**
     * The tile id bits of a gid, without the flip bits.
     */
    private static final long TILE_BITS = TilesetUse.MAX_GID;

    /**
     * The most chunks an object of a collision layer is filed under; a larger object is checked by every area.
     */
    private static final long FILED_CHUNKS = 64;

    /**
     * The map.
     */
    @NotNull
    private final ServiceMap map;

    /**
     * Who walks.
     */
    @NotNull
    private final Walker walker;

    /**
     * The map's bounds, or {@code null} for an infinite map.
     */
    @Nullable
    private final CellRect bounds;

    /**
     * The most cells a route search visits.
     */
    private final int budget;

    /**
     * The variant values walking counts, or {@code null} to count every layer whatever variant it is bound to.
     */
    @Nullable
    private final VariantValues values;

    /**
     * The ids of the layers the values leave out; empty without values.
     */
    @NotNull
    private final Set<String> leftOut;

    /**
     * The objects of collision layers, indexed by the chunks they cover; built on first use.
     */
    @Nullable
    private Collisions collisions;

    /**
     * The local ids of the tiles with collision shapes, by tileset index; computed on first use.
     */
    @NotNull
    private final Map<Integer, BitSet> collidingTiles = new HashMap<>();

    /**
     * The walkability of each chunk a route reached on a map with bounds, row by row over the chunks the bounds hold,
     * {@code null} where none was reached; {@code null} for a map without bounds or one larger than the visit budget.
     */
    @Nullable
    private final Walkability[] boundedChunks;

    /**
     * The walkability of each chunk a route reached on any other map, by chunk key.
     */
    @NotNull
    private final Map<Long, Walkability> chunks = new HashMap<>();

    /**
     * The walkability of the chunk asked for last, or {@code null} before the first.
     */
    @Nullable
    private Walkability lastChunk;

    /**
     * The key of the chunk asked for last.
     */
    private long lastChunkKey;

    /**
     * The state of the last search in arrays, for the next one to use again, or {@code null} while a search has it and
     * before the first.
     */
    @Nullable
    private ArraySearch idle;

    /**
     * Prepares walking on a map.
     *
     * @param map    the map
     * @param walker who walks
     * @param budget the most cells a route search visits, at least 1
     */
    Walking(@NotNull final ServiceMap map, @NotNull final Walker walker, final int budget) {
        this(map, walker, budget, null);
    }

    /**
     * Prepares walking on a map under variant values: the layers bound to another value of a dimension block nothing,
     * and the contributed sources are asked with the values.
     *
     * @param map    the map
     * @param walker who walks
     * @param budget the most cells a route search visits, at least 1
     * @param values the values, or {@code null} to count every layer whatever variant it is bound to
     */
    Walking(@NotNull final ServiceMap map,
            @NotNull final Walker walker,
            final int budget,
            @Nullable final VariantValues values) {
        this.map = map;
        this.walker = walker;
        this.budget = budget;
        this.values = values;
        final MapHead head = map.map().head();
        this.leftOut = values == null ? Set.of() : values.layersLeftOut(head);
        this.bounds = head.infinite() || head.width() < 1 || head.height() < 1 ? null
                : new CellRect(0, 0, head.width(), head.height());
        this.boundedChunks = this.bounds == null || this.bounds.cells() > budget ? null
                : new Walkability[columns(this.bounds) * Math.ceilDiv(this.bounds.height(), GridChunk.SIZE)];
    }

    /**
     * Returns how many chunks lie side by side in a map's bounds.
     *
     * @param bounds the bounds, which start at the origin
     * @return the chunks
     */
    private static int columns(@NotNull final CellRect bounds) {
        return Math.ceilDiv(bounds.width(), GridChunk.SIZE);
    }

    /**
     * Returns the map's bounds.
     *
     * @return the bounds, or empty for an infinite map
     */
    @NotNull
    Optional<CellRect> bounds() {
        return Optional.ofNullable(this.bounds);
    }

    /**
     * Returns the walkability of an area.
     *
     * @param area the area, at most {@link Maps#MAX_REGION_CELLS} cells
     * @return the walkability
     */
    @NotNull
    Walkability area(@NotNull final CellRect area) {
        final Cells cells = new Cells(area);
        this.markBuiltIns(cells);
        for (final Contributed<WalkabilitySource> source : this.map.extensions().walkability()) {
            final VariantValues chosen = this.values;
            source.call(contribution -> {
                if (chosen == null) {
                    contribution.mark(this.map, this.walker, cells);
                } else {
                    contribution.mark(this.map, this.walker, chosen, cells);
                }
                return Boolean.TRUE;
            });
        }
        return new Walkability(area, cells.blocked);
    }

    /**
     * Finds the cheapest way between two cells by A*.
     *
     * @param from the start
     * @param to   the goal
     * @return the route, or empty if the start or goal is blocked, no way connects them, or the budget ran out
     */
    @NotNull
    Optional<Route> route(@NotNull final CellPoint from, @NotNull final CellPoint to) {
        if (this.blocked(from.x(), from.y()) || this.blocked(to.x(), to.y())) {
            return Optional.empty();
        }
        if (this.bounds == null || this.bounds.cells() > this.budget) {
            return this.route(from, to, new HashSearch());
        }
        final ArraySearch search = this.idle == null ? new ArraySearch(this.bounds) : this.idle;
        this.idle = null;
        final Optional<Route> route = this.route(from, to, search);
        search.clear();
        this.idle = search;
        return route;
    }

    /**
     * Finds the cheapest way between two free cells by A*.
     *
     * @param from   the start
     * @param to     the goal
     * @param search the state of the search, without any cost
     * @return the route, or empty if no way connects them or the budget ran out
     */
    @NotNull
    private Optional<Route> route(@NotNull final CellPoint from,
                                  @NotNull final CellPoint to,
                                  @NotNull final Search search) {
        final MapGeometry geometry = this.map.geometry();
        final boolean diagonals = this.walker.diagonals();
        final NodeHeap open = new NodeHeap();
        search.cost(from.x(), from.y(), 0.0);
        open.push(geometry.estimate(from.x(), from.y(), to.x(), to.y(), diagonals), 0.0, key(from.x(), from.y()));
        int visited = 0;
        while (open.size() > 0) {
            final double reached = open.topCost();
            final long node = open.pop();
            final int x = (int) (node >> 32);
            final int y = (int) node;
            if (reached > search.cost(x, y)) {
                continue;
            }
            if (x == to.x() && y == to.y()) {
                return Optional.of(new Route(search.path(from, to), reached));
            }
            if (++visited > this.budget) {
                return Optional.empty();
            }
            geometry.forEachNeighbor(x, y, diagonals, (nextX, nextY, diagonal) -> {
                final double cost = reached + (diagonal ? Math.sqrt(2.0) : 1.0);
                if (this.outside(nextX, nextY) || cost >= search.cost(nextX, nextY)
                        || this.blocked(nextX, nextY)) {
                    return;
                }
                if (diagonal && (this.blocked(nextX, y) || this.blocked(x, nextY))) {
                    return;
                }
                search.cost(nextX, nextY, cost);
                search.from(nextX, nextY, x, y);
                open.push(cost + geometry.estimate(nextX, nextY, to.x(), to.y(), diagonals), cost,
                        key(nextX, nextY));
            });
        }
        return Optional.empty();
    }

    /**
     * Tells whether a cell is blocked, outside the bounds included.
     *
     * @param x the column
     * @param y the row
     * @return {@code true} if the walker cannot enter it
     */
    private boolean blocked(final int x, final int y) {
        if (this.outside(x, y)) {
            return true;
        }
        if (this.boundedChunks != null && this.bounds != null) {
            final int index = y / GridChunk.SIZE * columns(this.bounds) + x / GridChunk.SIZE;
            Walkability chunk = this.boundedChunks[index];
            if (chunk == null) {
                chunk = this.area(MapGeometry.chunkAround(x, y));
                this.boundedChunks[index] = chunk;
            }
            return chunk.blocked(x, y);
        }
        final long chunkKey = key(Math.floorDiv(x, 32), Math.floorDiv(y, 32));
        if (this.lastChunk == null || chunkKey != this.lastChunkKey) {
            final CellRect chunk = MapGeometry.chunkAround(x, y);
            this.lastChunk = this.chunks.computeIfAbsent(chunkKey, ignored -> this.area(chunk));
            this.lastChunkKey = chunkKey;
        }
        return this.lastChunk.blocked(x, y);
    }

    /**
     * Tells whether a cell lies outside the grid's range or the map's bounds.
     *
     * @param x the column
     * @param y the row
     * @return {@code true} if no cell lies there
     */
    private boolean outside(final int x, final int y) {
        return this.bounds == null ? !MapsService.inGrid(x) || !MapsService.inGrid(y)
                : !this.bounds.contains(x, y) || !MapsService.inGrid(x) || !MapsService.inGrid(y);
    }

    /**
     * Marks what the built-in sources block in an area: the part of it inside the grid's range, and for the objects of
     * collision layers the part inside the map's bounds; a layer the variant values leave out blocks nothing.
     *
     * @param cells the area's cells
     */
    private void markBuiltIns(@NotNull final Cells cells) {
        final TileMap tiles = this.map.map();
        final CellRect area = inGrid(cells.area);
        if (area == null) {
            return;
        }
        for (final Layer layer : visibleLayers(tiles.head().layers(), true)) {
            if (layer.kind() == LayerKind.TILES && !this.leftOut.contains(layer.id())) {
                tiles.tilesOf(layer.id()).ifPresent(grid -> this.markCollidingTiles(grid, area, cells));
            }
        }
        for (final Layer layer : tiles.head().allLayers()) {
            if (this.leftOut.contains(layer.id())
                    || !this.map.roleOf(layer).filter(LayerRole.COLLISION::equals).isPresent()) {
                continue;
            }
            switch (layer.kind()) {
                case TILES -> tiles.tilesOf(layer.id()).ifPresent(grid -> forEach(area, (x, y) -> {
                    if (grid.get(x, y) != 0) {
                        cells.block(x, y);
                    }
                }));
                case DATA -> tiles.dataOf(layer.id()).ifPresent(grid -> {
                    final int sub = layer.spec().map(spec -> Math.max(1, spec.subdivision())).orElse(1);
                    forEach(area, (x, y) -> {
                        if (anyInCell(grid, x, y, sub)) {
                            cells.block(x, y);
                        }
                    });
                });
                default -> {
                    // Objects of collision layers are marked from their index, below.
                }
            }
        }
        final CellRect clip = this.bounds == null ? area : intersection(area, this.bounds);
        if (clip != null) {
            this.collisions().mark(clip, this.map.geometry(), cells);
        }
    }

    /**
     * Marks the cells of a tile layer whose tiles have collision shapes.
     *
     * @param grid  the layer's cells
     * @param area  the part of the area inside the grid's range
     * @param cells the area's cells
     */
    private void markCollidingTiles(@NotNull final Grid grid,
                                    @NotNull final CellRect area,
                                    @NotNull final Cells cells) {
        final MapHead head = this.map.map().head();
        forEach(area, (x, y) -> {
            final long gid = Integer.toUnsignedLong(grid.get(x, y)) & TILE_BITS;
            if (gid == 0) {
                return;
            }
            final int index = head.tilesetOf(gid);
            if (index < 0) {
                return;
            }
            final BitSet colliding = this.collidingTiles.computeIfAbsent(index, ignored -> this.collisionIds(
                    head.tilesets().get(index)));
            final long local = gid - head.tilesets().get(index).firstGid();
            if (local <= Integer.MAX_VALUE && colliding.get((int) local)) {
                cells.block(x, y);
            }
        });
    }

    /**
     * Returns the local ids of a tileset's tiles that have collision shapes.
     *
     * @param use the map's use of the tileset
     * @return the ids
     */
    @NotNull
    private BitSet collisionIds(@NotNull final TilesetUse use) {
        final BitSet ids = new BitSet();
        final Optional<Tileset> tileset = this.map.tileset(use);
        for (final Tile tile : tileset.map(Tileset::tiles).orElse(List.of())) {
            if (tile.collision().filter(collision -> !collision.objects().isEmpty()).isPresent()) {
                ids.set(tile.id());
            }
        }
        return ids;
    }

    /**
     * Returns the index of the objects of collision layers, built on first use.
     *
     * @return the index
     */
    @NotNull
    private Collisions collisions() {
        if (this.collisions == null) {
            final Collisions built = new Collisions();
            final TileMap tiles = this.map.map();
            for (final Layer layer : tiles.head().allLayers()) {
                if (layer.kind() != LayerKind.OBJECTS || this.leftOut.contains(layer.id())
                        || !this.map.roleOf(layer).filter(LayerRole.COLLISION::equals).isPresent()) {
                    continue;
                }
                final Optional<ObjectSet<MapObject>> objects = tiles.objectsOf(layer.id());
                for (final MapObject object : objects.map(set -> set.objects().values()).orElse(List.of())) {
                    final long[] range = this.map.geometry().coveredRange(object);
                    if (range != null) {
                        built.file(object, range);
                    }
                }
            }
            this.collisions = built;
        }
        return this.collisions;
    }

    /**
     * Returns the layers that are shown, groups resolved: a layer inside a hidden group is hidden.
     *
     * @param layers the layers of a level of the tree
     * @param shown  whether the level is shown
     * @return the shown layers that are not groups, in drawing order
     */
    @NotNull
    private static List<Layer> visibleLayers(@NotNull final List<Layer> layers, final boolean shown) {
        final List<Layer> result = new ArrayList<>();
        for (final Layer layer : layers) {
            final boolean visible = shown && layer.visible();
            if (layer.kind() == LayerKind.GROUP) {
                result.addAll(visibleLayers(layer.layers(), visible));
            } else if (visible) {
                result.add(layer);
            }
        }
        return result;
    }

    /**
     * Tells whether a data grid holds a non-zero value inside a tile cell.
     *
     * @param grid the data grid
     * @param x    the tile cell's column
     * @param y    the tile cell's row
     * @param sub  the data cells per tile cell along each axis
     * @return {@code true} if any data cell inside the grid's range is non-zero; the data cells beyond it hold nothing
     */
    private static boolean anyInCell(@NotNull final Grid grid, final int x, final int y, final int sub) {
        for (int dy = 0; dy < sub; dy++) {
            final long row = (long) y * sub + dy;
            for (int dx = 0; dx < sub; dx++) {
                final long column = (long) x * sub + dx;
                if (MapsService.inGrid(column) && MapsService.inGrid(row) && grid.get((int) column, (int) row) != 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Returns the part of an area inside the grid's range.
     *
     * @param area the area
     * @return the part, or {@code null} if the area lies wholly outside the range
     */
    @Nullable
    private static CellRect inGrid(@NotNull final CellRect area) {
        return intersection(area, new CellRect(-Grid.MAX_COORDINATE, -Grid.MAX_COORDINATE, 2 * Grid.MAX_COORDINATE,
                2 * Grid.MAX_COORDINATE));
    }

    /**
     * Returns the cells two areas share.
     *
     * @param one   an area
     * @param other another area
     * @return the shared cells, or {@code null} if they share none
     */
    @Nullable
    private static CellRect intersection(@NotNull final CellRect one, @NotNull final CellRect other) {
        final long left = Math.max(one.x(), other.x());
        final long top = Math.max(one.y(), other.y());
        final long right = Math.min((long) one.x() + one.width(), (long) other.x() + other.width());
        final long bottom = Math.min((long) one.y() + one.height(), (long) other.y() + other.height());
        return left >= right || top >= bottom ? null
                : new CellRect((int) left, (int) top, (int) (right - left), (int) (bottom - top));
    }

    /**
     * Calls an action for every cell of an area.
     *
     * @param area   the area
     * @param action the action
     */
    private static void forEach(@NotNull final CellRect area, @NotNull final CellAction action) {
        for (int y = area.y(); y < area.y() + area.height(); y++) {
            for (int x = area.x(); x < area.x() + area.width(); x++) {
                action.accept(x, y);
            }
        }
    }

    /**
     * Packs a cell into one number.
     *
     * @param x the column
     * @param y the row
     * @return the key
     */
    private static long key(final int x, final int y) {
        return ((long) x << 32) | (y & 0xFFFF_FFFFL);
    }

    /**
     * Receives a cell.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface CellAction {

        /**
         * Receives a cell.
         *
         * @param x the column
         * @param y the row
         */
        void accept(final int x, final int y);
    }

    /**
     * The blocked cells of one area, as the sources mark them.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Cells implements BlockedCells {

        /**
         * The area.
         */
        @NotNull
        private final CellRect area;

        /**
         * The blocked cells, row by row.
         */
        @NotNull
        private final BitSet blocked = new BitSet();

        /**
         * Creates the cells of an area.
         *
         * @param area the area
         */
        Cells(@NotNull final CellRect area) {
            this.area = area;
        }

        /**
         * Returns the area.
         *
         * @return the area
         */
        @NotNull
        @Override
        public CellRect area() {
            return this.area;
        }

        /**
         * Blocks a cell inside the area.
         *
         * @param x the column
         * @param y the row
         */
        @Override
        public void block(final int x, final int y) {
            if (this.area.contains(x, y)) {
                this.blocked.set((y - this.area.y()) * this.area.width() + (x - this.area.x()));
            }
        }

        /**
         * Blocks the cells of a rectangle inside the area.
         *
         * @param cells the rectangle
         */
        @Override
        public void block(@NotNull final CellRect cells) {
            Objects.requireNonNull(cells, "cells");
            final int left = Math.max(cells.x(), this.area.x());
            final int top = Math.max(cells.y(), this.area.y());
            final long right = Math.min((long) cells.x() + cells.width(), (long) this.area.x() + this.area.width());
            final long bottom = Math.min((long) cells.y() + cells.height(), (long) this.area.y() + this.area.height());
            for (int y = top; y < bottom; y++) {
                final int row = (y - this.area.y()) * this.area.width();
                if (left < right) {
                    this.blocked.set(row + left - this.area.x(), (int) (row + right - this.area.x()));
                }
            }
        }

        /**
         * Tells whether a cell is blocked so far.
         *
         * @param x the column
         * @param y the row
         * @return {@code true} if blocked or outside the area
         */
        @Override
        public boolean blocked(final int x, final int y) {
            return !this.area.contains(x, y)
                    || this.blocked.get((y - this.area.y()) * this.area.width() + (x - this.area.x()));
        }
    }

    /**
     * The objects of collision layers of one map, filed by the chunks of 32 by 32 cells their covered range meets.
     *
     * <p>An object whose range meets at most {@value #FILED_CHUNKS} chunks is filed under each of them; a larger one
     * is kept apart and checked by every area. An area then visits only the objects filed under its chunks and the
     * large ones, and of each only the cells it holds.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Collisions {

        /**
         * The objects filed under each chunk, by chunk key.
         */
        @NotNull
        private final Map<Long, List<Placed>> byChunk = new HashMap<>();

        /**
         * The objects whose range meets more than {@value #FILED_CHUNKS} chunks.
         */
        @NotNull
        private final List<Placed> large = new ArrayList<>();

        /**
         * Creates an empty index.
         */
        Collisions() {
            // Filled by file().
        }

        /**
         * Files an object.
         *
         * @param object the object
         * @param range  its covered range, inclusive, inside the grid's range
         */
        void file(@NotNull final MapObject object, @NotNull final long[] range) {
            final Placed placed = new Placed(object, range);
            final long left = Math.floorDiv(range[0], GridChunk.SIZE);
            final long top = Math.floorDiv(range[1], GridChunk.SIZE);
            final long right = Math.floorDiv(range[2], GridChunk.SIZE);
            final long bottom = Math.floorDiv(range[3], GridChunk.SIZE);
            if ((right - left + 1) * (bottom - top + 1) > FILED_CHUNKS) {
                this.large.add(placed);
                return;
            }
            for (long row = top; row <= bottom; row++) {
                for (long column = left; column <= right; column++) {
                    this.byChunk.computeIfAbsent(key((int) column, (int) row), ignored -> new ArrayList<>())
                            .add(placed);
                }
            }
        }

        /**
         * Blocks the cells of an area that the filed objects cover.
         *
         * @param area     the area, inside the grid's range
         * @param geometry the map's geometry
         * @param cells    the cells to block
         */
        void mark(@NotNull final CellRect area, @NotNull final MapGeometry geometry, @NotNull final Cells cells) {
            final Set<Placed> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            if (!this.byChunk.isEmpty()) {
                final int left = Math.floorDiv(area.x(), GridChunk.SIZE);
                final int top = Math.floorDiv(area.y(), GridChunk.SIZE);
                final int right = Math.floorDiv(area.x() + area.width() - 1, GridChunk.SIZE);
                final int bottom = Math.floorDiv(area.y() + area.height() - 1, GridChunk.SIZE);
                for (int row = top; row <= bottom; row++) {
                    for (int column = left; column <= right; column++) {
                        for (final Placed placed : this.byChunk.getOrDefault(key(column, row), List.of())) {
                            if (seen.add(placed)) {
                                geometry.forEachCovered(placed.object(), placed.range(), area, cells::block);
                            }
                        }
                    }
                }
            }
            for (final Placed placed : this.large) {
                geometry.forEachCovered(placed.object(), placed.range(), area, cells::block);
            }
        }
    }

    /**
     * An object of a collision layer with its covered range, compared by identity so an index visits it once.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Placed {

        /**
         * The object.
         */
        @NotNull
        private final MapObject object;

        /**
         * Its covered range, {@code {left, top, right, bottom}}, inclusive.
         */
        @NotNull
        private final long[] range;

        /**
         * Pairs an object with its range.
         *
         * @param object the object
         * @param range  its covered range
         */
        Placed(@NotNull final MapObject object, @NotNull final long[] range) {
            this.object = object;
            this.range = range;
        }

        /**
         * Returns the object.
         *
         * @return the object
         */
        @NotNull
        MapObject object() {
            return this.object;
        }

        /**
         * Returns the covered range.
         *
         * @return {@code {left, top, right, bottom}}, inclusive
         */
        @NotNull
        long[] range() {
            return this.range;
        }
    }

    /**
     * The state of a search: the best cost found for each cell and the cell it came from.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface Search {

        /**
         * Returns the best cost found for a cell.
         *
         * @param x the column
         * @param y the row
         * @return the cost, infinite if none was found
         */
        double cost(final int x, final int y);

        /**
         * Records a cost.
         *
         * @param x    the column
         * @param y    the row
         * @param cost the cost
         */
        void cost(final int x, final int y, final double cost);

        /**
         * Records where a cell was reached from.
         *
         * @param x     the column
         * @param y     the row
         * @param fromX the previous column
         * @param fromY the previous row
         */
        void from(final int x, final int y, final int fromX, final int fromY);

        /**
         * Returns the previous cell of a cell, packed.
         *
         * @param x the column
         * @param y the row
         * @return the previous cell
         */
        long previous(final int x, final int y);

        /**
         * Walks the way back from the goal.
         *
         * @param from the start
         * @param to   the goal
         * @return the cells from start to goal
         */
        @NotNull
        default List<CellPoint> path(@NotNull final CellPoint from, @NotNull final CellPoint to) {
            final List<CellPoint> cells = new ArrayList<>();
            int x = to.x();
            int y = to.y();
            cells.add(to);
            while (x != from.x() || y != from.y()) {
                final long previous = this.previous(x, y);
                x = (int) (previous >> 32);
                y = (int) previous;
                cells.add(new CellPoint(x, y));
            }
            Collections.reverse(cells);
            return cells;
        }
    }

    /**
     * A search over a finite map, in arrays as large as the map. Preparing them costs more than a short route, so one
     * state serves many searches and forgets only the cells the last one reached.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ArraySearch implements Search {

        /**
         * The map's bounds.
         */
        @NotNull
        private final CellRect bounds;

        /**
         * The best costs.
         */
        @NotNull
        private final double[] costs;

        /**
         * The previous cells, as indexes.
         */
        @NotNull
        private final int[] previous;

        /**
         * The indexes of the cells with a cost.
         */
        @NotNull
        private int[] reached = new int[1 << 10];

        /**
         * The number of cells with a cost.
         */
        private int size;

        /**
         * Creates the state.
         *
         * @param bounds the map's bounds
         */
        ArraySearch(@NotNull final CellRect bounds) {
            this.bounds = bounds;
            this.costs = new double[(int) bounds.cells()];
            Arrays.fill(this.costs, Double.POSITIVE_INFINITY);
            this.previous = new int[(int) bounds.cells()];
        }

        /**
         * Returns the best cost.
         *
         * @param x the column
         * @param y the row
         * @return the cost
         */
        @Override
        public double cost(final int x, final int y) {
            return this.costs[this.index(x, y)];
        }

        /**
         * Records a cost.
         *
         * @param x    the column
         * @param y    the row
         * @param cost the cost
         */
        @Override
        public void cost(final int x, final int y, final double cost) {
            final int index = this.index(x, y);
            if (this.costs[index] == Double.POSITIVE_INFINITY) {
                if (this.size == this.reached.length) {
                    this.reached = Arrays.copyOf(this.reached, this.size * 2);
                }
                this.reached[this.size++] = index;
            }
            this.costs[index] = cost;
        }

        /**
         * Forgets every cost, for the next search.
         */
        void clear() {
            for (int i = 0; i < this.size; i++) {
                this.costs[this.reached[i]] = Double.POSITIVE_INFINITY;
            }
            this.size = 0;
        }

        /**
         * Records the previous cell.
         *
         * @param x     the column
         * @param y     the row
         * @param fromX the previous column
         * @param fromY the previous row
         */
        @Override
        public void from(final int x, final int y, final int fromX, final int fromY) {
            this.previous[this.index(x, y)] = this.index(fromX, fromY);
        }

        /**
         * Returns the previous cell.
         *
         * @param x the column
         * @param y the row
         * @return the packed cell
         */
        @Override
        public long previous(final int x, final int y) {
            final int index = this.previous[this.index(x, y)];
            return key(index % this.bounds.width() + this.bounds.x(), index / this.bounds.width() + this.bounds.y());
        }

        /**
         * Returns a cell's index.
         *
         * @param x the column
         * @param y the row
         * @return the index
         */
        private int index(final int x, final int y) {
            return (y - this.bounds.y()) * this.bounds.width() + (x - this.bounds.x());
        }
    }

    /**
     * A search over an infinite or very large map, in an open-addressing table keyed by packed cells.
     *
     * <p>The table grows to keep at most half of its slots used; the search's budget bounds it at a few million
     * cells.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class HashSearch implements Search {

        /**
         * The packed cells of the used slots.
         */
        @NotNull
        private long[] keys = new long[1 << 12];

        /**
         * Whether a slot is used.
         */
        @NotNull
        private boolean[] used = new boolean[1 << 12];

        /**
         * The best costs by slot.
         */
        @NotNull
        private double[] costs = new double[1 << 12];

        /**
         * The previous cells by slot, packed.
         */
        @NotNull
        private long[] previous = new long[1 << 12];

        /**
         * The number of used slots.
         */
        private int size;

        /**
         * Creates the state.
         */
        HashSearch() {
            // Empty until the search records costs.
        }

        /**
         * Returns the best cost.
         *
         * @param x the column
         * @param y the row
         * @return the cost
         */
        @Override
        public double cost(final int x, final int y) {
            final int slot = this.find(key(x, y));
            return this.used[slot] ? this.costs[slot] : Double.POSITIVE_INFINITY;
        }

        /**
         * Records a cost.
         *
         * @param x    the column
         * @param y    the row
         * @param cost the cost
         */
        @Override
        public void cost(final int x, final int y, final double cost) {
            // The slot is claimed first: claiming may grow the table and replace the arrays.
            final int slot = this.claim(key(x, y));
            this.costs[slot] = cost;
        }

        /**
         * Records the previous cell.
         *
         * @param x     the column
         * @param y     the row
         * @param fromX the previous column
         * @param fromY the previous row
         */
        @Override
        public void from(final int x, final int y, final int fromX, final int fromY) {
            final int slot = this.claim(key(x, y));
            this.previous[slot] = key(fromX, fromY);
        }

        /**
         * Returns the previous cell.
         *
         * @param x the column
         * @param y the row
         * @return the packed cell
         */
        @Override
        public long previous(final int x, final int y) {
            return this.previous[this.find(key(x, y))];
        }

        /**
         * Returns the slot of a key, used or the free one where it would go.
         *
         * @param key the packed cell
         * @return the slot
         */
        private int find(final long key) {
            final int mask = this.keys.length - 1;
            int slot = (int) (mix(key) & mask);
            while (this.used[slot] && this.keys[slot] != key) {
                slot = (slot + 1) & mask;
            }
            return slot;
        }

        /**
         * Returns the slot of a key, using a free one for a new key.
         *
         * @param key the packed cell
         * @return the slot
         */
        private int claim(final long key) {
            if ((this.size + 1) * 2 > this.keys.length) {
                this.grow();
            }
            final int slot = this.find(key);
            if (!this.used[slot]) {
                this.used[slot] = true;
                this.keys[slot] = key;
                this.costs[slot] = Double.POSITIVE_INFINITY;
                this.size++;
            }
            return slot;
        }

        /**
         * Doubles the table.
         */
        private void grow() {
            final long[] oldKeys = this.keys;
            final boolean[] oldUsed = this.used;
            final double[] oldCosts = this.costs;
            final long[] oldPrevious = this.previous;
            this.keys = new long[oldKeys.length * 2];
            this.used = new boolean[oldKeys.length * 2];
            this.costs = new double[oldKeys.length * 2];
            this.previous = new long[oldKeys.length * 2];
            for (int index = 0; index < oldKeys.length; index++) {
                if (oldUsed[index]) {
                    final int slot = this.find(oldKeys[index]);
                    this.used[slot] = true;
                    this.keys[slot] = oldKeys[index];
                    this.costs[slot] = oldCosts[index];
                    this.previous[slot] = oldPrevious[index];
                }
            }
        }

        /**
         * Spreads a key's bits, so neighboring cells land in distant slots.
         *
         * @param key the packed cell
         * @return the mixed bits
         */
        private static long mix(final long key) {
            final long mixed = (key ^ (key >>> 33)) * 0xff51afd7ed558ccdL;
            return mixed ^ (mixed >>> 33);
        }
    }

    /**
     * The open cells of a search: a binary heap of packed cells by estimated total cost, each with the cost by which
     * it was reached.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NodeHeap {

        /**
         * The estimated total costs.
         */
        @NotNull
        private double[] totals = new double[1 << 10];

        /**
         * The costs by which the cells were reached.
         */
        @NotNull
        private double[] reached = new double[1 << 10];

        /**
         * The packed cells.
         */
        @NotNull
        private long[] cells = new long[1 << 10];

        /**
         * The number of entries.
         */
        private int size;

        /**
         * Creates an empty heap.
         */
        NodeHeap() {
            // Empty until the search pushes its start.
        }

        /**
         * Returns the number of entries.
         *
         * @return the size
         */
        int size() {
            return this.size;
        }

        /**
         * Adds an entry.
         *
         * @param total the estimated total cost
         * @param cost  the cost by which the cell was reached
         * @param cell  the packed cell
         */
        void push(final double total, final double cost, final long cell) {
            if (this.size == this.cells.length) {
                this.totals = Arrays.copyOf(this.totals, this.size * 2);
                this.reached = Arrays.copyOf(this.reached, this.size * 2);
                this.cells = Arrays.copyOf(this.cells, this.size * 2);
            }
            int index = this.size++;
            while (index > 0) {
                final int parent = (index - 1) / 2;
                if (this.totals[parent] <= total) {
                    break;
                }
                this.move(parent, index);
                index = parent;
            }
            this.totals[index] = total;
            this.reached[index] = cost;
            this.cells[index] = cell;
        }

        /**
         * Returns the cost by which the entry with the smallest total was reached.
         *
         * @return the cost
         */
        double topCost() {
            return this.reached[0];
        }

        /**
         * Removes the entry with the smallest total.
         *
         * @return its packed cell
         */
        long pop() {
            final long top = this.cells[0];
            this.size--;
            final double total = this.totals[this.size];
            final double cost = this.reached[this.size];
            final long cell = this.cells[this.size];
            int index = 0;
            while (true) {
                int child = 2 * index + 1;
                if (child >= this.size) {
                    break;
                }
                if (child + 1 < this.size && this.totals[child + 1] < this.totals[child]) {
                    child++;
                }
                if (this.totals[child] >= total) {
                    break;
                }
                this.move(child, index);
                index = child;
            }
            this.totals[index] = total;
            this.reached[index] = cost;
            this.cells[index] = cell;
            return top;
        }

        /**
         * Moves an entry to another index.
         *
         * @param from the entry's index
         * @param to   the index it moves to
         */
        private void move(final int from, final int to) {
            this.totals[to] = this.totals[from];
            this.reached[to] = this.reached[from];
            this.cells[to] = this.cells[from];
        }
    }
}
