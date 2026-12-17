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

import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.Passage;
import de.splatgames.parison.map.api.Route;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.map.api.Walker;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.schedule.day.Stretch;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Finds the cheapest way between two cells, on one map or across maps through their passages, under one day's variant
 * values.
 *
 * <p>The search runs over ports: the start, and the exit of every passage. From a port it asks the maps for the route
 * to the goal, if the goal lies on the port's map, and to the entrance of each passage that leads away from that map;
 * stepping through a passage costs one cell. Ties are broken by the order in which the ports were found, so the same
 * maps always give the same way. A passage that leads neither toward the goal nor out at another place, such as the
 * door of a house without a second door, is never asked about: whoever took it would come back to where it was entered,
 * and on a map full of houses those routes are nearly all there are. A search looks at no more than
 * {@value #MAX_PORTS} ports and asks for no more than {@value #MAX_ROUTES} routes; a way it does not find within them
 * counts as no way.
 *
 * <p>A router remembers the routes and passages it was given, so it belongs to one simulation run and is not shared
 * between threads. A remembered route still counts against the limit of the search that looks it up: the answer to a
 * question never depends on the questions asked before it, so a character's day is the same whichever characters
 * were simulated first.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Router {

    /**
     * The most ports one search settles.
     */
    static final int MAX_PORTS = 64;

    /**
     * The most route lookups one search makes, remembered ones included.
     */
    static final int MAX_ROUTES = 512;

    /**
     * The maps asked.
     */
    @NotNull
    private final Maps maps;

    /**
     * The day's variant values.
     */
    @NotNull
    private final VariantValues values;

    /**
     * The routes asked for so far, by map, start and goal.
     */
    @NotNull
    private final Map<List<Object>, Optional<Route>> routes = new HashMap<>();

    /**
     * The passages asked for so far, by map.
     */
    @NotNull
    private final Map<String, List<Passage>> passages = new HashMap<>();

    /**
     * Whether a passage leads on, by its map, its entrance cell, its exit and the goal's map.
     */
    @NotNull
    private final Map<List<Object>, Boolean> leadingOn = new HashMap<>();

    /**
     * Creates a router.
     *
     * @param maps   the maps
     * @param values the day's variant values
     */
    Router(@NotNull final Maps maps, @NotNull final VariantValues values) {
        this.maps = Objects.requireNonNull(maps, "maps");
        this.values = Objects.requireNonNull(values, "values");
    }

    /**
     * Finds the cheapest way from one cell to another.
     *
     * @param fromMap the start's map id
     * @param from    the start cell
     * @param toMap   the goal's map id
     * @param to      the goal cell
     * @return the way, or empty if none is found
     */
    @NotNull
    Optional<Way> way(@NotNull final String fromMap, @NotNull final CellPoint from, @NotNull final String toMap,
                      @NotNull final CellPoint to) {
        final int[] asked = {0};
        final PriorityQueue<Entry> queue = new PriorityQueue<>(Comparator.comparingDouble(Entry::cost)
                .thenComparingLong(Entry::order));
        final Set<Port> settled = new HashSet<>();
        long order = 0;
        queue.add(new Entry(new Port(fromMap, from), 0.0, order++, null, null, false));
        while (!queue.isEmpty()) {
            final Entry entry = queue.poll();
            if (entry.goal()) {
                return Optional.of(entry.way());
            }
            if (!settled.add(entry.port())) {
                continue;
            }
            if (settled.size() > MAX_PORTS) {
                return Optional.empty();
            }
            final Port port = entry.port();
            if (port.map().equals(toMap)) {
                final Optional<Route> route = this.route(port.map(), port.cell(), to, asked);
                if (route.isPresent()) {
                    queue.add(new Entry(new Port(toMap, to), entry.cost() + route.get().cost(), order++, entry,
                            new Stretch(DocumentRef.of(port.map()), cells(route.get(), port.cell())), true));
                }
            }
            for (final Passage passage : this.passages(port.map())) {
                final Port exit = new Port(passage.exit().ref().map().id(), passage.exit().cell());
                if (settled.contains(exit) || asked[0] >= MAX_ROUTES
                        || !this.leadsOn(port.map(), passage.entrance().cell(), exit, toMap)) {
                    continue;
                }
                final Optional<Route> route = this.route(port.map(), port.cell(), passage.entrance().cell(), asked);
                if (route.isPresent()) {
                    queue.add(new Entry(exit, entry.cost() + route.get().cost() + 1.0, order++, entry,
                            new Stretch(DocumentRef.of(port.map()), cells(route.get(), port.cell())), false));
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Returns a route's cells, or the start alone for a route without cells.
     *
     * @param route the route
     * @param start the start cell
     * @return the cells
     */
    @NotNull
    private static List<CellPoint> cells(@NotNull final Route route, @NotNull final CellPoint start) {
        return route.cells().isEmpty() ? List.of(start) : route.cells();
    }

    /**
     * Looks up a route on one map; the maps are asked once per start and goal, and every lookup counts against the
     * search's limit, whether the route was remembered or not.
     *
     * @param map   the map id
     * @param from  the start
     * @param to    the goal
     * @param asked how many routes this search has looked up, counted up
     * @return the route, or empty
     */
    @NotNull
    private Optional<Route> route(@NotNull final String map, @NotNull final CellPoint from,
                                  @NotNull final CellPoint to, @NotNull final int[] asked) {
        if (asked[0] >= MAX_ROUTES) {
            return Optional.empty();
        }
        asked[0]++;
        final List<Object> key = List.of(map, from, to);
        final Optional<Route> known = this.routes.get(key);
        if (known != null) {
            return known;
        }
        final Optional<Route> route = this.maps.route(map, from, to, Walker.PERSON, this.values)
                .filter(r -> Double.isFinite(r.cost()) && r.cost() >= 0.0);
        this.routes.put(key, route);
        return route;
    }

    /**
     * Asks for the passages leading away from a map, once per map.
     *
     * @param map the map id
     * @return the passages
     */
    @NotNull
    private List<Passage> passages(@NotNull final String map) {
        return this.passages.computeIfAbsent(map, id -> this.maps.passages(id, this.values));
    }

    /**
     * Tells whether a passage can be part of a cheapest way: whether the goal's map or another cell of the passage's
     * own map can be reached behind it. One that only comes back to its own entrance is a detour whatever lies there.
     * Walls are not looked at, so a passage is left out only if no way through it can be of use.
     *
     * @param map      the passage's map id
     * @param entrance the passage's entrance cell
     * @param exit     where the passage comes out
     * @param toMap    the goal's map id
     * @return {@code true} if the passage leads on
     */
    private boolean leadsOn(@NotNull final String map, @NotNull final CellPoint entrance, @NotNull final Port exit,
                            @NotNull final String toMap) {
        final List<Object> key = List.of(map, entrance, exit, toMap);
        final Boolean known = this.leadingOn.get(key);
        if (known != null) {
            return known;
        }
        final boolean leads = this.leadsOnBehind(map, entrance, exit, toMap);
        this.leadingOn.put(key, leads);
        return leads;
    }

    /**
     * Follows the passages behind a passage from map to map, without entering the passage's own map again.
     *
     * @param map      the passage's map id
     * @param entrance the passage's entrance cell
     * @param exit     where the passage comes out
     * @param toMap    the goal's map id
     * @return {@code true} if the goal's map or another cell of the passage's map is reached
     */
    private boolean leadsOnBehind(@NotNull final String map, @NotNull final CellPoint entrance,
                                  @NotNull final Port exit, @NotNull final String toMap) {
        if (exit.map().equals(map)) {
            return !exit.cell().equals(entrance);
        }
        final Set<String> reached = new HashSet<>(Set.of(exit.map()));
        final ArrayDeque<String> open = new ArrayDeque<>(reached);
        while (!open.isEmpty()) {
            final String at = open.remove();
            if (at.equals(toMap)) {
                return true;
            }
            for (final Passage passage : this.passages(at)) {
                final String next = passage.exit().ref().map().id();
                if (next.equals(map)) {
                    if (!passage.exit().cell().equals(entrance)) {
                        return true;
                    }
                } else if (reached.add(next)) {
                    open.add(next);
                }
            }
        }
        return false;
    }

    /**
     * A cell where the search may go on: the start or a passage's exit.
     *
     * @param map  the map id
     * @param cell the cell
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Port(@NotNull String map, @NotNull CellPoint cell) {
    }

    /**
     * A port reached at a cost, with the stretch that led there.
     *
     * @param port    the port
     * @param cost    the cost so far
     * @param order   when it was found, to break ties
     * @param parent  the entry it was reached from, or {@code null} for the start
     * @param stretch the stretch walked from the parent, or {@code null} for the start
     * @param goal    whether the port is the goal
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Entry(@NotNull Port port, double cost, long order, @Nullable Entry parent,
                         @Nullable Stretch stretch, boolean goal) {

        /**
         * Returns the way that led to this entry.
         *
         * @return the way
         */
        @NotNull
        Way way() {
            final List<Stretch> stretches = new ArrayList<>();
            for (Entry at = this; at != null && at.stretch() != null; at = at.parent()) {
                stretches.add(at.stretch());
            }
            Collections.reverse(stretches);
            return new Way(this.cost, stretches);
        }
    }

    /**
     * A way found: its cost in cells and its stretches.
     *
     * @param cost      the cost, passages counted as one cell each
     * @param stretches the stretches in walking order, at least one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Way(double cost, @NotNull @Unmodifiable List<Stretch> stretches) {

        /**
         * Copies the stretches.
         */
        @SuppressWarnings("RequireJavadocComplete")
        Way {
            stretches = List.copyOf(stretches);
        }
    }
}
