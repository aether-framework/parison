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

import de.splatgames.parison.map.api.Location;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.map.api.Passage;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.map.api.extension.ObjectKind;
import de.splatgames.parison.map.api.extension.PassageKind;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.schema.PropertySchema;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tilemap.VariantBinding;
import de.splatgames.parison.map.api.tilemap.VariantDimension;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.testing.Seeds;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The passages between maps, checked against a model over random projects: doors that lead both ways, one-way warps,
 * targets that are broken, on a map the person may not see or on a layer of another variant, and objects of no
 * passage kind.
 *
 * @author Erik Pförtner
 */
class PassagesPropertyTest {

    /**
     * The contributor of the object and passage kinds.
     */
    private static final ModuleId WORLD = ModuleId.of("acme.world");

    /**
     * Returns the seeds.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(4, 5L, 17L, 29L, 101L, 211L, 401L, 809L, 1_601L, 3_203L, 6_421L);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("every map answers exactly the model's passages, ways out first, with and without values")
    void answersTheModel(final long seed) {
        final Random random = new Random(seed);
        final Project project = Project.random(random);
        final MapsService service = project.service();
        for (final String map : project.visible.keySet()) {
            assertThat(describe(service.passages(map))).as("seed %d: the passages of %s", seed, map)
                    .isEqualTo(project.model(map, null));
            for (int round = 0; round < 3; round++) {
                final VariantValues values = random.nextBoolean() ? VariantValues.BASE
                        : VariantValues.BASE.with("season", random.nextBoolean() ? "summer" : "winter");
                final List<Passage> passages = service.passages(map, values);
                assertThat(describe(passages)).as("seed %d: the passages of %s under %s", seed, map, values)
                        .isEqualTo(project.model(map, values));
                for (final Passage passage : passages) {
                    assertThat(passage.entrance().ref().map().id()).isEqualTo(map);
                    assertThat(passage.back() ? passage.twoWay() : true).isTrue();
                }
            }
        }
        assertThat(service.passages("hidden")).as("seed %d: a map the person may not see", seed).isEmpty();
        assertThat(service.passages("nothing")).isEmpty();
    }

    @Test
    @DisplayName("a door leads there and back, a warp and a one-way door only onward, a winter-closed door is gone")
    void doorsAndWarps() {
        final Project project = new Project();
        final ObjectSet<MapObject> yard = new ObjectSet<>();
        yard.put(VariantRouteCompatibilityTest.id(1), point(1, "a", "Door", "door", 64, 64,
                Property.string("target", "hall#" + VariantRouteCompatibilityTest.id(10))));
        yard.put(VariantRouteCompatibilityTest.id(2), point(2, "b", "Warp", "warp", 96, 32,
                Property.string("leads", "hall#" + VariantRouteCompatibilityTest.id(11)),
                Property.of("back", "bool", "true")));
        yard.put(VariantRouteCompatibilityTest.id(4), point(4, "c", "Hatch", "door", 128, 32,
                Property.string("target", "hall#" + VariantRouteCompatibilityTest.id(11)),
                Property.of("back", "bool", "false")));
        final ObjectSet<MapObject> winter = new ObjectSet<>();
        winter.put(VariantRouteCompatibilityTest.id(3), point(3, "a", "Gate", "door", 0, 0,
                Property.string("target", "hall#" + VariantRouteCompatibilityTest.id(10))));
        project.add("yard", "Yard", List.of(objects("doors", 1, null), objects("summer", 2, "summer")),
                Map.of("doors", yard, "summer", winter));
        final ObjectSet<MapObject> hall = new ObjectSet<>();
        hall.put(VariantRouteCompatibilityTest.id(10), point(10, "a", "Inside", "", 32, 32));
        hall.put(VariantRouteCompatibilityTest.id(11), point(11, "b", "Landing", "", 32, 96));
        project.add("hall", "Hall", List.of(objects("spots", 1, null)), Map.of("spots", hall));
        final MapsService service = project.service();

        assertThat(service.passages("yard")).extracting(passage -> passage.entrance().name() + ">"
                + passage.exit().name() + (passage.back() ? " back" : "")).containsExactly("Door>Inside",
                "Warp>Landing", "Hatch>Landing", "Gate>Inside");
        assertThat(service.passages("yard")).extracting(Passage::twoWay).containsExactly(true, false, false, true);
        assertThat(service.passages("hall")).extracting(passage -> passage.entrance().name() + ">"
                + passage.exit().name() + (passage.back() ? " back" : "")).containsExactly("Inside>Door back",
                "Inside>Gate back");
        assertThat(service.passages("yard", VariantValues.BASE.with("season", "winter")))
                .extracting(passage -> passage.entrance().name()).containsExactly("Door", "Warp", "Hatch");
        assertThat(service.passages("hall", VariantValues.BASE)).extracting(passage -> passage.exit().name())
                .containsExactly("Door", "Gate");
        assertThat(service.passages("yard").getFirst().exit().cell()).isEqualTo(
                new de.splatgames.parison.map.api.geometry.CellPoint(1, 1));
    }

    @Test
    @DisplayName("a door that a two-way door leads to needs no target of its own, and a missing target is named by its "
            + "label")
    void doorLedBackToNeedsNoTarget() {
        final Project project = new Project();
        final ObjectSet<MapObject> yard = new ObjectSet<>();
        yard.put(VariantRouteCompatibilityTest.id(1), point(1, "a", "Front door", "door", 64, 64,
                Property.string("target", "hall#" + VariantRouteCompatibilityTest.id(10))));
        yard.put(VariantRouteCompatibilityTest.id(2), point(2, "b", "Hatch", "door", 96, 32,
                Property.string("target", "hall#" + VariantRouteCompatibilityTest.id(11)),
                Property.of("back", "bool", "false")));
        project.add("yard", "Yard", List.of(objects("doors", 1, null)), Map.of("doors", yard));
        final ObjectSet<MapObject> hall = new ObjectSet<>();
        hall.put(VariantRouteCompatibilityTest.id(10), point(10, "a", "Back door", "door", 32, 32));
        hall.put(VariantRouteCompatibilityTest.id(11), point(11, "b", "Trapdoor", "door", 32, 96));
        hall.put(VariantRouteCompatibilityTest.id(12), point(12, "c", "Lonely door", "door", 96, 96));
        project.add("hall", "Hall", List.of(objects("doors", 1, null)), Map.of("doors", hall));
        final MapsService service = project.service(PropertySchema.builder().location("target").required()
                .label(LocalizedText.of("Leads to", Map.of("de", "Führt zu", "ja", "行き先")))
                .bool("back").defaultValue(true).build());

        final List<MapProblem> problems = service.problems("hall").stream()
                .filter(problem -> problem.code().equals("schema-required")).toList();
        assertThat(problems).as("only the doors no way leads back to miss their target")
                .extracting(problem -> problem.object().orElseThrow())
                .containsExactlyInAnyOrder(VariantRouteCompatibilityTest.id(11), VariantRouteCompatibilityTest.id(12));
        for (final MapProblem problem : problems) {
            assertThat(problem.message().text()).startsWith("Leads to: ").doesNotContain("target");
            assertThat(problem.message().in("de")).startsWith("Führt zu: ");
            assertThat(problem.message().in("ja")).startsWith("行き先: ");
        }
        assertThat(service.problems("yard")).as("the doors that lead somewhere are fine")
                .noneMatch(problem -> problem.code().equals("schema-required"));
    }

    /**
     * Describes passages for comparison.
     *
     * @param passages the passages
     * @return one line each
     */
    @NotNull
    private static List<String> describe(@NotNull final List<Passage> passages) {
        return passages.stream().map(passage -> line(passage.kind(), passage.entrance(), passage.exit(),
                passage.twoWay(), passage.back())).toList();
    }

    /**
     * Describes one passage.
     *
     * @param kind     the kind
     * @param entrance the entrance
     * @param exit     the exit
     * @param twoWay   whether two-way
     * @param back     whether the way back
     * @return the line
     */
    @NotNull
    private static String line(@NotNull final String kind,
                               @NotNull final Location entrance,
                               @NotNull final Location exit,
                               final boolean twoWay,
                               final boolean back) {
        return kind + " " + entrance.ref().target() + "@" + entrance.layer() + entrance.cell() + " -> "
                + exit.ref().target() + "@" + exit.layer() + exit.cell() + (twoWay ? " two-way" : "")
                + (back ? " back" : "");
    }

    /**
     * Makes an object layer, bound to a season or not.
     *
     * @param id     the id
     * @param tmxId  the Tiled id
     * @param season the season it is bound to, or {@code null}
     * @return the layer
     */
    @NotNull
    private static Layer objects(@NotNull final String id, final int tmxId, @Nullable final String season) {
        return VariantRouteCompatibilityTest.layer(id, tmxId, LayerKind.OBJECTS, id, true,
                Optional.ofNullable(season).map(value -> new VariantBinding("season", value)), List.of());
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
    private static MapObject point(final int tmxId,
                                   @NotNull final String order,
                                   @NotNull final String name,
                                   @NotNull final String type,
                                   final double x,
                                   final double y,
                                   @NotNull final Property... properties) {
        return new MapObject(x, y, tmxId, order, name, type, ObjectShape.POINT, 0, 0, 0, 0, true, 1.0,
                Optional.empty(), List.of(), Optional.empty(), List.of(properties), Optional.empty());
    }

    /**
     * A project of maps and its model of passages.
     *
     * @author Erik Pförtner
     */
    private static final class Project {

        /**
         * The maps the person may see, by id.
         */
        @NotNull
        private final Map<String, TileMap> visible = new LinkedHashMap<>();

        /**
         * The names of the maps, by id.
         */
        @NotNull
        private final Map<String, String> names = new LinkedHashMap<>();

        /**
         * Generates a project.
         *
         * @param random the random source
         * @return the project
         */
        @NotNull
        static Project random(@NotNull final Random random) {
            final Project project = new Project();
            final int maps = 2 + random.nextInt(3);
            final List<String> ids = new ArrayList<>();
            for (int index = 0; index < maps; index++) {
                ids.add("m" + index);
            }
            final List<String> targets = new ArrayList<>();
            for (int index = 0; index < maps; index++) {
                for (int spot = 0; spot < 3; spot++) {
                    targets.add(ids.get(index) + "#" + VariantRouteCompatibilityTest.id(index * 100 + spot));
                }
            }
            targets.add("hidden#" + VariantRouteCompatibilityTest.id(999));
            targets.add("m0#" + VariantRouteCompatibilityTest.id(998));
            targets.add("nowhere#" + VariantRouteCompatibilityTest.id(1));
            targets.add("not a location");
            for (int index = 0; index < maps; index++) {
                final ObjectSet<MapObject> spots = new ObjectSet<>();
                final ObjectSet<MapObject> doors = new ObjectSet<>();
                for (int spot = 0; spot < 3; spot++) {
                    spots.put(VariantRouteCompatibilityTest.id(index * 100 + spot), point(index * 100 + spot + 1,
                            String.valueOf((char) ('a' + random.nextInt(26))), random.nextBoolean() ? "" : "Spot",
                            "", random.nextInt(320), random.nextInt(320)));
                }
                for (int door = 0; door < 1 + random.nextInt(5); door++) {
                    final String type = List.of("door", "warp", "crate").get(random.nextInt(3));
                    final String property = type.equals("warp") ? "leads" : "target";
                    final String target = targets.get(random.nextInt(targets.size()));
                    final List<Property> properties = new ArrayList<>(random.nextInt(6) == 0 ? List.of()
                            : List.of(Property.string(random.nextInt(8) == 0 ? "other" : property, target)));
                    if (random.nextInt(3) == 0) {
                        properties.add(Property.of("back", "bool",
                                List.of("true", "false", "false", "yes").get(random.nextInt(4))));
                    }
                    doors.put(VariantRouteCompatibilityTest.id(index * 100 + 50 + door), point(index * 100 + 51
                            + door, String.valueOf((char) ('a' + random.nextInt(26))), "", type,
                            random.nextInt(320), random.nextInt(320), properties.toArray(Property[]::new)));
                }
                final String spotSeason = seasonOrNone(random);
                final String doorSeason = seasonOrNone(random);
                project.add(ids.get(index), "Map " + (char) ('z' - random.nextInt(26)) + index, List.of(
                        objects("spots", 1, spotSeason), objects("doors", 2, doorSeason)), Map.of("spots", spots,
                        "doors", doors));
            }
            return project;
        }

        /**
         * Returns a random season binding or none.
         *
         * @param random the random source
         * @return the season, or {@code null}
         */
        @Nullable
        private static String seasonOrNone(@NotNull final Random random) {
            return switch (random.nextInt(4)) {
                case 0 -> "summer";
                case 1 -> "winter";
                default -> null;
            };
        }

        /**
         * Adds a visible map.
         *
         * @param id      the id
         * @param name    the name
         * @param layers  the layers
         * @param objects the objects by layer
         */
        void add(@NotNull final String id,
                 @NotNull final String name,
                 @NotNull final List<Layer> layers,
                 @NotNull final Map<String, ObjectSet<MapObject>> objects) {
            this.visible.put(id, new TileMap(VariantRouteCompatibilityTest.head(10, 10, layers, List.of(
                    new VariantDimension("season", "Season", List.of("summer", "winter"), "summer"))),
                    new TreeMap<>(), new TreeMap<>(objects), new TreeMap<>()));
            this.names.put(id, name);
        }

        /**
         * Makes the service over the visible maps with the kinds.
         *
         * @return the service
         */
        @NotNull
        MapsService service() {
            return this.service(PropertySchema.EMPTY);
        }

        /**
         * Makes the service over the visible maps with the kinds, the doors checked against a schema.
         *
         * @param doors the schema of the doors' properties
         * @return the service
         */
        @NotNull
        MapsService service(@NotNull final PropertySchema doors) {
            final List<ProjectDocument<TileMap>> documents = new ArrayList<>();
            this.visible.forEach((id, map) -> documents.add(new ProjectDocument<>(MapApi.MAP, id, this.names.get(id),
                    map)));
            final List<Contributed<?>> contributions = List.of(
                    Contributed.of(MapApi.OBJECT_KINDS, WORLD, ObjectKind.builder("door").tmxType("door")
                            .shapes(ObjectShape.POINT).schema(doors).build()),
                    Contributed.of(MapApi.OBJECT_KINDS, WORLD, ObjectKind.builder("warp").tmxType("warp")
                            .shapes(ObjectShape.POINT).build()),
                    Contributed.of(MapApi.PASSAGES, WORLD, new PassageKind("acme.world:door", "target", true)
                            .withTwoWayProperty("back")),
                    Contributed.of(MapApi.PASSAGES, WORLD, new PassageKind("acme.world:warp", "leads", false)));
            return new MapsService(ServiceCall.of("p1", new ServiceCaller("person-1", ModuleId.of("acme.npc")),
                    ProjectDocuments.of(documents), Extensions.from(contributions)));
        }

        /**
         * Returns the model's passages of a map.
         *
         * @param map    the map's id
         * @param values the values, or {@code null} for every layer
         * @return one line each, as {@link #describe(List)} writes them: the ways out in layer and draw order, then
         *         the ways back by their entrance's place, those of one entrance by map name, id and draw order
         */
        @NotNull
        List<String> model(@NotNull final String map, @Nullable final VariantValues values) {
            final List<String> outs = new ArrayList<>();
            for (final Placed door : this.doors(map)) {
                final Optional<Placed> target = this.target(door);
                if (target.isPresent() && this.kept(door, values) && this.kept(target.get(), values)) {
                    outs.add(line(door.kind(), door.location(), target.get().location(), door.twoWay(), false));
                }
            }
            final List<Placed> here = this.placedOn(map);
            final List<Map.Entry<Integer, String>> backs = new ArrayList<>();
            final List<String> sorted = new ArrayList<>(this.visible.keySet());
            sorted.sort(Comparator.comparing((String id) -> this.names.get(id)).thenComparing(id -> id));
            for (final String other : sorted) {
                for (final Placed door : this.doors(other)) {
                    final Optional<Placed> target = this.target(door);
                    if (door.twoWay() && target.isPresent() && target.get().map().equals(map)
                            && this.kept(door, values) && this.kept(target.get(), values)) {
                        backs.add(Map.entry(here.indexOf(target.get()), line(door.kind(), target.get().location(),
                                door.location(), true, true)));
                    }
                }
            }
            backs.sort(Map.Entry.comparingByKey());
            backs.forEach(back -> outs.add(back.getValue()));
            return outs;
        }

        /**
         * Lists the passage objects of a map in layer and draw order.
         *
         * @param map the map's id
         * @return the objects
         */
        @NotNull
        private List<Placed> doors(@NotNull final String map) {
            final List<Placed> doors = new ArrayList<>();
            for (final Placed placed : this.placedOn(map)) {
                final String type = placed.object().type();
                if (type.equals("door") || type.equals("warp")) {
                    doors.add(placed);
                }
            }
            return doors;
        }

        /**
         * Lists every object of a map in layer and draw order.
         *
         * @param map the map's id
         * @return the objects
         */
        @NotNull
        private List<Placed> placedOn(@NotNull final String map) {
            final TileMap tiles = this.visible.get(map);
            final List<Placed> placed = new ArrayList<>();
            for (final Layer layer : tiles.head().allLayers()) {
                final List<Map.Entry<String, MapObject>> entries = new ArrayList<>(tiles.objectsOf(layer.id())
                        .map(set -> set.objects().entrySet()).orElse(java.util.Set.of()));
                entries.sort(Comparator.comparing((Map.Entry<String, MapObject> entry) -> entry.getValue().order())
                        .thenComparing(Map.Entry::getKey));
                for (final Map.Entry<String, MapObject> entry : entries) {
                    placed.add(new Placed(map, this.names.get(map), layer, entry.getKey(), entry.getValue()));
                }
            }
            return placed;
        }

        /**
         * Resolves a passage object's target.
         *
         * @param door the passage object
         * @return the target, or empty if broken or not visible
         */
        @NotNull
        private Optional<Placed> target(@NotNull final Placed door) {
            final String property = door.object().type().equals("warp") ? "leads" : "target";
            final Optional<LocationRef> ref = door.object().properties().stream()
                    .filter(candidate -> candidate.name().equals(property)).findFirst()
                    .flatMap(found -> LocationRef.parse(found.value()));
            if (ref.isEmpty() || !this.visible.containsKey(ref.get().map().id())) {
                return Optional.empty();
            }
            return this.placedOn(ref.get().map().id()).stream()
                    .filter(placed -> placed.id().equals(ref.get().object())).findFirst();
        }

        /**
         * Tells whether values keep an object's layer.
         *
         * @param placed the object
         * @param values the values, or {@code null} for every layer
         * @return {@code true} if kept
         */
        private boolean kept(@NotNull final Placed placed, @Nullable final VariantValues values) {
            if (values == null || placed.layer().variant().isEmpty()) {
                return true;
            }
            final String chosen = values.value("season").filter(value -> value.equals("summer")
                    || value.equals("winter")).orElse("summer");
            return placed.layer().variant().get().value().equals(chosen);
        }
    }

    /**
     * An object where it lies.
     *
     * @param map     the map's id
     * @param mapName the map's name
     * @param layer   the layer
     * @param id      the object's id
     * @param object  the object
     * @author Erik Pförtner
     */
    private record Placed(@NotNull String map,
                          @NotNull String mapName,
                          @NotNull Layer layer,
                          @NotNull String id,
                          @NotNull MapObject object) {

        /**
         * Returns the passage kind's id.
         *
         * @return the id
         */
        @NotNull
        String kind() {
            return "acme.world:" + this.object.type();
        }

        /**
         * Tells whether the object leads back: a door unless its {@code back} property says {@code false}, a warp
         * never, whatever it says.
         *
         * @return {@code true} if it leads back
         */
        boolean twoWay() {
            return this.object.type().equals("door") && this.object.properties().stream()
                    .noneMatch(property -> property.name().equals("back") && property.value().equals("false"));
        }

        /**
         * Returns the object as a location, its cell for 32 pixel tiles.
         *
         * @return the location
         */
        @NotNull
        Location location() {
            return new Location(LocationRef.of(this.map, this.id), this.mapName, this.layer.id(), this.object,
                    Optional.of(this.kind()).filter(kind -> !this.object.type().isEmpty()
                            && !this.object.type().equals("crate")),
                    new de.splatgames.parison.map.api.geometry.CellPoint((int) Math.floor(this.object.x() / 32),
                            (int) Math.floor(this.object.y() / 32)));
        }
    }
}
