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
package de.splatgames.parison.glazz2d.contract;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.glazz2d.Glazz2dRoles;
import de.splatgames.parison.glazz2d.fixture.TestMaps;
import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.map.api.extension.MapCheckContext;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.object.Point;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the contract's checks on small maps against a small contract, rule by rule.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ContractChecksTest {

    /**
     * A small contract with one or two entries of each kind.
     */
    @NotNull
    private static final MapContract CONTRACT = MapContract.parse(JsonMapper.builder().build().readTree("""
            {
             "map": [{"name": "env.tod.stops", "type": "string", "value": "0.5,1.0"},
                     {"name": "env.tod.names", "type": "string", "value": "a,b"},
                     {"name": "env.light.gain", "type": "float", "value": "1.0"},
                     {"name": "env.night.tint", "type": "vec3", "value": "1,1,1"},
                     {"name": "env.dark", "type": "color", "value": "#ff000000"}],
             "mapOptional": [{"name": "indoor", "type": "bool"}],
             "groups": [{"layer": "YSort Lanterns On", "name": "show_from_dark", "type": "float", "value": "0.5"}],
             "ambient": [{"name": "ambient.view_margin", "type": "float", "value": "200.0"}],
             "critterKeys": {"_resident": [], "graze": []},
             "resident": ["graze"],
             "critterTypes": {},
             "lights": {"lamp": {"shape": "Punkt", "required": [{"name": "gradient", "type": "string"},
                                                                {"name": "sprite", "type": "object"}]},
                        "steam": {"shape": "Punkt oder Ellipse", "required": []}},
             "steamRules": {}, "steamSources": ["fumarole"], "steamShape": {},
             "forage": {"forage_area": {"shape": "Polygon", "required": [{"name": "items", "type": "string"}]}},
             "forageSeasons": ["spring", "summer", "fall", "winter"],
             "ambientPoints": {"bird_perch": [{"name": "tree", "type": "object"}]},
             "ambientOptional": {},
             "critterZone": {"kind": "critter_zone", "shape": "Polygon", "required": []},
             "critterGrounds": ["land"],
             "critterSprites": [],
             "activity": {"kind": "activity", "shape": "Rechteck", "required": [{"name": "mode", "type": "string"}]},
             "activityOptional": [{"name": "price", "type": "int"}],
             "activityModes": ["take", "buy"]
            }
            """));

    @Test
    @DisplayName("a map without the marker property is not checked")
    void appliesOnlyToContractMaps() {
        final TileMap map = map(List.of(Property.string("name", "inn")), List.of());

        assertThat(new ContractChecks(CONTRACT).check(context(map))).isEmpty();
    }

    @Test
    @DisplayName("a layer classed as the engine's collision on an isometric map is reported, since it blocks nothing")
    void warnsAboutCollisionOffEngineMaps() {
        final TileMap iso = new TestMaps(4, 4).orientation("isometric").collisionData(16, new int[] {1, 1}).build();

        final List<MapProblem> problems = new ContractChecks(CONTRACT).check(context(iso));

        assertThat(problems).extracting(MapProblem::code).containsExactly("collision-off-engine-map");
        assertThat(problems.getFirst().severity()).isEqualTo(MapProblem.Severity.WARNING);
        assertThat(problems.getFirst().layer()).isPresent();
        assertThat(new ContractChecks(CONTRACT).check(context(new TestMaps(4, 4).orientation("isometric")
                .objects("Collision", List.of(), new double[] {0, 0, 1, 1}).build()))).isEmpty();
    }

    @Test
    @DisplayName("a layer classed as the engine's collision on an infinite orthogonal map is not reported: its world "
            + "carries it")
    void infiniteMapsKeepTheEngineCollision() {
        final TileMap infinite = new TestMaps(4, 4).infinite().collisionData(16, new int[] {-1, -1}).build();

        assertThat(new ContractChecks(CONTRACT).check(context(infinite))).isEmpty();
    }

    @Test
    @DisplayName("map properties: missing, mistyped, unreadable, unknown, the time of day and the weather kinds")
    void checksMapProperties() {
        final TileMap map = map(List.of(
                Property.string("env.tod.stops", "1.0,0.5"),
                Property.string("env.tod.names", "a"),
                Property.of("env.light.gain", "string", "1.0"),
                Property.string("env.night.tint", "1,x,1"),
                Property.of("indoor", "bool", "yes"),
                Property.string("custom.value", "1"),
                Property.string("weather.kinds", "rain")), List.of());

        final List<MapProblem> problems = new ContractChecks(CONTRACT).check(context(map));

        assertThat(codes(problems)).contains("map-property-missing", "map-property-type", "map-property-value",
                "map-property-unknown", "tod-stops", "tod-names", "weather-property-missing", "weather-shape",
                "layer-missing", "ambient-missing");
        assertThat(problems).filteredOn(problem -> problem.code().equals("map-property-missing"))
                .extracting(problem -> problem.message().text())
                .containsExactly("The map property env.dark is missing.");
        assertThat(problems).filteredOn(problem -> problem.code().equals("map-property-unknown"))
                .allMatch(problem -> problem.severity() == MapProblem.Severity.WARNING);
        assertThat(problems).filteredOn(problem -> problem.code().equals("map-property-value"))
                .extracting(problem -> problem.message().in("de")).contains("env.night.tint ist kein vec3: \"1,x,1\".",
                        "indoor ist kein bool: \"yes\".");
        assertThat(problems).allMatch(problem -> problem.source().equals("core.glazz2d"));
    }

    @Test
    @DisplayName("objects: lights, lanterns, ambient points, forage and activities, each problem at its object")
    void checksObjects() {
        final List<Layer> layers = new ArrayList<>();
        final SortedMap<String, ObjectSet<MapObject>> objects = new TreeMap<>();
        layer(layers, objects, "YSort Lanterns On", List.of(Property.of("show_from_dark", "float", "0.5")),
                object(10, "lantern", ObjectShape.RECTANGLE, 32, 48, 16, 16, 5, List.of(), List.of()));
        layer(layers, objects, "Lights", List.of(),
                object(11, "lamp", ObjectShape.POINT, 40, 30, 0, 0, 0, List.of(), List.of(
                        Property.string("gradient", "0.5 1; 0.2 1"), Property.of("sprite", "object", "99"))),
                object(12, "torch", ObjectShape.POINT, 0, 0, 0, 0, 0, List.of(), List.of()));
        layer(layers, objects, "Ambient", List.of(Property.of("ambient.view_margin", "float", "200.0")),
                object(13, "bird_perch", ObjectShape.ELLIPSE, 0, 0, 4, 4, 0, List.of(), List.of()));
        layer(layers, objects, "Forage", List.of(Property.of("forage", "bool", "true")),
                object(14, "forage_area", ObjectShape.POLYGON, 0, 0, 0, 0, 0, List.of(new Point(0, 0),
                        new Point(16, 0), new Point(17, 16)), List.of(Property.string("items",
                        "starely:item/rock=2@spring,bad item"))));
        layer(layers, objects, "POI", List.of(),
                object(15, "activity", ObjectShape.POINT, 0, 0, 0, 0, 0, List.of(), List.of(
                        Property.string("mode", "buy"))),
                object(16, "activity", ObjectShape.RECTANGLE, 0, 0, 16, 16, 0, List.of(), List.of(
                        Property.string("mode", "steal"), Property.of("price", "int", "1.5"))));
        final TileMap map = new TileMap(head(List.of(Property.string("env.tod.stops", "0.5,1.0"),
                Property.string("env.tod.names", "a,b"), Property.of("env.light.gain", "float", "1.0"),
                Property.string("env.night.tint", "1,1,1"), Property.of("env.dark", "color", "#ff000000")), layers),
                new TreeMap<>(), objects, new TreeMap<>());

        final List<MapProblem> problems = new ContractChecks(CONTRACT).check(context(map));

        assertThat(codes(problems)).containsExactly("tileset-unreadable", "tileset-unreadable", "property-missing",
                "forage-off-grid", "forage-items", "shape", "property-missing", "property-value", "activity-twice",
                "activity-mode", "light-gradient", "lamp-sprite", "light-type", "lantern-lamps");
        assertThat(problems).filteredOn(problem -> problem.code().equals("lamp-sprite")).singleElement()
                .satisfies(problem -> {
                    assertThat(problem.layer()).contains("layer-2");
                    assertThat(problem.object()).isPresent();
                    assertThat(problem.cell()).hasValueSatisfying(cell -> assertThat(cell.x()).isEqualTo(2));
                });
        assertThat(problems).filteredOn(problem -> problem.code().equals("lantern-lamps")).singleElement()
                .satisfies(problem -> assertThat(problem.cell()).hasValueSatisfying(cell -> {
                    assertThat(cell.x()).isEqualTo(2);
                    assertThat(cell.y()).isEqualTo(2);
                }));
    }

    @Test
    @DisplayName("objects without the values their rules look up are reported, never failing the whole check")
    void missingValuesAreProblems() {
        final List<Layer> layers = new ArrayList<>();
        final SortedMap<String, ObjectSet<MapObject>> objects = new TreeMap<>();
        layer(layers, objects, "YSort Lanterns On", List.of(Property.of("show_from_dark", "float", "0.5")));
        layer(layers, objects, "Ambient", List.of(Property.of("ambient.view_margin", "float", "200.0"),
                        Property.string("ambient.critters", "sheep")),
                object(20, "critter_home", ObjectShape.POINT, 0, 0, 0, 0, 0, List.of(), List.of(
                        Property.string("species", "sheep"))),
                object(21, "critter_spot", ObjectShape.POINT, 0, 0, 0, 0, 0, List.of(), List.of(
                        Property.string("species", "sheep"), Property.of("weight", "float", "1"))),
                object(22, "critter_zone", ObjectShape.POLYGON, 0, 0, 0, 0, 0, List.of(new Point(0, 0),
                        new Point(16, 0), new Point(16, 16), new Point(0, 16)), List.of()));
        layer(layers, objects, "POI", List.of(),
                object(23, "activity", ObjectShape.RECTANGLE, 0, 0, 16, 16, 0, List.of(), List.of()));
        layer(layers, objects, "Lights", List.of(),
                object(24, "steam", ObjectShape.POINT, 0, 0, 0, 0, 0, List.of(), List.of()));
        final TileMap map = new TileMap(head(complete(), layers), new TreeMap<>(), objects, new TreeMap<>());

        final List<String> codes = codes(new ContractChecks(CONTRACT).check(context(map)));

        assertThat(codes).contains("critter-behavior", "critter-home-species", "zone-ground", "activity-mode",
                "steam-source").doesNotContain("check-failed", "critter-spot-species");
    }

    @Test
    @DisplayName("a group of rules that fails is reported as such, and the problems of the other groups are kept")
    void aFailingGroupKeepsTheOthers() {
        final List<Layer> layers = new ArrayList<>();
        final SortedMap<String, ObjectSet<MapObject>> objects = new TreeMap<>();
        layer(layers, objects, "Ambient", List.of(Property.of("ambient.view_margin", "float", "200.0"),
                Property.string("ambient.butterfly.tileset", "butterflies.tsx"),
                Property.of("ambient.butterfly.variants", "int", "2"), Property.of("ambient.butterfly.stride", "int",
                        "3")));
        final List<Property> properties = new ArrayList<>(complete());
        properties.add(Property.string("custom.value", "1"));
        final TileMap map = new TileMap(head(properties, layers), new TreeMap<>(), objects, new TreeMap<>());

        final List<MapProblem> problems = new ContractChecks(CONTRACT).check(new Context(map, true,
                Optional.empty()));

        assertThat(codes(problems)).contains("check-failed", "map-property-unknown", "layer-missing");
        assertThat(problems).filteredOn(problem -> problem.code().equals("check-failed"))
                .extracting(problem -> problem.message().text())
                .containsExactly("The rules of ambient life could not all be checked.");
    }

    @Test
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("an absurd row count of an animal's tileset is checked only as far as the tileset reaches")
    void rowsAreBounded() {
        final List<Layer> layers = new ArrayList<>();
        final SortedMap<String, ObjectSet<MapObject>> objects = new TreeMap<>();
        layer(layers, objects, "Ambient", List.of(Property.of("ambient.view_margin", "float", "200.0"),
                Property.string("ambient.butterfly.tileset", "butterflies.tsx"),
                Property.of("ambient.butterfly.variants", "int", "9223372036854775807"),
                Property.of("ambient.butterfly.stride", "int", "3"), Property.of("ambient.butterfly.fly_tile", "int",
                        "0"), Property.of("ambient.butterfly.rest_tile", "int", "2")));
        final TileMap map = new TileMap(head(complete(), layers), new TreeMap<>(), objects, new TreeMap<>());
        final Tileset empty = Tileset.empty();
        final Tileset six = new Tileset(empty.version(), empty.tiledVersion(), "butterflies", "", 16, 16, 0, 0, 6, 3,
                empty.objectAlignment(), empty.tileRenderSize(), empty.fillMode(), empty.backgroundColor(),
                empty.image(), empty.tileOffset(), empty.grid(), empty.properties(), empty.wangSets(),
                empty.transformations(), empty.tiles(), empty.form(), empty.file());

        final List<MapProblem> problems = new ContractChecks(CONTRACT).check(new Context(map, false,
                Optional.of(six)));

        assertThat(problems).filteredOn(problem -> problem.code().equals("tileset-animation-missing"))
                .extracting(problem -> problem.message().text())
                .contains("The tileset butterflies.tsx has no animation fly_tile in 9223372036854775807 rows.");
    }

    @Test
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("rows are missing as the game's validator counts them: one tile for every row with no stride, ids "
            + "beyond the tile count in a collection, and every row past the largest animated tile")
    void missingRowsAreExact() {
        final Set<Integer> animated = Set.of(2, 5, 8, 40);

        assertThat(ContractChecks.Run.missingRows(animated, 7, 0, 2)).isZero();
        assertThat(ContractChecks.Run.missingRows(animated, 7, 0, 3)).isEqualTo(7);
        assertThat(ContractChecks.Run.missingRows(animated, 3, 3, 2)).isZero();
        assertThat(ContractChecks.Run.missingRows(animated, 5, 3, 2)).isEqualTo(2);
        assertThat(ContractChecks.Run.missingRows(animated, 14, 3, 2)).isEqualTo(11);
        assertThat(ContractChecks.Run.missingRows(Set.of(0, 100), 3, 50, 0)).isEqualTo(1);
        assertThat(ContractChecks.Run.missingRows(animated, 4, -3, 8)).isEqualTo(1);
        assertThat(ContractChecks.Run.missingRows(animated, Long.MAX_VALUE, 3, 2)).isEqualTo(Long.MAX_VALUE - 3);
        assertThat(ContractChecks.Run.missingRows(animated, 0, 3, 2)).isZero();
    }

    /**
     * Returns the small contract's map properties, all present and valid.
     *
     * @return the properties
     */
    @NotNull
    private static List<Property> complete() {
        return List.of(Property.string("env.tod.stops", "0.5,1.0"), Property.string("env.tod.names", "a,b"),
                Property.of("env.light.gain", "float", "1.0"), Property.string("env.night.tint", "1,1,1"),
                Property.of("env.dark", "color", "#ff000000"));
    }

    @Test
    @DisplayName("values are read as the game reads them: Python's numbers, colors, vectors, gradients and waves")
    void readsValues() {
        assertThat(ContractChecks.badValue("float", " 1_000.5e-3 ")).isNull();
        assertThat(ContractChecks.badValue("float", "inf")).isNull();
        assertThat(ContractChecks.badValue("float", "1.0f")).isEqualTo("float");
        assertThat(ContractChecks.badValue("int", "+12")).isNull();
        assertThat(ContractChecks.badValue("int", "1.0")).isEqualTo("int");
        assertThat(ContractChecks.badValue("object", "x")).isEqualTo("object");
        assertThat(ContractChecks.badValue("bool", "True")).isEqualTo("bool");
        assertThat(ContractChecks.badValue("color", "#ffAA00")).isNull();
        assertThat(ContractChecks.badValue("color", "#ffAA0")).isEqualTo("color");
        assertThat(ContractChecks.badValue("vec3", "0.1, 0.2,0.3")).isNull();
        assertThat(ContractChecks.badValue("vec3", "0.1,0.2")).isEqualTo("vec3");
        assertThat(ContractChecks.badValue("string", "anything")).isNull();
        assertThat(ContractChecks.gradientProblem("0 1; 0.5 0.5 #ffffff; 1 0")).isNull();
        assertThat(ContractChecks.gradientProblem("0 1; 1.5 0")).isEqualTo("position 1.5");
        assertThat(ContractChecks.gradientProblem("0 1 white")).isEqualTo("color white");
        assertThat(ContractChecks.waveProblem("0.2 3 1; 0.1 7.5 2")).isNull();
        assertThat(ContractChecks.waveProblem("0.2 3")).isEqualTo("part \"0.2 3\"");
        assertThat(ContractChecks.words("  a \t b c ")).containsExactly("a", "b c");
    }

    /**
     * Lists the problems' codes.
     *
     * @param problems the problems
     * @return the codes, in order
     */
    @NotNull
    private static List<String> codes(@NotNull final List<MapProblem> problems) {
        return problems.stream().map(MapProblem::code).toList();
    }

    /**
     * Makes a map with properties and no objects.
     *
     * @param properties the map's properties
     * @param layers     the layers
     * @return the map
     */
    @NotNull
    private static TileMap map(@NotNull final List<Property> properties, @NotNull final List<Layer> layers) {
        return TileMap.of(head(properties, layers));
    }

    /**
     * Makes a head of 4 by 4 tiles of 16 pixels.
     *
     * @param properties the map's properties
     * @param layers     the layers
     * @return the head
     */
    @NotNull
    private static MapHead head(@NotNull final List<Property> properties, @NotNull final List<Layer> layers) {
        final MapHead plain = MapHead.orthogonal(4, 4, 16, 16);
        return new MapHead(plain.version(), plain.tiledVersion(), plain.className(), plain.orientation(),
                plain.renderOrder(), plain.compressionLevel(), plain.width(), plain.height(), plain.tileWidth(),
                plain.tileHeight(), plain.hexSideLength(), plain.staggerAxis(), plain.staggerIndex(),
                plain.parallaxOriginX(), plain.parallaxOriginY(), plain.backgroundColor(), plain.infinite(),
                layers.size() + 1, 100, properties, plain.editorSettings(), plain.tilesets(), layers,
                plain.variants(), plain.form(), plain.file());
    }

    /**
     * Adds an object layer.
     *
     * @param layers     the layers so far
     * @param objects    the objects so far
     * @param name       the layer's name
     * @param properties the layer's properties
     * @param members    the layer's objects
     */
    private static void layer(@NotNull final List<Layer> layers,
                              @NotNull final SortedMap<String, ObjectSet<MapObject>> objects,
                              @NotNull final String name,
                              @NotNull final List<Property> properties,
                              @NotNull final MapObject... members) {
        final String id = "layer-" + (layers.size() + 1);
        layers.add(TestMaps.with(Layer.of(id, layers.size() + 1, LayerKind.OBJECTS, name), "", properties,
                Optional.empty()));
        final ObjectSet<MapObject> set = new ObjectSet<>();
        for (final MapObject member : members) {
            set.put(StableIds.next(), member);
        }
        objects.put(id, set);
    }

    /**
     * Makes an object.
     *
     * @param tmxId      the Tiled id
     * @param type       the class
     * @param shape      the shape
     * @param x          the x
     * @param y          the y
     * @param width      the width
     * @param height     the height
     * @param gid        the tile, 0 for none
     * @param points     the polygon's points
     * @param properties the properties
     * @return the object
     */
    @NotNull
    private static MapObject object(final int tmxId,
                                    @NotNull final String type,
                                    @NotNull final ObjectShape shape,
                                    final double x,
                                    final double y,
                                    final double width,
                                    final double height,
                                    final long gid,
                                    @NotNull final List<Point> points,
                                    @NotNull final List<Property> properties) {
        return new MapObject(x, y, tmxId, String.format("%05d", tmxId), type.equals("lantern") ? "lantern_on" : "",
                type, shape, width, height, 0.0, gid, true, 1.0, Optional.empty(), points, Optional.empty(),
                properties, Optional.empty());
    }

    /**
     * Makes a check context over a map without tilesets.
     *
     * @param map the map
     * @return the context
     */
    @NotNull
    private static MapCheckContext context(@NotNull final TileMap map) {
        return new Context(map, false, Optional.empty());
    }

    /**
     * A check context over one map without tilesets, the roles recognized as this module's.
     *
     * @param map    the map
     * @param broken whether looking a tileset up fails
     * @param found  the tileset every path finds, or empty
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Context(@NotNull TileMap map, boolean broken, @NotNull Optional<Tileset> found)
            implements MapCheckContext {

        /**
         * Finds the given tileset, or fails as a broken project would.
         *
         * @param path the path
         * @return the tileset, or empty
         * @throws IllegalStateException when the context is broken
         */
        @NotNull
        @Override
        public Optional<Tileset> tilesetAt(@NotNull final String path) {
            if (this.broken) {
                throw new IllegalStateException("broken");
            }
            return this.found;
        }

        /**
         * Returns the map's id.
         *
         * @return {@code m1}
         */
        @NotNull
        @Override
        public String mapId() {
            return "m1";
        }

        /**
         * Returns the map's name.
         *
         * @return {@code Map}
         */
        @NotNull
        @Override
        public String mapName() {
            return "Map";
        }

        /**
         * Returns no kind.
         *
         * @param object the object
         * @return empty
         */
        @NotNull
        @Override
        public Optional<String> kindOf(@NotNull final MapObject object) {
            return Optional.empty();
        }

        /**
         * Returns the module's role of a layer.
         *
         * @param layer the layer
         * @return the role
         */
        @NotNull
        @Override
        public Optional<String> roleOf(@NotNull final Layer layer) {
            return Glazz2dRoles.roleOf(this.map.head(), layer);
        }

        /**
         * Returns no tileset.
         *
         * @param use the use
         * @return empty
         */
        @NotNull
        @Override
        public Optional<Tileset> tileset(@NotNull final TilesetUse use) {
            return Optional.empty();
        }
    }
}
