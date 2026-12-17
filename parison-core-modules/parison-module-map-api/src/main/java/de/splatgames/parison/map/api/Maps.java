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

package de.splatgames.parison.map.api;

import de.splatgames.parison.map.api.extension.BlockedCells;
import de.splatgames.parison.map.api.extension.LayerRole;
import de.splatgames.parison.map.api.extension.MapCheckContext;
import de.splatgames.parison.map.api.extension.PassageKind;
import de.splatgames.parison.map.api.extension.WalkabilitySource;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.geometry.CellRect;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The maps of a project as another module reads them, the service {@link MapApi#MAPS}.
 *
 * <p>Every answer covers only the maps the caller's person may see; a map in a hidden folder is answered exactly as one
 * that does not exist. A caller gets the service from its context's services and uses it only during the call it got
 * it in.
 *
 * <h2>Usage</h2>
 * A module's format asks for the service with the version it needs and reads through it while it writes:
 * {@snippet lang=java id=mapsService :
 * final Optional<Maps> maps = context.services().find(MapApi.MAPS, "^1.1");
 * final List<String> spots = maps.map(service -> service.locations(LocationQuery.all()
 *                 .withKinds("acme.npc:npc-spot")).stream().map(Location::name).toList())
 *         .orElse(List.of());
 * }
 *
 * <h2>Contract</h2>
 * Version 1.0 answers which maps there are and what their heads say; version 1.1 adds locations, regions, cells,
 * walkability, routes and problems, and sees what other modules contribute to the Map module's extension points in the
 * project; version 1.2 adds {@link #tmx(TileMap)}, the map's TMX file; version 1.3 adds walkability and routes under
 * {@linkplain VariantValues variant values}, such as a lake that freezes in winter or a door closed at night, and the
 * {@linkplain #passages(String) passages} that join maps; version 1.4 adds {@link #object(LocationRef)}, which tells an
 * object that is no longer a location from one that is gone. A caller states the version it needs in its range; nothing
 * a method returns changes its meaning in a later minor version: the methods without variant values answer as in 1.2,
 * with every layer counted whatever variant it is bound to. A question the service cannot answer, such as an area that
 * is too large, answers empty rather than failing, since a failure would be blamed on the Map module.
 *
 * <h2>Variants</h2>
 * The methods with {@link VariantValues} leave out the layers {@link VariantValues#layersLeftOut(MapHead)} names: a
 * layer bound to another value of a dimension than the chosen one, or to a dimension the map does not declare; a
 * dimension the values do not name stands at its base. Contributed {@link WalkabilitySource}s receive the values
 * through {@link WalkabilitySource#mark(MapCheckContext, Walker, VariantValues, BlockedCells)}.
 *
 * <p>Cells lie in the range every grid holds, {@code [-Grid.MAX_COORDINATE, Grid.MAX_COORDINATE)} on both axes
 * ({@link de.splatgames.parison.module.api.parts.grid.Grid#MAX_COORDINATE}). A cell or an area reaching outside it
 * answers empty, a route never leaves it, and the data cells of a subdivided layer beyond it read as 0. Every answer is
 * bounded by the cells asked about, never by the size of the map's objects: an object larger than the map costs only
 * the cells of the area it is asked about.
 *
 * <p>Implementations are confined to the call that asked for the service.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MapApi#MAPS
 */
@ApiStatus.NonExtendable
public interface Maps {

    /**
     * The most cells {@link #region(String, CellRect)} and {@link #walkability(String, CellRect, Walker)} answer at
     * once: 1,048,576, such as 1,024 by 1,024.
     */
    int MAX_REGION_CELLS = 1 << 20;

    /**
     * The most cells {@link #route(String, CellPoint, CellPoint, Walker)} visits before it gives up.
     */
    int MAX_ROUTE_CELLS = 1 << 20;

    /**
     * Returns every map of the project the person may see.
     *
     * @return the maps, sorted by name, then by id
     */
    @NotNull
    @Unmodifiable
    List<MapSummary> maps();

    /**
     * Returns one map.
     *
     * @param id the map document's id
     * @return the map, or empty if there is none with this id or the person may not see it
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    Optional<MapSummary> map(@NotNull final String id);

    /**
     * Returns locations: objects with a name, and objects of contributed kinds that are locations, of the maps the
     * person may see.
     *
     * @param query the kinds, the map and the name text to match, and the limit
     * @return the locations, by map name, then layer order, then the objects' draw order; at most the query's limit
     * @throws NullPointerException if {@code query} is {@code null}
     */
    @NotNull
    @Unmodifiable
    List<Location> locations(@NotNull final LocationQuery query);

    /**
     * Returns the location a reference points at.
     *
     * <p>A location names an object by its map and its stable id, not by its layer. Stable ids are unique in a map as
     * clients and imports make them; should two layers hold one id, the first layer in the head's order that holds it
     * answers, and {@link #problems(String)} reports the other as {@code duplicate-object-id}. The live delete guard
     * likewise counts a reference for the id on any layer.
     *
     * @param ref the reference
     * @return the location, or empty if the map or the object does not exist, the person may not see the map, or the
     *         object is no location
     * @throws NullPointerException if {@code ref} is {@code null}
     */
    @NotNull
    Optional<Location> location(@NotNull final LocationRef ref);

    /**
     * Returns the object a reference points at, whether it is a location or not.
     *
     * <p>A stored reference may outlive what made its object a location: someone cleared the object's name, or the
     * module that declares its kind a location was switched off in the project. {@link #location(LocationRef)} then
     * answers empty, as it does for an object that is gone. A caller that tells people about it asks here which of the
     * two it is: an object that still exists is named by its map and cell, and becomes a location again once it has a
     * name or its kind is back.
     *
     * <p>The object is found as {@link #location(LocationRef)} finds it. A service older than version 1.4 answers only
     * locations here.
     *
     * @param ref the reference
     * @return the object and where it lies, or empty if the map or the object does not exist, or the person may not
     *         see the map
     * @throws NullPointerException if {@code ref} is {@code null}
     */
    @NotNull
    default Optional<Location> object(@NotNull final LocationRef ref) {
        return this.location(ref);
    }

    /**
     * Returns an area of a map: the cells of its tile and data layers and the objects whose position lies in it.
     *
     * <p>The area is in the map's cells. A data layer with a subdivision answers, for each cell, the largest of the
     * data cells inside it.
     *
     * @param map  the map document's id
     * @param area the area, at most {@value #MAX_REGION_CELLS} cells
     * @return the region, or empty if the map does not exist, the person may not see it, the area is larger than
     *         {@value #MAX_REGION_CELLS} cells, or it reaches outside the grid's range
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    Optional<MapRegion> region(@NotNull final String map, @NotNull final CellRect area);

    /**
     * Returns one cell of a tile or data layer, in the layer's own grid: a data layer with a subdivision of 16 has 16
     * by
     * 16 cells per map cell.
     *
     * @param map   the map document's id
     * @param layer the layer's stable id
     * @param x     the column
     * @param y     the row
     * @return the cell as an unsigned 32-bit value, 0 for an empty cell; empty if the map does not exist, the person
     *         may not see it, it has no tile or data layer of this id, or the cell lies outside the grid's range
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    OptionalLong cell(@NotNull final String map, @NotNull final String layer, final int x, final int y);

    /**
     * Returns which cells of an area a walker cannot enter.
     *
     * <p>A cell is blocked when a tile on it has collision shapes in its tileset, when a layer with the built-in role
     * {@link LayerRole#COLLISION} has an object over it or a non-zero tile or data cell on it, or when a contributed
     * {@link WalkabilitySource} blocks it. Objects block every cell their bounds overlap, so a thin wall blocks its
     * cells; a point blocks none.
     *
     * @param map    the map document's id
     * @param area   the area, at most {@value #MAX_REGION_CELLS} cells
     * @param walker who walks
     * @return the walkability, or empty if the map does not exist, the person may not see it, the area is too large,
     *         or it reaches outside the grid's range
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    Optional<Walkability> walkability(@NotNull final String map, @NotNull final CellRect area,
                                      @NotNull final Walker walker);

    /**
     * Returns the walkability of a whole finite map.
     *
     * @param map    the map document's id
     * @param walker who walks
     * @return the walkability, or empty if the map does not exist, the person may not see it, it is infinite, or it
     *         holds more than {@value #MAX_REGION_CELLS} cells
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    Optional<Walkability> walkability(@NotNull final String map, @NotNull final Walker walker);

    /**
     * Finds the cheapest way from one cell to another, by A* over the walkability.
     *
     * <p>Neighbors follow the map's orientation: on orthogonal and isometric maps the four sides, and the four
     * diagonals when the walker allows them and both cells beside the corner are free; on staggered maps the four
     * cells that share an edge; on hexagonal maps the six. A route stays inside a finite map's bounds and inside the
     * grid's range. The search visits at most {@value #MAX_ROUTE_CELLS} cells; a goal farther than that answers as
     * unreachable.
     *
     * @param map    the map document's id
     * @param from   the start
     * @param to     the goal
     * @param walker who walks
     * @return the route, or empty if the map does not exist, the person may not see it, the start or the goal is
     *         blocked or outside the grid's range, no way connects them, or the search ran out of its budget
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    Optional<Route> route(@NotNull final String map, @NotNull final CellPoint from, @NotNull final CellPoint to,
                          @NotNull final Walker walker);

    /**
     * Returns which cells of an area a walker cannot enter under variant values.
     *
     * <p>As {@link #walkability(String, CellRect, Walker)}, with the layers the values leave out not counted, and
     * contributed sources asked with the values. {@link VariantValues#BASE} counts the layers of every dimension's
     * base; the overload without values counts every layer.
     *
     * @param map    the map document's id
     * @param area   the area, at most {@value #MAX_REGION_CELLS} cells
     * @param walker who walks
     * @param values the variant values the question is asked in
     * @return the walkability, or empty as {@link #walkability(String, CellRect, Walker)} answers empty; empty from an
     *         implementation of version 1.2 or older
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    default Optional<Walkability> walkability(@NotNull final String map, @NotNull final CellRect area,
                                              @NotNull final Walker walker, @NotNull final VariantValues values) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(area, "area");
        Objects.requireNonNull(walker, "walker");
        Objects.requireNonNull(values, "values");
        return Optional.empty();
    }

    /**
     * Returns the walkability of a whole finite map under variant values.
     *
     * @param map    the map document's id
     * @param walker who walks
     * @param values the variant values the question is asked in
     * @return the walkability, or empty as {@link #walkability(String, Walker)} answers empty; empty from an
     *         implementation of version 1.2 or older
     * @throws NullPointerException if an argument is {@code null}
     * @see #walkability(String, CellRect, Walker, VariantValues)
     */
    @NotNull
    default Optional<Walkability> walkability(@NotNull final String map, @NotNull final Walker walker,
                                              @NotNull final VariantValues values) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(walker, "walker");
        Objects.requireNonNull(values, "values");
        return Optional.empty();
    }

    /**
     * Finds the cheapest way from one cell to another under variant values.
     *
     * <p>As {@link #route(String, CellPoint, CellPoint, Walker)}, over
     * {@link #walkability(String, CellRect, Walker, VariantValues)}: the route never enters a cell blocked under the
     * values, such as a lake that only winter freezes over.
     *
     * @param map    the map document's id
     * @param from   the start
     * @param to     the goal
     * @param walker who walks
     * @param values the variant values the question is asked in
     * @return the route, or empty as {@link #route(String, CellPoint, CellPoint, Walker)} answers empty; empty from an
     *         implementation of version 1.2 or older
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    default Optional<Route> route(@NotNull final String map, @NotNull final CellPoint from,
                                  @NotNull final CellPoint to, @NotNull final Walker walker,
                                  @NotNull final VariantValues values) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(walker, "walker");
        Objects.requireNonNull(values, "values");
        return Optional.empty();
    }

    /**
     * Returns the passages that lead away from a map: the objects of contributed {@link PassageKind}s on it whose
     * target property names a location, and the ways back of two-way passages on any map whose target lies on it.
     *
     * <p>A passage whose target does not exist, lies on a map the person may not see, or is no object of a map is not
     * answered; the problems list reports such a broken target as a missing reference. Every layer counts, whatever
     * variant it is bound to.
     *
     * @param map the map document's id
     * @return the passages, by the entrance's layer order and draw order, the ways back after the ways out; empty if
     *         the map does not exist or the person may not see it, and from an implementation of version 1.2 or older
     * @throws NullPointerException if {@code map} is {@code null}
     */
    @NotNull
    @Unmodifiable
    default List<Passage> passages(@NotNull final String map) {
        Objects.requireNonNull(map, "map");
        return List.of();
    }

    /**
     * Returns the passages that lead away from a map under variant values: as {@link #passages(String)}, without the
     * passages whose object or target lies on a layer the values leave out, such as a door that only exists in
     * summer. The values apply to every map a passage touches.
     *
     * @param map    the map document's id
     * @param values the variant values the question is asked in
     * @return the passages, ordered as {@link #passages(String)} orders them
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    default List<Passage> passages(@NotNull final String map, @NotNull final VariantValues values) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(values, "values");
        return List.of();
    }

    /**
     * Returns what is wrong with a map: properties that break the schemas of their object kinds, of the project's
     * Tiled classes and of the contributed contracts, layer roles on layers of kinds they do not allow or on more
     * layers than they allow, two locations of one kind with one name, and what contributed checks and object kinds'
     * checks find.
     *
     * @param map the map document's id
     * @return the problems, the Map module's first, then each contributor's in contributor order; empty if the map
     *         does not exist or the person may not see it
     * @throws NullPointerException if {@code map} is {@code null}
     */
    @NotNull
    @Unmodifiable
    List<MapProblem> problems(@NotNull final String map);

    /**
     * Writes a map as the Map module's TMX format writes it, so a format of another module builds on the same bytes.
     *
     * <p>The file is written in the TMX version the map was read in, and new content as Tiled 1.10 and later writes
     * it, byte for byte what the format {@code tmx} writes without a view of the project: every path to a tileset,
     * an image or a file is the path the map holds, as it was read or last written. A format that splits a map, such
     * as an engine's world of chunks, reads these bytes instead of writing Tiled's XML a second time, so what Tiled
     * and the engine see stays one file's content.
     *
     * @param map the map, such as the content a format writes
     * @return the TMX file's bytes, UTF-8; empty if the map cannot be written, such as one whose decoded cells would
     *         exceed what a file may hold, and empty from an implementation of version 1.1 or older
     * @throws NullPointerException if {@code map} is {@code null}
     */
    @NotNull
    default Optional<byte[]> tmx(@NotNull final TileMap map) {
        Objects.requireNonNull(map, "map");
        return Optional.empty();
    }
}
