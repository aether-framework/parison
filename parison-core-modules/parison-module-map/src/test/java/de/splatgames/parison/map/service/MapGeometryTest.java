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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.tilemap.MapHead;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests of {@link MapGeometry}: the neighbors, estimates and cells of every orientation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MapGeometryTest {

    @Test
    @DisplayName("orthogonal and isometric cells have four sides and four diagonals")
    void orthogonalNeighbors() {
        final MapGeometry orthogonal = geometry("orthogonal", null, null, 0);

        assertThat(neighbors(orthogonal, 2, 2, false)).containsExactlyInAnyOrder("3,2", "1,2", "2,3", "2,1");
        assertThat(neighbors(orthogonal, 2, 2, true)).containsExactlyInAnyOrder("3,2", "1,2", "2,3", "2,1",
                "3,3*", "1,3*", "3,1*", "1,1*");
        assertThat(neighbors(geometry("isometric", null, null, 0), 0, 0, false))
                .containsExactlyInAnyOrder("1,0", "-1,0", "0,1", "0,-1");
    }

    @Test
    @DisplayName("staggered cells have the four cells that share an edge, by stagger axis and index")
    void staggeredNeighbors() {
        final MapGeometry rowsOdd = geometry("staggered", "y", "odd", 0);
        assertThat(neighbors(rowsOdd, 2, 1, true)).containsExactlyInAnyOrder("2,0", "3,0", "2,2", "3,2");
        assertThat(neighbors(rowsOdd, 2, 2, true)).containsExactlyInAnyOrder("1,1", "2,1", "1,3", "2,3");
        assertThat(neighbors(geometry("staggered", "y", "even", 0), 2, 2, false))
                .containsExactlyInAnyOrder("2,1", "3,1", "2,3", "3,3");
        final MapGeometry columnsOdd = geometry("staggered", "x", "odd", 0);
        assertThat(neighbors(columnsOdd, 1, 2, false)).containsExactlyInAnyOrder("0,2", "0,3", "2,2", "2,3");
        assertThat(neighbors(columnsOdd, 2, 2, false)).containsExactlyInAnyOrder("1,1", "1,2", "3,1", "3,2");
        assertThat(neighbors(rowsOdd, 0, -1, false)).containsExactlyInAnyOrder("0,-2", "1,-2", "0,0", "1,0");
    }

    @Test
    @DisplayName("hexagonal cells have six neighbors, by stagger axis and index")
    void hexagonalNeighbors() {
        final MapGeometry rowsOdd = geometry("hexagonal", "y", "odd", 8);
        assertThat(neighbors(rowsOdd, 2, 1, false)).containsExactlyInAnyOrder("1,1", "3,1", "2,0", "3,0", "2,2",
                "3,2");
        assertThat(neighbors(rowsOdd, 2, 2, false)).containsExactlyInAnyOrder("1,2", "3,2", "1,1", "2,1", "1,3",
                "2,3");
        assertThat(neighbors(geometry("hexagonal", "y", "even", 8), 2, 2, false))
                .containsExactlyInAnyOrder("1,2", "3,2", "2,1", "3,1", "2,3", "3,3");
        assertThat(neighbors(geometry("hexagonal", "x", "odd", 8), 1, 2, false))
                .containsExactlyInAnyOrder("1,1", "1,3", "0,2", "0,3", "2,2", "2,3");
        assertThat(neighbors(geometry("hexagonal", "x", "even", 8), 2, 2, false))
                .containsExactlyInAnyOrder("2,1", "2,3", "1,2", "1,3", "3,2", "3,3");
    }

    @Test
    @DisplayName("on every orientation the estimate never exceeds the shortest way and is exact on straight lines")
    void estimatesAreAdmissible() {
        final List<MapGeometry> geometries = List.of(geometry("orthogonal", null, null, 0),
                geometry("isometric", null, null, 0), geometry("staggered", "y", "odd", 0),
                geometry("staggered", "y", "even", 0), geometry("staggered", "x", "odd", 0),
                geometry("staggered", "x", "even", 0), geometry("hexagonal", "y", "odd", 8),
                geometry("hexagonal", "y", "even", 8), geometry("hexagonal", "x", "odd", 8),
                geometry("hexagonal", "x", "even", 8));
        for (final MapGeometry geometry : geometries) {
            for (final int[] start : new int[][] {{5, 5}, {6, 7}, {0, 0}}) {
                final Map<String, Integer> distances = breadthFirst(geometry, start[0], start[1]);
                for (final Map.Entry<String, Integer> entry : distances.entrySet()) {
                    final String[] cell = entry.getKey().split(",", -1);
                    assertThat(geometry.estimate(start[0], start[1], Integer.parseInt(cell[0]),
                            Integer.parseInt(cell[1]), false)).as("%s from %s,%s to %s", geometry.kind(), start[0],
                            start[1], entry.getKey()).isLessThanOrEqualTo(entry.getValue() + 1e-9);
                }
            }
        }
        assertThat(geometry("orthogonal", null, null, 0).estimate(0, 0, 3, 4, false)).isEqualTo(7.0);
        assertThat(geometry("orthogonal", null, null, 0).estimate(0, 0, 3, 3, true)).isEqualTo(3 * Math.sqrt(2.0));
        assertThat(geometry("hexagonal", "y", "odd", 8).estimate(0, 0, 4, 0, false)).isEqualTo(4.0);
        assertThat(geometry("staggered", "y", "odd", 0).estimate(0, 0, 0, 4, false)).isEqualTo(4.0);
    }

    @Test
    @DisplayName("a point lies in the cell of its orientation's grid")
    void findsCells() {
        assertThat(geometry("orthogonal", null, null, 0).cellOf(40, 70)).isEqualTo(new CellPoint(1, 2));
        assertThat(geometry("orthogonal", null, null, 0).cellOf(-1, -33)).isEqualTo(new CellPoint(-1, -2));
        assertThat(geometry("isometric", null, null, 0).cellOf(17, 33)).isEqualTo(new CellPoint(1, 2));
        assertThat(geometry("staggered", "y", "odd", 0).cellOf(64, 16)).isEqualTo(new CellPoint(1, 1));
        assertThat(geometry("staggered", "y", "odd", 0).cellOf(16, 8)).isEqualTo(new CellPoint(0, 0));
        assertThat(geometry("hexagonal", "y", "odd", 16).cellOf(32, 40)).isEqualTo(new CellPoint(0, 1));
    }

    @Test
    @DisplayName("an object covers the cells its bounds overlap, a tile object above its position, a point none")
    void coversCells() {
        final MapGeometry orthogonal = geometry("orthogonal", null, null, 0);

        assertThat(covered(orthogonal, MapObject.rectangle(1, "a", 16, 16, 16, 32)))
                .containsExactlyInAnyOrder("0,0", "0,1");
        assertThat(covered(orthogonal, MapObject.rectangle(1, "a", 30, 40, 4, 1)))
                .containsExactlyInAnyOrder("0,1", "1,1");
        assertThat(covered(orthogonal, MapObject.rectangle(1, "a", 16, 16, 0, 16))).isEmpty();
        final MapObject point = new MapObject(8, 8, 1, "a", "", "", ObjectShape.POINT, 0, 0, 0, 0, true, 1.0,
                Optional.empty(), List.of(), Optional.empty(), List.of(), Optional.empty());
        assertThat(covered(orthogonal, point)).isEmpty();
        final MapObject tile = new MapObject(16, 32, 1, "a", "", "", ObjectShape.RECTANGLE, 16, 16, 0, 5, true, 1.0,
                Optional.empty(), List.of(), Optional.empty(), List.of(), Optional.empty());
        assertThat(covered(orthogonal, tile)).containsExactly("0,0");
        final MapObject turned = new MapObject(16, 16, 1, "a", "", "", ObjectShape.RECTANGLE, 32, 8, 90, 0, true, 1.0,
                Optional.empty(), List.of(), Optional.empty(), List.of(), Optional.empty());
        assertThat(covered(orthogonal, turned)).containsExactlyInAnyOrder("0,0", "0,1");
        assertThat(covered(geometry("hexagonal", "y", "odd", 16), MapObject.rectangle(1, "a", 20, 20, 24, 24)))
                .contains("0,0");
    }

    /**
     * Makes the geometry of a map of 32 by 32 pixel tiles.
     *
     * @param orientation the orientation
     * @param axis        the stagger axis, or {@code null}
     * @param index       the stagger index, or {@code null}
     * @param side        the hexagonal side length
     * @return the geometry
     */
    @NotNull
    static MapGeometry geometry(@NotNull final String orientation,
                                @Nullable final String axis,
                                @Nullable final String index,
                                final int side) {
        return new MapGeometry(head(orientation, axis, index, side, 12, 12, List.of()));
    }

    /**
     * Makes a head.
     *
     * @param orientation the orientation
     * @param axis        the stagger axis, or {@code null}
     * @param index       the stagger index, or {@code null}
     * @param side        the hexagonal side length
     * @param width       the columns
     * @param height      the rows
     * @param layers      the layers
     * @return the head, with tiles of 32 by 32 pixels, or 32 by 16 on staggered and isometric maps
     */
    @NotNull
    static MapHead head(@NotNull final String orientation,
                        @Nullable final String axis,
                        @Nullable final String index,
                        final int side,
                        final int width,
                        final int height,
                        @NotNull final List<Layer> layers) {
        final int tileHeight = orientation.equals("staggered") || orientation.equals("isometric") ? 16 : 32;
        return new MapHead(Optional.of("1.10"), Optional.empty(), "", orientation, Optional.of("right-down"), -1,
                width, height, 32, tileHeight, side, Optional.ofNullable(axis), Optional.ofNullable(index), 0.0, 0.0,
                Optional.empty(), false, 2, 1, List.of(), Optional.empty(), List.of(), layers, List.of(),
                Optional.empty(), FileForm.XML);
    }

    /**
     * Lists a cell's neighbors as {@code x,y}, diagonal steps marked with a star.
     *
     * @param geometry  the geometry
     * @param x         the column
     * @param y         the row
     * @param diagonals whether diagonals are wanted
     * @return the neighbors
     */
    @NotNull
    private static List<String> neighbors(@NotNull final MapGeometry geometry,
                                          final int x,
                                          final int y,
                                          final boolean diagonals) {
        final List<String> result = new ArrayList<>();
        geometry.forEachNeighbor(x, y, diagonals, (nextX, nextY, diagonal) -> result.add(nextX + "," + nextY
                + (diagonal ? "*" : "")));
        return result;
    }

    /**
     * Lists the cells an object covers as {@code x,y}.
     *
     * @param geometry the geometry
     * @param object   the object
     * @return the cells
     */
    @NotNull
    private static List<String> covered(@NotNull final MapGeometry geometry, @NotNull final MapObject object) {
        final List<String> result = new ArrayList<>();
        geometry.forEachCovered(object, (x, y) -> result.add(x + "," + y));
        return result;
    }

    /**
     * Finds the number of steps to every cell of a 12 by 12 grid by breadth-first search, as an oracle independent of
     * the estimate.
     *
     * @param geometry the geometry
     * @param x        the start's column
     * @param y        the start's row
     * @return the steps by {@code x,y}
     */
    @NotNull
    private static Map<String, Integer> breadthFirst(@NotNull final MapGeometry geometry, final int x, final int y) {
        final Map<String, Integer> distances = new HashMap<>();
        final ArrayDeque<int[]> queue = new ArrayDeque<>();
        distances.put(x + "," + y, 0);
        queue.add(new int[] {x, y});
        while (!queue.isEmpty()) {
            final int[] cell = queue.poll();
            final int steps = distances.get(cell[0] + "," + cell[1]);
            geometry.forEachNeighbor(cell[0], cell[1], false, (nextX, nextY, diagonal) -> {
                if (nextX >= 0 && nextY >= 0 && nextX < 12 && nextY < 12
                        && distances.putIfAbsent(nextX + "," + nextY, steps + 1) == null) {
                    queue.add(new int[] {nextX, nextY});
                }
            });
        }
        return distances;
    }
}
