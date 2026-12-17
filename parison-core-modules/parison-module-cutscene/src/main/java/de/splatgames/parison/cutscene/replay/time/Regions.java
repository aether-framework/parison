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

package de.splatgames.parison.cutscene.replay.time;

import de.splatgames.parison.map.api.Walkability;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.geometry.CellRect;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The parts of a map between which nobody can walk, each with its own number.
 *
 * <p>Read once for a map, so that a way which does not exist costs nothing. Cells that only touch at a corner do not
 * belong together, because nobody walks between two blocked cells there.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Regions {

    /**
     * How many cells may be looked at for goals nobody can reach, some large maps full of them.
     */
    private static final long MAX_LOOKED = 16L << 20;

    /**
     * The cells that were read.
     */
    @NotNull
    private final CellRect area;

    /**
     * The number of the part of each cell, row by row, and 0 where nobody can stand.
     */
    private final int @NotNull [] parts;

    /**
     * The closest cells that were found.
     */
    @NotNull
    private final Map<Goal, Optional<CellPoint>> nearest = new HashMap<>();

    /**
     * How many cells were looked at for them.
     */
    private long looked;

    /**
     * Reads the parts of a map.
     *
     * @param walkable where somebody can stand
     */
    Regions(@NotNull final Walkability walkable) {
        this.area = walkable.area();
        final int width = this.area.width();
        final int cells = width * this.area.height();
        this.parts = new int[cells];
        final boolean[] free = new boolean[cells];
        for (int cell = 0; cell < cells; cell++) {
            free[cell] = !walkable.blocked(this.area.x() + cell % width, this.area.y() + cell / width);
        }
        final int[] open = new int[cells];
        int last = 0;
        for (int first = 0; first < cells; first++) {
            if (!free[first] || this.parts[first] != 0) {
                continue;
            }
            last++;
            int size = 1;
            open[0] = first;
            this.parts[first] = last;
            while (size > 0) {
                final int cell = open[--size];
                final int column = cell % width;
                size = this.reach(cell - 1, column > 0, last, free, open, size);
                size = this.reach(cell + 1, column < width - 1, last, free, open, size);
                size = this.reach(cell - width, cell >= width, last, free, open, size);
                size = this.reach(cell + width, cell + width < cells, last, free, open, size);
            }
        }
    }

    /**
     * Gives a cell the number of its neighbor, when it is free and has none.
     *
     * @param cell   the cell
     * @param inside whether the map has it
     * @param part   the number
     * @param free   where somebody can stand
     * @param open   the cells whose neighbors are still to be looked at
     * @param size   how many there are
     * @return how many there are now
     */
    private int reach(final int cell, final boolean inside, final int part, @NotNull final boolean[] free,
                      @NotNull final int[] open, final int size) {
        if (!inside || !free[cell] || this.parts[cell] != 0) {
            return size;
        }
        this.parts[cell] = part;
        open[size] = cell;
        return size + 1;
    }

    /**
     * Returns the number of the part a cell belongs to.
     *
     * @param x the column
     * @param y the row
     * @return the number, or 0 where nobody can stand
     */
    private int part(final int x, final int y) {
        return this.area.contains(x, y) ? this.parts[(y - this.area.y()) * this.area.width() + x - this.area.x()] : 0;
    }

    /**
     * Tells whether somebody can walk from one cell to another.
     *
     * @param fromX the column of the start
     * @param fromY the row of the start
     * @param toX   the column of the goal
     * @param toY   the row of the goal
     * @return whether both are free and belong together
     */
    boolean isConnected(final int fromX, final int fromY, final int toX, final int toY) {
        return this.part(fromX, fromY) != 0 && this.part(fromX, fromY) == this.part(toX, toY);
    }

    /**
     * Tells whether somebody can stand in a cell.
     *
     * @param x the column
     * @param y the row
     * @return whether it lies on the map and is free
     */
    boolean isFree(final int x, final int y) {
        return this.part(x, y) != 0;
    }

    /**
     * Returns the cell closest to a goal that somebody can walk to.
     *
     * @param fromX the column they start in
     * @param fromY the row they start in
     * @param goalX the column of the goal, on the map or not
     * @param goalY the row of the goal, on the map or not
     * @return the cell, the upper and then the left one of two that are equally close, or empty when the start is
     *     blocked or so much was looked at already that nobody looks any more
     */
    @NotNull
    Optional<CellPoint> nearest(final int fromX, final int fromY, final int goalX, final int goalY) {
        final int part = this.part(fromX, fromY);
        if (part == 0) {
            return Optional.empty();
        }
        return this.nearest.computeIfAbsent(new Goal(part, goalX, goalY), goal -> this.looked >= MAX_LOOKED
                ? Optional.empty() : Optional.of(this.find(goal, new CellPoint(fromX, fromY))));
    }

    /**
     * Looks for the cell of a part that is closest to a goal, row by row away from it.
     *
     * @param goal  the goal
     * @param start a cell of the part, so nothing farther away than it needs to be looked at
     * @return the cell
     */
    @NotNull
    private CellPoint find(@NotNull final Goal goal, @NotNull final CellPoint start) {
        final int top = this.area.y();
        final int bottom = top + this.area.height() - 1;
        final int nearY = Math.clamp(goal.y(), top, bottom);
        CellPoint found = start;
        for (int away = 0; away < this.area.height(); away++) {
            boolean closer = false;
            for (final int y : away == 0 ? new int[]{nearY} : new int[]{nearY - away, nearY + away}) {
                if (y >= top && y <= bottom && far(y, nearY, goal.y()) <= this.far(found, goal)) {
                    closer = true;
                    found = this.row(goal, y, found);
                }
            }
            if (!closer) {
                return found;
            }
        }
        return found;
    }

    /**
     * Looks along a row, away from the goal to both sides.
     *
     * @param goal  the goal
     * @param y     the row
     * @param found the closest cell so far
     * @return the closest one with this row
     */
    @NotNull
    private CellPoint row(@NotNull final Goal goal, final int y, @NotNull final CellPoint found) {
        final int left = this.area.x();
        final int right = left + this.area.width() - 1;
        final int nearX = Math.clamp(goal.x(), left, right);
        CellPoint best = found;
        for (final int step : new int[]{-1, 1}) {
            for (int x = nearX; x >= left && x <= right; x += step) {
                this.looked++;
                final CellPoint here = new CellPoint(x, y);
                final long distance = this.far(here, goal);
                final long limit = this.far(best, goal);
                if (distance > limit) {
                    break;
                }
                if (this.part(x, y) == goal.part()) {
                    best = distance < limit || before(x, y, best) ? here : best;
                    break;
                }
            }
        }
        return best;
    }

    /**
     * Returns how much farther from a goal a cell is than the closest one of the whole map, squared. That fits into a
     * number where the distance itself to a goal far outside the map does not.
     *
     * @param cell the cell
     * @param goal the goal
     * @return the difference of the squares, 0 or more
     */
    private long far(@NotNull final CellPoint cell, @NotNull final Goal goal) {
        return far(cell.x(), Math.clamp(goal.x(), this.area.x(), this.area.x() + this.area.width() - 1), goal.x())
                + far(cell.y(), Math.clamp(goal.y(), this.area.y(), this.area.y() + this.area.height() - 1),
                        goal.y());
    }

    /**
     * Returns how much farther from a goal a place is than another one, squared, in one direction.
     *
     * @param at   the place
     * @param near the other place
     * @param goal the goal
     * @return the difference of the squares
     */
    private static long far(final int at, final int near, final int goal) {
        return ((long) at - near) * ((long) at + near - 2L * goal);
    }

    /**
     * Tells which of two cells comes first.
     *
     * @param x     the column of the one
     * @param y     the row of the one
     * @param other the other
     * @return whether the one is the upper or, in the same row, the left one
     */
    private static boolean before(final int x, final int y, @NotNull final CellPoint other) {
        return y < other.y() || (y == other.y() && x < other.x());
    }

    /**
     * A goal as seen from a part of the map.
     *
     * @param part the number of the part somebody starts in
     * @param x    the column of the goal
     * @param y    the row of the goal
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Goal(int part, int x, int y) {
    }
}
