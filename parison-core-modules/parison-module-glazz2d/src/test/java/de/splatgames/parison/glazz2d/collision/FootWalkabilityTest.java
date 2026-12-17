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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.glazz2d.fixture.Starely;
import de.splatgames.parison.glazz2d.fixture.TestMaps;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.Route;
import de.splatgames.parison.map.api.Walkability;
import de.splatgames.parison.map.api.Walker;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.object.Point;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocument;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the walkability of the player's feet through the Map module's service, as other modules ask for it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FootWalkabilityTest {

    @Test
    @DisplayName("a cell is blocked where the foot box at its center touches solid pixels, not where a rectangle "
            + "merely grazes it")
    void blocksWhereTheFeetCannotStand() {
        final TileMap map = new TestMaps(4, 3).objects("Collision", List.of(),
                new double[] {16, 16, 1, 1},
                new double[] {52, 24, 2, 1}).build();

        final Walkability walkability = maps(map).walkability("map", Walker.PERSON).orElseThrow();

        assertThat(blocked(walkability)).containsExactly("3,1");
    }

    @Test
    @DisplayName("a route goes around a wall of pixels and through a gap the feet fit")
    void routesAroundWalls() {
        final TileMap map = new TestMaps(5, 5).objects("Collision", List.of(),
                new double[] {32, 0, 16, 64}).build();
        final Maps maps = maps(map);

        final Optional<Route> route = maps.route("map", new CellPoint(0, 0), new CellPoint(4, 0), Walker.PERSON);

        assertThat(route).isPresent();
        assertThat(route.orElseThrow().cells()).contains(new CellPoint(2, 4));
        assertThat(route.orElseThrow().cells()).doesNotContain(new CellPoint(2, 0), new CellPoint(2, 3));
    }

    @Test
    @DisplayName("a collision data layer blocks like rectangles do")
    void dataLayersBlock() {
        final TileMap map = new TestMaps(3, 3).collisionData(16, new int[] {24, 24}).build();

        assertThat(blocked(maps(map).walkability("map", Walker.PERSON).orElseThrow())).containsExactly("1,1");
    }

    @Test
    @DisplayName("maps that are no engine maps keep the built-in collision: a plain or isometric map, a tile layer")
    void otherMapsKeepTheBuiltInCollision() {
        final TileMap plain = new TestMaps(4, 3).plain().objects("collision", List.of(),
                new double[] {16, 16, 1, 1}).build();
        final TileMap iso = new TestMaps(4, 3).orientation("isometric").objects("Collision", List.of(),
                new double[] {16, 16, 1, 1}).build();
        final TileMap tiles = new TestMaps(4, 3).tiles("Collision", new int[] {2, 1}).build();

        assertThat(blocked(maps(plain).walkability("map", Walker.PERSON).orElseThrow())).containsExactly("1,1");
        assertThat(blocked(maps(iso).walkability("map", Walker.PERSON).orElseThrow())).isNotEmpty();
        assertThat(blocked(maps(tiles).walkability("map", Walker.PERSON).orElseThrow())).containsExactly("2,1");
    }

    @Test
    @DisplayName("on an engine map, ellipses, polygons and tile objects in the collision block by their bounds")
    void otherShapesBlockByTheirBounds() {
        final TileMap map = new TestMaps(5, 3).shapes("Collision",
                shaped(1, ObjectShape.ELLIPSE, 16, 16, 16, 16, 0, List.of()),
                shaped(2, ObjectShape.POLYGON, 48, 16, 0, 0, 0, List.of(new Point(0, 0), new Point(16, 0),
                        new Point(8, 16))),
                shaped(3, ObjectShape.RECTANGLE, 64, 32, 16, 16, 7, List.of()),
                shaped(4, ObjectShape.POINT, 24, 40, 0, 0, 0, List.of())).build();

        assertThat(blocked(maps(map).walkability("map", Walker.PERSON).orElseThrow()))
                .containsExactly("1,1", "3,1", "4,1");
    }

    /**
     * Makes an object of a shape.
     *
     * @param tmxId  the Tiled id
     * @param shape  the shape
     * @param x      the x
     * @param y      the y
     * @param width  the width
     * @param height the height
     * @param gid    the tile, 0 for none
     * @param points the points of a polygon
     * @return the object
     */
    @NotNull
    private static MapObject shaped(final int tmxId,
                                    @NotNull final ObjectShape shape,
                                    final double x,
                                    final double y,
                                    final double width,
                                    final double height,
                                    final long gid,
                                    @NotNull final List<Point> points) {
        return new MapObject(x, y, tmxId, String.format("%05d", tmxId), "", "", shape, width, height, 0.0, gid, true,
                1.0, Optional.empty(), points, Optional.empty(), List.of(), Optional.empty());
    }

    /**
     * Opens the Map module's service over one map, with this module's contributions.
     *
     * @param map the map, with the id {@code map}
     * @return the service
     */
    @NotNull
    private static Maps maps(@NotNull final TileMap map) {
        final FormatContext context = Starely.project(List.of(new ProjectDocument<>(MapApi.MAP, "map", "Map", map)));
        return context.services().find(MapApi.MAPS, "^1.2").orElseThrow();
    }

    /**
     * Lists the blocked cells.
     *
     * @param walkability the walkability
     * @return the cells as {@code x,y}, row by row
     */
    @NotNull
    private static List<String> blocked(@NotNull final Walkability walkability) {
        final List<String> cells = new ArrayList<>();
        for (int y = walkability.area().y(); y < walkability.area().y() + walkability.area().height(); y++) {
            for (int x = walkability.area().x(); x < walkability.area().x() + walkability.area().width(); x++) {
                if (walkability.blocked(x, y)) {
                    cells.add(x + "," + y);
                }
            }
        }
        return cells;
    }
}
