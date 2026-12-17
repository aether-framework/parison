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

package de.splatgames.parison.npc.schedule;

import static de.splatgames.parison.npc.schedule.ScheduleFixtures.id;
import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.api.Location;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.Passage;
import de.splatgames.parison.map.api.Route;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.map.api.Walker;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.module.api.testing.Seeds;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Tests the router of a simulated day: its way is the shortest one, it does not depend on the order the maps list
 * their passages in, and it does not depend on what the router was asked before.
 *
 * @author Erik Pförtner
 */
final class RouterTest {

    /**
     * The seasons the random doors may exist in.
     */
    private static final List<String> SEASONS = List.of("summer", GridMaps.WINTER);

    /**
     * Lists the seeds.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(20, LongStream.range(1, 201).toArray());
    }

    /**
     * Runs one seed: on random maps, every way's cost equals the reference shortest path, and the same maps with
     * their doors listed in other orders give the same costs.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    @DisplayName("a way is the shortest one, whatever the order of the doors")
    void wayIsShortestInAnyDoorOrder(final long seed) {
        final Random random = new Random(seed);
        final List<GridMaps.Grid> grids = randomGrids(random);
        final List<GridMaps.Door> doors = randomDoors(random, grids);
        final VariantValues values = VariantValues.of(Map.of(GridMaps.SEASON,
                SEASONS.get(random.nextInt(SEASONS.size()))));
        final GridMaps maps = new GridMaps(grids, doors);
        final List<Location[]> trips = new ArrayList<>();
        for (int trip = 0; trip < 8; trip++) {
            trips.add(new Location[] {randomPlace(random, maps, grids), randomPlace(random, maps, grids)});
        }
        final Router router = new Router(maps, values);
        for (final Location[] trip : trips) {
            final OptionalDouble expected = shortest(maps, values, trip[0], trip[1]);
            final Optional<Router.Way> way = router.way(trip[0].ref().map().id(), trip[0].cell(),
                    trip[1].ref().map().id(), trip[1].cell());
            assertThat(way.isPresent()).as("reachable from %s to %s", trip[0], trip[1])
                    .isEqualTo(expected.isPresent());
            way.ifPresent(found -> assertThat(found.cost()).isEqualTo(expected.getAsDouble()));
        }
        for (int order = 0; order < 6; order++) {
            final List<GridMaps.Door> shuffled = new ArrayList<>(doors);
            Collections.shuffle(shuffled, random);
            final List<GridMaps.Grid> grids2 = new ArrayList<>(grids);
            Collections.shuffle(grids2, random);
            final Router other = new Router(new GridMaps(grids2, shuffled), values);
            final List<Location[]> reversed = new ArrayList<>(trips);
            Collections.reverse(reversed);
            for (final Location[] trip : reversed) {
                final Optional<Double> cost = other.way(trip[0].ref().map().id(), trip[0].cell(),
                        trip[1].ref().map().id(), trip[1].cell()).map(Router.Way::cost);
                final OptionalDouble expected = shortest(maps, values, trip[0], trip[1]);
                assertThat(cost).isEqualTo(expected.isPresent()
                        ? Optional.of(expected.getAsDouble()) : Optional.empty());
            }
        }
    }

    /**
     * A router shared by the characters of a day answers a question the same whether it was asked other questions
     * before or not: the routes it remembers never stretch the search beyond its limits.
     */
    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    @DisplayName("a way does not depend on what the router was asked before")
    void wayDoesNotDependOnEarlierQuestions() {
        final int width = 70;
        final Map<String, CellPoint> hubSpots = new LinkedHashMap<>();
        final Map<String, CellPoint> wingSpots = new LinkedHashMap<>();
        final int count = 24;
        for (int index = 0; index < count; index++) {
            hubSpots.put("door_" + index, new CellPoint(index, 0));
            wingSpots.put("door_" + index, new CellPoint(index, 0));
        }
        wingSpots.put("far", new CellPoint(width - 1, 0));
        final GridMaps.Grid hub = new GridMaps.Grid(id(0x300), width, 1, Set.of(), Set.of(), hubSpots);
        final GridMaps.Grid wing = new GridMaps.Grid(id(0x301), width, 1, Set.of(), Set.of(), wingSpots);
        final GridMaps.Grid end = new GridMaps.Grid(id(0x302), 3, 1, Set.of(), Set.of(),
                Map.of("in", new CellPoint(0, 0), "goal", new CellPoint(2, 0)));
        final List<GridMaps.Door> doors = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            doors.add(new GridMaps.Door(hub.at("door_" + index), wing.at("door_" + index), true, Optional.empty()));
        }
        doors.add(new GridMaps.Door(wing.at("far"), end.at("in"), false, Optional.empty()));
        final GridMaps maps = new GridMaps(List.of(hub, wing, end), doors);
        final CellPoint start = new CellPoint(0, 0);
        final CellPoint goal = new CellPoint(2, 0);
        final Optional<Router.Way> fresh = new Router(maps, VariantValues.BASE).way(hub.id(), start, end.id(), goal);
        final Router warm = new Router(maps, VariantValues.BASE);
        final List<Optional<Router.Way>> answers = new ArrayList<>();
        for (int ask = 0; ask < 4; ask++) {
            answers.add(warm.way(hub.id(), start, end.id(), goal));
        }
        assertThat(answers).as("the same question asked again of one router").containsOnly(fresh);
    }

    /**
     * On a street of houses with one door each, a way along the street and one into a house ask for the routes they
     * need and for none to the other houses, while a house with a second door stays a shortcut.
     */
    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    @DisplayName("a way asks for no route to a house that leads nowhere else")
    void asksForNoDeadEnds() {
        final int houses = 20;
        final int width = 3 * houses;
        final Map<String, CellPoint> spots = new LinkedHashMap<>();
        final List<GridMaps.Grid> grids = new ArrayList<>();
        for (int index = 0; index < houses; index++) {
            spots.put("door_" + index, new CellPoint(3 * index, 0));
        }
        final GridMaps.Grid street = new GridMaps.Grid(id(0x400), width, 1, Set.of(), Set.of(), spots);
        grids.add(street);
        final List<GridMaps.Door> doors = new ArrayList<>();
        for (int index = 0; index < houses; index++) {
            final GridMaps.Grid house = new GridMaps.Grid(id(0x401 + index), 3, 1, Set.of(), Set.of(),
                    Map.of("in", new CellPoint(0, 0), "stairs", new CellPoint(2, 0)));
            final GridMaps.Grid cellar = new GridMaps.Grid(id(0x441 + index), 3, 1, Set.of(), Set.of(),
                    Map.of("in", new CellPoint(0, 0)));
            grids.add(house);
            grids.add(cellar);
            doors.add(new GridMaps.Door(street.at("door_" + index), house.at("in"), true, Optional.empty()));
            doors.add(new GridMaps.Door(house.at("stairs"), cellar.at("in"), true, Optional.empty()));
        }
        final CellPoint start = new CellPoint(1, 0);
        final GridMaps plain = new GridMaps(grids, doors);

        final Optional<Router.Way> along = new Router(plain, VariantValues.BASE).way(street.id(), start, street.id(),
                new CellPoint(width - 1, 0));
        assertThat(along).map(Router.Way::cost).contains(width - 2.0);
        assertThat(plain.routeCount()).as("the way along the street").isEqualTo(1);

        final GridMaps home = new GridMaps(grids, doors);
        assertThat(new Router(home, VariantValues.BASE).way(street.id(), start, id(0x441 + 5), new CellPoint(2, 0)))
                .map(Router.Way::cost).contains(14.0 + 1.0 + 2.0 + 1.0 + 2.0);
        assertThat(home.routeCount()).as("the way into a cellar").isEqualTo(3);

        final List<GridMaps.Door> joined = new ArrayList<>(doors);
        joined.add(new GridMaps.Door(grids.get(1).at("stairs"), street.at("door_" + (houses - 1)), true,
                Optional.empty()));
        assertThat(new Router(new GridMaps(grids, joined), VariantValues.BASE).way(street.id(), start, street.id(),
                new CellPoint(width - 1, 0))).as("through the house with two doors").map(Router.Way::cost)
                .contains(1.0 + 1.0 + 2.0 + 1.0 + 2.0);
    }

    /**
     * Returns the cost of the shortest way between two places: a plain search over the ports of the maps, where
     * a step to a passage costs its route plus one and the last step is the route to the goal.
     *
     * @param maps   the maps
     * @param values the variant values
     * @param from   the start
     * @param to     the goal
     * @return the cost, or empty when the goal cannot be reached
     */
    @NotNull
    private static OptionalDouble shortest(@NotNull final GridMaps maps, @NotNull final VariantValues values,
                                           @NotNull final Location from, @NotNull final Location to) {
        record Node(String map, CellPoint cell, boolean goal) {
        }
        record Item(Node node, double cost) {
        }
        final PriorityQueue<Item> queue = new PriorityQueue<>(Comparator.comparingDouble(Item::cost));
        final Map<Node, Double> best = new HashMap<>();
        final Set<Node> done = new HashSet<>();
        queue.add(new Item(new Node(from.ref().map().id(), from.cell(), false), 0.0));
        while (!queue.isEmpty()) {
            final Item item = queue.poll();
            if (item.node().goal()) {
                return OptionalDouble.of(item.cost());
            }
            if (!done.add(item.node())) {
                continue;
            }
            final Node node = item.node();
            final List<Map.Entry<Node, Double>> steps = new ArrayList<>();
            if (node.map().equals(to.ref().map().id())) {
                maps.route(node.map(), node.cell(), to.cell(), Walker.PERSON, values)
                        .ifPresent(route -> steps.add(Map.entry(new Node(node.map(), to.cell(), true), route.cost())));
            }
            for (final Passage passage : maps.passages(node.map(), values)) {
                final Optional<Route> route = maps.route(node.map(), node.cell(), passage.entrance().cell(),
                        Walker.PERSON, values);
                route.ifPresent(found -> steps.add(Map.entry(new Node(passage.exit().ref().map().id(),
                        passage.exit().cell(), false), found.cost() + 1.0)));
            }
            for (final Map.Entry<Node, Double> step : steps) {
                final double cost = item.cost() + step.getValue();
                if (cost < best.getOrDefault(step.getKey(), Double.POSITIVE_INFINITY)) {
                    best.put(step.getKey(), cost);
                    queue.add(new Item(step.getKey(), cost));
                }
            }
        }
        return OptionalDouble.empty();
    }

    /**
     * Returns two or three random grids with walls, winter gates and four spots each.
     *
     * @param random the random source
     * @return the grids
     */
    @NotNull
    private static List<GridMaps.Grid> randomGrids(@NotNull final Random random) {
        final List<GridMaps.Grid> grids = new ArrayList<>();
        final int count = 2 + random.nextInt(2);
        for (int index = 0; index < count; index++) {
            final int width = 3 + random.nextInt(5);
            final int height = 3 + random.nextInt(5);
            final Set<CellPoint> walls = new HashSet<>();
            final Set<CellPoint> gates = new HashSet<>();
            for (int x = 0; x < width; x++) {
                for (int y = 0; y < height; y++) {
                    final int roll = random.nextInt(100);
                    if (roll < 15) {
                        walls.add(new CellPoint(x, y));
                    } else if (roll < 25) {
                        gates.add(new CellPoint(x, y));
                    }
                }
            }
            final Map<String, CellPoint> objects = new LinkedHashMap<>();
            for (int object = 0; object < 4; object++) {
                objects.put("spot_" + object, new CellPoint(random.nextInt(width), random.nextInt(height)));
            }
            grids.add(new GridMaps.Grid(id(0x200 + index), width, height, walls, gates, objects));
        }
        return grids;
    }

    /**
     * Returns up to eight random doors between the spots of the grids, some only in one season.
     *
     * @param random the random source
     * @param grids  the grids
     * @return the doors
     */
    @NotNull
    private static List<GridMaps.Door> randomDoors(@NotNull final Random random,
                                                   @NotNull final List<GridMaps.Grid> grids) {
        final List<GridMaps.Door> doors = new ArrayList<>();
        final int count = random.nextInt(9);
        for (int index = 0; index < count; index++) {
            final GridMaps.Grid from = grids.get(random.nextInt(grids.size()));
            final GridMaps.Grid to = grids.get(random.nextInt(grids.size()));
            final Optional<String> season = random.nextInt(3) == 0
                    ? Optional.of(SEASONS.get(random.nextInt(SEASONS.size()))) : Optional.empty();
            doors.add(new GridMaps.Door(from.at("spot_" + random.nextInt(4)), to.at("spot_" + random.nextInt(4)),
                    random.nextBoolean(), season));
        }
        return doors;
    }

    /**
     * Returns a random spot of a random grid.
     *
     * @param random the random source
     * @param maps   the maps the spot is looked up in
     * @param grids  the grids
     * @return the spot's location
     */
    @NotNull
    private static Location randomPlace(@NotNull final Random random, @NotNull final GridMaps maps,
                                        @NotNull final List<GridMaps.Grid> grids) {
        final LocationRef ref = grids.get(random.nextInt(grids.size())).at("spot_" + random.nextInt(4));
        return maps.location(ref).orElseThrow();
    }
}
