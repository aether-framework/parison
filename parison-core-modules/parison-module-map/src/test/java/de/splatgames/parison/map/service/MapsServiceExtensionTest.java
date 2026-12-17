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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.offset;

import de.splatgames.parison.map.api.Location;
import de.splatgames.parison.map.api.LocationQuery;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.map.api.MapRegion;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.Route;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.map.api.Walkability;
import de.splatgames.parison.map.api.Walker;
import de.splatgames.parison.map.api.extension.LayerRole;
import de.splatgames.parison.map.api.extension.MapCheck;
import de.splatgames.parison.map.api.extension.ObjectKind;
import de.splatgames.parison.map.api.extension.PropertyContract;
import de.splatgames.parison.map.api.extension.WalkabilitySource;
import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.form.JsonValue;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.geometry.CellRect;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.property.ProjectTypes;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.property.PropertyType;
import de.splatgames.parison.map.api.property.TypeMember;
import de.splatgames.parison.map.api.schema.PropertySchema;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.Tile;
import de.splatgames.parison.map.api.tileset.TileCollision;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.ContributionFailure;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Tests of the service {@link MapApi#MAPS} in version 1.1 with contributions: locations, regions, cells,
 * walkability, routes and problems.
 *
 * <p>The village is 10 by 6 cells of 32 pixels. A wall of tiles with collision shapes stands in column 4, rows 0 to
 * 4; the objects of the layer {@code Collision} cover column 6, rows 1 to 5; the data layer {@code collision} blocks
 * the cell 8,0; the contributed source of {@code acme.boat} blocks 2,5 for everyone but boats.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MapsServiceExtensionTest {

    /**
     * The contributor of the NPC spot kind.
     */
    @NotNull
    private static final ModuleId NPC = ModuleId.of("acme.npc");

    /**
     * The stable id of the object the tests call w1.
     */
    @NotNull
    private static final String WALL = "019a0000-0000-7000-8000-0000000000a1";

    /**
     * The stable id of the object the tests call well.
     */
    @NotNull
    private static final String WELL = "019a0000-0000-7000-8000-0000000000b1";

    /**
     * The stable id of the object the tests call spot1.
     */
    @NotNull
    private static final String SPOT1 = "019a0000-0000-7000-8000-0000000000b2";

    /**
     * The stable id of the object the tests call spot2.
     */
    @NotNull
    private static final String SPOT2 = "019a0000-0000-7000-8000-0000000000b3";

    /**
     * The stable id of the object the tests call spot3.
     */
    @NotNull
    private static final String SPOT3 = "019a0000-0000-7000-8000-0000000000b4";

    /**
     * The stable id of the object the tests call chest.
     */
    @NotNull
    private static final String CHEST = "019a0000-0000-7000-8000-0000000000b5";

    /**
     * The stable id of the object the tests call deco.
     */
    @NotNull
    private static final String DECO = "019a0000-0000-7000-8000-0000000000b6";

    /**
     * The short names of the objects, by stable id, for readable expectations.
     */
    @NotNull
    private static final Map<String, String> SHORT = Map.of(WALL, "w1", WELL, "well", SPOT1, "spot1", SPOT2, "spot2",
            SPOT3, "spot3", CHEST, "chest", DECO, "deco");

    /**
     * The failures contributions reported, in order.
     */
    @NotNull
    private final List<ContributionFailure> failures = new ArrayList<>();

    @Test
    @DisplayName("named objects and objects of location kinds are locations, filtered by kind, map and name")
    void listsLocations() {
        final MapsService service = this.service();

        assertThat(service.locations(LocationQuery.all())).extracting(location -> SHORT.get(location.ref().object()))
                .containsExactly("well", "spot1", "spot2", "spot3", "chest");
        assertThat(service.locations(LocationQuery.all().withKinds("acme.npc:npc-spot")))
                .extracting(location -> SHORT.get(location.ref().object())).containsExactly("spot1", "spot2", "spot3");
        assertThat(service.locations(LocationQuery.all().named("CAM"))).extracting(Location::name)
                .containsExactly("Camp", "Camp");
        assertThat(service.locations(LocationQuery.all().onMap("other"))).isEmpty();
        assertThat(service.locations(LocationQuery.all().limitedTo(2))).hasSize(2);
        final Location spot = service.locations(LocationQuery.all()).get(1);
        assertThat(spot.kind()).contains("acme.npc:npc-spot");
        assertThat(spot.cell()).isEqualTo(new CellPoint(9, 3));
        assertThat(spot.mapName()).isEqualTo("Village");
        assertThat(spot.ref().target()).isEqualTo("village#" + SPOT1);
    }

    @Test
    @DisplayName("a reference finds its location, and an object that is no location or a missing one finds nothing")
    void findsLocations() {
        final MapsService service = this.service();

        assertThat(service.location(LocationRef.of("village", WELL)).map(Location::name)).contains("Well");
        assertThat(service.location(LocationRef.of("village", DECO))).isEmpty();
        assertThat(service.location(LocationRef.of("village", "019a0000-0000-7000-8000-0000000000ff"))).isEmpty();
        assertThat(service.location(LocationRef.of("hidden", WELL))).isEmpty();
        assertThatThrownBy(() -> service.location(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("an object that is no location is told apart from one that is missing or hidden")
    void findsObjects() {
        final MapsService service = this.service();

        final Location deco = service.object(LocationRef.of("village", DECO)).orElseThrow();
        assertThat(deco.name()).isEmpty();
        assertThat(deco.kind()).isEmpty();
        assertThat(deco.mapName()).isEqualTo("Village");
        assertThat(service.object(LocationRef.of("village", WELL)))
                .isEqualTo(service.location(LocationRef.of("village", WELL)));
        assertThat(service.object(LocationRef.of("village", "019a0000-0000-7000-8000-0000000000ff"))).isEmpty();
        assertThat(service.object(LocationRef.of("hidden", WELL))).isEmpty();
        assertThatThrownBy(() -> service.object(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a region answers the cells of its tile and data layers and the objects placed in it")
    void answersRegions() {
        final MapRegion region = this.service().region("village", new CellRect(3, 0, 3, 2)).orElseThrow();

        assertThat(region.layers()).extracting(MapRegion.Cells::layer).containsExactly("ground", "flags");
        assertThat(region.layers().getFirst().cell(4, 1)).isEqualTo(3L);
        assertThat(region.layers().getFirst().cell(3, 1)).isZero();
        assertThat(region.objects()).isEmpty();
        assertThat(this.service().region("village", new CellRect(0, 0, 2, 2)).orElseThrow().objects())
                .extracting(placed -> SHORT.get(placed.id())).containsExactly("well", "spot2", "spot3");
        assertThat(this.service().region("village", new CellRect(0, 0, 1025, 1024))).isEmpty();
        assertThat(this.service().region("hidden", new CellRect(0, 0, 1, 1))).isEmpty();
    }

    @Test
    @DisplayName("a cell answers its unsigned value, and an unknown layer or map answers nothing")
    void answersCells() {
        final MapsService service = this.service();

        assertThat(service.cell("village", "ground", 4, 0)).isEqualTo(OptionalLong.of(3));
        assertThat(service.cell("village", "flags", 8, 0)).isEqualTo(OptionalLong.of(1));
        assertThat(service.cell("village", "ground", 0, 0)).isEqualTo(OptionalLong.of(0));
        assertThat(service.cell("village", "places", 0, 0)).isEmpty();
        assertThat(service.cell("hidden", "ground", 0, 0)).isEmpty();
    }

    @Test
    @DisplayName("colliding tiles, collision layers and contributed sources block cells, per walker")
    void blocksCells() {
        final Walkability person = this.service().walkability("village", Walker.PERSON).orElseThrow();
        final Walkability boat = this.service().walkability("village", new Walker("boat", false)).orElseThrow();

        assertThat(blocked(person)).containsExactly("4,0", "8,0", "4,1", "6,1", "4,2", "6,2", "4,3", "6,3", "4,4",
                "6,4", "2,5", "6,5");
        assertThat(blocked(boat)).doesNotContain("2,5").hasSize(11);
        assertThat(person.blocked(-1, 0)).isTrue();
        assertThat(this.service().walkability("village", new CellRect(4, 0, 1, 1), Walker.PERSON).orElseThrow()
                .blockedCount()).isEqualTo(1);
        assertThat(this.service().walkability("village", new CellRect(0, 0, 2048, 1024), Walker.PERSON)).isEmpty();
    }

    @Test
    @DisplayName("a route goes around every block by the cheapest way, never cutting a blocked corner")
    void findsRoutes() {
        final MapsService service = this.service();
        final Walkability walkability = service.walkability("village", Walker.PERSON).orElseThrow();

        final Route route = service.route("village", new CellPoint(0, 0), new CellPoint(9, 0), Walker.PERSON)
                .orElseThrow();
        assertThat(route.cells().getFirst()).isEqualTo(new CellPoint(0, 0));
        assertThat(route.cells().getLast()).isEqualTo(new CellPoint(9, 0));
        for (int index = 1; index < route.cells().size(); index++) {
            final CellPoint before = route.cells().get(index - 1);
            final CellPoint cell = route.cells().get(index);
            assertThat(walkability.blocked(cell.x(), cell.y())).as("%s is free", cell).isFalse();
            assertThat(Math.max(Math.abs(cell.x() - before.x()), Math.abs(cell.y() - before.y()))).isEqualTo(1);
            if (cell.x() != before.x() && cell.y() != before.y()) {
                assertThat(walkability.blocked(cell.x(), before.y()) || walkability.blocked(before.x(), cell.y()))
                        .as("corner at %s", cell).isFalse();
            }
        }
        assertThat(route.cost()).isCloseTo(dijkstra(walkability, 0, 0, 9, 0), offset(1e-9));
        assertThat(service.route("village", new CellPoint(0, 0), new CellPoint(4, 0), Walker.PERSON)).isEmpty();
        assertThat(service.route("village", new CellPoint(0, 0), new CellPoint(0, 0), Walker.PERSON)
                .orElseThrow().steps()).isZero();
        assertThat(service.route("village", new CellPoint(0, 0), new CellPoint(12, 0), Walker.PERSON)).isEmpty();
    }

    @Test
    @DisplayName("on every orientation a route steps only to the orientation's neighbors, in the fewest steps")
    void routesOnEveryOrientation() {
        for (final String[] orientation : new String[][] {{"orthogonal", null, null}, {"isometric", null, null},
                {"staggered", "y", "odd"}, {"staggered", "x", "even"}, {"hexagonal", "y", "odd"},
                {"hexagonal", "x", "even"}}) {
            final MapHead head = MapGeometryTest.head(orientation[0], orientation[1], orientation[2],
                    orientation[0].equals("hexagonal") ? 8 : 0, 8, 8, List.of());
            final MapsService service = new MapsService(call(List.of(new ProjectDocument<>(MapApi.MAP, "m", "M",
                    TileMap.of(head))), Extensions.none()));
            final MapGeometry geometry = new MapGeometry(head);

            final Route route = service.route("m", new CellPoint(0, 0), new CellPoint(5, 6),
                    new Walker("person", false)).orElseThrow();
            for (int index = 1; index < route.cells().size(); index++) {
                final CellPoint before = route.cells().get(index - 1);
                final CellPoint cell = route.cells().get(index);
                final List<CellPoint> neighbors = new ArrayList<>();
                geometry.forEachNeighbor(before.x(), before.y(), false, (x, y, diagonal) -> neighbors.add(
                        new CellPoint(x, y)));
                assertThat(neighbors).as("%s steps from %s", orientation[0], before).contains(cell);
            }
            assertThat(route.cost()).as(orientation[0]).isEqualTo(route.steps());
            assertThat(route.steps()).as(orientation[0]).isEqualTo(fewestSteps(geometry, 5, 6));
        }
    }

    @Test
    @DisplayName("looks a chunk up once for all routes of a use, and answers as a service that looks it up again")
    void looksChunksUpOnce() {
        final MapHead head = MapGeometryTest.head("orthogonal", null, null, 0, 64, 64, List.of());
        final List<CellRect> asked = new ArrayList<>();
        final Random random = new Random(7L);
        final Set<CellPoint> walls = new HashSet<>();
        for (int wall = 0; wall < 900; wall++) {
            walls.add(new CellPoint(random.nextInt(64), random.nextInt(64)));
        }
        final WalkabilitySource source = (context, walker, cells) -> {
            asked.add(cells.area());
            walls.forEach(wall -> cells.block(wall.x() + (walker.kind().equals("boat") ? 1 : 0), wall.y()));
        };
        final ServiceCall call = call(List.of(new ProjectDocument<>(MapApi.MAP, "m", "M", TileMap.of(head))),
                Extensions.from(List.of(Contributed.of(MapApi.WALKABILITY, ModuleId.of("acme.walls"), source))));
        final MapsService service = new MapsService(call);

        for (int round = 0; round < 40; round++) {
            final CellPoint from = new CellPoint(random.nextInt(64), random.nextInt(64));
            final CellPoint to = new CellPoint(random.nextInt(64), random.nextInt(64));
            final Walker walker = random.nextBoolean() ? Walker.PERSON : new Walker("boat", false);
            final List<CellRect> before = List.copyOf(asked);
            final Optional<Route> fresh = new MapsService(call).route("m", from, to, walker, VariantValues.BASE);
            asked.clear();
            asked.addAll(before);
            assertThat(service.route("m", from, to, walker, VariantValues.BASE)).as("round %d", round)
                    .isEqualTo(fresh);
        }

        assertThat(asked).as("four chunks for each of the two walkers").hasSizeLessThanOrEqualTo(8);
    }

    @Test
    @Timeout(30)
    @DisplayName("a search that cannot reach its goal on an infinite map gives up at its budget")
    void boundsTheSearch() {
        final MapHead finite = MapGeometryTest.head("orthogonal", null, null, 0, 0, 0, List.of());
        final MapHead head = new MapHead(finite.version(), finite.tiledVersion(), "", "orthogonal",
                finite.renderOrder(), -1, 0, 0, 32, 32, 0, Optional.empty(), Optional.empty(), 0.0, 0.0,
                Optional.empty(), true, 2, 1, List.of(), Optional.empty(), List.of(), List.of(), List.of(),
                Optional.empty(), FileForm.XML);
        final WalkabilitySource ring = (context, walker, cells) -> {
            for (int x = 99; x <= 101; x++) {
                for (int y = 99; y <= 101; y++) {
                    if (x != 100 || y != 100) {
                        cells.block(x, y);
                    }
                }
            }
        };
        final MapsService service = new MapsService(call(List.of(new ProjectDocument<>(MapApi.MAP, "m", "M",
                TileMap.of(head))), Extensions.from(List.of(Contributed.of(MapApi.WALKABILITY, ModuleId.of(
                "acme.ring"), ring)))), 1 << 12);

        assertThat(service.route("m", new CellPoint(0, 0), new CellPoint(30, -40), Walker.PERSON).orElseThrow()
                .steps()).isEqualTo(40);
        assertThat(service.route("m", new CellPoint(0, 0), new CellPoint(100, 100), Walker.PERSON)).isEmpty();
    }

    @Test
    @Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("with the service's own budget a search for an enclosed goal gives up after a million visits")
    void boundsTheSearchAtTheServiceBudget() {
        final MapHead finite = MapGeometryTest.head("orthogonal", null, null, 0, 0, 0, List.of());
        final MapHead head = new MapHead(finite.version(), finite.tiledVersion(), "", "orthogonal",
                finite.renderOrder(), -1, 0, 0, 32, 32, 0, Optional.empty(), Optional.empty(), 0.0, 0.0,
                Optional.empty(), true, 2, 1, List.of(), Optional.empty(), List.of(), List.of(), List.of(),
                Optional.empty(), FileForm.XML);
        final int[] asked = {0};
        final WalkabilitySource ring = (context, walker, cells) -> {
            asked[0]++;
            for (int x = 99; x <= 101; x++) {
                for (int y = 99; y <= 101; y++) {
                    if (x != 100 || y != 100) {
                        cells.block(x, y);
                    }
                }
            }
        };
        final MapsService service = new MapsService(call(List.of(new ProjectDocument<>(MapApi.MAP, "m", "M",
                TileMap.of(head))), Extensions.from(List.of(Contributed.of(MapApi.WALKABILITY, ModuleId.of(
                "acme.ring"), ring)))));

        assertThat(service.route("m", new CellPoint(0, 0), new CellPoint(100, 100), Walker.PERSON)).isEmpty();
        assertThat((long) asked[0] * 32 * 32).as("the chunks asked hold at least the budget's cells")
                .isGreaterThanOrEqualTo(Maps.MAX_ROUTE_CELLS);
    }

    @Test
    @DisplayName("problems come from schemas, project classes, roles, contracts, kinds' checks and map checks")
    void reportsProblems() {
        final List<MapProblem> problems = this.service().problems("village");

        assertThat(problems).extracting(problem -> problem.source() + " " + problem.code() + " "
                + problem.object().map(SHORT::get).orElse(problem.layer().orElse("map"))).containsExactly(
                "core.map duplicate-location-name spot3",
                "core.map schema-integer chest",
                "acme.check empty-name spot1",
                "acme.npc schema-enum spot1",
                "acme.npc lonely spot1",
                "acme.npc lonely spot2",
                "acme.npc lonely spot3",
                "acme.npc schema-required map");
        assertThat(problems.get(3).message().text()).isEqualTo("face: \"north\" is not one of the values.");
        assertThat(problems.get(1).message().text()).isEqualTo("gold: Not a valid int value.");
        assertThat(problems.getFirst().severity()).isEqualTo(MapProblem.Severity.INFO);
        assertThat(problems.getFirst().message().in("de")).isEqualTo("Ein weiteres Objekt der Art NPC-Platz auf "
                + "dieser Karte heißt ebenfalls „Camp“.");
        assertThat(this.failures).extracting(ContributionFailure::contributor).containsExactly(ModuleId.of(
                "acme.broken"));
        assertThat(this.service().problems("hidden")).isEmpty();
    }

    /**
     * Returns the service over the village and the project's types, with the test's contributions.
     *
     * @return the service
     */
    @NotNull
    private MapsService service() {
        final List<ProjectDocument<?>> documents = List.of(new ProjectDocument<>(MapApi.MAP, "village", "Village",
                village()), new ProjectDocument<>(MapApi.TYPES, "types", "Types", types()));
        return new MapsService(ServiceCall.of("p1", new ServiceCaller("person-1", ModuleId.of("acme.quests")),
                ProjectDocuments.of(documents), Extensions.from(this.contributions())));
    }

    /**
     * Returns the test's contributions, each reporting its failures to the test.
     *
     * @return the contributions
     */
    @NotNull
    private List<Contributed<?>> contributions() {
        final ObjectKind spot = ObjectKind.builder("npc-spot")
                .displayName(LocalizedText.of("NPC spot", Map.of("de", "NPC-Platz", "ja", "NPC の位置")))
                .tmxType("npc_spot")
                .shapes(ObjectShape.POINT)
                .location()
                .schema(PropertySchema.builder().enumeration("face", "down", "up").build())
                .check((object, map) -> List.of(MapProblem.of(MapProblem.Severity.INFO, "lonely",
                        LocalizedText.of("Nobody stands here")).from("someone.else")))
                .build();
        final MapCheck names = context -> context.map().objectsOf("places").map(set -> set.objects().entrySet()
                .stream().filter(entry -> entry.getValue().name().isEmpty() && context.kindOf(entry.getValue())
                        .isPresent()).map(entry -> MapProblem.of(MapProblem.Severity.WARNING, "empty-name",
                        LocalizedText.of("A spot needs a name")).onObject("places", entry.getKey())).toList())
                .orElse(List.of());
        final MapCheck broken = context -> {
            throw new IllegalStateException("broken check");
        };
        final WalkabilitySource boat = (context, walker, cells) -> {
            if (!walker.kind().equals("boat")) {
                cells.block(2, 5);
            }
        };
        return List.of(
                this.contributed(MapApi.OBJECT_KINDS, NPC, spot),
                this.contributed(MapApi.PROPERTY_CONTRACTS, NPC, PropertyContract.forMap(PropertySchema.builder()
                        .integer("seed").required().build()).build()),
                this.contributed(MapApi.LAYER_ROLES, NPC, LayerRole.builder("spots").names("places")
                        .layerKinds(LayerKind.OBJECTS).maxPerMap(1).build()),
                this.contributed(MapApi.CHECKS, ModuleId.of("acme.check"), names),
                this.contributed(MapApi.CHECKS, ModuleId.of("acme.broken"), broken),
                this.contributed(MapApi.WALKABILITY, ModuleId.of("acme.boat"), boat));
    }

    /**
     * Makes a contribution that reports its failures to the test.
     *
     * @param <T>         the point's type
     * @param point       the point
     * @param contributor the contributor
     * @param extension   the contribution
     * @return the contribution
     */
    @NotNull
    private <T> Contributed<T> contributed(@NotNull final ExtensionPoint<T> point,
                                           @NotNull final ModuleId contributor,
                                           @NotNull final T extension) {
        return Contributed.of(point, contributor, extension).reportingTo(this.failures::add);
    }

    /**
     * Builds the village.
     *
     * @return the map
     */
    @NotNull
    private static TileMap village() {
        final Layer collisionShapes = Layer.of("shapes", 0, LayerKind.OBJECTS, "");
        final Tile wallTile = new Tile(2, "", 1.0, Optional.empty(), List.of(), Optional.empty(), Optional.of(
                new TileCollision(collisionShapes, List.of(MapObject.rectangle(1, "a", 0, 0, 32, 32)))), List.of(),
                Optional.empty(), Optional.empty());
        final Tileset empty = Tileset.empty();
        final Tileset tileset = new Tileset(empty.version(), empty.tiledVersion(), "terrain", "", 32, 32, 0, 0, 4, 4,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), List.of(), List.of(), Optional.empty(), List.of(wallTile),
                Optional.empty(), FileForm.XML);
        final List<Layer> layers = List.of(
                Layer.of("ground", 1, LayerKind.TILES, "Ground"),
                Layer.of("walls", 2, LayerKind.OBJECTS, "Collision"),
                Layer.of("places", 3, LayerKind.OBJECTS, "Places"),
                Layer.of("flags", 4, LayerKind.DATA, "collision"));
        final MapHead plain = MapGeometryTest.head("orthogonal", null, null, 0, 10, 6, layers);
        final MapHead head = new MapHead(plain.version(), plain.tiledVersion(), "", "orthogonal", plain.renderOrder(),
                -1, 10, 6, 32, 32, 0, Optional.empty(), Optional.empty(), 0.0, 0.0, Optional.empty(), false, 5, 9,
                List.of(), Optional.empty(), List.of(new TilesetUse(1, "", Optional.empty(), Optional.of(tileset), 4,
                Optional.empty())), layers, List.of(), Optional.empty(), FileForm.XML);
        final Grid ground = new Grid();
        for (int y = 0; y <= 4; y++) {
            ground.set(4, y, 3);
        }
        final Grid flags = new Grid();
        flags.set(8, 0, 1);
        final ObjectSet<MapObject> walls = new ObjectSet<>();
        walls.put(WALL, MapObject.rectangle(1, "a", 192, 32, 32, 160));
        final ObjectSet<MapObject> places = new ObjectSet<>();
        places.put(WELL, object(2, "00001", "Well", "", 16, 16, List.of()));
        places.put(SPOT1, object(3, "00002", "", "npc_spot", 300, 100, List.of(Property.string("face", "north"))));
        places.put(SPOT2, object(4, "00003", "Camp", "npc_spot", 40, 40, List.of()));
        places.put(SPOT3, object(5, "00004", "Camp", "npc_spot", 50, 50, List.of()));
        places.put(CHEST, object(6, "00005", "Chest", "Chest", 260, 20, List.of(Property.of("gold", "int", "x"))));
        places.put(DECO, object(7, "00006", "", "", 100, 100, List.of()));
        return new TileMap(head, new TreeMap<>(Map.of("ground", ground)), new TreeMap<>(Map.of("walls", walls,
                "places", places)), new TreeMap<>(Map.of("flags", flags)));
    }

    /**
     * Makes a point object.
     *
     * @param tmxId      the Tiled id
     * @param order      the order key
     * @param name       the name
     * @param type       the class
     * @param x          the horizontal position
     * @param y          the vertical position
     * @param properties the properties
     * @return the object
     */
    @NotNull
    private static MapObject object(final int tmxId,
                                    @NotNull final String order,
                                    @NotNull final String name,
                                    @NotNull final String type,
                                    final double x,
                                    final double y,
                                    @NotNull final List<Property> properties) {
        return new MapObject(x, y, tmxId, order, name, type, ObjectShape.POINT, 0, 0, 0, 0, true, 1.0,
                Optional.empty(), List.of(), Optional.empty(), properties, Optional.empty());
    }

    /**
     * Returns the project's types: a class {@code Chest} with an int {@code gold}.
     *
     * @return the types
     */
    @NotNull
    private static ProjectTypes types() {
        return new ProjectTypes(List.of(new PropertyType(1, "Chest", "class", Optional.empty(), Optional.empty(),
                List.of("object"), List.of(new TypeMember("gold", "int", Optional.empty(), JsonValue.number("0"),
                List.of(), Optional.empty())), Optional.empty(), List.of(), Optional.empty(), List.of(),
                Optional.empty())), List.of(), Optional.empty(), FileForm.JSON);
    }

    /**
     * Returns a call that shows documents with contributions.
     *
     * @param documents  the documents
     * @param extensions the contributions
     * @return the call
     */
    @NotNull
    private static ServiceCall call(@NotNull final List<ProjectDocument<TileMap>> documents,
                                    @NotNull final Extensions extensions) {
        return ServiceCall.of("p1", new ServiceCaller("person-1", ModuleId.of("acme.quests")),
                ProjectDocuments.of(documents), extensions);
    }

    /**
     * Lists the blocked cells of a walkability row by row.
     *
     * @param walkability the walkability
     * @return the cells as {@code x,y}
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

    /**
     * Finds the fewest steps from 0,0 to a cell of an open 8 by 8 map by breadth-first search, as an oracle
     * independent of the service's search.
     *
     * @param geometry the map's geometry
     * @param toX      the goal's column
     * @param toY      the goal's row
     * @return the steps
     */
    private static int fewestSteps(@NotNull final MapGeometry geometry, final int toX, final int toY) {
        final int[] steps = new int[64];
        Arrays.fill(steps, -1);
        steps[0] = 0;
        final ArrayDeque<int[]> queue = new ArrayDeque<>();
        queue.add(new int[] {0, 0});
        while (!queue.isEmpty()) {
            final int[] cell = queue.poll();
            geometry.forEachNeighbor(cell[0], cell[1], false, (x, y, diagonal) -> {
                if (x >= 0 && y >= 0 && x < 8 && y < 8 && steps[y * 8 + x] < 0) {
                    steps[y * 8 + x] = steps[cell[1] * 8 + cell[0]] + 1;
                    queue.add(new int[] {x, y});
                }
            });
        }
        return steps[toY * 8 + toX];
    }

    /**
     * Finds the cheapest cost between two cells by Dijkstra over eight neighbors without cutting corners, as an
     * oracle independent of the service's search.
     *
     * @param walkability the walkability
     * @param fromX       the start's column
     * @param fromY       the start's row
     * @param toX         the goal's column
     * @param toY         the goal's row
     * @return the cost
     */
    private static double dijkstra(@NotNull final Walkability walkability,
                                   final int fromX,
                                   final int fromY,
                                   final int toX,
                                   final int toY) {
        final int width = walkability.area().width();
        final double[] cost = new double[width * walkability.area().height()];
        Arrays.fill(cost, Double.POSITIVE_INFINITY);
        cost[fromY * width + fromX] = 0;
        final PriorityQueue<double[]> open = new PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));
        open.add(new double[] {0, fromX, fromY});
        while (!open.isEmpty()) {
            final double[] node = open.poll();
            final int x = (int) node[1];
            final int y = (int) node[2];
            if (node[0] > cost[y * width + x]) {
                continue;
            }
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    if ((dx == 0 && dy == 0) || walkability.blocked(x + dx, y + dy)
                            || (dx != 0 && dy != 0 && (walkability.blocked(x + dx, y)
                            || walkability.blocked(x, y + dy)))) {
                        continue;
                    }
                    final double next = node[0] + (dx != 0 && dy != 0 ? Math.sqrt(2.0) : 1.0);
                    if (next < cost[(y + dy) * width + x + dx]) {
                        cost[(y + dy) * width + x + dx] = next;
                        open.add(new double[] {next, x + dx, y + dy});
                    }
                }
            }
        }
        return cost[toY * width + toX];
    }
}
