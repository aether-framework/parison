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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.glazz2d.fixture.TestMaps;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.object.Point;
import de.splatgames.parison.map.api.tilemap.TileMap;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the rectangle that holds what is drawn on a map: tiles, painted cells and every kind of object.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ContentBoundsTest {

    @Test
    @DisplayName("a map with nothing on it has no rectangle")
    void emptyMapsHaveNone() {
        assertThat(ContentBounds.of(new TestMaps(1, 1).infinite().objects("Things", List.of()).build())).isEmpty();
    }

    @Test
    @DisplayName("tiles count as their tile, painted cells as the tile they lie in")
    void cellsCount() {
        final TileMap map = new TestMaps(1, 1).infinite()
                .tiles("Ground", new int[] {-200, 7}, new int[] {3, -9})
                .collisionData(16, new int[] {-1, 160})
                .build();

        assertThat(ContentBounds.of(map)).contains(new ContentBounds(-200, -9, 204, 20));
    }

    @Test
    @DisplayName("an object covers the tiles its bounds touch: a tile object upward, a polygon by its points")
    void objectsCount() {
        final ContentBounds rectangle = only(new TestMaps(1, 1).infinite()
                .objects("Things", List.of(), new double[] {-16, -16, 32, 16}).build());
        final ContentBounds tile = only(new TestMaps(1, 1).infinite().shapes("Things", object(ObjectShape.RECTANGLE,
                32, 32, 16, 16, 7, List.of())).build());
        final ContentBounds polygon = only(new TestMaps(1, 1).infinite().shapes("Things", object(ObjectShape.POLYGON,
                0, 0, 0, 0, 0, List.of(new Point(0, 0), new Point(-20, 5), new Point(3, 40)))).build());
        final ContentBounds point = only(new TestMaps(1, 1).infinite().shapes("Things", object(ObjectShape.POINT,
                -0.5, 17, 0, 0, 0, List.of())).build());

        // A rectangle that ends on a tile line does not reach into the tile beyond it.
        assertThat(rectangle).isEqualTo(new ContentBounds(-1, -1, 2, 1));
        assertThat(tile).isEqualTo(new ContentBounds(2, 1, 1, 1));
        assertThat(polygon).isEqualTo(new ContentBounds(-2, 0, 3, 3));
        assertThat(point).isEqualTo(new ContentBounds(-1, 1, 1, 1));
    }

    /**
     * Returns the rectangle of a map that has one.
     *
     * @param map the map
     * @return the rectangle
     */
    @NotNull
    private static ContentBounds only(@NotNull final TileMap map) {
        return ContentBounds.of(map).orElseThrow();
    }

    /**
     * Makes an object.
     *
     * @param shape  the shape
     * @param x      the position's x
     * @param y      the position's y
     * @param width  the width
     * @param height the height
     * @param gid    the tile, 0 for none
     * @param points the polygon's points
     * @return the object
     */
    @NotNull
    private static MapObject object(@NotNull final ObjectShape shape,
                                    final double x,
                                    final double y,
                                    final double width,
                                    final double height,
                                    final long gid,
                                    @NotNull final List<Point> points) {
        return new MapObject(x, y, 1, "a", "", "", shape, width, height, 0, gid, true, 1, Optional.empty(), points,
                Optional.empty(), List.of(), Optional.empty());
    }
}
