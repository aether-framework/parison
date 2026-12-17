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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.glazz2d.collision.Bitfields;
import de.splatgames.parison.glazz2d.fixture.Starely;
import de.splatgames.parison.glazz2d.fixture.TestMaps;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.world.World;
import de.splatgames.parison.map.api.world.WorldMap;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.module.api.format.FormatRefusedException;
import de.splatgames.parison.module.api.format.ProjectDocument;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the format "Glazz2D world" on small maps: the files, the stem, the seasons and data layers in the bitfields.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WorldExportTest {

    @Test
    @DisplayName("a map exports its world file, its chunks and a bitfield per chunk and season, with collision data")
    void exportsTheWorld() {
        final TileMap map = new TestMaps(4, 4)
                .objects("Collision", List.of(), new double[] {0, 0, 2, 1})
                .objects("Collision Winter", List.of(Property.string("season", "winter")), new double[] {10, 10, 1, 1})
                .objects("Collision Fall", List.of(Property.string("season", "fall")))
                .collisionData(16, new int[] {5, 6})
                .build();
        final FormatContext context = Starely.project(List.of(new ProjectDocument<>(MapApi.MAP, "m1",
                "Maps - Harbor Town", map)));

        final FileSet files = Starely.format(TileMap.class, WorldExport.NAME).write(map, context);

        assertThat(files.paths()).containsExactly("harbor_town.world", "world/harbor_town_0_0.tmx",
                "world/collision/0_0.png", "world/collision/winter/0_0.png");
        assertThat(files.text("world/harbor_town_0_0.tmx"))
                .contains("<property name=\"master\" value=\"Maps - Harbor Town.tmx\"/>");
        final Bitfields base = Bitfields.read(files.bytes("world/collision/0_0.png"));
        final Bitfields winter = Bitfields.read(files.bytes("world/collision/winter/0_0.png"));
        assertThat(base.width()).isEqualTo(1024);
        assertThat(base.count()).isEqualTo(3);
        assertThat(base.solid(1, 0)).isTrue();
        assertThat(base.solid(5, 6)).isTrue();
        assertThat(winter.count()).isEqualTo(4);
        assertThat(winter.solid(10, 10)).isTrue();
    }

    @Test
    @DisplayName("a season that only a data layer paints gets its bitfields, with the base collision in them")
    void seasonDataLayersCount() {
        final TileMap map = new TestMaps(4, 4)
                .objects("Collision", List.of(), new double[] {0, 0, 1, 1})
                .seasonData("spring", new int[] {7, 8})
                .build();
        final FormatContext context = Starely.project(List.of(new ProjectDocument<>(MapApi.MAP, "m1", "Isle", map)));

        final FileSet files = Starely.format(TileMap.class, WorldExport.NAME).write(map, context);

        assertThat(files.paths()).contains("world/collision/spring/0_0.png");
        final Bitfields spring = Bitfields.read(files.bytes("world/collision/spring/0_0.png"));
        assertThat(spring.count()).isEqualTo(2);
        assertThat(spring.solid(7, 8)).isTrue();
        assertThat(Bitfields.read(files.bytes("world/collision/0_0.png")).count()).isEqualTo(1);
    }

    @Test
    @DisplayName("a map without the contract's marker still exports its collision, found by the layer names")
    void mapsWithoutTheMarkerKeepTheirCollision() {
        final TileMap map = new TestMaps(70, 4).plain()
                .objects("Collision", List.of(), new double[] {2, 3, 2, 1})
                .objects("Ambient", List.of(), new double[] {1000, 0, 100, 10})
                .build();
        final FormatContext context = Starely.project(List.of(new ProjectDocument<>(MapApi.MAP, "m1", "main", map)));

        final FileSet files = Starely.format(TileMap.class, WorldExport.NAME).write(map, context);

        assertThat(Bitfields.read(files.bytes("world/collision/0_0.png")).count()).isEqualTo(2);
        assertThat(files.text("world/main_0_0.tmx")).contains("<object id=\"2\" x=\"1000\" y=\"0\" width=\"24\" "
                + "height=\"10\"/>");
    }

    @Test
    @DisplayName("the stem is the one world document's chunk stem, else the end of the map's name")
    void choosesTheStem() {
        final World chunks = world("world/sonnenbach_0_0.tmx", "world/sonnenbach_1_0.tmx");
        final World other = world("north.tmx");
        final World mixed = world("world/a_0_0.tmx", "world/b_0_0.tmx");
        final World renamed = world("world/sb_0_0.tmx");

        assertThat(WorldExport.stem(context(chunks, other, mixed), "Map - Sonnenbach")).isEqualTo("sonnenbach");
        assertThat(WorldExport.stem(context(renamed), "Sonnenbach")).isEqualTo("sb");
        assertThat(WorldExport.stem(context(chunks), "Map - Interior")).isEqualTo("interior");
        assertThat(WorldExport.stem(context(chunks, world("world/isle_0_0.tmx")), "Harbor")).isEqualTo("harbor");
        assertThat(WorldExport.stemOf("Map - Sonnenbach")).isEqualTo("sonnenbach");
        assertThat(WorldExport.stemOf("My Town")).isEqualTo("my_town");
        assertThat(WorldExport.stemOf("Über Tal")).isEqualTo("_ber_tal");
        assertThat(WorldExport.stemOf(" - ")).isEqualTo("map");
    }

    @Test
    @DisplayName("the world needs the project's services and an orthogonal map, and says why in words before writing")
    void needsTheService() {
        final TileMap map = new TestMaps(1, 1).build();
        final WorldExport format = new WorldExport();

        assertThatThrownBy(() -> format.write(map)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> format.write(map, FormatContext.empty())).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("maps 1.2");
        assertThat(format.shape().isFile()).isFalse();
        assertThat(format.refusal(map)).isEmpty();
        assertThat(format.refusal(new TestMaps(1, 1).infinite().build())).isEmpty();
        final TileMap iso = new TestMaps(1, 1).orientation("isometric").build();
        final FormatRefusal refusal = format.refusal(iso).orElseThrow();
        assertThat(refusal.reason().text()).isEqualTo("The Glazz2D world needs an orthogonal map; this map is "
                + "isometric.");
        assertThat(refusal.reason().translations()).containsKeys("de", "ja");
        assertThat(refusal.reason().in("de")).contains("isometrisch");
        assertThat(refusal.instead()).contains("tmx");
        assertThatThrownBy(() -> format.write(iso, Starely.project(List.of())))
                .isInstanceOfSatisfying(FormatRefusedException.class, refused -> assertThat(refused.refusal())
                        .isEqualTo(refusal));
        assertThat(format.displayNameTranslations()).containsKeys("de", "ja");
    }

    @Test
    @DisplayName("an infinite map's world covers the rectangle that holds something, with its offset in the files")
    void infiniteMapsKeepTheirPlaces() {
        final TileMap map = new TestMaps(1, 1).infinite()
                .tiles("Ground", new int[] {-70, -5}, new int[] {10, 3})
                .objects("Collision", List.of(), new double[] {-1000, -40, 32, 16})
                .objects("Things", List.of(), new double[] {150, 40, 16, 16})
                .build();
        final FormatContext context = Starely.project(List.of(new ProjectDocument<>(MapApi.MAP, "m1", "test", map)));

        final FileSet files = Starely.format(TileMap.class, WorldExport.NAME).write(map, context);

        // The rectangle runs from tile (-70, -5) to tile (10, 3): 81 by 9 tiles, two chunks side by side.
        assertThat(files.paths()).containsExactly("test.world", "world/test_0_0.tmx", "world/test_1_0.tmx",
                "world/collision/0_0.png", "world/collision/1_0.png");
        assertThat(files.text("test.world")).contains("""
                            "fileName": "world/test_0_0.tmx",
                            "height": 1024,
                            "width": 1024,
                            "x": -1120,
                            "y": -80
                """).contains("""
                            "fileName": "world/test_1_0.tmx",
                            "height": 1024,
                            "width": 1024,
                            "x": -96,
                            "y": -80
                """);
        final String first = files.text("world/test_0_0.tmx");
        final String second = files.text("world/test_1_0.tmx");
        for (final String chunk : List.of(first, second)) {
            assertThat(chunk).contains("infinite=\"0\"").contains("width=\"64\" height=\"64\"")
                    .contains("<property name=\"origin_x\" type=\"int\" value=\"-70\"/>")
                    .contains("<property name=\"origin_y\" type=\"int\" value=\"-5\"/>")
                    .contains("<property name=\"master_width\" type=\"int\" value=\"81\"/>")
                    .contains("<property name=\"master_height\" type=\"int\" value=\"9\"/>")
                    .doesNotContain("<chunk");
        }
        // The tile at (-70, -5) is the first chunk's first cell; the one at (10, 3) the second chunk's (16, 8).
        assertThat(cell(first, "Ground", 0, 0)).isEqualTo(1);
        assertThat(count(first, "Ground")).isEqualTo(1);
        assertThat(cell(second, "Ground", 16, 8)).isEqualTo(1);
        assertThat(count(second, "Ground")).isEqualTo(1);
        // The rectangle at (-1000, -40) lies 120 by 40 pixels into the first chunk; the thing at (150, 40) lies at
        // 1270 by 120 pixels into the rectangle, 246 by 120 into the second chunk.
        assertThat(first).contains("x=\"120\" y=\"40\" width=\"32\" height=\"16\"");
        assertThat(second).contains("x=\"246\" y=\"120\" width=\"16\" height=\"16\"");
        final Bitfields base = Bitfields.read(files.bytes("world/collision/0_0.png"));
        assertThat(base.count()).isEqualTo(32 * 16);
        assertThat(base.solid(120, 40)).isTrue();
        assertThat(base.solid(151, 55)).isTrue();
        assertThat(base.solid(152, 40)).isFalse();
        assertThat(Bitfields.read(files.bytes("world/collision/1_0.png")).count()).isZero();
    }

    @Test
    @DisplayName("an infinite map's painted collision lands in the bitfields where it was painted")
    void infiniteMapsKeepTheirPaintedCollision() {
        final TileMap map = new TestMaps(1, 1).infinite()
                .tiles("Ground", new int[] {-3, -2})
                .collisionData(16, new int[] {-48, -32})
                .build();
        final FormatContext context = Starely.project(List.of(new ProjectDocument<>(MapApi.MAP, "m1", "test", map)));

        final FileSet files = Starely.format(TileMap.class, WorldExport.NAME).write(map, context);

        // The painted cell (-48, -32) of a subdivision of 16 is the pixel (-48, -32), in the tile (-3, -2): the
        // rectangle is that one tile, and the pixel is the chunk's first.
        assertThat(files.paths()).containsExactly("test.world", "world/test_0_0.tmx", "world/collision/0_0.png");
        assertThat(files.text("test.world")).contains("\"x\": -48,\n            \"y\": -32\n");
        final Bitfields base = Bitfields.read(files.bytes("world/collision/0_0.png"));
        assertThat(base.count()).isEqualTo(1);
        assertThat(base.solid(0, 0)).isTrue();
    }

    @Test
    @DisplayName("an empty infinite map gives an empty world, not a failure")
    void emptyInfiniteMapsGiveAnEmptyWorld() {
        final TileMap map = new TestMaps(1, 1).infinite().objects("Collision", List.of()).build();
        final FormatContext context = Starely.project(List.of(new ProjectDocument<>(MapApi.MAP, "m1", "test", map)));

        final FileSet files = Starely.format(TileMap.class, WorldExport.NAME).write(map, context);

        assertThat(files.paths()).containsExactly("test.world");
        assertThat(files.text("test.world")).isEqualTo("""
                {
                    "maps": [],
                    "onlyShowAdjacentMaps": false,
                    "type": "world"
                }
                """);
    }

    /**
     * Reads one cell of a tile layer of a chunk file.
     *
     * @param chunk the chunk file's text
     * @param layer the layer's name
     * @param x     the column in the chunk
     * @param y     the row in the chunk
     * @return the cell
     */
    private static int cell(@NotNull final String chunk, @NotNull final String layer, final int x, final int y) {
        return cells(chunk, layer)[y * ChunkSplit.CHUNK_TILES + x];
    }

    /**
     * Counts the cells of a tile layer of a chunk file that are not empty.
     *
     * @param chunk the chunk file's text
     * @param layer the layer's name
     * @return the count
     */
    private static long count(@NotNull final String chunk, @NotNull final String layer) {
        return java.util.Arrays.stream(cells(chunk, layer)).filter(value -> value != 0).count();
    }

    /**
     * Reads the cells of a tile layer of a chunk file.
     *
     * @param chunk the chunk file's text
     * @param layer the layer's name
     * @return the cells, row by row
     */
    @NotNull
    private static int[] cells(@NotNull final String chunk, @NotNull final String layer) {
        final XmlTree.Element root = XmlTree.parse(chunk.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        for (final XmlTree.Element element : root.children("layer")) {
            if (layer.equals(element.attribute("name"))) {
                final XmlTree.Element data = java.util.Objects.requireNonNull(element.child("data"));
                return java.util.Arrays.stream(java.util.Objects.requireNonNull(data.text).replace("\n", "")
                        .split(",")).mapToInt(Integer::parseUnsignedInt).toArray();
            }
        }
        throw new AssertionError("No layer " + layer);
    }

    /**
     * Makes a world of maps at file names.
     *
     * @param fileNames the maps' file names
     * @return the world
     */
    @NotNull
    private static World world(@NotNull final String... fileNames) {
        return new World(java.util.Arrays.stream(fileNames).map(name -> new WorldMap(name, Optional.empty(), 0, 0,
                Optional.empty(), Optional.empty(), List.of(), Optional.empty())).toList(), List.of(),
                Optional.empty(), Optional.empty(), List.of(), Optional.empty(), FileForm.JSON);
    }

    /**
     * Makes a project of worlds.
     *
     * @param worlds the worlds
     * @return the context
     */
    @NotNull
    private static FormatContext context(@NotNull final World... worlds) {
        final List<ProjectDocument<?>> documents = new java.util.ArrayList<>();
        for (int index = 0; index < worlds.length; index++) {
            documents.add(new ProjectDocument<>(MapApi.WORLD, "w" + index, index == 0 ? "sonnenbach" : "world "
                    + index, worlds[index]));
        }
        return Starely.project(documents);
    }
}
