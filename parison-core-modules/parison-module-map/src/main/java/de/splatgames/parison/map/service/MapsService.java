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

import de.splatgames.parison.map.api.Location;
import de.splatgames.parison.map.api.LocationQuery;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.map.api.MapRegion;
import de.splatgames.parison.map.api.MapSummary;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.Passage;
import de.splatgames.parison.map.api.Route;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.map.api.Walkability;
import de.splatgames.parison.map.api.Walker;
import de.splatgames.parison.map.api.extension.ObjectKind;
import de.splatgames.parison.map.api.extension.PassageKind;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.geometry.CellRect;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.property.ProjectTypes;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.tiled.Target;
import de.splatgames.parison.map.tiled.TmxFormat;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.service.ServiceCall;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The Map module's service {@link MapApi#MAPS}, version 1.1: the maps a person may see, their locations, regions,
 * cells, walkability, routes and problems.
 *
 * <p>The service reads the map documents of its call, which hold only what the person may see, once per use, and the
 * tilesets and project types the same way when an answer needs them. It sees the contributions of the modules enabled
 * in the project through {@link ServiceCall#extensions()}. A question it cannot answer, such as an area too large, is
 * answered empty instead of throwing, since a failure would be blamed on the Map module.
 *
 * <p>Instances are confined to the use of the service.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapsService implements Maps {

    /**
     * The call the service answers.
     */
    @NotNull
    private final ServiceCall call;

    /**
     * The map documents the person may see, read on first use.
     */
    @Nullable
    private List<ProjectDocument<TileMap>> documents;

    /**
     * The tileset documents the person may see by id, read on first use.
     */
    @Nullable
    private Map<String, Tileset> tilesets;

    /**
     * The ids of the tileset documents the person may see by their name, sorted, read on first use.
     */
    @Nullable
    private Map<String, List<String>> tilesetNames;

    /**
     * Whether the project's Tiled types were read.
     */
    private boolean typesRead;

    /**
     * The project's Tiled types, or {@code null} if they were not read yet or the project has none.
     */
    @Nullable
    private ProjectTypes types;

    /**
     * The project's contributions, read on first use.
     */
    @Nullable
    private MapExtensions extensions;

    /**
     * The views of the maps asked for so far, by id.
     */
    @NotNull
    private final Map<String, ServiceMap> views = new HashMap<>();

    /**
     * Walking on the maps asked for so far, by map, walker and variant values: the blocked cells of a chunk are the
     * same for every route, and looking them up again for each is most of what a route costs.
     */
    @NotNull
    private final Map<WalkingKey, Walking> walkings = new HashMap<>();

    /**
     * The objects that may be named by a location, by map id, in layer and draw order, listed on first use.
     */
    @NotNull
    private final Map<String, List<Located>> placed = new HashMap<>();

    /**
     * The passages of the whole project by variant values, {@code null} for every layer, collected on first use: the
     * ways back to a map lie on the others, so every map is looked at whichever map is asked about.
     */
    @NotNull
    private final Map<VariantValues, Passages> passages = new HashMap<>();

    /**
     * The most cells a route search visits: {@link Maps#MAX_ROUTE_CELLS}, lower in tests.
     */
    private final int routeBudget;

    /**
     * Opens the service for a call.
     *
     * @param call the call
     * @throws NullPointerException if {@code call} is {@code null}
     */
    public MapsService(@NotNull final ServiceCall call) {
        this(call, MAX_ROUTE_CELLS);
    }

    /**
     * Opens the service for a call with another route budget, so tests reach the budget without visiting a million
     * cells.
     *
     * @param call        the call
     * @param routeBudget the most cells a route search visits, at least 1
     * @throws NullPointerException if {@code call} is {@code null}
     * @throws IllegalArgumentException if {@code routeBudget} is less than 1
     */
    MapsService(@NotNull final ServiceCall call, final int routeBudget) {
        this.call = Objects.requireNonNull(call, "call");
        if (routeBudget < 1) {
            throw new IllegalArgumentException("A route visits at least one cell, not " + routeBudget);
        }
        this.routeBudget = routeBudget;
    }

    /**
     * Returns every map the person may see, sorted by name, then by id.
     *
     * @return the maps
     */
    @NotNull
    @Override
    public List<MapSummary> maps() {
        final List<MapSummary> maps = new ArrayList<>();
        for (final ProjectDocument<TileMap> document : this.documents()) {
            maps.add(summary(document));
        }
        maps.sort(Comparator.comparing(MapSummary::name).thenComparing(MapSummary::id));
        return List.copyOf(maps);
    }

    /**
     * Returns one map, if the person may see it.
     *
     * @param id the map document's id
     * @return the map, or empty
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    @Override
    public Optional<MapSummary> map(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        return this.document(id).map(MapsService::summary);
    }

    /**
     * Returns the locations a query matches.
     *
     * @param query the query
     * @return the locations, by map name, layer order and draw order
     * @throws NullPointerException if {@code query} is {@code null}
     */
    @NotNull
    @Override
    public List<Location> locations(@NotNull final LocationQuery query) {
        Objects.requireNonNull(query, "query");
        final List<ProjectDocument<TileMap>> sorted = new ArrayList<>(this.documents());
        sorted.sort(Comparator.comparing((ProjectDocument<TileMap> document) -> document.name())
                .thenComparing(ProjectDocument::id));
        final List<Location> result = new ArrayList<>();
        for (final ProjectDocument<TileMap> document : sorted) {
            if (query.map().isPresent() && !query.map().get().equals(document.id())) {
                continue;
            }
            final ServiceMap view = this.view(document);
            for (final Layer layer : document.content().head().allLayers()) {
                if (layer.kind() != LayerKind.OBJECTS) {
                    continue;
                }
                for (final Map.Entry<String, MapObject> entry : ordered(document.content(), layer)) {
                    final Optional<Location> location =
                            this.location(view, layer, entry.getKey(), entry.getValue(), false);
                    if (location.isEmpty() || !query.matchesName(location.get().name())
                            || (!query.kinds().isEmpty() && location.get().kind().filter(query.kinds()::contains)
                            .isEmpty())) {
                        continue;
                    }
                    result.add(location.get());
                    if (result.size() == query.limit()) {
                        return List.copyOf(result);
                    }
                }
            }
        }
        return List.copyOf(result);
    }

    /**
     * Returns the location a reference points at.
     *
     * @param ref the reference
     * @return the location, or empty
     * @throws NullPointerException if {@code ref} is {@code null}
     */
    @NotNull
    @Override
    public Optional<Location> location(@NotNull final LocationRef ref) {
        return this.find(ref, false);
    }

    /**
     * Returns the object a reference points at, whether it is a location or not.
     *
     * @param ref the reference
     * @return the object and where it lies, or empty
     * @throws NullPointerException if {@code ref} is {@code null}
     */
    @NotNull
    @Override
    public Optional<Location> object(@NotNull final LocationRef ref) {
        return this.find(ref, true);
    }

    /**
     * Returns the object a reference points at.
     *
     * @param ref the reference
     * @param any whether an object that is no location counts
     * @return the object and where it lies, or empty
     * @throws NullPointerException if {@code ref} is {@code null}
     */
    @NotNull
    private Optional<Location> find(@NotNull final LocationRef ref, final boolean any) {
        Objects.requireNonNull(ref, "ref");
        final Optional<ProjectDocument<TileMap>> document = this.document(ref.map().id());
        if (document.isEmpty()) {
            return Optional.empty();
        }
        final ServiceMap view = this.view(document.get());
        for (final Layer layer : document.get().content().head().allLayers()) {
            final Optional<MapObject> object = document.get().content().objectsOf(layer.id())
                    .flatMap(set -> set.find(ref.object()));
            if (object.isPresent()) {
                return this.location(view, layer, ref.object(), object.get(), any);
            }
        }
        return Optional.empty();
    }

    /**
     * Returns an area of a map.
     *
     * @param map  the map document's id
     * @param area the area
     * @return the region, or empty
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Optional<MapRegion> region(@NotNull final String map, @NotNull final CellRect area) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(area, "area");
        if (area.cells() > MAX_REGION_CELLS || !inGrid(area)) {
            return Optional.empty();
        }
        return this.document(map).map(document -> {
            final TileMap tiles = document.content();
            final ServiceMap view = this.view(document);
            final List<MapRegion.Cells> layers = new ArrayList<>();
            final List<MapRegion.Placed> objects = new ArrayList<>();
            for (final Layer layer : tiles.head().allLayers()) {
                switch (layer.kind()) {
                    case TILES -> tiles.tilesOf(layer.id()).ifPresent(grid -> layers.add(new MapRegion.Cells(
                            layer.id(), LayerKind.TILES, area, cells(grid, area, 1))));
                    case DATA -> tiles.dataOf(layer.id()).ifPresent(grid -> layers.add(new MapRegion.Cells(
                            layer.id(), LayerKind.DATA, area, cells(grid, area, layer.spec().map(spec -> Math.max(1,
                            spec.subdivision())).orElse(1)))));
                    case OBJECTS -> {
                        for (final Map.Entry<String, MapObject> entry : ordered(tiles, layer)) {
                            final CellPoint cell = view.geometry().cellOf(entry.getValue());
                            if (area.contains(cell)) {
                                objects.add(new MapRegion.Placed(layer.id(), entry.getKey(), entry.getValue(),
                                        cell));
                            }
                        }
                    }
                    default -> {
                        // Image layers and groups hold no cells and no objects.
                    }
                }
            }
            return new MapRegion(map, area, layers, objects);
        });
    }

    /**
     * Returns one cell of a tile or data layer, in the layer's own grid.
     *
     * @param map   the map document's id
     * @param layer the layer's stable id
     * @param x     the column
     * @param y     the row
     * @return the cell, or empty
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public OptionalLong cell(@NotNull final String map, @NotNull final String layer, final int x, final int y) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(layer, "layer");
        final Optional<ProjectDocument<TileMap>> document = this.document(map);
        if (document.isEmpty()) {
            return OptionalLong.empty();
        }
        final TileMap tiles = document.get().content();
        final Optional<Grid> grid = tiles.tilesOf(layer).or(() -> tiles.dataOf(layer));
        if (!inGrid(x) || !inGrid(y)) {
            return OptionalLong.empty();
        }
        return grid.map(found -> OptionalLong.of(Integer.toUnsignedLong(found.get(x, y))))
                .orElse(OptionalLong.empty());
    }

    /**
     * Returns the walkability of an area.
     *
     * @param map    the map document's id
     * @param area   the area
     * @param walker who walks
     * @return the walkability, or empty
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Optional<Walkability> walkability(@NotNull final String map,
                                             @NotNull final CellRect area,
                                             @NotNull final Walker walker) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(area, "area");
        Objects.requireNonNull(walker, "walker");
        return this.walkabilityUnder(map, area, walker, null);
    }

    /**
     * Returns the walkability of an area under variant values.
     *
     * @param map    the map document's id
     * @param area   the area
     * @param walker who walks
     * @param values the variant values
     * @return the walkability, or empty
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Optional<Walkability> walkability(@NotNull final String map,
                                             @NotNull final CellRect area,
                                             @NotNull final Walker walker,
                                             @NotNull final VariantValues values) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(area, "area");
        Objects.requireNonNull(walker, "walker");
        Objects.requireNonNull(values, "values");
        return this.walkabilityUnder(map, area, walker, values);
    }

    /**
     * Returns the walkability of a whole finite map.
     *
     * @param map    the map document's id
     * @param walker who walks
     * @return the walkability, or empty
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Optional<Walkability> walkability(@NotNull final String map, @NotNull final Walker walker) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(walker, "walker");
        return this.wholeUnder(map, walker, null);
    }

    /**
     * Returns the walkability of a whole finite map under variant values.
     *
     * @param map    the map document's id
     * @param walker who walks
     * @param values the variant values
     * @return the walkability, or empty
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Optional<Walkability> walkability(@NotNull final String map,
                                             @NotNull final Walker walker,
                                             @NotNull final VariantValues values) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(walker, "walker");
        Objects.requireNonNull(values, "values");
        return this.wholeUnder(map, walker, values);
    }

    /**
     * Finds a route.
     *
     * @param map    the map document's id
     * @param from   the start
     * @param to     the goal
     * @param walker who walks
     * @return the route, or empty
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Optional<Route> route(@NotNull final String map,
                                 @NotNull final CellPoint from,
                                 @NotNull final CellPoint to,
                                 @NotNull final Walker walker) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(walker, "walker");
        return this.routeUnder(map, from, to, walker, null);
    }

    /**
     * Finds a route under variant values.
     *
     * @param map    the map document's id
     * @param from   the start
     * @param to     the goal
     * @param walker who walks
     * @param values the variant values
     * @return the route, or empty
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Optional<Route> route(@NotNull final String map,
                                 @NotNull final CellPoint from,
                                 @NotNull final CellPoint to,
                                 @NotNull final Walker walker,
                                 @NotNull final VariantValues values) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(walker, "walker");
        Objects.requireNonNull(values, "values");
        return this.routeUnder(map, from, to, walker, values);
    }

    /**
     * Returns the passages that lead away from a map.
     *
     * @param map the map document's id
     * @return the passages, or none
     * @throws NullPointerException if {@code map} is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<Passage> passages(@NotNull final String map) {
        Objects.requireNonNull(map, "map");
        return this.passagesUnder(map, null);
    }

    /**
     * Returns the passages that lead away from a map under variant values.
     *
     * @param map    the map document's id
     * @param values the variant values
     * @return the passages, or none
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<Passage> passages(@NotNull final String map, @NotNull final VariantValues values) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(values, "values");
        return this.passagesUnder(map, values);
    }

    /**
     * Returns the problems of a map.
     *
     * @param map the map document's id
     * @return the problems, or none
     * @throws NullPointerException if {@code map} is {@code null}
     */
    @NotNull
    @Override
    public List<MapProblem> problems(@NotNull final String map) {
        Objects.requireNonNull(map, "map");
        return this.document(map).map(document -> new MapChecks(this.view(document), this.types(),
                this.ledBackTo(map)).run()).orElse(List.of());
    }

    /**
     * Returns the objects of a map that a two-way passage leads to, from this map or another, so a way leads back
     * from them without a target of their own.
     *
     * @param map the map document's id
     * @return the objects' ids
     */
    @NotNull
    private Set<String> ledBackTo(@NotNull final String map) {
        final Set<String> objects = new HashSet<>();
        for (final Passage passage : this.passagesUnder(map, null)) {
            if (passage.back()) {
                objects.add(passage.entrance().ref().object());
            }
        }
        return Set.copyOf(objects);
    }

    /**
     * Writes a map with the format {@code tmx} and no view of the project, so every path stays the one the map holds.
     *
     * <p>A map whose cells the writer refuses, such as one beyond the sizes a file may hold, answers empty rather than
     * throwing, since a failure would be blamed on the Map module.
     *
     * @param map the map
     * @return the file's bytes, or empty if the map cannot be written
     * @throws NullPointerException if {@code map} is {@code null}
     */
    @NotNull
    @Override
    public Optional<byte[]> tmx(@NotNull final TileMap map) {
        Objects.requireNonNull(map, "map");
        try {
            return Optional.of(new TmxFormat(Target.CURRENT).write(map).bytes(TmxFormat.FILE));
        } catch (final RuntimeException exception) {
            return Optional.empty();
        }
    }

    /**
     * Names the service and its project.
     *
     * @return for example {@code Maps[project p1 for acme.npcs]}
     */
    @NotNull
    @Override
    public String toString() {
        return "Maps[project " + this.call.project() + " for " + this.call.caller().module() + "]";
    }

    /**
     * Returns the walkability of an area, counting every layer without values.
     *
     * @param map    the map document's id
     * @param area   the area
     * @param walker who walks
     * @param values the variant values, or {@code null} to count every layer
     * @return the walkability, or empty if the area is too large or outside the grid, or there is no such map
     */
    @NotNull
    private Optional<Walkability> walkabilityUnder(@NotNull final String map,
                                                   @NotNull final CellRect area,
                                                   @NotNull final Walker walker,
                                                   @Nullable final VariantValues values) {
        if (area.cells() > MAX_REGION_CELLS || !inGrid(area)) {
            return Optional.empty();
        }
        return this.document(map).map(document -> this.walking(document, walker, values).area(area));
    }

    /**
     * Returns the walkability of a whole finite map, counting every layer without values.
     *
     * @param map    the map document's id
     * @param walker who walks
     * @param values the variant values, or {@code null} to count every layer
     * @return the walkability, or empty if the map is infinite or too large, or there is no such map
     */
    @NotNull
    private Optional<Walkability> wholeUnder(@NotNull final String map,
                                             @NotNull final Walker walker,
                                             @Nullable final VariantValues values) {
        return this.document(map).flatMap(document -> {
            final Walking walking = this.walking(document, walker, values);
            return walking.bounds().filter(bounds -> bounds.cells() <= MAX_REGION_CELLS).map(walking::area);
        });
    }

    /**
     * Finds a route, counting every layer without values.
     *
     * @param map    the map document's id
     * @param from   the start
     * @param to     the goal
     * @param walker who walks
     * @param values the variant values, or {@code null} to count every layer
     * @return the route, or empty
     */
    @NotNull
    private Optional<Route> routeUnder(@NotNull final String map,
                                       @NotNull final CellPoint from,
                                       @NotNull final CellPoint to,
                                       @NotNull final Walker walker,
                                       @Nullable final VariantValues values) {
        return this.document(map).flatMap(document -> this.walking(document, walker, values).route(from, to));
    }

    /**
     * Returns walking on a map, prepared once per walker and values.
     *
     * @param document the map document
     * @param walker   who walks
     * @param values   the variant values, or {@code null} to count every layer
     * @return walking on the map
     */
    @NotNull
    private Walking walking(@NotNull final ProjectDocument<TileMap> document,
                            @NotNull final Walker walker,
                            @Nullable final VariantValues values) {
        return this.walkings.computeIfAbsent(new WalkingKey(document.id(), walker, values),
                key -> new Walking(this.view(document), walker, this.routeBudget, values));
    }

    /**
     * Collects the passages of a map: first the ways out of its own passage objects in layer and draw order, then
     * the ways back of two-way passages anywhere whose target lies on it, by the place of their entrance and, for one
     * entrance, by the name and id of the map they come from and their draw order there.
     *
     * @param map    the map document's id
     * @param values the variant values, or {@code null} to count every layer
     * @return the passages
     */
    @NotNull
    @Unmodifiable
    private List<Passage> passagesUnder(@NotNull final String map, @Nullable final VariantValues values) {
        if (this.document(map).isEmpty() || this.extensions().passages().isEmpty()) {
            return List.of();
        }
        final Passages all = this.passages(values);
        final List<Passage> found = new ArrayList<>();
        for (final Way way : all.out().getOrDefault(map, List.of())) {
            found.add(new Passage(way.kind().objectKind(), way.door().location(), way.target().location(),
                    way.kind().twoWayFor(way.door().object()), false));
        }
        final List<Way> backs = all.back().getOrDefault(map, List.of());
        if (!backs.isEmpty()) {
            final Map<String, Integer> places = new HashMap<>();
            for (final Located object : this.placed(map)) {
                places.put(object.id(), places.size());
            }
            backs.stream().sorted(Comparator.comparing((Way way) -> places.get(way.target().id())))
                    .forEach(way -> found.add(new Passage(way.kind().objectKind(), way.target().location(),
                            way.door().location(), true, true)));
        }
        return List.copyOf(found);
    }

    /**
     * Returns the passages of the whole project, collected once per variant values: the maps by name, then id, each
     * with its passage objects in layer and draw order.
     *
     * @param values the variant values, or {@code null} to count every layer
     * @return the passages
     */
    @NotNull
    private Passages passages(@Nullable final VariantValues values) {
        final Passages known = this.passages.get(values);
        if (known != null) {
            return known;
        }
        final List<Contributed<PassageKind>> kinds = this.extensions().passages();
        final Map<String, Map<String, Located>> targets = new HashMap<>();
        final Map<String, List<Way>> out = new HashMap<>();
        final Map<String, List<Way>> back = new HashMap<>();
        final List<ProjectDocument<TileMap>> maps = new ArrayList<>(this.documents());
        maps.sort(Comparator.comparing((ProjectDocument<TileMap> map) -> map.name())
                .thenComparing(ProjectDocument::id));
        for (final ProjectDocument<TileMap> map : maps) {
            final ServiceMap view = this.view(map);
            for (final Located door : this.shown(map, values)) {
                for (final PassageKind kind : kindsOf(view, door.object(), kinds)) {
                    this.target(door, kind, values, targets).ifPresent(target -> {
                        final Way way = new Way(kind, door, target);
                        out.computeIfAbsent(map.id(), id -> new ArrayList<>()).add(way);
                        if (kind.twoWayFor(door.object())) {
                            back.computeIfAbsent(target.location().ref().map().id(), id -> new ArrayList<>())
                                    .add(way);
                        }
                    });
                }
            }
        }
        final Passages collected = new Passages(out, back);
        this.passages.put(values, collected);
        return collected;
    }

    /**
     * Lists the objects of a map in layer and draw order, as locations, once per map.
     *
     * @param map the map document's id
     * @return the objects that have a stable id a location may name, or none without such a map
     */
    @NotNull
    private List<Located> placed(@NotNull final String map) {
        final List<Located> known = this.placed.get(map);
        if (known != null) {
            return known;
        }
        final List<Located> objects = new ArrayList<>();
        this.document(map).map(this::view).ifPresent(view -> {
            for (final Layer layer : view.map().head().allLayers()) {
                if (layer.kind() != LayerKind.OBJECTS) {
                    continue;
                }
                for (final Map.Entry<String, MapObject> entry : ordered(view.map(), layer)) {
                    final LocationRef ref;
                    try {
                        ref = LocationRef.of(view.mapId(), entry.getKey());
                    } catch (final IllegalArgumentException invalid) {
                        continue;
                    }
                    objects.add(new Located(entry.getKey(), new Location(ref, view.mapName(), layer.id(),
                            entry.getValue(), view.extensions().kindIdOf(entry.getValue()),
                            view.geometry().cellOf(entry.getValue()))));
                }
            }
        });
        this.placed.put(map, objects);
        return objects;
    }

    /**
     * Lists the objects of a map in layer and draw order without those on layers the values leave out.
     *
     * @param map    the map document
     * @param values the variant values, or {@code null} to keep every layer
     * @return the objects that have a stable id a location may name
     */
    @NotNull
    private List<Located> shown(@NotNull final ProjectDocument<TileMap> map, @Nullable final VariantValues values) {
        final Set<String> leftOut = values == null ? Set.of() : values.layersLeftOut(map.content().head());
        return this.placed(map.id()).stream().filter(object -> !leftOut.contains(object.location().layer()))
                .toList();
    }

    /**
     * Resolves the target of a passage object.
     *
     * @param door    the passage object
     * @param kind    the passage kind
     * @param values  the variant values, or {@code null} to keep every layer
     * @param targets the objects that may be targets by map id, then by object id, filled on first use
     * @return the target, or empty if the property names no location, the map is not visible, the object does not
     *         exist there or lies on a layer the values leave out
     */
    @NotNull
    private Optional<Located> target(@NotNull final Located door,
                                     @NotNull final PassageKind kind,
                                     @Nullable final VariantValues values,
                                     @NotNull final Map<String, Map<String, Located>> targets) {
        final Optional<LocationRef> ref = door.object().properties().stream()
                .filter(property -> property.name().equals(kind.targetProperty())).findFirst()
                .flatMap(property -> LocationRef.parse(property.value()));
        if (ref.isEmpty()) {
            return Optional.empty();
        }
        final String map = ref.get().map().id();
        if (!targets.containsKey(map)) {
            final Map<String, Located> objects = new HashMap<>();
            this.document(map).ifPresent(document -> this.shown(document, values)
                    .forEach(object -> objects.put(object.id(), object)));
            targets.put(map, objects);
        }
        return Optional.ofNullable(targets.get(map).get(ref.get().object()));
    }

    /**
     * Returns the passage kinds an object is of, in contribution order.
     *
     * @param view   the object's map
     * @param object the object
     * @param kinds  the contributed passage kinds
     * @return the kinds that name the object's kind
     */
    @NotNull
    private static List<PassageKind> kindsOf(@NotNull final ServiceMap view,
                                             @NotNull final MapObject object,
                                             @NotNull final List<Contributed<PassageKind>> kinds) {
        final Optional<String> kind = view.extensions().kindIdOf(object);
        if (kind.isEmpty()) {
            return List.of();
        }
        final List<PassageKind> found = new ArrayList<>();
        for (final Contributed<PassageKind> contribution : kinds) {
            if (contribution.extension().objectKind().equals(kind.get())) {
                found.add(contribution.extension());
            }
        }
        return found;
    }

    /**
     * Turns an object into a location, if it is one.
     *
     * @param view   the map
     * @param layer  the object's layer
     * @param id     the object's stable id
     * @param object the object
     * @param any    whether an object that is no location counts
     * @return the location, or empty if the object has no name and no location kind and does not count
     */
    @NotNull
    private Optional<Location> location(@NotNull final ServiceMap view,
                                        @NotNull final Layer layer,
                                        @NotNull final String id,
                                        @NotNull final MapObject object,
                                        final boolean any) {
        final Optional<Contributed<ObjectKind>> kind = view.extensions().kindOf(object);
        final boolean locationKind = kind.filter(found -> found.extension().location()).isPresent();
        if (!any && object.name().isEmpty() && !locationKind) {
            return Optional.empty();
        }
        final LocationRef ref;
        try {
            ref = LocationRef.of(view.mapId(), id);
        } catch (final IllegalArgumentException invalid) {
            return Optional.empty();
        }
        return Optional.of(new Location(ref, view.mapName(), layer.id(), object, kind.map(ObjectKind::idOf),
                view.geometry().cellOf(object)));
    }

    /**
     * Returns the map documents the person may see.
     *
     * @return the documents
     */
    @NotNull
    private List<ProjectDocument<TileMap>> documents() {
        if (this.documents == null) {
            this.documents = this.call.documents().documents(MapApi.MAP);
        }
        return this.documents;
    }

    /**
     * Returns one map document.
     *
     * @param id the id
     * @return the document, or empty if the person may not see it or there is none
     */
    @NotNull
    private Optional<ProjectDocument<TileMap>> document(@NotNull final String id) {
        return this.documents().stream().filter(document -> document.id().equals(id)).findFirst();
    }

    /**
     * Returns the view of a map, made once per use.
     *
     * @param document the map document
     * @return the view
     */
    @NotNull
    private ServiceMap view(@NotNull final ProjectDocument<TileMap> document) {
        return this.views.computeIfAbsent(document.id(), id -> new ServiceMap(id, document.name(), document.content(),
                this.extensions(), this::tileset, this::tilesetsNamed));
    }

    /**
     * Returns the project's contributions.
     *
     * @return the contributions
     */
    @NotNull
    private MapExtensions extensions() {
        if (this.extensions == null) {
            this.extensions = new MapExtensions(this.call.extensions());
        }
        return this.extensions;
    }

    /**
     * Returns a tileset document the person may see.
     *
     * @param id the document's id
     * @return the tileset, or empty
     */
    @NotNull
    private Optional<Tileset> tileset(@NotNull final String id) {
        if (this.tilesets == null) {
            final Map<String, Tileset> byId = new HashMap<>();
            for (final ProjectDocument<Tileset> document : this.call.documents().documents(MapApi.TILESET)) {
                byId.put(document.id(), document.content());
            }
            this.tilesets = byId;
        }
        return Optional.ofNullable(this.tilesets.get(id));
    }

    /**
     * Returns the ids of the tileset documents the person may see with a name, sorted.
     *
     * @param name the documents' name
     * @return the ids, or none
     */
    @NotNull
    private List<String> tilesetsNamed(@NotNull final String name) {
        if (this.tilesetNames == null) {
            final Map<String, List<String>> byName = new HashMap<>();
            for (final ProjectDocument<Tileset> document : this.call.documents().documents(MapApi.TILESET)) {
                byName.computeIfAbsent(document.name(), key -> new ArrayList<>()).add(document.id());
            }
            byName.values().forEach(ids -> ids.sort(null));
            this.tilesetNames = byName;
        }
        return List.copyOf(this.tilesetNames.getOrDefault(name, List.of()));
    }

    /**
     * Returns the project's Tiled types: the first types document by id.
     *
     * @return the types, or {@code null} if the project has none the person may see
     */
    @Nullable
    private ProjectTypes types() {
        if (!this.typesRead) {
            this.typesRead = true;
            this.types = this.call.documents().documents(MapApi.TYPES).stream()
                    .min(Comparator.comparing(ProjectDocument::id)).map(ProjectDocument::content).orElse(null);
        }
        return this.types;
    }

    /**
     * Returns the objects of a layer in their draw order.
     *
     * @param tiles the map
     * @param layer the layer
     * @return the objects by stable id, sorted by order key, then id
     */
    @NotNull
    private static List<Map.Entry<String, MapObject>> ordered(@NotNull final TileMap tiles,
                                                               @NotNull final Layer layer) {
        final List<Map.Entry<String, MapObject>> objects = new ArrayList<>(tiles.objectsOf(layer.id())
                .map(set -> set.objects().entrySet()).orElse(Set.of()));
        objects.sort(Comparator.comparing((Map.Entry<String, MapObject> entry) -> entry.getValue().order())
                .thenComparing(Map.Entry::getKey));
        return objects;
    }

    /**
     * Reads an area of a grid at tile resolution.
     *
     * <p>The cells of a subdivided grid are computed with {@code long} arithmetic; those beyond the grid's range hold
     * nothing and read as 0, so a tile near the grid's edge never reads a cell of another place.
     *
     * @param grid the grid
     * @param area the area, inside the grid's range
     * @param sub  the grid's cells per tile along each axis; a tile cell answers the largest of its cells
     * @return the cells row by row
     */
    @NotNull
    private static int[] cells(@NotNull final Grid grid, @NotNull final CellRect area, final int sub) {
        final int[] values = new int[(int) area.cells()];
        for (int row = 0; row < area.height(); row++) {
            for (int column = 0; column < area.width(); column++) {
                long largest = 0;
                for (int dy = 0; dy < sub; dy++) {
                    for (int dx = 0; dx < sub; dx++) {
                        final long x = ((long) area.x() + column) * sub + dx;
                        final long y = ((long) area.y() + row) * sub + dy;
                        if (inGrid(x) && inGrid(y)) {
                            largest = Math.max(largest, Integer.toUnsignedLong(grid.get((int) x, (int) y)));
                        }
                    }
                }
                values[row * area.width() + column] = (int) largest;
            }
        }
        return values;
    }

    /**
     * Tells whether a coordinate lies in the range every grid holds, {@code [-Grid.MAX_COORDINATE,
     * Grid.MAX_COORDINATE)}.
     *
     * @param coordinate the coordinate
     * @return {@code true} if a grid holds cells there
     */
    static boolean inGrid(final long coordinate) {
        return coordinate >= -Grid.MAX_COORDINATE && coordinate < Grid.MAX_COORDINATE;
    }

    /**
     * Tells whether an area lies wholly in the range every grid holds.
     *
     * @param area the area
     * @return {@code true} if its first and last cells lie in the range on both axes
     */
    static boolean inGrid(@NotNull final CellRect area) {
        return inGrid(area.x()) && inGrid(area.y()) && inGrid((long) area.x() + area.width() - 1)
                && inGrid((long) area.y() + area.height() - 1);
    }

    /**
     * Describes one map document.
     *
     * @param document the document
     * @return its summary
     */
    @NotNull
    private static MapSummary summary(@NotNull final ProjectDocument<TileMap> document) {
        final MapHead head = document.content().head();
        final List<MapSummary.LayerSummary> layers = new ArrayList<>();
        for (final Layer layer : head.allLayers()) {
            layers.add(new MapSummary.LayerSummary(layer.id(), layer.name(), layer.kind()));
        }
        return new MapSummary(document.id(), document.name(), head.orientation(), head.width(), head.height(),
                head.tileWidth(), head.tileHeight(), head.infinite(), layers);
    }

    /**
     * An object of a map with its stable id, as a location.
     *
     * @param id       the object's stable id
     * @param location the object as a location
     * @author Erik Pförtner
     */
    private record Located(@NotNull String id, @NotNull Location location) {

        /**
         * Returns the object.
         *
         * @return the object
         */
        @NotNull
        MapObject object() {
            return this.location.object();
        }
    }

    /**
     * What walking is prepared for.
     *
     * @param map    the map document's id
     * @param walker who walks
     * @param values the variant values, or {@code null} to count every layer
     * @author Erik Pförtner
     */
    private record WalkingKey(@NotNull String map, @NotNull Walker walker, @Nullable VariantValues values) {
    }

    /**
     * A passage object and where it leads.
     *
     * @param kind   the passage kind
     * @param door   the passage object
     * @param target the object it leads to
     * @author Erik Pförtner
     */
    private record Way(@NotNull PassageKind kind, @NotNull Located door, @NotNull Located target) {
    }

    /**
     * The passages of the whole project.
     *
     * @param out  the passages by the map their object lies on
     * @param back the two-way passages by the map their target lies on
     * @author Erik Pförtner
     */
    private record Passages(@NotNull Map<String, List<Way>> out, @NotNull Map<String, List<Way>> back) {
    }
}
