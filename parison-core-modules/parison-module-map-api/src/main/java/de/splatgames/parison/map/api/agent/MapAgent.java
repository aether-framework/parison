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

package de.splatgames.parison.map.api.agent;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.agent.CellWriting.CellsWritten;
import de.splatgames.parison.map.api.agent.CellWriting.EraseCells;
import de.splatgames.parison.map.api.agent.CellWriting.PaintCells;
import de.splatgames.parison.map.api.agent.LayerWriting.AddLayer;
import de.splatgames.parison.map.api.agent.LayerWriting.ChangeLayers;
import de.splatgames.parison.map.api.agent.LayerWriting.LayerAdded;
import de.splatgames.parison.map.api.agent.LayerWriting.LayerRemoved;
import de.splatgames.parison.map.api.agent.LayerWriting.LayersChanged;
import de.splatgames.parison.map.api.agent.LayerWriting.RemoveLayer;
import de.splatgames.parison.map.api.agent.MapChecking.CheckMap;
import de.splatgames.parison.map.api.agent.MapChecking.FindRoute;
import de.splatgames.parison.map.api.agent.MapChecking.ListProblems;
import de.splatgames.parison.map.api.agent.MapChecking.ProblemsFound;
import de.splatgames.parison.map.api.agent.MapChecking.RouteFound;
import de.splatgames.parison.map.api.agent.MapReading.CellsRead;
import de.splatgames.parison.map.api.agent.MapReading.ListMaps;
import de.splatgames.parison.map.api.agent.MapReading.MapInfo;
import de.splatgames.parison.map.api.agent.MapReading.MapList;
import de.splatgames.parison.map.api.agent.MapReading.ObjectsRead;
import de.splatgames.parison.map.api.agent.MapReading.ReadCells;
import de.splatgames.parison.map.api.agent.MapReading.ReadMap;
import de.splatgames.parison.map.api.agent.MapReading.ReadObjects;
import de.splatgames.parison.map.api.agent.ObjectWriting.AddObjects;
import de.splatgames.parison.map.api.agent.ObjectWriting.ChangeObjects;
import de.splatgames.parison.map.api.agent.ObjectWriting.ObjectsAdded;
import de.splatgames.parison.map.api.agent.ObjectWriting.ObjectsChanged;
import de.splatgames.parison.map.api.agent.ObjectWriting.ObjectsRemoved;
import de.splatgames.parison.map.api.agent.ObjectWriting.RemoveObjects;
import de.splatgames.parison.module.api.prompt.PromptRef;
import de.splatgames.parison.module.api.resource.ResourceRef;
import de.splatgames.parison.module.api.tool.ToolRef;
import org.jetbrains.annotations.NotNull;

/**
 * The tools, the resource and the prompt the Map module offers agents.
 *
 * <p>An agent reads a map in pieces: {@link #MAPS_LIST} finds it, {@link #MAP_READ} gives its layers and tilesets,
 * {@link #CELLS_READ} and {@link #OBJECTS_READ} read a region. It writes cells with {@link #CELLS_PAINT} and
 * {@link #CELLS_ERASE} and objects with {@link #OBJECTS_ADD}, {@link #OBJECTS_CHANGE} and {@link #OBJECTS_REMOVE},
 * each naming what it read, so a call made on an outdated reading changes nothing. It manages the layers with
 * {@link #LAYER_ADD}, {@link #LAYERS_CHANGE} and {@link #LAYER_REMOVE}, as the editor's layers panel does.
 * {@link #PROBLEMS_LIST} runs the map's checks, those other modules contribute included, and {@link #ROUTE_FIND}
 * finds a way between two cells.
 * {@link #MAP_TMX} gives a whole map as a Tiled file, and {@link #CHECK_MAP} asks a model to review a map with these
 * tools.
 *
 * <p>Writes travel to the people looking at the map as live operations under the agent's name, as a colleague's
 * strokes do; a person's settings for the agent decide whether they are written or wait as suggestions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapAgent {

    /**
     * Lists the maps the caller may read.
     */
    @NotNull
    public static final ToolRef<ListMaps, MapList> MAPS_LIST =
            ToolRef.of(MapApi.ID, "maps_list", 1, ListMaps.class, MapList.class);

    /**
     * Reads a map's size, layers, tilesets and properties, without its cells and objects.
     */
    @NotNull
    public static final ToolRef<ReadMap, MapInfo> MAP_READ =
            ToolRef.of(MapApi.ID, "map_read", 1, ReadMap.class, MapInfo.class);

    /**
     * Reads the cells of a rectangle of one tile or data layer.
     */
    @NotNull
    public static final ToolRef<ReadCells, CellsRead> CELLS_READ =
            ToolRef.of(MapApi.ID, "cells_read", 1, ReadCells.class, CellsRead.class);

    /**
     * Reads objects, by layer, region and name.
     */
    @NotNull
    public static final ToolRef<ReadObjects, ObjectsRead> OBJECTS_READ =
            ToolRef.of(MapApi.ID, "objects_read", 1, ReadObjects.class, ObjectsRead.class);

    /**
     * Paints cells of one layer, each naming the value it read.
     */
    @NotNull
    public static final ToolRef<PaintCells, CellsWritten> CELLS_PAINT =
            ToolRef.of(MapApi.ID, "cells_paint", 1, PaintCells.class, CellsWritten.class);

    /**
     * Empties cells of one layer, each naming the value it read.
     */
    @NotNull
    public static final ToolRef<EraseCells, CellsWritten> CELLS_ERASE =
            ToolRef.of(MapApi.ID, "cells_erase", 1, EraseCells.class, CellsWritten.class);

    /**
     * Adds objects to one object layer.
     */
    @NotNull
    public static final ToolRef<AddObjects, ObjectsAdded> OBJECTS_ADD =
            ToolRef.of(MapApi.ID, "objects_add", 1, AddObjects.class, ObjectsAdded.class);

    /**
     * Changes and moves objects, each naming the fingerprint it read.
     */
    @NotNull
    public static final ToolRef<ChangeObjects, ObjectsChanged> OBJECTS_CHANGE =
            ToolRef.of(MapApi.ID, "objects_change", 1, ChangeObjects.class, ObjectsChanged.class);

    /**
     * Removes objects, each naming the fingerprint it read.
     */
    @NotNull
    public static final ToolRef<RemoveObjects, ObjectsRemoved> OBJECTS_REMOVE =
            ToolRef.of(MapApi.ID, "objects_remove", 1, RemoveObjects.class, ObjectsRemoved.class);

    /**
     * Adds an empty tile, object or image layer or a group to a map.
     */
    @NotNull
    public static final ToolRef<AddLayer, LayerAdded> LAYER_ADD =
            ToolRef.of(MapApi.ID, "layer_add", 1, AddLayer.class, LayerAdded.class);

    /**
     * Changes the settings of layers and moves them, into and out of groups.
     */
    @NotNull
    public static final ToolRef<ChangeLayers, LayersChanged> LAYERS_CHANGE =
            ToolRef.of(MapApi.ID, "layers_change", 1, ChangeLayers.class, LayersChanged.class);

    /**
     * Removes a layer, a group with what it holds, with its cells and objects.
     */
    @NotNull
    public static final ToolRef<RemoveLayer, LayerRemoved> LAYER_REMOVE =
            ToolRef.of(MapApi.ID, "layer_remove", 1, RemoveLayer.class, LayerRemoved.class);

    /**
     * Lists what the map's checks find wrong with a map.
     */
    @NotNull
    public static final ToolRef<ListProblems, ProblemsFound> PROBLEMS_LIST =
            ToolRef.of(MapApi.ID, "problems_list", 1, ListProblems.class, ProblemsFound.class);

    /**
     * Finds a way between two cells of a map.
     */
    @NotNull
    public static final ToolRef<FindRoute, RouteFound> ROUTE_FIND =
            ToolRef.of(MapApi.ID, "route_find", 1, FindRoute.class, RouteFound.class);

    /**
     * A whole map as a Tiled TMX file, at {@code maps/{map}.tmx}.
     */
    @NotNull
    public static final ResourceRef MAP_TMX = ResourceRef.of(MapApi.ID, "map_tmx", "maps/{map}.tmx",
            "application/xml");

    /**
     * Asks a model to check a map: its problems, its layers and its objects.
     */
    @NotNull
    public static final PromptRef<CheckMap> CHECK_MAP = PromptRef.of(MapApi.ID, "check_map", 1, CheckMap.class);

    /**
     * Prevents instantiation; the class only holds constants.
     */
    private MapAgent() {
    }
}
