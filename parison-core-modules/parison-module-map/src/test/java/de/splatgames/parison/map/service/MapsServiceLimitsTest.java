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

import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.map.api.MapRegion;
import de.splatgames.parison.map.api.Route;
import de.splatgames.parison.map.api.Walkability;
import de.splatgames.parison.map.api.Walker;
import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.geometry.CellRect;
import de.splatgames.parison.map.api.layer.DataLayerSpec;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Random;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Tests that every question to {@link MapsService} gets a bounded answer: coordinates outside the grid, objects far
 * larger than any map and routes on large maps answer empty or within their budget, never with an exception, a hang or
 * an allocation the size of the map; and that an object id used on two layers is reported, not guessed at.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MapsServiceLimitsTest {

    /**
     * The bound of the grid's coordinates.
     */
    private static final int EDGE = Grid.MAX_COORDINATE;

    @Test
    @DisplayName("a cell outside the grid answers empty, and a cell at its edge answers its value")
    void cellsOutsideTheGrid() {
        final MapsService service = service(infinite(List.of()), 1 << 20);

        assertThat(service.cell("m", "ground", EDGE, 0)).isEmpty();
        assertThat(service.cell("m", "ground", 0, -EDGE - 1)).isEmpty();
        assertThat(service.cell("m", "ground", EDGE - 1, 0)).isEqualTo(OptionalLong.of(7));
        assertThat(service.cell("m", "ground", -EDGE, 0)).isEqualTo(OptionalLong.of(0));
    }

    @Test
    @DisplayName("a region or walkability reaching outside the grid answers empty; subdivided data beyond it reads 0")
    void areasOutsideTheGrid() {
        final MapsService service = service(infinite(List.of()), 1 << 20);
        final int lastDataTile = EDGE / 4 - 1;

        assertThat(service.region("m", new CellRect(EDGE, 0, 2, 2))).isEmpty();
        assertThat(service.region("m", new CellRect(EDGE - 1, 0, 2, 1))).isEmpty();
        assertThat(service.region("m", new CellRect(Integer.MAX_VALUE - 4, 0, 2, 1))).isEmpty();
        assertThat(service.walkability("m", new CellRect(EDGE, 0, 2, 2), Walker.PERSON)).isEmpty();
        assertThat(service.walkability("m", new CellRect(-EDGE - 2, 0, 2, 2), Walker.PERSON)).isEmpty();

        final MapRegion edge = service.region("m", new CellRect(lastDataTile, 0, 2, 1)).orElseThrow();
        final MapRegion.Cells flags = edge.layers().stream().filter(cells -> cells.layer().equals("flags"))
                .findFirst().orElseThrow();
        assertThat(flags.cell(lastDataTile, 0)).isEqualTo(1L);
        assertThat(flags.cell(lastDataTile + 1, 0)).as("data cells past the grid hold nothing").isZero();
        final Walkability walls = service.walkability("m", new CellRect(lastDataTile, 0, 2, 1), Walker.PERSON)
                .orElseThrow();
        assertThat(walls.blocked(lastDataTile, 0)).isTrue();
        assertThat(walls.blocked(lastDataTile + 1, 0)).isFalse();
    }

    @Test
    @Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("a route never leaves the grid: a start outside it answers empty, and one along its edge is found")
    void routesAtTheEdge() {
        final MapsService service = service(infinite(List.of()), 1 << 12);

        assertThat(service.route("m", new CellPoint(EDGE, 0), new CellPoint(EDGE - 1, 0), Walker.PERSON)).isEmpty();
        assertThat(service.route("m", new CellPoint(0, 0), new CellPoint(0, -EDGE - 1), Walker.PERSON)).isEmpty();
        assertThat(service.route("m", new CellPoint(EDGE - 1, 0), new CellPoint(EDGE - 1, 3), Walker.PERSON)
                .orElseThrow().steps()).isEqualTo(3);
        assertThat(service.route("m", new CellPoint(-EDGE, -EDGE), new CellPoint(-EDGE + 2, -EDGE), Walker.PERSON)
                .orElseThrow().steps()).isEqualTo(2);
    }

    @Test
    @Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("a collision object far larger than the map blocks only the cells asked about, on any map")
    void hugeCollisionObjects() {
        final MapObject huge = MapObject.rectangle(1, "00000", 320, 0, 1e12, 1e12);
        final MapsService unbounded = service(infinite(List.of(huge)), 1 << 12);

        final Walkability near = unbounded.walkability("m", new CellRect(0, 0, 20, 5), Walker.PERSON).orElseThrow();
        assertThat(near.blocked(9, 0)).isFalse();
        assertThat(near.blocked(10, 0)).isTrue();
        assertThat(near.blockedCount()).isEqualTo(50);
        assertThat(unbounded.route("m", new CellPoint(0, 0), new CellPoint(5, 3), Walker.PERSON).orElseThrow()
                .steps()).isEqualTo(5);
        assertThat(unbounded.route("m", new CellPoint(0, 0), new CellPoint(12, 3), Walker.PERSON)).isEmpty();

        final MapsService bounded = service(finite(64, 64, List.of(huge)), 1 << 12);
        assertThat(bounded.walkability("m", Walker.PERSON).orElseThrow().blockedCount()).isEqualTo(54 * 64);
    }

    @Test
    @DisplayName("a collision object wholly beyond the grid blocks no cell at its edge")
    void objectsBeyondTheGrid() {
        final MapsService service = service(infinite(List.of(MapObject.rectangle(1, "00000", 2e9, 0, 64, 64),
                MapObject.rectangle(2, "00001", -2e9, 0, 64, 64), MapObject.rectangle(3, "00002", 0, 2e9, 64, 64))),
                1 << 12);

        assertThat(service.walkability("m", new CellRect(EDGE - 2, 0, 2, 2), Walker.PERSON).orElseThrow()
                .blockedCount()).isZero();
        assertThat(service.walkability("m", new CellRect(-EDGE, 0, 2, 2), Walker.PERSON).orElseThrow()
                .blockedCount()).isZero();
        assertThat(service.walkability("m", new CellRect(0, EDGE - 2, 2, 2), Walker.PERSON).orElseThrow()
                .blockedCount()).isZero();
    }

    @Test
    @DisplayName("a short route on a large map allocates for the cells it visits, not for the whole map")
    void routesAllocateForTheirVisits() {
        final java.lang.management.ThreadMXBean threads = ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(threads instanceof com.sun.management.ThreadMXBean,
                "the virtual machine does not count allocated bytes");
        final com.sun.management.ThreadMXBean counting = (com.sun.management.ThreadMXBean) threads;
        Assumptions.assumeTrue(counting.isThreadAllocatedMemoryEnabled(), "allocation counting is off");
        final MapsService service = service(finite(4096, 4096, List.of()), 1 << 20);
        assertThat(service.route("m", new CellPoint(0, 0), new CellPoint(0, 1), Walker.PERSON)).as("warms up")
                .isPresent();

        final long before = counting.getCurrentThreadAllocatedBytes();
        final int steps = service.route("m", new CellPoint(2000, 2000), new CellPoint(2001, 2000), Walker.PERSON)
                .orElseThrow().steps();
        final long allocated = counting.getCurrentThreadAllocatedBytes() - before;

        assertThat(steps).isEqualTo(1);
        assertThat(allocated).as("bytes allocated by a one-step route on 4,096 by 4,096 cells")
                .isLessThan(16L << 20);
    }

    @Test
    @Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("a search on a finite map gives up at its budget and finds what lies within it")
    void boundsTheSearchOnFiniteMaps() {
        final MapsService service = service(finite(2000, 2000, List.of()), 1 << 10);

        assertThat(service.route("m", new CellPoint(0, 0), new CellPoint(10, 0), Walker.PERSON).orElseThrow()
                .steps()).isEqualTo(10);
        assertThat(service.route("m", new CellPoint(0, 0), new CellPoint(1999, 1999),
                new Walker("crab", false))).as("farther than 1,024 visits").isEmpty();
    }

    @Test
    @DisplayName("a route does not depend on the routes the same service was asked for before")
    void routesForgetTheOnesBefore() {
        final Random random = new Random(19);
        final List<MapObject> walls = new ArrayList<>();
        for (int number = 1; number <= 40; number++) {
            walls.add(MapObject.rectangle(number, "", random.nextInt(30) * 32, random.nextInt(30) * 32,
                    (1 + random.nextInt(6)) * 32, 32));
        }
        final TileMap map = finite(30, 30, walls);
        final MapsService asked = service(map, 1 << 12);
        int found = 0;
        for (int number = 0; number < 300; number++) {
            final CellPoint from = new CellPoint(random.nextInt(30), random.nextInt(30));
            final CellPoint to = new CellPoint(random.nextInt(30), random.nextInt(30));
            final Optional<Route> fresh = service(map, 1 << 12).route("m", from, to, Walker.PERSON);
            assertThat(asked.route("m", from, to, Walker.PERSON)).as("from %s to %s", from, to).isEqualTo(fresh);
            found += fresh.isPresent() ? 1 : 0;
        }
        assertThat(found).isBetween(50, 299);
    }

    @Test
    @DisplayName("an object id on two layers is reported, and its location is the first layer's object")
    void reportsIdsOnTwoLayers() {
        final String shared = "019a0000-0000-7000-8000-0000000000e1";
        final List<Layer> layers = List.of(Layer.of("upper", 1, LayerKind.OBJECTS, "Upper"),
                Layer.of("lower", 2, LayerKind.OBJECTS, "Lower"));
        final MapHead plain = MapGeometryTest.head("orthogonal", null, null, 0, 8, 8, layers);
        final ObjectSet<MapObject> upper = new ObjectSet<>();
        upper.put(shared, MapObject.rectangle(1, "00000", 0, 0, 8, 8));
        final ObjectSet<MapObject> lower = new ObjectSet<>();
        lower.put(shared, MapObject.rectangle(2, "00000", 64, 64, 8, 8));
        final TileMap map = new TileMap(plain, new TreeMap<>(), new TreeMap<>(Map.of("upper", upper, "lower",
                lower)), new TreeMap<>());
        final MapsService service = service(map, 1 << 12);

        assertThat(service.problems("m")).extracting(MapProblem::code, problem -> problem.layer().orElse(""))
                .containsExactly(org.assertj.core.groups.Tuple.tuple("duplicate-object-id", "lower"));
        final MapObject named = new MapObject(0, 0, 1, "00000", "Gate", "", ObjectShape.POINT, 0, 0, 0, 0, true,
                1.0, Optional.empty(), List.of(), Optional.empty(), List.of(), Optional.empty());
        upper.put(shared, named);
        lower.put(shared, named.withTmxId(2));
        assertThat(service(map, 1 << 12).location(LocationRef.of("m", shared)).orElseThrow().layer())
                .isEqualTo("upper");
    }

    /**
     * Returns the service over one map named {@code m}, with a route budget.
     *
     * @param map    the map
     * @param budget the most cells a route search visits
     * @return the service
     */
    @NotNull
    private static MapsService service(@NotNull final TileMap map, final int budget) {
        return new MapsService(ServiceCall.of("p1", new ServiceCaller("person-1", ModuleId.of("acme.npcs")),
                ProjectDocuments.of(List.of(new ProjectDocument<>(MapApi.MAP, "m", "M", map))), Extensions.none()),
                budget);
    }

    /**
     * Builds an infinite map: a tile layer {@code ground} with the value 7 at the grid's last column, a data layer
     * {@code flags} with the collision role and four data cells per tile, set at the grid's last data column, and an
     * object layer with the collision role.
     *
     * @param walls the objects of the collision layer
     * @return the map
     */
    @NotNull
    private static TileMap infinite(@NotNull final List<MapObject> walls) {
        return map(true, 0, 0, walls);
    }

    /**
     * Builds a finite map with the layers of {@link #infinite(List)}.
     *
     * @param width  the width in cells
     * @param height the height in cells
     * @param walls  the objects of the collision layer
     * @return the map
     */
    @NotNull
    private static TileMap finite(final int width, final int height, @NotNull final List<MapObject> walls) {
        return map(false, width, height, walls);
    }

    /**
     * Builds a map with a tile layer, a collision data layer and a collision object layer.
     *
     * @param infinite whether the map is infinite
     * @param width    the width in cells
     * @param height   the height in cells
     * @param walls    the objects of the collision layer
     * @return the map
     */
    @NotNull
    private static TileMap map(final boolean infinite,
                               final int width,
                               final int height,
                               @NotNull final List<MapObject> walls) {
        final Layer flagsLayer = new Layer("flags", 2, LayerKind.DATA, "collision", "", 0, 0, true, false, 1.0,
                Optional.empty(), 0, 0, 1, 1, Optional.empty(), List.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, false, List.of(),
                Optional.of(new DataLayerSpec(1, 4, List.of())), Optional.empty(), Optional.empty());
        final List<Layer> layers = List.of(Layer.of("ground", 1, LayerKind.TILES, "Ground"), flagsLayer,
                Layer.of("walls", 3, LayerKind.OBJECTS, "Collision"));
        final MapHead plain = MapGeometryTest.head("orthogonal", null, null, 0, width, height, layers);
        final MapHead head = new MapHead(plain.version(), plain.tiledVersion(), "", "orthogonal",
                plain.renderOrder(), -1, width, height, 32, 32, 0, Optional.empty(), Optional.empty(), 0.0, 0.0,
                Optional.empty(), infinite, 4, 2, List.of(), Optional.empty(), List.of(), layers, List.of(),
                Optional.empty(), FileForm.XML);
        final Grid ground = new Grid();
        ground.set(EDGE - 1, 0, 7);
        final Grid flags = new Grid();
        flags.set(EDGE - 1, 0, 1);
        final ObjectSet<MapObject> objects = new ObjectSet<>();
        for (int index = 0; index < walls.size(); index++) {
            objects.put(String.format("019a0000-0000-7000-8000-%012d", index), walls.get(index));
        }
        return new TileMap(head, new TreeMap<>(Map.of("ground", ground)), new TreeMap<>(Map.of("walls", objects)),
                new TreeMap<>(Map.of("flags", flags)));
    }
}
