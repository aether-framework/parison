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

import de.splatgames.parison.map.api.Location;
import de.splatgames.parison.map.api.LocationQuery;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.map.api.MapRegion;
import de.splatgames.parison.map.api.MapSummary;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.Passage;
import de.splatgames.parison.map.api.Route;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.map.api.Walkability;
import de.splatgames.parison.map.api.Walker;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.geometry.CellRect;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;

/**
 * Maps for schedule tests: rectangular grids with walls, gates that close in one season, named objects and doors
 * between maps that may exist in one season only. Routes are breadth-first searches with a cost of one per step.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GridMaps implements Maps {

    /**
     * The variant dimension the seasons are bound to.
     */
    static final String SEASON = "season";

    /**
     * The season in which gates are closed.
     */
    static final String WINTER = "winter";

    /**
     * The grids by map id, in insertion order.
     */
    private final Map<String, Grid> grids;

    /**
     * The doors, in insertion order.
     */
    private final List<Door> doors;

    /**
     * How many routes have been asked for.
     */
    private final AtomicInteger routes = new AtomicInteger();

    /**
     * Creates the maps.
     *
     * @param grids the grids
     * @param doors the doors
     */
    GridMaps(@NotNull final List<Grid> grids, @NotNull final List<Door> doors) {
        final Map<String, Grid> byId = new LinkedHashMap<>();
        for (final Grid grid : grids) {
            byId.put(grid.id(), grid);
        }
        this.grids = Collections.unmodifiableMap(byId);
        this.doors = List.copyOf(doors);
    }

    /**
     * Returns the grids by map id.
     *
     * @return the grids
     */
    @NotNull
    Map<String, Grid> grids() {
        return this.grids;
    }

    /**
     * Returns the doors.
     *
     * @return the doors
     */
    @NotNull
    List<Door> doors() {
        return this.doors;
    }

    /**
     * Returns how many routes have been asked for so far.
     *
     * @return the count
     */
    int routeCount() {
        return this.routes.get();
    }

    /**
     * Tells whether a cell can be walked on under variant values.
     *
     * @param map    the map id
     * @param cell   the cell
     * @param values the variant values
     * @return whether the cell lies on the grid and is neither a wall nor a closed gate
     */
    boolean open(@NotNull final String map, @NotNull final CellPoint cell, @NotNull final VariantValues values) {
        final Grid grid = this.grids.get(map);
        if (grid == null || cell.x() < 0 || cell.y() < 0 || cell.x() >= grid.width() || cell.y() >= grid.height()) {
            return false;
        }
        if (grid.walls().contains(cell)) {
            return false;
        }
        return !(winter(values) && grid.gates().contains(cell));
    }

    /**
     * Tells whether variant values choose winter.
     *
     * @param values the values
     * @return whether the season is winter
     */
    static boolean winter(@NotNull final VariantValues values) {
        return WINTER.equals(values.values().get(SEASON));
    }

    /**
     * Tells whether a door exists under variant values.
     *
     * @param door   the door
     * @param values the values
     * @return whether it has no season or the values choose its season
     */
    static boolean exists(@NotNull final Door door, @NotNull final VariantValues values) {
        return door.season().isEmpty() || door.season().get().equals(values.values().get(SEASON));
    }

    /**
     * Answers maps for the test fake.
     *
     * @return the answer
     */
    @NotNull
    @Override
    public List<MapSummary> maps() {
        return List.of();
    }

    /**
     * Returns the summary of a grid.
     *
     * @param id the id
     * @return the summary, or empty if there is no such grid
     */
    @NotNull
    @Override
    public Optional<MapSummary> map(@NotNull final String id) {
        return Optional.ofNullable(this.grids.get(id)).map(grid -> new MapSummary(id, "map " + id, "orthogonal",
                grid.width(), grid.height(), 16, 16, false, List.of()));
    }

    /**
     * Answers locations for the test fake.
     *
     * @param query the query
     * @return the answer
     */
    @NotNull
    @Override
    public List<Location> locations(@NotNull final LocationQuery query) {
        return List.of();
    }

    /**
     * Answers location for the test fake; an object keyed {@code plain_} is no location.
     *
     * @param ref the ref
     * @return the answer
     */
    @NotNull
    @Override
    public Optional<Location> location(@NotNull final LocationRef ref) {
        return ref.object().startsWith("plain_") ? Optional.empty() : this.object(ref);
    }

    /**
     * Answers object for the test fake.
     *
     * @param ref the ref
     * @return the answer
     */
    @NotNull
    @Override
    public Optional<Location> object(@NotNull final LocationRef ref) {
        final Grid grid = this.grids.get(ref.map().id());
        if (grid == null || !grid.objects().containsKey(ref.object())) {
            return Optional.empty();
        }
        final CellPoint cell = grid.objects().get(ref.object());
        // An object keyed like a building, such as bld_house_2, carries its key as its name, as a Tiled map would.
        final String name = ref.object().startsWith("bld_") ? ref.object() : "";
        return Optional.of(new Location(ref, "map " + grid.id(), "objects",
                new MapObject(cell.x() * 16.0, cell.y() * 16.0, 1, "a0", name, "", ObjectShape.RECTANGLE, 16.0, 16.0,
                        0.0, 0L, true, 1.0, Optional.empty(), List.of(), Optional.empty(), List.of(),
                        Optional.empty()), Optional.empty(), cell));
    }

    /**
     * Answers region for the test fake.
     *
     * @param map the map
     * @param area the area
     * @return the answer
     */
    @NotNull
    @Override
    public Optional<MapRegion> region(@NotNull final String map, @NotNull final CellRect area) {
        return Optional.empty();
    }

    /**
     * Answers cell for the test fake.
     *
     * @param map the map
     * @param layer the layer
     * @param x the x
     * @param y the y
     * @return the answer
     */
    @NotNull
    @Override
    public OptionalLong cell(@NotNull final String map, @NotNull final String layer, final int x, final int y) {
        return OptionalLong.empty();
    }

    /**
     * Answers walkability for the test fake.
     *
     * @param map the map
     * @param area the area
     * @param walker the walker
     * @return the answer
     */
    @NotNull
    @Override
    public Optional<Walkability> walkability(@NotNull final String map, @NotNull final CellRect area,
                                             @NotNull final Walker walker) {
        return Optional.empty();
    }

    /**
     * Answers walkability for the test fake.
     *
     * @param map the map
     * @param walker the walker
     * @return the answer
     */
    @NotNull
    @Override
    public Optional<Walkability> walkability(@NotNull final String map, @NotNull final Walker walker) {
        return Optional.empty();
    }

    /**
     * Answers route for the test fake.
     *
     * @param map the map
     * @param from the from
     * @param to the to
     * @param walker the walker
     * @return the answer
     */
    @NotNull
    @Override
    public Optional<Route> route(@NotNull final String map, @NotNull final CellPoint from, @NotNull final CellPoint to,
                                 @NotNull final Walker walker) {
        return this.route(map, from, to, walker, VariantValues.BASE);
    }

    /**
     * Answers route for the test fake.
     *
     * @param map the map
     * @param from the from
     * @param to the to
     * @param walker the walker
     * @param values the values
     * @return the answer
     */
    @NotNull
    @Override
    public Optional<Route> route(@NotNull final String map, @NotNull final CellPoint from, @NotNull final CellPoint to,
                                 @NotNull final Walker walker, @NotNull final VariantValues values) {
        this.routes.incrementAndGet();
        if (!this.open(map, from, values) || !this.open(map, to, values)) {
            return Optional.empty();
        }
        final Map<CellPoint, CellPoint> parent = new HashMap<>();
        final Deque<CellPoint> queue = new ArrayDeque<>();
        parent.put(from, from);
        queue.add(from);
        while (!queue.isEmpty()) {
            final CellPoint cell = queue.poll();
            if (cell.equals(to)) {
                final List<CellPoint> path = new ArrayList<>();
                for (CellPoint at = to; !at.equals(from); at = parent.get(at)) {
                    path.add(at);
                }
                path.add(from);
                Collections.reverse(path);
                return Optional.of(new Route(path, path.size() - 1));
            }
            for (final CellPoint next : neighbors(cell)) {
                if (!parent.containsKey(next) && this.open(map, next, values)) {
                    parent.put(next, cell);
                    queue.add(next);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Returns the four neighbors of a cell, in a fixed order.
     *
     * @param cell the cell
     * @return the neighbors
     */
    @NotNull
    static List<CellPoint> neighbors(@NotNull final CellPoint cell) {
        return List.of(new CellPoint(cell.x() + 1, cell.y()), new CellPoint(cell.x(), cell.y() + 1),
                new CellPoint(cell.x() - 1, cell.y()), new CellPoint(cell.x(), cell.y() - 1));
    }

    /**
     * Answers passages for the test fake.
     *
     * @param map the map
     * @return the answer
     */
    @NotNull
    @Override
    public List<Passage> passages(@NotNull final String map) {
        return this.passages(map, VariantValues.BASE);
    }

    /**
     * Answers passages for the test fake.
     *
     * @param map the map
     * @param values the values
     * @return the answer
     */
    @NotNull
    @Override
    public List<Passage> passages(@NotNull final String map, @NotNull final VariantValues values) {
        final List<Passage> out = new ArrayList<>();
        final List<Passage> back = new ArrayList<>();
        for (final Door door : this.doors) {
            if (!exists(door, values)) {
                continue;
            }
            final Optional<Location> from = this.location(door.from());
            final Optional<Location> to = this.location(door.to());
            if (from.isEmpty() || to.isEmpty()) {
                continue;
            }
            if (door.from().map().id().equals(map)) {
                out.add(new Passage("test:door", from.get(), to.get(), door.twoWay(), false));
            }
            if (door.twoWay() && door.to().map().id().equals(map)) {
                back.add(new Passage("test:door", to.get(), from.get(), true, true));
            }
        }
        out.addAll(back);
        return out;
    }

    /**
     * Answers problems for the test fake.
     *
     * @param map the map
     * @return the answer
     */
    @NotNull
    @Override
    public List<MapProblem> problems(@NotNull final String map) {
        return List.of();
    }

    /**
     * One grid map.
     *
     * @param id      the map document's id
     * @param width   the width in cells
     * @param height  the height in cells
     * @param walls   the cells never walkable
     * @param gates   the cells closed in winter
     * @param objects the named objects' cells
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Grid(@NotNull String id, int width, int height, @NotNull Set<CellPoint> walls,
                @NotNull Set<CellPoint> gates, @NotNull Map<String, CellPoint> objects) {

        /**
         * Copies the components.
         */
        @SuppressWarnings("RequireJavadocComplete")
        Grid {
            Objects.requireNonNull(id, "id");
            walls = Set.copyOf(walls);
            gates = Set.copyOf(gates);
            objects = Collections.unmodifiableMap(new LinkedHashMap<>(objects));
        }

        /**
         * Returns a reference to one of the grid's objects.
         *
         * @param object the object's id
         * @return the reference
         */
        @NotNull
        LocationRef at(@NotNull final String object) {
            return new LocationRef(DocumentRef.of(this.id), object);
        }
    }

    /**
     * A door from an object on one map to an object on another (or the same) map.
     *
     * @param from   where it is entered
     * @param to     where it leads
     * @param twoWay whether it leads back as well
     * @param season the season it exists in, or empty for always
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Door(@NotNull LocationRef from, @NotNull LocationRef to, boolean twoWay, @NotNull Optional<String> season) {
    }
}
