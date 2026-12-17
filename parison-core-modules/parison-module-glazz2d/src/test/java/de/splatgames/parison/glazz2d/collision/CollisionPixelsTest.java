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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.glazz2d.fixture.TestMaps;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tilemap.TileMap;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the solid pixels read from collision rectangles and collision data layers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CollisionPixelsTest {

    @Test
    @DisplayName("a rectangle makes every pixel it touches solid, from the floor of its start to the ceiling of its "
            + "end")
    void rectanglesCoverTouchedPixels() {
        final TileMap map = new TestMaps(4, 4).objects("Collision", List.of(), new double[] {3.5, 2, 2, 1.25}).build();

        final CollisionPixels pixels = CollisionPixels.of(map, null, 0, 0, 64, 64);

        assertThat(pixels.count()).isEqualTo(6);
        assertThat(pixels.solid(3, 2)).isTrue();
        assertThat(pixels.solid(5, 3)).isTrue();
        assertThat(pixels.solid(6, 3)).isFalse();
        assertThat(pixels.solid(3, 4)).isFalse();
    }

    @Test
    @DisplayName("an empty rectangle and a layer without a collision role make nothing solid")
    void emptyAndOtherLayersAreFree() {
        final TileMap map = new TestMaps(4, 4)
                .objects("Collision", List.of(), new double[] {5, 5, 0, 0})
                .objects("POI", List.of(), new double[] {0, 0, 16, 16})
                .build();

        assertThat(CollisionPixels.of(map, null, 0, 0, 64, 64).count()).isZero();
    }

    @Test
    @DisplayName("a season adds the rectangles of its season collision layer, and only that season")
    void seasonsAddTheirLayer() {
        final TileMap map = new TestMaps(4, 4)
                .objects("Collision Winter", List.of(Property.string("season", "winter")), new double[] {0, 0, 2, 2})
                .build();

        assertThat(CollisionPixels.of(map, null, 0, 0, 64, 64).count()).isZero();
        assertThat(CollisionPixels.of(map, "fall", 0, 0, 64, 64).count()).isZero();
        assertThat(CollisionPixels.of(map, "winter", 0, 0, 64, 64).count()).isEqualTo(4);
    }

    @Test
    @DisplayName("a collision data layer makes the pixels of its non-zero cells solid, at its subdivision")
    void dataLayersCount() {
        final TileMap pixelExact = new TestMaps(4, 4).collisionData(16, new int[] {20, 3}).build();
        final TileMap quarters = new TestMaps(4, 4).collisionData(4, new int[] {1, 0}).build();

        final CollisionPixels exact = CollisionPixels.of(pixelExact, null, 0, 0, 64, 64);
        final CollisionPixels coarse = CollisionPixels.of(quarters, null, 0, 0, 64, 64);

        assertThat(exact.count()).isEqualTo(1);
        assertThat(exact.solid(20, 3)).isTrue();
        assertThat(coarse.count()).isEqualTo(16);
        assertThat(coarse.solid(4, 0)).isTrue();
        assertThat(coarse.solid(7, 3)).isTrue();
        assertThat(coarse.solid(8, 0)).isFalse();
        assertThat(CollisionPixels.of(pixelExact, null, 0, 0, 64, 64, false).count()).isEqualTo(1);
    }

    @Test
    @DisplayName("an area away from the corner answers in map pixels and leaves what lies outside it free")
    void areasAreInMapPixels() {
        final TileMap map = new TestMaps(4, 4).objects("Collision", List.of(), new double[] {17, 17, 1, 1},
                new double[] {0, 0, 1, 1}).build();

        final CollisionPixels pixels = CollisionPixels.of(map, null, 16, 16, 16, 16);

        assertThat(pixels.count()).isEqualTo(1);
        assertThat(pixels.solid(17, 17)).isTrue();
        assertThat(pixels.solid(0, 0)).isFalse();
        assertThat(CollisionPixels.of(map, null, 16, 16, 16, 16, false).count()).isZero();
    }

    @Test
    @DisplayName("the foot box is 10 by 4 pixels above the feet, centered on them")
    void footBox() {
        final TileMap map = new TestMaps(4, 4).objects("Collision", List.of(), new double[] {30, 20, 1, 1}).build();
        final CollisionPixels pixels = CollisionPixels.of(map, null, 0, 0, 64, 64);

        assertThat(pixels.footSolid(26, 24)).isTrue();
        assertThat(pixels.footSolid(25, 24)).isFalse();
        assertThat(pixels.footSolid(30, 21)).isTrue();
        assertThat(pixels.footSolid(30, 20)).isFalse();
        assertThat(pixels.footSolid(30, 25)).isFalse();
    }

    @Test
    @DisplayName("maps of other orientations have no solid pixels, and an area is 1 to 2^28 pixels")
    void otherOrientationsAndLimits() {
        final TileMap iso = new TestMaps(4, 4).orientation("isometric")
                .objects("Collision", List.of(), new double[] {0, 0, 8, 8}).build();

        assertThat(CollisionPixels.of(iso, null, 0, 0, 64, 64).count()).isZero();
        assertThatThrownBy(() -> CollisionPixels.of(iso, null, 0, 0, 0, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CollisionPixels.of(iso, null, 0, 0, 1 << 14, (1 << 14) + 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(CollisionPixels.of(iso, null, 0, 0, 1 << 14, 1 << 14).count()).isZero();
    }
}
