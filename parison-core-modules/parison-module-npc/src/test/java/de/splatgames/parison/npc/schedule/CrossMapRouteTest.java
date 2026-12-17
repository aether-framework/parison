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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.service.MapsService;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.extension.IntegrationOutcome;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.npc.api.schedule.day.Stretch;
import de.splatgames.parison.world.WorldModule;
import de.splatgames.parison.world.map.WorldOnMaps;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Tests that a character's way crosses maps through the World module's passages, over the real Map service: the
 * passage kind the World contributes is what makes the maps answer passages at all, and a passage's own "leads back"
 * switch decides whether the way back exists.
 *
 * @author Erik Pförtner
 */
final class CrossMapRouteTest {

    /**
     * The yard's document id.
     */
    @NotNull
    private static final String YARD = "019a0000-0000-7000-8000-00000000a001";

    /**
     * The house's document id.
     */
    @NotNull
    private static final String HOUSE = "019a0000-0000-7000-8000-00000000a002";

    /**
     * The door's object id.
     */
    @NotNull
    private static final String DOOR = "019a0000-0000-7000-8000-00000000b001";

    /**
     * The id of the spot inside the house the door leads to.
     */
    @NotNull
    private static final String INSIDE = "019a0000-0000-7000-8000-00000000b002";

    /**
     * The size of a grid cell in pixels.
     */
    private static final int TILE = 16;

    /**
     * Returns the seeds.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(10, LongStream.range(1, 101).toArray());
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a way from the yard into the house goes through the door, and back only if the door leads back")
    void crossesThroughThePassage(final long seed) {
        final Random random = new Random(seed);
        final Project project = Project.random(random);
        final Router router = new Router(project.service(contributionsOfWorld()), VariantValues.BASE);
        final CellPoint start = project.freeCell(random, project.yardWidth, project.yardHeight);
        final CellPoint goal = project.freeCell(random, project.houseWidth, project.houseHeight);

        final Optional<Router.Way> in = router.way(YARD, start, HOUSE, goal);

        assertThat(in).as("seed %d: a way into the house", seed).isPresent();
        final List<Stretch> stretches = in.get().stretches();
        assertThat(stretches).extracting(stretch -> stretch.map().id()).as("seed %d", seed)
                .containsExactly(YARD, HOUSE);
        assertThat(stretches.getFirst().cells().getFirst()).isEqualTo(start);
        assertThat(stretches.getFirst().cells().getLast()).isEqualTo(project.door);
        assertThat(stretches.getLast().cells().getFirst()).isEqualTo(project.inside);
        assertThat(stretches.getLast().cells().getLast()).isEqualTo(goal);
        assertThat(in.get().cost()).as("seed %d: both walks plus one step through the door", seed)
                .isCloseTo(octile(start, project.door) + 1 + octile(project.inside, goal), within(1e-9));

        final Optional<Router.Way> out = new Router(project.service(contributionsOfWorld()), VariantValues.BASE)
                .way(HOUSE, goal, YARD, start);
        assertThat(out.isPresent()).as("seed %d: a way back out, the door leads back: %s, the other end is a passage"
                        + " without a target: %s", seed, project.leadsBack, project.insideIsPassage)
                .isEqualTo(project.leadsBack);
        out.ifPresent(way -> assertThat(way.stretches()).extracting(stretch -> stretch.map().id())
                .containsExactly(HOUSE, YARD));
    }

    @Test
    @DisplayName("without the World module's passage kind the maps answer no passages and no way crosses them")
    void noWayWithoutThePassageKind() {
        final Project project = Project.random(new Random(7));
        final Router router = new Router(project.service(List.of()), VariantValues.BASE);

        assertThat(router.way(YARD, new CellPoint(0, 0), HOUSE, new CellPoint(0, 0))).isEmpty();
    }

    /**
     * Runs the World module's integration with the maps, as the server does, and returns what it contributes.
     *
     * @return the accepted contributions
     */
    @NotNull
    private static List<Contributed<?>> contributionsOfWorld() {
        final IntegrationOutcome outcome = ModuleTester.of(WorldModule.class).integrate(new ModulePresence(MapApi.ID,
                SemanticVersion.parse("0.1.0"), "Maps", List.of(MapApi.OBJECT_KINDS, MapApi.PASSAGES)));
        assertThat(outcome.failure()).isEmpty();
        return List.copyOf(outcome.contributions());
    }

    /**
     * Measures the shortest walk between two cells on an open grid for a person, who may step diagonally.
     *
     * @param from one cell
     * @param to   the other
     * @return the cost: straight steps count one, diagonal steps the square root of two
     */
    private static double octile(@NotNull final CellPoint from, @NotNull final CellPoint to) {
        final int dx = Math.abs(from.x() - to.x());
        final int dy = Math.abs(from.y() - to.y());
        return Math.max(dx, dy) - Math.min(dx, dy) + Math.min(dx, dy) * Math.sqrt(2.0);
    }

    /**
     * Two open maps, a yard with a door and a house with the spot the door leads to.
     *
     * @author Erik Pförtner
     */
    private static final class Project {

        /**
         * The yard's columns.
         */
        private int yardWidth;

        /**
         * The yard's rows.
         */
        private int yardHeight;

        /**
         * The house's columns.
         */
        private int houseWidth;

        /**
         * The house's rows.
         */
        private int houseHeight;

        /**
         * The door's cell in the yard.
         */
        @NotNull
        private CellPoint door = new CellPoint(0, 0);

        /**
         * The cell inside the house the door leads to.
         */
        @NotNull
        private CellPoint inside = new CellPoint(0, 0);

        /**
         * Whether the door leads back.
         */
        private boolean leadsBack;

        /**
         * Whether the place the door leads to is a passage of its own that nobody gave a target, as a person leaves
         * the other end of a door that leads back.
         */
        private boolean insideIsPassage;

        /**
         * The door's own properties.
         */
        @NotNull
        private final List<Property> doorProperties = new ArrayList<>();

        /**
         * Generates the two maps.
         *
         * @param random the random source
         * @return the project
         */
        @NotNull
        static Project random(@NotNull final Random random) {
            final Project project = new Project();
            project.yardWidth = 3 + random.nextInt(10);
            project.yardHeight = 3 + random.nextInt(10);
            project.houseWidth = 3 + random.nextInt(10);
            project.houseHeight = 3 + random.nextInt(10);
            project.door = project.freeCell(random, project.yardWidth, project.yardHeight);
            project.inside = project.freeCell(random, project.houseWidth, project.houseHeight);
            project.doorProperties.add(Property.string(WorldOnMaps.TARGET, HOUSE + "#" + INSIDE));
            project.insideIsPassage = random.nextBoolean();
            switch (random.nextInt(3)) {
                case 0 -> project.leadsBack = true;
                case 1 -> {
                    project.leadsBack = true;
                    project.doorProperties.add(Property.of(WorldOnMaps.TWO_WAY, "bool", "true"));
                }
                default -> {
                    project.leadsBack = false;
                    project.doorProperties.add(Property.of(WorldOnMaps.TWO_WAY, "bool", "false"));
                }
            }
            return project;
        }

        /**
         * Picks a cell of a map.
         *
         * @param random the random source
         * @param width  the columns
         * @param height the rows
         * @return the cell
         */
        @NotNull
        CellPoint freeCell(@NotNull final Random random, final int width, final int height) {
            return new CellPoint(random.nextInt(width), random.nextInt(height));
        }

        /**
         * Makes the Map service over both maps with contributions.
         *
         * @param contributions the contributions the maps know
         * @return the service
         */
        @NotNull
        MapsService service(@NotNull final List<Contributed<?>> contributions) {
            final ObjectSet<MapObject> yard = new ObjectSet<>();
            yard.put(DOOR, point(1, "Door", WorldOnMaps.PASSAGE, this.door, this.doorProperties));
            final ObjectSet<MapObject> house = new ObjectSet<>();
            house.put(INSIDE, point(2, "Inside", this.insideIsPassage ? WorldOnMaps.PASSAGE : "", this.inside,
                    List.of()));
            final List<ProjectDocument<TileMap>> documents = List.of(
                    new ProjectDocument<>(MapApi.MAP, YARD, "Yard", map(this.yardWidth, this.yardHeight, yard)),
                    new ProjectDocument<>(MapApi.MAP, HOUSE, "House", map(this.houseWidth, this.houseHeight, house)));
            return new MapsService(ServiceCall.of("p1", new ServiceCaller("person-1", ModuleId.of("core.npc")),
                    ProjectDocuments.of(documents), Extensions.from(contributions)));
        }

        /**
         * Makes an open map with one object layer.
         *
         * @param width   the columns
         * @param height  the rows
         * @param objects the layer's objects
         * @return the map
         */
        @NotNull
        private static TileMap map(final int width, final int height, @NotNull final ObjectSet<MapObject> objects) {
            final MapHead head = new MapHead(Optional.of("1.10"), Optional.empty(), "", "orthogonal",
                    Optional.of("right-down"), -1, width, height, TILE, TILE, 0, Optional.empty(), Optional.empty(),
                    0.0, 0.0, Optional.empty(), false, 1, 3, List.of(), Optional.empty(), List.of(),
                    List.of(Layer.of("places", 1, LayerKind.OBJECTS, "Places")), List.of(), Optional.empty(),
                    FileForm.XML);
            final TreeMap<String, ObjectSet<MapObject>> layers = new TreeMap<>();
            layers.put("places", objects);
            return new TileMap(head, new TreeMap<>(), layers, new TreeMap<>());
        }

        /**
         * Makes a point object in the middle of a cell.
         *
         * @param tmxId      the Tiled id
         * @param name       the name
         * @param type       the class
         * @param cell       the cell
         * @param properties the properties
         * @return the object
         */
        @NotNull
        private static MapObject point(final int tmxId,
                                       @NotNull final String name,
                                       @NotNull final String type,
                                       @NotNull final CellPoint cell,
                                       @NotNull final List<Property> properties) {
            return new MapObject(cell.x() * TILE + TILE / 2.0, cell.y() * TILE + TILE / 2.0, tmxId, "a", name, type,
                    ObjectShape.POINT, 0, 0, 0, 0, true, 1.0, Optional.empty(), List.of(), Optional.empty(),
                    List.copyOf(properties), Optional.empty());
        }
    }
}
