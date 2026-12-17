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
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.map.api.Walkability;
import de.splatgames.parison.map.api.Walker;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tilemap.VariantBinding;
import de.splatgames.parison.map.api.tilemap.VariantDimension;
import de.splatgames.parison.module.api.format.ProjectDocument;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the walkability of the player's feet under variant values: a collision layer bound to a season blocks only in
 * that season, and the season the values choose adds its season collision.
 *
 * @author Erik Pförtner
 */
class FootWalkabilityVariantTest {

    @Test
    @DisplayName("without values every collision layer counts and no season is added, as before")
    void withoutValuesAsBefore() {
        assertThat(blocked(maps().walkability("map", Walker.PERSON).orElseThrow())).containsExactly("1,1");
    }

    @Test
    @DisplayName("the base season keeps the summer wall and adds no winter collision")
    void theBaseIsSummer() {
        assertThat(blocked(maps().walkability("map", Walker.PERSON, VariantValues.BASE).orElseThrow()))
                .containsExactly("1,1");
        assertThat(blocked(maps().walkability("map", Walker.PERSON, VariantValues.BASE.with("season", "summer"))
                .orElseThrow())).containsExactly("1,1");
    }

    @Test
    @DisplayName("in winter the summer wall is gone and the winter collision blocks, for routes too")
    void winterSwapsTheCollision() {
        final VariantValues winter = VariantValues.BASE.with("season", "winter");
        final Maps maps = maps();
        assertThat(blocked(maps.walkability("map", Walker.PERSON, winter).orElseThrow())).containsExactly("2,1");
        assertThat(maps.route("map", new CellPoint(0, 1), new CellPoint(4, 1), Walker.PERSON, winter).orElseThrow()
                .cells()).doesNotContain(new CellPoint(2, 1));
        assertThat(maps.route("map", new CellPoint(0, 1), new CellPoint(1, 1), Walker.PERSON, winter)).isPresent();
        assertThat(maps.route("map", new CellPoint(0, 1), new CellPoint(2, 1), Walker.PERSON, winter)).isEmpty();
        assertThat(maps.route("map", new CellPoint(0, 1), new CellPoint(4, 1), Walker.PERSON,
                VariantValues.BASE).orElseThrow().cells()).doesNotContain(new CellPoint(1, 1));
        assertThat(maps.route("map", new CellPoint(0, 1), new CellPoint(2, 1), Walker.PERSON, VariantValues.BASE))
                .isPresent();
        assertThat(maps.route("map", new CellPoint(0, 1), new CellPoint(1, 1), Walker.PERSON, VariantValues.BASE))
                .isEmpty();
    }

    /**
     * Makes the service over a map of 5 by 3 cells of 16 pixels with a season dimension, summer at its base: a
     * collision rectangle over the cell 1,1 on a layer bound to summer, and winter's season collision over the cell
     * 2,1.
     *
     * @return the service
     */
    @NotNull
    private static Maps maps() {
        final List<int[]> winter = new ArrayList<>();
        for (int y = 16; y < 32; y++) {
            for (int x = 32; x < 48; x++) {
                winter.add(new int[] {x, y});
            }
        }
        final TileMap built = new TestMaps(5, 3).objects("Collision", List.of(), new double[] {16, 16, 16, 16})
                .seasonData("winter", winter.toArray(int[][]::new)).build();
        final MapHead head = built.head();
        final List<Layer> layers = new ArrayList<>(head.layers());
        final Layer wall = layers.getFirst();
        layers.set(0, new Layer(wall.id(), wall.tmxId(), wall.kind(), wall.name(), wall.className(), wall.width(),
                wall.height(), wall.visible(), wall.locked(), wall.opacity(), wall.tintColor(), wall.offsetX(),
                wall.offsetY(), wall.parallaxX(), wall.parallaxY(), wall.mode(), wall.properties(), wall.data(),
                wall.color(), wall.drawOrder(), wall.image(), wall.repeatX(), wall.repeatY(), wall.layers(),
                wall.spec(), Optional.of(new VariantBinding("season", "summer")), wall.form()));
        final MapHead seasons = new MapHead(head.version(), head.tiledVersion(), head.className(), head.orientation(),
                head.renderOrder(), head.compressionLevel(), head.width(), head.height(), head.tileWidth(),
                head.tileHeight(), head.hexSideLength(), head.staggerAxis(), head.staggerIndex(),
                head.parallaxOriginX(), head.parallaxOriginY(), head.backgroundColor(), head.infinite(),
                head.nextLayerId(), head.nextObjectId(), head.properties(), head.editorSettings(), head.tilesets(),
                layers, List.of(new VariantDimension("season", "Season", List.of("summer", "winter"), "summer")),
                head.form(), head.file());
        final TileMap map = new TileMap(seasons, built.tiles(), built.objects(), built.data());
        return Starely.project(List.of(new ProjectDocument<>(MapApi.MAP, "map", "Map", map))).services()
                .find(MapApi.MAPS, "^1.3").orElseThrow();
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
