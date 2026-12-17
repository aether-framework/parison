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

package de.splatgames.parison.cutscene.replay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.replay.fold.Ground;
import de.splatgames.parison.cutscene.replay.fold.TooLargeException;
import de.splatgames.parison.cutscene.replay.time.MapGround;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.Route;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.map.api.Walker;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.Point;
import de.splatgames.parison.map.service.MapsService;
import de.splatgames.parison.module.api.testing.Seeds;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.stream.LongStream;
import org.assertj.core.data.Offset;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Holds the ways of a scene against the ways the Maps module finds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MapGroundTest {

    /**
     * The columns and rows of the maps.
     */
    private static final int SIZE = 14;

    /**
     * Returns the seeds of the random maps.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(3, 5L, 17L, 29L, 71L, 113L, 197L, 331L, 613L);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a way is open exactly where the map has a route, and else ends at the nearest cell that has one")
    void sameAsTheMap(final long seed) {
        final Random random = new Random(seed);
        int blocked = 0;
        for (int number = 0; number < 20; number++) {
            final List<MapObject> walls = new ArrayList<>();
            for (int wall = 1; wall <= 26; wall++) {
                final boolean flat = random.nextBoolean();
                walls.add(RealMaps.wall(wall, random.nextInt(SIZE), random.nextInt(SIZE),
                        flat ? 1 + random.nextInt(6) : 1, flat ? 1 : 1 + random.nextInt(6)));
            }
            final MapsService maps = RealMaps.maps("orthogonal", SIZE, SIZE, walls);
            final CellPoint from = new CellPoint(random.nextInt(SIZE), random.nextInt(SIZE));
            final CellPoint to = new CellPoint(random.nextInt(SIZE), random.nextInt(SIZE));
            final Ground ground = new MapGround(maps);
            final Ground.Way way = ground.way(ground.position(spot(from)).orElseThrow(),
                    ground.position(spot(to)).orElseThrow(), VariantValues.BASE);

            final Optional<Route> route = route(maps, from, to);
            assertThat(way.open()).as("from %s to %s", from, to).isEqualTo(route.isPresent());
            if (route.isPresent()) {
                assertThat(way.length()).isCloseTo(route.get().cost() * Stage.CELL,
                        Offset.offset(0.001));
            } else {
                blocked++;
                assertThat(way.blocked().map(point -> Math.hypot(point.x() / Stage.CELL - 0.5 - to.x(),
                        point.y() / Stage.CELL - 0.5 - to.y()))).isEqualTo(nearest(maps, from, to));
            }
        }
        assertThat(blocked).isBetween(2, 18);
    }

    /**
     * Returns the route the Maps module finds.
     *
     * @param maps the maps
     * @param from the start
     * @param to   the goal
     * @return the route, or empty
     */
    @NotNull
    private static Optional<Route> route(@NotNull final MapsService maps, @NotNull final CellPoint from,
                                         @NotNull final CellPoint to) {
        return maps.route(Stage.VILLAGE.id(), from, to, Walker.PERSON, VariantValues.BASE);
    }

    /**
     * Asks the Maps module for a route to every cell.
     *
     * @param maps the maps
     * @param from the start
     * @param to   the goal
     * @return how far the cell nearest to the goal is from it, of those a route leads to
     */
    @NotNull
    private static Optional<Double> nearest(@NotNull final MapsService maps, @NotNull final CellPoint from,
                                            @NotNull final CellPoint to) {
        Optional<Double> best = Optional.empty();
        for (int cell = 0; cell < SIZE * SIZE; cell++) {
            final CellPoint at = new CellPoint(cell % SIZE, cell / SIZE);
            final double distance = Math.hypot(at.x() - to.x(), at.y() - to.y());
            if ((best.isEmpty() || distance < best.get()) && route(maps, from, at).isPresent()) {
                best = Optional.of(distance);
            }
        }
        return best;
    }

    /**
     * Returns the place of a cell.
     *
     * @param cell the cell
     * @return the place
     */
    @NotNull
    private static Spot spot(@NotNull final CellPoint cell) {
        return Stage.cell(cell.x(), cell.y());
    }

    @Test
    @DisplayName("a map the project does not have, or the person may not see, has no place and no way")
    void hiddenMap() {
        final Ground ground = RealMaps.village("orthogonal", SIZE, SIZE, List.of());

        assertThat(ground.knows(Stage.CAVE)).isFalse();
        assertThat(ground.position(Spot.cell(Stage.CAVE, 1, 1))).isEmpty();
        assertThat(ground.isFree(Stage.CAVE, 1, 1, VariantValues.BASE)).isFalse();
    }

    @Test
    @DisplayName("a map whose cells are staggered has no place, because nobody here knows where they lie")
    void staggeredMap() {
        assertThat(RealMaps.village("staggered", SIZE, SIZE, List.of()).position(Stage.cell(1, 1))).isEmpty();
    }

    @Test
    @DisplayName("walks without a way on a map too large to know whole cost a few searches and not one each")
    void fewSearchesOnALargeMap() {
        final List<MapObject> walls = List.of(RealMaps.wall(1, 7, 0, 1, SIZE));
        final int[] searches = {0};
        final Ground ground = new MapGround(tooLarge(RealMaps.maps("orthogonal", SIZE, SIZE, walls), searches));
        int open = 0;
        int given = 0;
        for (int cell = 0; cell < 6 * SIZE; cell++) {
            final Ground.Way through = way(ground, new CellPoint(cell % 6, cell / 6), new CellPoint(12, cell % SIZE));
            assertThat(through.open()).isFalse();
            given += through.searched() ? 0 : 1;
            open += way(ground, new CellPoint(cell % 6, cell / 6), new CellPoint(1, 1)).open() ? 1 : 0;
        }

        assertThat(open).as("ways that are there").isGreaterThan(0);
        assertThat(given).as("ways nobody looked for any more").isGreaterThan(0);
        assertThat(searches[0]).as("searches that found nothing").isBetween(1, 4);
    }

    /**
     * Returns a way between two cells.
     *
     * @param ground the maps
     * @param from   the start
     * @param to     the goal
     * @return the way
     */
    @NotNull
    private static Ground.Way way(@NotNull final Ground ground, @NotNull final CellPoint from,
                                  @NotNull final CellPoint to) {
        return ground.way(ground.position(spot(from)).orElseThrow(), ground.position(spot(to)).orElseThrow(),
                VariantValues.BASE);
    }

    /**
     * Returns maps that never say where one can walk on a whole map, and count the searches that find nothing.
     *
     * @param maps     the maps
     * @param searches where they are counted
     * @return the maps
     */
    @NotNull
    private static Maps tooLarge(@NotNull final MapsService maps, @NotNull final int[] searches) {
        return (Maps) Proxy.newProxyInstance(Maps.class.getClassLoader(), new Class<?>[]{Maps.class},
                (proxy, method, arguments) -> {
                    if (method.getName().equals("walkability")) {
                        return Optional.empty();
                    }
                    final Object answer = method.invoke(maps, arguments);
                    if (method.getName().equals("route") && ((Optional<?>) answer).isEmpty()) {
                        searches[0]++;
                    }
                    return answer;
                });
    }

    @Test
    @DisplayName("32 looks of a map are told apart, and one more is refused")
    void tooManyLooks() {
        final Ground ground = RealMaps.village("orthogonal", SIZE, SIZE, List.of());
        for (int look = 0; look < 32; look++) {
            assertThat(ground.isFree(Stage.VILLAGE, 1, 1, VariantValues.of(Map.of("season", "s" + look)))).isTrue();
        }
        assertThat(ground.isFree(Stage.VILLAGE, 1, 1, VariantValues.of(Map.of("season", "s3")))).isTrue();
        assertThatThrownBy(() -> ground.isFree(Stage.VILLAGE, 1, 1, VariantValues.of(Map.of("season", "s32"))))
                .isInstanceOf(TooLargeException.class).hasMessageContaining("32");
    }

    @Test
    @DisplayName("the nearest cell is found for a goal as far away as a number goes")
    void nearestToAGoalFarAway() {
        final Ground ground = RealMaps.village("orthogonal", SIZE, SIZE, List.of());

        assertThat(way(ground, new CellPoint(3, 3), new CellPoint(Integer.MAX_VALUE, Integer.MIN_VALUE)).blocked())
                .contains(new Point(13.5 * Stage.CELL, 0.5 * Stage.CELL));
        assertThat(way(ground, new CellPoint(3, 3), new CellPoint(Integer.MIN_VALUE, Integer.MAX_VALUE)).blocked())
                .contains(new Point(0.5 * Stage.CELL, 13.5 * Stage.CELL));
    }
}
