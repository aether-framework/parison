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
package de.splatgames.parison.glazz2d.collision;

import de.splatgames.parison.glazz2d.Glazz2dRoles;
import de.splatgames.parison.map.api.layer.DataLayerSpec;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.object.Point;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The solid pixels of an area of a map, as the engine sees them: the rectangles of the collision layers, and the
 * non-zero cells of collision data layers.
 *
 * <p>A rectangle makes every pixel it touches solid, from {@code floor(x)} to {@code ceil(x + w)}, as the world's
 * bitfields do. Ellipses, polygons, polylines and tile objects make the pixels of their bounds solid, so a collider
 * Tiled draws in another shape still blocks the walker; the bitfields leave them out, as the engine's do. Points make
 * nothing solid. A data layer with
 * the collision role makes the pixels of each of its non-zero cells solid: with a subdivision equal to the tile size a
 * cell is one pixel. A season adds the layers of the season collision role whose {@code season} property names it.
 *
 * <p>Only orthogonal maps have pixels the engine reads; the pixels of other orientations are all free.
 *
 * <p>Instances are mutable and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CollisionPixels {

    /**
     * The width of the player's foot box in pixels: the soles of the walking sprite.
     */
    static final int FOOT_WIDTH = 10;

    /**
     * The height of the player's foot box in pixels, its bottom edge at the feet.
     */
    static final int FOOT_HEIGHT = 4;

    /**
     * The most pixels one area may hold, 2^28; a larger area is answered in parts by the caller.
     */
    static final long MAX_PIXELS = 1L << 28;

    /**
     * The area's left edge in map pixels.
     */
    private final int left;

    /**
     * The area's top edge in map pixels.
     */
    private final int top;

    /**
     * The solid pixels of the area, relative to its corner.
     */
    @NotNull
    private final Bitfields pixels;

    /**
     * Creates the pixels of an area.
     *
     * @param left   the area's left edge in map pixels
     * @param top    the area's top edge in map pixels
     * @param pixels the area's solid pixels
     */
    private CollisionPixels(final int left, final int top, @NotNull final Bitfields pixels) {
        this.left = left;
        this.top = top;
        this.pixels = pixels;
    }

    /**
     * Reads the solid pixels of an area of a map.
     *
     * @param map    the map
     * @param season the season whose collision is added, or {@code null} for the base collision
     * @param left   the area's left edge in map pixels
     * @param top    the area's top edge in map pixels
     * @param width  the area's width in pixels, at least 1
     * @param height the area's height in pixels, at least 1
     * @return the pixels
     * @throws NullPointerException if {@code map} is {@code null}
     * @throws IllegalArgumentException if the area is empty or larger than {@value #MAX_PIXELS} pixels
     */
    @NotNull
    public static CollisionPixels of(@NotNull final TileMap map,
                              @Nullable final String season,
                              final int left,
                              final int top,
                              final int width,
                              final int height) {
        return of(map, season, left, top, width, height, true);
    }

    /**
     * Reads the solid pixels of an area of a map, with or without the rectangles of object layers.
     *
     * <p>Without rectangles only the collision data layers count: the world's bitfields take the rectangles from the
     * chunk files themselves, where they are clipped and written exactly, and add the data layers' cells from here.
     * The world export reads layers by name on every map, as the engine's tools do, so this form does too.
     *
     * @param map        the map
     * @param season     the season whose collision is added, or {@code null} for the base collision
     * @param left       the area's left edge in map pixels
     * @param top        the area's top edge in map pixels
     * @param width      the area's width in pixels, at least 1
     * @param height     the area's height in pixels, at least 1
     * @param rectangles whether the rectangles of collision object layers count
     * @return the pixels
     * @throws NullPointerException if {@code map} is {@code null}
     * @throws IllegalArgumentException if the area is empty or larger than {@value #MAX_PIXELS} pixels
     */
    @NotNull
    public static CollisionPixels of(@NotNull final TileMap map,
                              @Nullable final String season,
                              final int left,
                              final int top,
                              final int width,
                              final int height,
                              final boolean rectangles) {
        return of(map, season, left, top, width, height, rectangles, Set.of());
    }

    /**
     * Reads the solid pixels of an area of a map, without the layers that variant values leave out.
     *
     * <p>A layer bound to another value of a variant dimension than the one asked for adds nothing, so a door's
     * collision that only exists in winter blocks nothing in summer.
     *
     * @param map        the map
     * @param season     the season whose collision is added, or {@code null} for the base collision
     * @param left       the area's left edge in map pixels
     * @param top        the area's top edge in map pixels
     * @param width      the area's width in pixels, at least 1
     * @param height     the area's height in pixels, at least 1
     * @param rectangles whether the rectangles of collision object layers count
     * @param leftOut    the ids of the layers that add nothing
     * @return the pixels
     * @throws NullPointerException if {@code map} or {@code leftOut} is {@code null}
     * @throws IllegalArgumentException if the area is empty or larger than {@value #MAX_PIXELS} pixels
     */
    @NotNull
    public static CollisionPixels of(@NotNull final TileMap map,
                              @Nullable final String season,
                              final int left,
                              final int top,
                              final int width,
                              final int height,
                              final boolean rectangles,
                              @NotNull final Set<String> leftOut) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(leftOut, "leftOut");
        if (width < 1 || height < 1 || (long) width * height > MAX_PIXELS) {
            throw new IllegalArgumentException("An area has 1 to " + MAX_PIXELS + " pixels, not " + width + " by "
                    + height);
        }
        final CollisionPixels area = new CollisionPixels(left, top, new Bitfields(width, height));
        if (!"orthogonal".equals(map.head().orientation())) {
            return area;
        }
        for (final Layer layer : map.head().allLayers()) {
            final Optional<String> role = Glazz2dRoles.roleOf(map.head(), layer, !rectangles);
            final boolean counts = role.filter(Glazz2dRoles.COLLISION::equals).isPresent()
                    || (season != null && role.filter(Glazz2dRoles.SEASON_COLLISION::equals).isPresent()
                    && Glazz2dRoles.seasonOf(layer).filter(season::equals).isPresent());
            if (!counts || leftOut.contains(layer.id())) {
                continue;
            }
            if (layer.kind() == LayerKind.OBJECTS && rectangles) {
                map.objectsOf(layer.id()).ifPresent(area::addRectangles);
            } else if (layer.kind() == LayerKind.DATA) {
                final DataLayerSpec spec = layer.spec().orElse(new DataLayerSpec(1, 1, List.of()));
                map.dataOf(layer.id()).ifPresent(grid -> area.addCells(grid, spec.subdivision(),
                        map.head().tileWidth(), map.head().tileHeight()));
            }
        }
        return area;
    }

    /**
     * Tells whether a map pixel is solid; pixels outside the area are free.
     *
     * @param x the column in map pixels
     * @param y the row in map pixels
     * @return {@code true} if the pixel is solid
     */
    public boolean solid(final int x, final int y) {
        return this.pixels.solid(x - this.left, y - this.top);
    }

    /**
     * Tells whether a box touches a solid pixel.
     *
     * @param x      the box's left edge in map pixels
     * @param y      the box's top edge in map pixels
     * @param width  the box's width
     * @param height the box's height
     * @return {@code true} if a pixel of the box is solid
     */
    boolean boxSolid(final int x, final int y, final int width, final int height) {
        for (int row = y; row < y + height; row++) {
            for (int column = x; column < x + width; column++) {
                if (this.solid(column, row)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Tells whether the player's foot box touches a solid pixel, its bottom edge at the feet and centered on them.
     *
     * @param feetX the feet's column in map pixels
     * @param feetY the feet's row in map pixels; the box ends above it
     * @return {@code true} if the feet cannot stand there
     */
    boolean footSolid(final int feetX, final int feetY) {
        return this.boxSolid(feetX - FOOT_WIDTH / 2, feetY - FOOT_HEIGHT, FOOT_WIDTH, FOOT_HEIGHT);
    }

    /**
     * Counts the solid pixels of the area.
     *
     * @return the count
     */
    long count() {
        return this.pixels.count();
    }

    /**
     * Names the area.
     *
     * @return for example {@code CollisionPixels[at 0, 0, Bitfields[64 x 64, 12 solid]]}
     */
    @NotNull
    @Override
    public String toString() {
        return "CollisionPixels[at " + this.left + ", " + this.top + ", " + this.pixels + "]";
    }

    /**
     * Makes the pixels of a layer's rectangles, and the bounds of its other shapes but points, solid.
     *
     * @param objects the layer's objects
     */
    private void addRectangles(@NotNull final ObjectSet<MapObject> objects) {
        for (final MapObject object : objects.objects().values()) {
            double left = object.x();
            double top = object.y();
            double right = object.x() + object.width();
            double bottom = object.y() + object.height();
            if (object.shape() == ObjectShape.POINT) {
                continue;
            }
            if (object.gid() != 0) {
                top = object.y() - object.height();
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
            this.pixels.fill(Math.floor(left) - this.left, Math.floor(top) - this.top, Math.ceil(right) - this.left,
                    Math.ceil(bottom) - this.top);
        }
    }

    /**
     * Makes the pixels of a data layer's non-zero cells solid.
     *
     * @param grid        the layer's cells
     * @param subdivision the layer's cells per tile along each axis
     * @param tileWidth   the map's tile width
     * @param tileHeight  the map's tile height
     */
    private void addCells(@NotNull final Grid grid,
                          final int subdivision,
                          final int tileWidth,
                          final int tileHeight) {
        final double cellWidth = (double) tileWidth / subdivision;
        final double cellHeight = (double) tileHeight / subdivision;
        final int firstColumn = (int) Math.floor(this.left / cellWidth);
        final int firstRow = (int) Math.floor(this.top / cellHeight);
        final int lastColumn = (int) Math.ceil((this.left + this.pixels.width()) / cellWidth);
        final int lastRow = (int) Math.ceil((this.top + this.pixels.height()) / cellHeight);
        for (int chunkY = Math.floorDiv(firstRow, GridChunk.SIZE); chunkY <= Math.floorDiv(lastRow, GridChunk.SIZE);
                chunkY++) {
            for (int chunkX = Math.floorDiv(firstColumn, GridChunk.SIZE);
                    chunkX <= Math.floorDiv(lastColumn, GridChunk.SIZE); chunkX++) {
                final Optional<GridChunk> chunk = grid.chunk(chunkX, chunkY);
                if (chunk.isEmpty()) {
                    continue;
                }
                final int[] values = chunk.get().values();
                for (int index = 0; index < values.length; index++) {
                    if (values[index] == 0) {
                        continue;
                    }
                    final int column = chunkX * GridChunk.SIZE + index % GridChunk.SIZE;
                    final int row = chunkY * GridChunk.SIZE + index / GridChunk.SIZE;
                    this.pixels.fill(Math.floor(column * cellWidth) - this.left,
                            Math.floor(row * cellHeight) - this.top,
                            Math.ceil((column + 1) * cellWidth) - this.left,
                            Math.ceil((row + 1) * cellHeight) - this.top);
                }
            }
        }
    }
}
