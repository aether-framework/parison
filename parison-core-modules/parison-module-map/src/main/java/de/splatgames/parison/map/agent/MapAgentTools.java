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

package de.splatgames.parison.map.agent;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.agent.MapAgent;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.tool.ToolIntent;
import org.jetbrains.annotations.NotNull;

/**
 * Declares what the Map module offers agents: its tools, the TMX resource and the "check this map" prompt.
 *
 * <p>The titles and descriptions are what an agent reads to choose a tool, so each says what the tool needs and what
 * it leaves alone. The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapAgentTools {

    /**
     * Prevents instantiation; the class only declares.
     */
    private MapAgentTools() {
    }

    /**
     * Declares the tools, the resource and the prompt.
     *
     * @param module the module's specification
     */
    public static void declare(@NotNull final ModuleSpec module) {
        module.tool(MapAgent.MAPS_LIST, ReadTools::maps)
                .title("List maps")
                .description("Lists the tile maps you may read, by name, with the id the other map tools take.")
                .intent(ToolIntent.READ)
                .idempotent(true);
        module.tool(MapAgent.MAP_READ, ReadTools::map)
                .title("Read a map")
                .description("Reads a map's size, orientation, layers (with their ids, kinds and locks), tilesets "
                        + "(with the gids of their tiles) and properties, without its cells and objects. Read it "
                        + "before reading or changing cells and objects.")
                .intent(ToolIntent.READ)
                .idempotent(true);
        module.tool(MapAgent.CELLS_READ, ReadTools::cells)
                .title("Read cells")
                .description("Reads the cells of a rectangle of one tile or data layer, at most 4096 cells, row by "
                        + "row. A value is a tile's gid with its flip bits, 0 for an empty cell. Read large maps "
                        + "region by region.")
                .intent(ToolIntent.READ)
                .idempotent(true);
        module.tool(MapAgent.OBJECTS_READ, ReadTools::objects)
                .title("Read objects")
                .description("Reads the objects of one or every object layer, optionally only those in a region "
                        + "of cells or whose name or class contains a text, each with a fingerprint that a change "
                        + "or removal names.")
                .intent(ToolIntent.READ)
                .idempotent(true);
        module.tool(MapAgent.CELLS_PAINT, CellTools::paint)
                .title("Paint cells")
                .description("Paints up to 4096 cells of one unlocked tile or data layer. Each cell names the value "
                        + "it held when you read it; if any cell changed since, nothing is painted and the answer "
                        + "names the cells to read again. People see the cells arrive live, as one stroke.")
                .intent(ToolIntent.CHANGE)
                .documents(MapApi.MAP)
                .idempotent(true);
        module.tool(MapAgent.CELLS_ERASE, CellTools::erase)
                .title("Erase cells")
                .description("Empties up to 4096 cells of one unlocked tile or data layer. Each cell names the value "
                        + "it held when you read it; if any cell changed since, nothing is erased.")
                .intent(ToolIntent.DELETE)
                .documents(MapApi.MAP)
                .idempotent(true);
        module.tool(MapAgent.OBJECTS_ADD, ObjectTools::add)
                .title("Add objects")
                .description("Adds up to 50 rectangles, ellipses, points or tile objects to one unlocked object "
                        + "layer, drawn after its other objects, and answers their new ids.")
                .intent(ToolIntent.ADD)
                .documents(MapApi.MAP);
        module.tool(MapAgent.OBJECTS_CHANGE, ObjectTools::change)
                .title("Change objects")
                .description("Changes or moves up to 50 objects: only the values given change. Each object names the "
                        + "fingerprint objects_read gave it; if any changed since, nothing is changed.")
                .intent(ToolIntent.CHANGE)
                .documents(MapApi.MAP)
                .idempotent(true);
        module.tool(MapAgent.OBJECTS_REMOVE, ObjectTools::remove)
                .title("Remove objects")
                .description("Removes up to 50 objects. Each names the fingerprint objects_read gave it; if any "
                        + "changed since, nothing is removed.")
                .intent(ToolIntent.DELETE)
                .documents(MapApi.MAP)
                .idempotent(true);
        module.tool(MapAgent.LAYER_ADD, LayerTools::add)
                .title("Add a layer")
                .description("Adds an empty tile, object, image or group layer, as the editor's layers panel does: "
                        + "right above a named layer in its group, at the top of a named group, or at the top of the "
                        + "map. A tile layer is as large as the map. Without a name it gets the editor's, such as "
                        + "\"Tile Layer 3\". Answers the new layer's id. A locked group takes no new layers.")
                // A change, not an add: the call replaces the read layer tree and moves the layer id counter.
                .intent(ToolIntent.CHANGE)
                .documents(MapApi.MAP);
        module.tool(MapAgent.LAYERS_CHANGE, LayerTools::change)
                .title("Change layers")
                .description("Changes up to 50 layers in order, all or nothing: name, class, visibility, lock, "
                        + "opacity, offset, parallax and tint, and moves a layer above or below another or into a "
                        + "group. Only the values given change. A locked layer may only be shown, hidden or locked; "
                        + "only a person unlocks a layer.")
                .intent(ToolIntent.CHANGE)
                .documents(MapApi.MAP)
                .idempotent(true);
        module.tool(MapAgent.LAYER_REMOVE, LayerTools::remove)
                .title("Remove a layer")
                .description("Removes a layer, or a group with every layer in it, and with them their cells and "
                        + "objects, as the editor does; undoing the change brings all of it back. A locked layer, or "
                        + "a group that holds one, is not removed.")
                .intent(ToolIntent.DELETE)
                .documents(MapApi.MAP)
                .idempotent(true);
        module.tool(MapAgent.PROBLEMS_LIST, CheckTools::problems)
                .title("List problems")
                .description("Runs a map's checks, those other modules contribute included, and lists what they "
                        + "find, errors first, each with the layer, object or cell it is at.")
                .intent(ToolIntent.READ)
                .idempotent(true);
        module.tool(MapAgent.ROUTE_FIND, CheckTools::route)
                .title("Find a route")
                .description("Finds the cheapest way between two cells for a walker, through cells the map and "
                        + "other modules make walkable, or says that none is within reach.")
                .intent(ToolIntent.READ)
                .idempotent(true);
        module.resource(MapAgent.MAP_TMX, new MapTmxResource())
                .title("Map as TMX")
                .description("A whole map as the TMX file Tiled opens");
        module.prompt(MapAgent.CHECK_MAP, new CheckMapPrompt())
                .title("Check this map")
                .description("Asks the model to check one map for problems and report them before changing "
                        + "anything");
    }
}
