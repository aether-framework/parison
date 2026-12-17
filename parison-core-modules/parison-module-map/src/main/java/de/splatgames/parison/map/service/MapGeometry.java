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

import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.geometry.CellRect;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.object.Point;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.module.api.parts.grid.Grid;
import java.util.function.BiConsumer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The geometry of a map's grid for the service and the agent tools: which cell lies under a pixel, which cells an
 * object covers, and which cells neighbor a cell, for every orientation Tiled knows.
 *
 * <p>Object positions are in Tiled's object coordinates: pixels on orthogonal, staggered and hexagonal maps, and on
 * isometric maps pixels of the tile height along both grid axes, as Tiled stores them there. Staggered and hexagonal
 * maps use Tiled's render parameters: a staggered map is a hexagonal one with sides of length 0. A pixel's cell there
 * is the cell whose center is nearest, in the diamond metric for staggered maps and the plane's for hexagonal ones.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapGeometry {

    /**
     * The orientations.
     */
    enum Kind {

        /**
         * Square cells in rows and columns.
         */
        ORTHOGONAL,

        /**
         * Diamond cells in a rotated grid; neighbors as on an orthogonal map.
         */
        ISOMETRIC,

        /**
         * Diamond cells in shifted rows or columns.
         */
        STAGGERED,

        /**
         * Hexagonal cells in shifted rows or columns.
         */
        HEXAGONAL
    }

    /**
     * The orientation.
     */
    @NotNull
    private final Kind kind;

    /**
     * The tile width in pixels, at least 1.
     */
    private final int tileWidth;

    /**
     * The tile height in pixels, at least 1.
     */
    private final int tileHeight;

    /**
     * Whether columns are shifted rather than rows.
     */
    private final boolean staggerX;

    /**
     * Whether odd rows or columns are shifted rather than even ones.
     */
    private final boolean staggerOdd;

    /**
     * The width of a column step in pixels.
     */
    private final double columnWidth;

    /**
     * The height of a row step in pixels.
     */
    private final double rowHeight;

    /**
     * Reads the geometry of a map.
     *
     * @param head the map's head
     */
    public MapGeometry(@NotNull final MapHead head) {
        this.kind = switch (head.orientation()) {
            case "isometric" -> Kind.ISOMETRIC;
            case "staggered" -> Kind.STAGGERED;
            case "hexagonal" -> Kind.HEXAGONAL;
            default -> Kind.ORTHOGONAL;
        };
        this.tileWidth = Math.max(1, head.tileWidth());
        this.tileHeight = Math.max(1, head.tileHeight());
        this.staggerX = "x".equals(head.staggerAxis().orElse("y"));
        this.staggerOdd = !"even".equals(head.staggerIndex().orElse("odd"));
        final int side = this.kind == Kind.HEXAGONAL ? Math.max(0, head.hexSideLength()) : 0;
        final double sideX = this.staggerX ? side : 0;
        final double sideY = this.staggerX ? 0 : side;
        this.columnWidth = (this.tileWidth - sideX) / 2.0 + sideX;
        this.rowHeight = (this.tileHeight - sideY) / 2.0 + sideY;
    }

    /**
     * Returns the orientation.
     *
     * @return the kind
     */
    @NotNull
    Kind kind() {
        return this.kind;
    }

    /**
     * Returns the cell under a point in object coordinates.
     *
     * @param x the horizontal position
     * @param y the vertical position
     * @return the cell
     */
    @NotNull
    CellPoint cellOf(final double x, final double y) {
        return switch (this.kind) {
            case ORTHOGONAL -> new CellPoint(floor(x / this.tileWidth), floor(y / this.tileHeight));
            case ISOMETRIC -> new CellPoint(floor(x / this.tileHeight), floor(y / this.tileHeight));
            default -> this.nearest(x, y);
        };
    }

    /**
     * Returns the cell under an object's position.
     *
     * @param object the object
     * @return the cell
     */
    @NotNull
    public CellPoint cellOf(@NotNull final MapObject object) {
        return this.cellOf(object.x(), object.y());
    }

    /**
     * Calls an action for every cell an object's bounds overlap with a positive area, inside the grid's range.
     *
     * <p>The bounds are the axis-aligned box around the object's shape after its rotation: a rectangle, an ellipse,
     * a text or a capsule from its size, a polygon or polyline from its points, a tile object from its size above its
     * position. A point, and a shape without area, covers no cell. On staggered and hexagonal maps a cell is covered
     * when its center lies in the box or one of the box's corners lies in the cell.
     *
     * <p>The cells visited are those of {@link #coveredRange(MapObject)}, so an object far larger than any map visits
     * every cell of the grid's range it covers; callers that ask about an area use
     * {@link #forEachCovered(MapObject, long[], CellRect, BiConsumer)} with a clip instead.
     *
     * @param object the object
     * @param action receives each covered cell's column and row
     */
    void forEachCovered(@NotNull final MapObject object, @NotNull final BiConsumer<Integer, Integer> action) {
        final long[] range = this.coveredRange(object);
        if (range != null) {
            this.forEachCovered(object, range, null, action);
        }
    }

    /**
     * Calls an action for every cell of a clip an object covers, visiting only the cells where its range and the clip
     * overlap.
     *
     * <p>The work is bounded by the clip, however large the object is.
     *
     * @param object the object
     * @param range  the object's {@link #coveredRange(MapObject)}
     * @param clip   the cells asked about, or {@code null} for the whole range
     * @param action receives each covered cell's column and row
     */
    void forEachCovered(@NotNull final MapObject object,
                        @NotNull final long[] range,
                        @Nullable final CellRect clip,
                        @NotNull final BiConsumer<Integer, Integer> action) {
        long left = range[0];
        long top = range[1];
        long right = range[2];
        long bottom = range[3];
        if (clip != null) {
            left = Math.max(left, clip.x());
            top = Math.max(top, clip.y());
            right = Math.min(right, (long) clip.x() + clip.width() - 1);
            bottom = Math.min(bottom, (long) clip.y() + clip.height() - 1);
        }
        if (left > right || top > bottom) {
            return;
        }
        final boolean exact = this.kind == Kind.ORTHOGONAL || this.kind == Kind.ISOMETRIC;
        final double[] box = exact ? null : bounds(object);
        for (long row = top; row <= bottom; row++) {
            for (long column = left; column <= right; column++) {
                if (box != null) {
                    final double[] center = this.center((int) column, (int) row);
                    final boolean inside = center[0] >= box[0] && center[0] < box[2] && center[1] >= box[1]
                            && center[1] < box[3];
                    if (!inside && !this.cornerIn(box, (int) column, (int) row)) {
                        continue;
                    }
                }
                action.accept((int) column, (int) row);
            }
        }
    }

    /**
     * Returns the cells an object may cover, clamped to the grid's range.
     *
     * <p>On orthogonal and isometric maps every cell of the range is covered; on staggered and hexagonal maps the
     * range is one cell wider on every side than the cells nearest the box's corners, and
     * {@link #forEachCovered(MapObject, long[], CellRect, BiConsumer)} tests each cell of it.
     *
     * @param object the object
     * @return {@code {left, top, right, bottom}}, inclusive, or {@code null} if the object covers no cell of the grid,
     *         a range lying wholly beyond the grid's range included; only a range that overlaps it is clamped
     */
    @Nullable
    long[] coveredRange(@NotNull final MapObject object) {
        final double[] box = bounds(object);
        if (box == null || !(box[2] > box[0]) || !(box[3] > box[1])) {
            return null;
        }
        final double left;
        final double top;
        final double right;
        final double bottom;
        if (this.kind == Kind.ORTHOGONAL || this.kind == Kind.ISOMETRIC) {
            final double width = this.kind == Kind.ORTHOGONAL ? this.tileWidth : this.tileHeight;
            left = Math.floor(box[0] / width);
            top = Math.floor(box[1] / this.tileHeight);
            right = Math.ceil(box[2] / width) - 1;
            bottom = Math.ceil(box[3] / this.tileHeight) - 1;
        } else {
            final CellPoint first = this.nearest(box[0], box[1]);
            final CellPoint last = this.nearest(box[2], box[3]);
            left = (double) Math.min(first.x(), last.x()) - 1;
            top = (double) Math.min(first.y(), last.y()) - 1;
            right = (double) Math.max(first.x(), last.x()) + 1;
            bottom = (double) Math.max(first.y(), last.y()) + 1;
        }
        final double bound = Grid.MAX_COORDINATE;
        if (!(left <= right) || !(top <= bottom) || right < -bound || left >= bound || bottom < -bound
                || top >= bound) {
            return null;
        }
        return new long[] {cell(left), cell(top), cell(right), cell(bottom)};
    }

    /**
     * Clamps a cell coordinate to the grid's range.
     *
     * @param value the coordinate, possibly far outside the range or not finite
     * @return the coordinate in {@code [-Grid.MAX_COORDINATE, Grid.MAX_COORDINATE - 1]}
     */
    private static long cell(final double value) {
        final double bound = Grid.MAX_COORDINATE;
        return (long) Math.max(-bound, Math.min(bound - 1, value));
    }

    /**
     * Calls an action for every neighbor of a cell a walker may step to, before blocked cells are considered.
     *
     * @param x         the column
     * @param y         the row
     * @param diagonals whether diagonal steps on orthogonal and isometric maps are wanted
     * @param action    receives each neighbor's column and row, and whether the step is diagonal
     */
    void forEachNeighbor(final int x, final int y, final boolean diagonals, @NotNull final NeighborAction action) {
        switch (this.kind) {
            case ORTHOGONAL, ISOMETRIC -> {
                action.accept(x + 1, y, false);
                action.accept(x - 1, y, false);
                action.accept(x, y + 1, false);
                action.accept(x, y - 1, false);
                if (diagonals) {
                    action.accept(x + 1, y + 1, true);
                    action.accept(x - 1, y + 1, true);
                    action.accept(x + 1, y - 1, true);
                    action.accept(x - 1, y - 1, true);
                }
            }
            case STAGGERED -> {
                if (this.staggerX) {
                    final int shift = this.shifted(x) ? 0 : -1;
                    action.accept(x - 1, y + shift, false);
                    action.accept(x - 1, y + shift + 1, false);
                    action.accept(x + 1, y + shift, false);
                    action.accept(x + 1, y + shift + 1, false);
                } else {
                    final int shift = this.shifted(y) ? 0 : -1;
                    action.accept(x + shift, y - 1, false);
                    action.accept(x + shift + 1, y - 1, false);
                    action.accept(x + shift, y + 1, false);
                    action.accept(x + shift + 1, y + 1, false);
                }
            }
            case HEXAGONAL -> {
                if (this.staggerX) {
                    final int shift = this.shifted(x) ? 0 : -1;
                    action.accept(x, y - 1, false);
                    action.accept(x, y + 1, false);
                    action.accept(x - 1, y + shift, false);
                    action.accept(x - 1, y + shift + 1, false);
                    action.accept(x + 1, y + shift, false);
                    action.accept(x + 1, y + shift + 1, false);
                } else {
                    final int shift = this.shifted(y) ? 0 : -1;
                    action.accept(x - 1, y, false);
                    action.accept(x + 1, y, false);
                    action.accept(x + shift, y - 1, false);
                    action.accept(x + shift + 1, y - 1, false);
                    action.accept(x + shift, y + 1, false);
                    action.accept(x + shift + 1, y + 1, false);
                }
            }
            default -> throw new IllegalStateException("Unknown orientation " + this.kind);
        }
    }

    /**
     * Returns a lower bound of the cost from one cell to another, for A*.
     *
     * @param fromX     the first cell's column
     * @param fromY     the first cell's row
     * @param toX       the second cell's column
     * @param toY       the second cell's row
     * @param diagonals whether diagonal steps cost the square root of 2 on orthogonal and isometric maps
     * @return the estimate, never above the real cost
     */
    double estimate(final int fromX, final int fromY, final int toX, final int toY, final boolean diagonals) {
        return switch (this.kind) {
            case ORTHOGONAL, ISOMETRIC -> {
                final double dx = Math.abs((double) toX - fromX);
                final double dy = Math.abs((double) toY - fromY);
                yield diagonals ? Math.max(dx, dy) + (Math.sqrt(2.0) - 1.0) * Math.min(dx, dy) : dx + dy;
            }
            case STAGGERED -> {
                // In doubled units a step moves one unit along both screen axes: the larger difference counts.
                final long[] from = this.doubled(fromX, fromY);
                final long[] to = this.doubled(toX, toY);
                yield Math.max(Math.abs(to[0] - from[0]), Math.abs(to[1] - from[1]));
            }
            case HEXAGONAL -> {
                final long[] from = this.axial(fromX, fromY);
                final long[] to = this.axial(toX, toY);
                final long dq = to[0] - from[0];
                final long dr = to[1] - from[1];
                yield (Math.abs(dq) + Math.abs(dr) + Math.abs(dq + dr)) / 2.0;
            }
        };
    }

    /**
     * Returns the chunk-aligned area of 32 by 32 cells around a cell.
     *
     * @param x the column
     * @param y the row
     * @return the area
     */
    @NotNull
    static CellRect chunkAround(final int x, final int y) {
        return new CellRect(Math.floorDiv(x, 32) * 32, Math.floorDiv(y, 32) * 32, 32, 32);
    }

    /**
     * Returns the axis-aligned bounds of an object after its rotation.
     *
     * @param object the object
     * @return {@code {left, top, right, bottom}}, or {@code null} for a point
     */
    @Nullable
    static double[] bounds(@NotNull final MapObject object) {
        if (object.shape() == ObjectShape.POINT) {
            return null;
        }
        final double[][] corners;
        if (object.shape() == ObjectShape.POLYGON || object.shape() == ObjectShape.POLYLINE) {
            corners = new double[object.points().size()][];
            for (int index = 0; index < corners.length; index++) {
                final Point point = object.points().get(index);
                corners[index] = new double[] {point.x(), point.y()};
            }
        } else if (object.isTile()) {
            corners = new double[][] {{0, -object.height()}, {object.width(), -object.height()},
                    {object.width(), 0}, {0, 0}};
        } else {
            corners = new double[][] {{0, 0}, {object.width(), 0}, {object.width(), object.height()},
                    {0, object.height()}};
        }
        if (corners.length == 0) {
            return null;
        }
        final double angle = Math.toRadians(object.rotation());
        final double cos = Math.cos(angle);
        final double sin = Math.sin(angle);
        final double[] box = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
                Double.NEGATIVE_INFINITY};
        for (final double[] corner : corners) {
            final double x = object.x() + corner[0] * cos - corner[1] * sin;
            final double y = object.y() + corner[0] * sin + corner[1] * cos;
            box[0] = Math.min(box[0], x);
            box[1] = Math.min(box[1], y);
            box[2] = Math.max(box[2], x);
            box[3] = Math.max(box[3], y);
        }
        return box;
    }

    /**
     * Tells whether a row or column is shifted by half a cell.
     *
     * @param index the row on maps staggered along y, the column on maps staggered along x
     * @return {@code true} if it is shifted
     */
    private boolean shifted(final int index) {
        return (Math.floorMod(index, 2) == 1) == this.staggerOdd;
    }

    /**
     * Returns a cell's center in pixels on a staggered or hexagonal map.
     *
     * @param x the column
     * @param y the row
     * @return {@code {x, y}}
     */
    @NotNull
    private double[] center(final int x, final int y) {
        if (this.staggerX) {
            return new double[] {x * this.columnWidth + this.tileWidth / 2.0,
                    y * (double) this.tileHeight + (this.shifted(x) ? this.tileHeight / 2.0 : 0.0)
                            + this.tileHeight / 2.0};
        }
        return new double[] {x * (double) this.tileWidth + (this.shifted(y) ? this.tileWidth / 2.0 : 0.0)
                + this.tileWidth / 2.0, y * this.rowHeight + this.tileHeight / 2.0};
    }

    /**
     * Returns the cell of a staggered or hexagonal map whose center is nearest to a pixel.
     *
     * @param x the horizontal pixel
     * @param y the vertical pixel
     * @return the cell
     */
    @NotNull
    private CellPoint nearest(final double x, final double y) {
        final int column = this.staggerX ? floor(x / this.columnWidth) : floor(x / this.tileWidth);
        final int row = this.staggerX ? floor(y / this.tileHeight) : floor(y / this.rowHeight);
        CellPoint best = new CellPoint(column, row);
        double bestDistance = Double.POSITIVE_INFINITY;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                final double[] center = this.center(column + dx, row + dy);
                final double distance = this.kind == Kind.STAGGERED
                        ? Math.abs(center[0] - x) / (this.tileWidth / 2.0) + Math.abs(center[1] - y)
                        / (this.tileHeight / 2.0)
                        : Math.hypot(center[0] - x, center[1] - y);
                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = new CellPoint(column + dx, row + dy);
                }
            }
        }
        return best;
    }

    /**
     * Tells whether a corner of a box lies in a cell of a staggered or hexagonal map.
     *
     * @param box    the box
     * @param column the cell's column
     * @param row    the cell's row
     * @return {@code true} if a corner's nearest cell is the cell
     */
    private boolean cornerIn(@NotNull final double[] box, final int column, final int row) {
        final double[][] corners = {{box[0], box[1]}, {box[2] - 1e-9, box[1]}, {box[0], box[3] - 1e-9},
                {box[2] - 1e-9, box[3] - 1e-9}};
        for (final double[] corner : corners) {
            final CellPoint cell = this.nearest(corner[0], corner[1]);
            if (cell.x() == column && cell.y() == row) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns a staggered map's cell center in doubled units, where a step changes both coordinates by one.
     *
     * @param x the column
     * @param y the row
     * @return {@code {horizontal, vertical}}
     */
    @NotNull
    private long[] doubled(final int x, final int y) {
        if (this.staggerX) {
            return new long[] {x, 2L * y + (this.shifted(x) ? 1 : 0)};
        }
        return new long[] {2L * x + (this.shifted(y) ? 1 : 0), y};
    }

    /**
     * Returns a hexagonal map's cell in axial coordinates.
     *
     * @param x the column
     * @param y the row
     * @return {@code {q, r}}
     */
    @NotNull
    private long[] axial(final int x, final int y) {
        if (this.staggerX) {
            final long shift = this.staggerOdd ? (x - (long) Math.floorMod(x, 2)) / 2 : (x + (long) Math.floorMod(x,
                    2)) / 2;
            return new long[] {x, y - shift};
        }
        final long shift = this.staggerOdd ? (y - (long) Math.floorMod(y, 2)) / 2 : (y + (long) Math.floorMod(y, 2))
                / 2;
        return new long[] {x - shift, y};
    }

    /**
     * Rounds down to an {@code int}, clamping the far ranges.
     *
     * @param value the value
     * @return the floor
     */
    private static int floor(final double value) {
        final double floor = Math.floor(value);
        return floor >= Integer.MAX_VALUE ? Integer.MAX_VALUE : floor <= Integer.MIN_VALUE ? Integer.MIN_VALUE
                : (int) floor;
    }

    /**
     * Receives a neighbor.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface NeighborAction {

        /**
         * Receives a neighbor.
         *
         * @param x        the column
         * @param y        the row
         * @param diagonal whether the step is diagonal
         */
        void accept(final int x, final int y, final boolean diagonal);
    }
}
