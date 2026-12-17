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

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.Route;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.map.api.Walkability;
import de.splatgames.parison.map.api.Walker;
import de.splatgames.parison.map.api.extension.BlockedCells;
import de.splatgames.parison.map.api.extension.MapCheckContext;
import de.splatgames.parison.map.api.extension.WalkabilitySource;
import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.geometry.CellRect;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.layer.TileData;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tilemap.VariantBinding;
import de.splatgames.parison.map.api.tilemap.VariantDimension;
import de.splatgames.parison.map.api.tileset.Tile;
import de.splatgames.parison.map.api.tileset.TileCollision;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.testing.Seeds;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Walkability and routes under variant values, checked against a model of the map that is independent of the service:
 * without values the service answers as it did before variants counted, with every layer whatever its binding; with
 * values it counts only the layers the values keep, and a route never enters a cell blocked under them.
 *
 * <p>Each seed builds a random orthogonal map with tile layers whose tiles have collision shapes, collision tile, data
 * and object layers, a group, random visibility and random bindings to declared and undeclared dimensions, and two
 * contributed sources: one that knows no variants and one that blocks a column only in a storm.
 *
 * @author Erik Pförtner
 */
class VariantRouteCompatibilityTest {

    /**
     * The edge of a tile in pixels.
     */
    private static final int TILE = 32;

    /**
     * The gids whose tiles have collision shapes.
     */
    private static final Set<Integer> COLLIDING = Set.of(2, 3);

    /**
     * The routes asked per seed and question.
     */
    private static final int ROUTES = 40;

    /**
     * Returns the seeds.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(4, 7L, 19L, 41L, 83L, 157L, 311L, 613L, 997L, 1_201L, 2_003L, 4_099L, 8_191L);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("without values every layer counts and the answers equal those of the map without bindings")
    void withoutValuesAnswersAsBefore(final long seed) {
        final Random random = new Random(seed);
        final Generated generated = Generated.random(random);
        final TileMap bound = generated.map(true);
        final TileMap stripped = generated.map(false);
        final MapsService service = service(bound);
        final MapsService plain = service(stripped);
        final Walker walker = new Walker("person", random.nextBoolean());

        final Walkability whole = service.walkability("m", walker).orElseThrow();
        assertThat(blocked(whole)).as("seed %d: the whole map without values", seed)
                .isEqualTo(generated.model(null));
        assertThat(blocked(plain.walkability("m", walker).orElseThrow())).as("seed %d: the map without bindings", seed)
                .isEqualTo(blocked(whole));
        assertThat(blocked(plain.walkability("m", walker, VariantValues.BASE).orElseThrow()))
                .as("seed %d: a map without bindings answers its base as before", seed).isEqualTo(blocked(whole));
        final CellRect area = generated.area(random);
        assertThat(blocked(service.walkability("m", area, walker).orElseThrow()))
                .as("seed %d: an area without values", seed).isEqualTo(generated.model(null, area));

        for (int index = 0; index < ROUTES; index++) {
            final CellPoint from = generated.cell(random);
            final CellPoint to = generated.cell(random);
            final Optional<Route> route = service.route("m", from, to, walker);
            assertThat(route).as("seed %d: %s to %s equals the map without bindings", seed, from, to)
                    .isEqualTo(plain.route("m", from, to, walker));
            assertThat(route).as("seed %d: %s to %s equals the base of a map without bindings", seed, from, to)
                    .isEqualTo(plain.route("m", from, to, walker, VariantValues.BASE));
            checkRoute(seed, generated, generated.model(null), walker, from, to, route);
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("with values only the layers they keep count and a route never enters a cell blocked under them")
    void withValuesNeverCrossesABlockedCell(final long seed) {
        final Random random = new Random(seed);
        final Generated generated = Generated.random(random);
        final MapsService service = service(generated.map(true));
        for (int round = 0; round < 4; round++) {
            final VariantValues values = randomValues(random);
            final Walker walker = new Walker("person", random.nextBoolean());
            final boolean[] model = generated.model(values);
            assertThat(blocked(service.walkability("m", walker, values).orElseThrow()))
                    .as("seed %d: the whole map under %s", seed, values).isEqualTo(model);
            final CellRect area = generated.area(random);
            assertThat(blocked(service.walkability("m", area, walker, values).orElseThrow()))
                    .as("seed %d: an area under %s", seed, values).isEqualTo(generated.model(values, area));
            for (int index = 0; index < ROUTES; index++) {
                final CellPoint from = generated.cell(random);
                final CellPoint to = generated.cell(random);
                checkRoute(seed, generated, model, walker, from, to, service.route("m", from, to, walker, values));
            }
        }
    }

    @Test
    @DisplayName("a gate closed in winter blocks the only way in winter and opens it in summer")
    void aGateClosedInWinter() {
        final Layer gate = layer("gate", 1, LayerKind.OBJECTS, "Collision", true,
                Optional.of(new VariantBinding("season", "winter")), List.of());
        final Layer wall = layer("wall", 2, LayerKind.OBJECTS, "Collision", true, Optional.empty(), List.of());
        final ObjectSet<MapObject> gates = new ObjectSet<>();
        gates.put(id(1), MapObject.rectangle(1, "a", 3 * TILE, 2 * TILE, TILE, TILE));
        final ObjectSet<MapObject> walls = new ObjectSet<>();
        walls.put(id(2), MapObject.rectangle(2, "a", 3 * TILE, 0, TILE, 2 * TILE));
        walls.put(id(3), MapObject.rectangle(3, "b", 3 * TILE, 3 * TILE, TILE, 2 * TILE));
        final TileMap map = new TileMap(head(7, 5, List.of(gate, wall), List.of(new VariantDimension("season",
                "Season", List.of("summer", "winter"), "summer"))), new TreeMap<>(), new TreeMap<>(Map.of("gate", gates,
                "wall", walls)), new TreeMap<>());
        final MapsService service = service(map);
        final CellPoint west = new CellPoint(0, 2);
        final CellPoint east = new CellPoint(6, 2);
        final Walker walker = Walker.PERSON;

        assertThat(service.route("m", west, east, walker)).as("without values every layer counts, the gate too")
                .isEmpty();
        assertThat(service.route("m", west, east, walker, VariantValues.BASE)).as("summer is the base").isPresent();
        assertThat(service.route("m", west, east, walker, VariantValues.BASE.with("season", "summer")))
                .get().extracting(Route::steps).isEqualTo(6);
        assertThat(service.route("m", west, east, walker, VariantValues.BASE.with("season", "winter"))).isEmpty();
        assertThat(service.route("m", west, east, walker, VariantValues.BASE.with("season", "monsoon")))
                .as("a value the map does not have stands at the base").isPresent();
    }

    /**
     * Checks a route against the model: present exactly when the model connects the cells, as cheap as the model's
     * cheapest way, and stepping only between free neighbors.
     *
     * @param seed      the seed
     * @param generated the map
     * @param model     the blocked cells
     * @param walker    who walks
     * @param from      the start
     * @param to        the goal
     * @param route     the service's answer
     */
    private static void checkRoute(final long seed,
                                   @NotNull final Generated generated,
                                   @NotNull final boolean[] model,
                                   @NotNull final Walker walker,
                                   @NotNull final CellPoint from,
                                   @NotNull final CellPoint to,
                                   @NotNull final Optional<Route> route) {
        final double cheapest = dijkstra(generated, model, walker.diagonals(), from, to);
        if (Double.isInfinite(cheapest)) {
            assertThat(route).as("seed %d: %s to %s is unreachable", seed, from, to).isEmpty();
            return;
        }
        assertThat(route).as("seed %d: %s to %s is reachable", seed, from, to).isPresent();
        final List<CellPoint> cells = route.orElseThrow().cells();
        assertThat(cells.getFirst()).isEqualTo(from);
        assertThat(cells.getLast()).isEqualTo(to);
        assertThat(route.orElseThrow().cost()).as("seed %d: %s to %s costs the cheapest way", seed, from, to)
                .isCloseTo(cheapest, org.assertj.core.api.Assertions.offset(1e-9));
        for (int index = 0; index < cells.size(); index++) {
            final CellPoint cell = cells.get(index);
            assertThat(generated.blocked(model, cell.x(), cell.y()))
                    .as("seed %d: the route %s to %s enters the blocked cell %s", seed, from, to, cell).isFalse();
            if (index > 0) {
                final CellPoint before = cells.get(index - 1);
                final int dx = Math.abs(cell.x() - before.x());
                final int dy = Math.abs(cell.y() - before.y());
                assertThat(dx <= 1 && dy <= 1 && dx + dy > 0 && (walker.diagonals() || dx + dy == 1)).isTrue();
                if (dx + dy == 2) {
                    assertThat(generated.blocked(model, cell.x(), before.y())
                            || generated.blocked(model, before.x(), cell.y()))
                            .as("seed %d: the route cuts a blocked corner at %s", seed, cell).isFalse();
                }
            }
        }
    }

    /**
     * Finds the cheapest cost by Dijkstra over the model, as an oracle independent of the service's search.
     *
     * @param generated the map
     * @param model     the blocked cells
     * @param diagonals whether diagonal steps are allowed
     * @param from      the start
     * @param to        the goal
     * @return the cost, infinite when unreachable
     */
    private static double dijkstra(@NotNull final Generated generated,
                                   @NotNull final boolean[] model,
                                   final boolean diagonals,
                                   @NotNull final CellPoint from,
                                   @NotNull final CellPoint to) {
        final int width = generated.width;
        if (generated.blocked(model, from.x(), from.y()) || generated.blocked(model, to.x(), to.y())) {
            return Double.POSITIVE_INFINITY;
        }
        final double[] cost = new double[width * generated.height];
        Arrays.fill(cost, Double.POSITIVE_INFINITY);
        cost[from.y() * width + from.x()] = 0;
        final PriorityQueue<double[]> open = new PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));
        open.add(new double[] {0, from.x(), from.y()});
        while (!open.isEmpty()) {
            final double[] node = open.poll();
            final int x = (int) node[1];
            final int y = (int) node[2];
            if (node[0] > cost[y * width + x]) {
                continue;
            }
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    final boolean diagonal = dx != 0 && dy != 0;
                    if ((dx == 0 && dy == 0) || (diagonal && !diagonals)
                            || generated.blocked(model, x + dx, y + dy)
                            || (diagonal && (generated.blocked(model, x + dx, y)
                            || generated.blocked(model, x, y + dy)))) {
                        continue;
                    }
                    final double next = node[0] + (diagonal ? Math.sqrt(2.0) : 1.0);
                    if (next < cost[(y + dy) * width + x + dx]) {
                        cost[(y + dy) * width + x + dx] = next;
                        open.add(new double[] {next, x + dx, y + dy});
                    }
                }
            }
        }
        return cost[to.y() * width + to.x()];
    }

    /**
     * Returns random values: some of the declared dimensions, values the map does not have, and the storm the
     * contributed source knows.
     *
     * @param random the random source
     * @return the values
     */
    @NotNull
    private static VariantValues randomValues(@NotNull final Random random) {
        final Map<String, String> values = new LinkedHashMap<>();
        if (random.nextInt(4) > 0) {
            values.put("season", List.of("spring", "summer", "winter", "autumn").get(random.nextInt(4)));
        }
        if (random.nextBoolean()) {
            values.put("time", List.of("day", "night", "dusk").get(random.nextInt(3)));
        }
        if (random.nextBoolean()) {
            values.put("weather", random.nextBoolean() ? "storm" : "calm");
        }
        return VariantValues.of(values);
    }

    /**
     * Lists the blocked cells of a walkability as an array by row, for the area it covers.
     *
     * @param walkability the walkability
     * @return the cells
     */
    @NotNull
    private static boolean[] blocked(@NotNull final Walkability walkability) {
        final CellRect area = walkability.area();
        final boolean[] cells = new boolean[(int) area.cells()];
        for (int y = 0; y < area.height(); y++) {
            for (int x = 0; x < area.width(); x++) {
                cells[y * area.width() + x] = walkability.blocked(area.x() + x, area.y() + y);
            }
        }
        return cells;
    }

    /**
     * Makes a service over one map with the two contributed sources.
     *
     * @param map the map, with the id {@code m}
     * @return the service
     */
    @NotNull
    private static MapsService service(@NotNull final TileMap map) {
        final WalkabilitySource legacy = (context, walker, cells) -> forEach(cells, (x, y) -> {
            if ((x * 7 + y * 3) % 23 == 0) {
                cells.block(x, y);
            }
        });
        return new MapsService(ServiceCall.of("p1", new ServiceCaller("person-1", ModuleId.of("acme.npc")),
                ProjectDocuments.of(List.of(new ProjectDocument<>(MapApi.MAP, "m", "M", map))),
                Extensions.from(List.of(
                        Contributed.of(MapApi.WALKABILITY, ModuleId.of("acme.legacy"), legacy),
                        Contributed.of(MapApi.WALKABILITY, ModuleId.of("acme.storm"), new Storm())))));
    }

    /**
     * Calls an action for every cell of the area being marked.
     *
     * @param cells  the cells being marked
     * @param action the action
     */
    private static void forEach(@NotNull final BlockedCells cells, @NotNull final CellAction action) {
        final CellRect area = cells.area();
        for (int y = area.y(); y < area.y() + area.height(); y++) {
            for (int x = area.x(); x < area.x() + area.width(); x++) {
                action.at(x, y);
            }
        }
    }

    /**
     * Makes a layer.
     *
     * @param id       the stable id
     * @param tmxId    the Tiled id
     * @param kind     the kind
     * @param name     the name
     * @param visible  whether it is visible
     * @param variant  the variant binding
     * @param children the layers of a group
     * @return the layer
     */
    @NotNull
    static Layer layer(@NotNull final String id,
                       final int tmxId,
                       @NotNull final LayerKind kind,
                       @NotNull final String name,
                       final boolean visible,
                       @NotNull final Optional<VariantBinding> variant,
                       @NotNull final List<Layer> children) {
        return new Layer(id, tmxId, kind, name, "", 0, 0, visible, false, 1.0, Optional.empty(), 0.0, 0.0, 1.0, 1.0,
                Optional.empty(), List.of(), kind == LayerKind.TILES ? Optional.of(TileData.csv()) : Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), false, false, children, Optional.empty(),
                variant, Optional.empty());
    }

    /**
     * Makes the head of an orthogonal map with the test's tileset.
     *
     * @param width      the width in cells
     * @param height     the height in cells
     * @param layers     the layers
     * @param dimensions the variant dimensions
     * @return the head
     */
    @NotNull
    static MapHead head(final int width,
                        final int height,
                        @NotNull final List<Layer> layers,
                        @NotNull final List<VariantDimension> dimensions) {
        final Layer shapes = Layer.of("shapes", 0, LayerKind.OBJECTS, "");
        final List<Tile> tiles = new ArrayList<>();
        for (final int local : List.of(1, 2)) {
            tiles.add(new Tile(local, "", 1.0, Optional.empty(), List.of(), Optional.empty(), Optional.of(
                    new TileCollision(shapes, List.of(MapObject.rectangle(1, "a", 0, 0, 8, 8)))), List.of(),
                    Optional.empty(), Optional.empty()));
        }
        final Tileset empty = Tileset.empty();
        final Tileset tileset = new Tileset(empty.version(), empty.tiledVersion(), "terrain", "", TILE, TILE, 0, 0, 4,
                4, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), List.of(), List.of(), Optional.empty(), tiles, Optional.empty(),
                FileForm.XML);
        return new MapHead(Optional.empty(), Optional.empty(), "", "orthogonal", Optional.empty(), -1, width, height,
                TILE, TILE, 0, Optional.empty(), Optional.empty(), 0.0, 0.0, Optional.empty(), false, 20, 200,
                List.of(), Optional.empty(), List.of(new TilesetUse(1, "", Optional.empty(), Optional.of(tileset), 4,
                Optional.empty())), layers, dimensions, Optional.empty(), FileForm.XML);
    }

    /**
     * Returns an object's stable id.
     *
     * @param number the object's number
     * @return the id
     */
    @NotNull
    static String id(final int number) {
        return String.format("019a0000-0000-7000-8000-%012x", number);
    }

    /**
     * An action on a cell.
     *
     * @author Erik Pförtner
     */
    @FunctionalInterface
    private interface CellAction {

        /**
         * Acts on a cell.
         *
         * @param x the column
         * @param y the row
         */
        void at(final int x, final int y);
    }

    /**
     * Blocks the column 2 in a storm, apart from its top cell; without values, or in calm weather, nothing.
     *
     * @author Erik Pförtner
     */
    private static final class Storm implements WalkabilitySource {

        /**
         * Marks nothing: without values there is no storm.
         *
         * @param context the map
         * @param walker  who walks
         * @param cells   the cells
         */
        @Override
        public void mark(@NotNull final MapCheckContext context,
                         @NotNull final Walker walker,
                         @NotNull final BlockedCells cells) {
            // No storm without values.
        }

        /**
         * Blocks the column 2 below its top cell in a storm.
         *
         * @param context the map
         * @param walker  who walks
         * @param values  the values
         * @param cells   the cells
         */
        @Override
        public void mark(@NotNull final MapCheckContext context,
                         @NotNull final Walker walker,
                         @NotNull final VariantValues values,
                         @NotNull final BlockedCells cells) {
            if (values.value("weather").filter("storm"::equals).isPresent()) {
                forEach(cells, (x, y) -> {
                    if (x == 2 && y > 0) {
                        cells.block(x, y);
                    }
                });
            }
        }
    }

    /**
     * A random map and its independent model.
     *
     * @author Erik Pförtner
     */
    private static final class Generated {

        /**
         * The width in cells.
         */
        private final int width;

        /**
         * The height in cells.
         */
        private final int height;

        /**
         * The declared dimensions.
         */
        @NotNull
        private final List<VariantDimension> dimensions;

        /**
         * The layer specs, top level first, each group followed by its layers.
         */
        @NotNull
        private final List<Spec> specs = new ArrayList<>();

        /**
         * Creates the map's frame.
         *
         * @param width      the width
         * @param height     the height
         * @param dimensions the declared dimensions
         */
        private Generated(final int width, final int height, @NotNull final List<VariantDimension> dimensions) {
            this.width = width;
            this.height = height;
            this.dimensions = dimensions;
        }

        /**
         * Generates a map.
         *
         * @param random the random source
         * @return the map
         */
        @NotNull
        static Generated random(@NotNull final Random random) {
            final List<VariantDimension> dimensions = random.nextInt(5) == 0 ? List.of() : List.of(
                    new VariantDimension("season", "Season", List.of("spring", "summer", "winter"),
                            List.of("spring", "summer", "winter").get(random.nextInt(3))),
                    new VariantDimension("time", "Time", List.of("day", "night"), "day"));
            final Generated generated = new Generated(8 + random.nextInt(25), 8 + random.nextInt(25), dimensions);
            int number = 0;
            final String[][] top = {{"g1", "TILES", "Ground"}, {"g2", "TILES", "Deco"}, {"c1", "TILES", "Collision"},
                    {"c2", "DATA", "collision"}, {"c3", "OBJECTS", "Collision"}, {"grp", "GROUP", "Group"}};
            for (final String[] entry : top) {
                final Spec spec = generated.spec(random, entry[0], LayerKind.valueOf(entry[1]), entry[2], null,
                        number);
                number += 10;
                if (spec.kind == LayerKind.GROUP) {
                    generated.spec(random, "g3", LayerKind.TILES, "Inner", spec, number);
                    generated.spec(random, "c4", LayerKind.OBJECTS, "Collision", spec, number + 10);
                    number += 20;
                }
            }
            return generated;
        }

        /**
         * Adds a random layer spec with random content.
         *
         * @param random the random source
         * @param id     the layer id
         * @param kind   the kind
         * @param name   the name
         * @param parent the group above, or {@code null}
         * @param number the first object number
         * @return the spec
         */
        @NotNull
        private Spec spec(@NotNull final Random random,
                          @NotNull final String id,
                          @NotNull final LayerKind kind,
                          @NotNull final String name,
                          @Nullable final Spec parent,
                          final int number) {
            final VariantBinding binding = switch (random.nextInt(8)) {
                case 0 -> new VariantBinding("season", "spring");
                case 1 -> new VariantBinding("season", "summer");
                case 2 -> new VariantBinding("season", "winter");
                case 3 -> new VariantBinding("time", "night");
                case 4 -> new VariantBinding("weather", "storm");
                default -> null;
            };
            final Spec spec = new Spec(id, kind, name, random.nextInt(4) > 0, binding, parent);
            final double density = 0.05 + random.nextDouble() * 0.15;
            for (int y = 0; y < this.height; y++) {
                for (int x = 0; x < this.width; x++) {
                    if (kind == LayerKind.TILES && random.nextDouble() < density) {
                        spec.grid.set(x, y, 1 + random.nextInt(4));
                    } else if (kind == LayerKind.DATA && random.nextDouble() < density / 2) {
                        spec.grid.set(x, y, 1);
                    }
                }
            }
            if (kind == LayerKind.OBJECTS) {
                for (int index = random.nextInt(4); index > 0; index--) {
                    spec.objects.put(id(number + index), MapObject.rectangle(number + index, "a" + index,
                            random.nextInt(this.width * TILE), random.nextInt(this.height * TILE),
                            1 + random.nextInt(3 * TILE), 1 + random.nextInt(3 * TILE)));
                }
            }
            this.specs.add(spec);
            return spec;
        }

        /**
         * Builds the map.
         *
         * @param bindings whether the layers keep their bindings
         * @return the map
         */
        @NotNull
        TileMap map(final boolean bindings) {
            final Map<Spec, List<Layer>> children = new HashMap<>();
            final List<Layer> top = new ArrayList<>();
            int tmxId = 1;
            final Map<Spec, Integer> ids = new HashMap<>();
            for (final Spec spec : this.specs) {
                ids.put(spec, tmxId++);
            }
            final TreeMap<String, Grid> tiles = new TreeMap<>();
            final TreeMap<String, Grid> data = new TreeMap<>();
            final TreeMap<String, ObjectSet<MapObject>> objects = new TreeMap<>();
            for (int index = this.specs.size() - 1; index >= 0; index--) {
                final Spec spec = this.specs.get(index);
                final Layer layer = layer(spec.id, ids.get(spec), spec.kind, spec.name, spec.visible,
                        bindings ? Optional.ofNullable(spec.binding) : Optional.empty(),
                        children.getOrDefault(spec, List.of()));
                if (spec.parent == null) {
                    top.addFirst(layer);
                } else {
                    children.computeIfAbsent(spec.parent, ignored -> new ArrayList<>()).addFirst(layer);
                }
                switch (spec.kind) {
                    case TILES -> tiles.put(spec.id, spec.grid);
                    case DATA -> data.put(spec.id, spec.grid);
                    case OBJECTS -> objects.put(spec.id, spec.objects);
                    default -> {
                        // A group holds no cells.
                    }
                }
            }
            return new TileMap(head(this.width, this.height, top, this.dimensions), tiles, objects, data);
        }

        /**
         * Returns the model's blocked cells of the whole map.
         *
         * @param values the values, or {@code null} for every layer
         * @return the blocked cells by row
         */
        @NotNull
        boolean[] model(@Nullable final VariantValues values) {
            return this.model(values, new CellRect(0, 0, this.width, this.height));
        }

        /**
         * Returns the model's blocked cells of an area.
         *
         * @param values the values, or {@code null} for every layer
         * @param area   the area
         * @return the blocked cells by row
         */
        @NotNull
        boolean[] model(@Nullable final VariantValues values, @NotNull final CellRect area) {
            final boolean[] cells = new boolean[(int) area.cells()];
            for (int y = 0; y < area.height(); y++) {
                for (int x = 0; x < area.width(); x++) {
                    cells[y * area.width() + x] = this.blockedIn(values, area.x() + x, area.y() + y);
                }
            }
            return cells;
        }

        /**
         * Tells whether the model blocks a cell. Beyond the map's bounds only the contributed sources block; the
         * layers hold nothing there.
         *
         * @param values the values, or {@code null} for every layer
         * @param x      the column
         * @param y      the row
         * @return {@code true} if blocked
         */
        private boolean blockedIn(@Nullable final VariantValues values, final int x, final int y) {
            if ((x * 7 + y * 3) % 23 == 0) {
                return true;
            }
            if (values != null && values.value("weather").filter("storm"::equals).isPresent() && x == 2 && y > 0) {
                return true;
            }
            if (x < 0 || y < 0 || x >= this.width || y >= this.height) {
                return false;
            }
            for (final Spec spec : this.specs) {
                if (values != null && !this.kept(spec, values)) {
                    continue;
                }
                final boolean collision = spec.name.equalsIgnoreCase("collision");
                switch (spec.kind) {
                    case TILES -> {
                        final int gid = spec.grid.get(x, y);
                        if ((collision && gid != 0) || (spec.shown() && COLLIDING.contains(gid))) {
                            return true;
                        }
                    }
                    case DATA -> {
                        if (collision && spec.grid.get(x, y) != 0) {
                            return true;
                        }
                    }
                    case OBJECTS -> {
                        for (final MapObject object : spec.objects.objects().values()) {
                            if (x * TILE < object.x() + object.width() && (x + 1) * TILE > object.x()
                                    && y * TILE < object.y() + object.height() && (y + 1) * TILE > object.y()) {
                                return true;
                            }
                        }
                    }
                    default -> {
                        // A group blocks nothing itself.
                    }
                }
            }
            return false;
        }

        /**
         * Tells whether values keep a layer: its innermost binding names a declared dimension and the value chosen
         * for it.
         *
         * @param spec   the layer
         * @param values the values
         * @return {@code true} if kept
         */
        private boolean kept(@NotNull final Spec spec, @NotNull final VariantValues values) {
            Spec current = spec;
            while (current != null && current.binding == null) {
                current = current.parent;
            }
            if (current == null) {
                return true;
            }
            final VariantBinding binding = current.binding;
            for (final VariantDimension dimension : this.dimensions) {
                if (dimension.id().equals(binding.dimension())) {
                    final String named = values.values().get(dimension.id());
                    final String chosen = named != null && dimension.values().contains(named) ? named
                            : dimension.base();
                    return chosen.equals(binding.value());
                }
            }
            return false;
        }

        /**
         * Tells whether a model blocks a cell, outside the map included.
         *
         * @param model the blocked cells of the whole map
         * @param x     the column
         * @param y     the row
         * @return {@code true} if blocked
         */
        boolean blocked(@NotNull final boolean[] model, final int x, final int y) {
            return x < 0 || y < 0 || x >= this.width || y >= this.height || model[y * this.width + x];
        }

        /**
         * Returns a random cell of the map.
         *
         * @param random the random source
         * @return the cell
         */
        @NotNull
        CellPoint cell(@NotNull final Random random) {
            return new CellPoint(random.nextInt(this.width), random.nextInt(this.height));
        }

        /**
         * Returns a random area that may reach beyond the map.
         *
         * @param random the random source
         * @return the area
         */
        @NotNull
        CellRect area(@NotNull final Random random) {
            return new CellRect(random.nextInt(this.width) - 3, random.nextInt(this.height) - 3,
                    1 + random.nextInt(this.width), 1 + random.nextInt(this.height));
        }
    }

    /**
     * A layer of the random map.
     *
     * @author Erik Pförtner
     */
    private static final class Spec {

        /**
         * The stable id.
         */
        @NotNull
        private final String id;

        /**
         * The kind.
         */
        @NotNull
        private final LayerKind kind;

        /**
         * The name.
         */
        @NotNull
        private final String name;

        /**
         * Whether the layer itself is visible.
         */
        private final boolean visible;

        /**
         * The binding, or {@code null}.
         */
        @Nullable
        private final VariantBinding binding;

        /**
         * The group above, or {@code null}.
         */
        @Nullable
        private final Spec parent;

        /**
         * The cells of a tile or data layer.
         */
        @NotNull
        private final Grid grid = new Grid();

        /**
         * The objects of an object layer.
         */
        @NotNull
        private final ObjectSet<MapObject> objects = new ObjectSet<>();

        /**
         * Creates a spec.
         *
         * @param id      the id
         * @param kind    the kind
         * @param name    the name
         * @param visible whether visible
         * @param binding the binding
         * @param parent  the group above
         */
        private Spec(@NotNull final String id,
                     @NotNull final LayerKind kind,
                     @NotNull final String name,
                     final boolean visible,
                     @Nullable final VariantBinding binding,
                     @Nullable final Spec parent) {
            this.id = id;
            this.kind = kind;
            this.name = name;
            this.visible = visible;
            this.binding = binding;
            this.parent = parent;
        }

        /**
         * Tells whether the layer and every group above it are visible.
         *
         * @return {@code true} if shown
         */
        boolean shown() {
            return this.visible && (this.parent == null || this.parent.shown());
        }
    }
}
