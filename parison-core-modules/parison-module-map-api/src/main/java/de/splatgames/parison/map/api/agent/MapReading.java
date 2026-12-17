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

import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.module.api.tool.ToolField;
import java.util.List;
import java.util.Optional;

/**
 * The inputs and outputs of the Map module's reading tools: {@link MapAgent#MAPS_LIST}, {@link MapAgent#MAP_READ},
 * {@link MapAgent#CELLS_READ} and {@link MapAgent#OBJECTS_READ}.
 *
 * <p>An agent finds a map with the first, learns its layers and tilesets with the second, and then reads cells and
 * objects region by region, so a map of any size is read in pieces it can hold. Coordinates are cells of the layer's
 * grid: tiles for a tile layer, the finer cells of a data layer for a data layer. A cell value is an unsigned 32-bit
 * number: a tile's gid with its flip bits, or 0 for an empty cell.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapReading {

    /**
     * The most cells one region read or write covers: what one live grid operation carries.
     */
    public static final int MAX_CELLS = 4096;

    /**
     * The most cells across or down a region read.
     */
    public static final int MAX_SIDE = 256;

    /**
     * Prevents instantiation; the class only holds records.
     */
    private MapReading() {
    }

    /**
     * The input of {@link MapAgent#MAPS_LIST}.
     *
     * @param name  text the map's name contains, ignoring case; empty for every map
     * @param limit the most maps to return
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ListMaps(
            @ToolField(value = "Text the map's name contains, ignoring case; empty for every map", maxLength = 200,
                    example = "village") String name,
            @ToolField(value = "The most maps to return", min = 1, max = 200, example = "50") int limit) {
    }

    /**
     * The output of {@link MapAgent#MAPS_LIST}.
     *
     * @param maps the maps found, by name
     * @param more whether more maps matched than the limit let through
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record MapList(@ToolField("The maps found, by name") List<Listed> maps,
                          @ToolField("Whether more maps matched than the limit let through") boolean more) {

        /**
         * One map found.
         *
         * @param map  the map's id
         * @param name the map's name
         * @author Erik Pförtner
         * @since 0.1.0
         */
        public record Listed(@ToolField("Id of the map, for the other map tools") String map,
                             @ToolField("Name of the map") String name) {
        }
    }

    /**
     * The input of {@link MapAgent#MAP_READ}.
     *
     * @param map the map's id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ReadMap(@ToolField("Id of the map, as maps_list returned it") String map) {
    }

    /**
     * The output of {@link MapAgent#MAP_READ}: everything of a map but its cells and objects.
     *
     * @param map         the map's id
     * @param name        the map's name
     * @param orientation the orientation, such as {@code orthogonal}
     * @param width       the columns; meaningless for an infinite map
     * @param height      the rows; meaningless for an infinite map
     * @param tileWidth   the width of a cell in pixels
     * @param tileHeight  the height of a cell in pixels
     * @param infinite    whether the map has no fixed size
     * @param layers      every layer, groups first and their layers after them, in drawing order
     * @param tilesets    the tilesets with the gids they cover
     * @param properties  the map's custom properties
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record MapInfo(@ToolField("Id of the map") String map,
                          @ToolField("Name of the map") String name,
                          @ToolField(value = "Orientation of the grid", example = "orthogonal") String orientation,
                          @ToolField("Columns; meaningless for an infinite map") int width,
                          @ToolField("Rows; meaningless for an infinite map") int height,
                          @ToolField("Width of a cell in pixels") int tileWidth,
                          @ToolField("Height of a cell in pixels") int tileHeight,
                          @ToolField("Whether the map has no fixed size; its cells may lie anywhere, also at "
                                  + "negative coordinates") boolean infinite,
                          @ToolField("Every layer in drawing order, a group before the layers inside it")
                          List<LayerInfo> layers,
                          @ToolField("The tilesets; a cell value between first and last gid shows one of its tiles")
                          List<TilesetInfo> tilesets,
                          @ToolField("The map's custom properties") List<PropertyView> properties) {
    }

    /**
     * One layer of a map.
     *
     * @param id      the layer's stable id, which the cell and object tools take
     * @param name    the layer's name, as people see it
     * @param kind    what the layer holds
     * @param group   the id of the group the layer is in; empty at the top
     * @param visible whether the layer is shown
     * @param locked  whether the layer, or a group around it, is locked; nobody may change a locked layer
     * @param cells   for a data layer, how many cells one tile is divided into across and down; 1 otherwise
     * @param bits    for a data layer, the bits a cell value has; 0 otherwise
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record LayerInfo(@ToolField("Stable id of the layer, for the cell and object tools") String id,
                            @ToolField("Name of the layer, as people see it") String name,
                            @ToolField("What the layer holds: TILES and DATA hold cells, OBJECTS objects")
                            LayerKind kind,
                            @ToolField("Id of the group the layer is in; absent at the top") Optional<String> group,
                            @ToolField("Whether the layer is shown") boolean visible,
                            @ToolField("Whether the layer or a group around it is locked; nobody may change it")
                            boolean locked,
                            @ToolField("For a data layer, the cells one tile is divided into across and down; else 1")
                            int cells,
                            @ToolField("For a data layer, the bits of a cell value; else 0") int bits) {
    }

    /**
     * One tileset of a map, with the gids it covers.
     *
     * @param name     the tileset's name, its file name for one in a file of its own
     * @param firstGid the first gid of its tiles
     * @param lastGid  the last gid of its tiles
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record TilesetInfo(@ToolField("Name of the tileset") String name,
                              @ToolField("Gid of its first tile") long firstGid,
                              @ToolField("Gid of its last tile") long lastGid) {
    }

    /**
     * A custom property as text.
     *
     * @param name  the property's name
     * @param type  its type, such as {@code string}, {@code int}, {@code bool} or a custom class
     * @param value its value as text; empty for a class property, whose members are not shown
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record PropertyView(@ToolField("Name of the property") String name,
                               @ToolField(value = "Type of the property", example = "string") String type,
                               @ToolField("Value of the property as text") String value) {
    }

    /**
     * The input of {@link MapAgent#CELLS_READ}: a rectangle of one layer.
     *
     * @param map    the map's id
     * @param layer  the layer's id
     * @param x      the left column
     * @param y      the top row
     * @param width  the columns
     * @param height the rows
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ReadCells(@ToolField("Id of the map") String map,
                            @ToolField("Id of a tile or data layer, as map_read returned it") String layer,
                            @ToolField(value = "Left column of the region", min = -16_777_216, max = 16_777_215)
                            int x,
                            @ToolField(value = "Top row of the region", min = -16_777_216, max = 16_777_215) int y,
                            @ToolField(value = "Columns of the region; width times height is at most 4096",
                                    min = 1, max = MAX_SIDE) int width,
                            @ToolField(value = "Rows of the region; width times height is at most 4096",
                                    min = 1, max = MAX_SIDE) int height) {
    }

    /**
     * The output of {@link MapAgent#CELLS_READ}.
     *
     * @param map    the map's id
     * @param layer  the layer's id
     * @param x      the left column
     * @param y      the top row
     * @param rows   the cell values, one list per row from the top, each from the left
     * @param filled how many of the cells are not empty
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record CellsRead(@ToolField("Id of the map") String map,
                            @ToolField("Id of the layer") String layer,
                            @ToolField("Left column of the region") int x,
                            @ToolField("Top row of the region") int y,
                            @ToolField("Cell values row by row from the top, each row from the left; 0 is empty")
                            List<List<Long>> rows,
                            @ToolField("How many of the cells are not empty") int filled) {
    }

    /**
     * The input of {@link MapAgent#OBJECTS_READ}.
     *
     * @param map   the map's id
     * @param layer the object layer's id; empty for every object layer
     * @param area  the cells the objects' positions lie in; empty for the whole map
     * @param name  text the object's name or class contains, ignoring case; empty for every object
     * @param limit the most objects to return
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ReadObjects(@ToolField("Id of the map") String map,
                              @ToolField("Id of an object layer; absent for every object layer") Optional<String> layer,
                              @ToolField("Only objects whose position lies in these cells; absent for the whole map")
                              Optional<Area> area,
                              @ToolField(value = "Text the object's name or class contains, ignoring case",
                                      maxLength = 200) Optional<String> name,
                              @ToolField(value = "The most objects to return", min = 1, max = 500, example = "100")
                              int limit) {
    }

    /**
     * A rectangle of cells.
     *
     * @param x      the left column
     * @param y      the top row
     * @param width  the columns
     * @param height the rows
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Area(@ToolField(value = "Left column", min = -16_777_216, max = 16_777_215) int x,
                       @ToolField(value = "Top row", min = -16_777_216, max = 16_777_215) int y,
                       @ToolField(value = "Columns", min = 1, max = 16_777_216) int width,
                       @ToolField(value = "Rows", min = 1, max = 16_777_216) int height) {
    }

    /**
     * The output of {@link MapAgent#OBJECTS_READ}.
     *
     * @param objects the objects found, by layer and then in their order in the layer
     * @param more    whether more objects matched than the limit let through
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ObjectsRead(@ToolField("The objects found, by layer and in their order") List<ObjectView> objects,
                              @ToolField("Whether more objects matched than the limit let through") boolean more) {
    }

    /**
     * One object as an agent sees it.
     *
     * @param layer      the object layer's id
     * @param id         the object's stable id
     * @param seen       a short fingerprint of the whole object, which a change or removal names to show what it
     *                   read
     * @param tmxId      the id Tiled shows for the object
     * @param name       the name
     * @param type       the class
     * @param shape      the shape
     * @param x          the horizontal position in pixels
     * @param y          the vertical position in pixels
     * @param width      the width in pixels
     * @param height     the height in pixels
     * @param rotation   the rotation in degrees, clockwise
     * @param gid        the tile a tile object shows, with its flip bits; 0 for none
     * @param visible    whether the object is shown
     * @param column     the column of the cell its position lies in
     * @param row        the row of the cell its position lies in
     * @param properties the custom properties
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ObjectView(@ToolField("Id of the object layer") String layer,
                             @ToolField("Stable id of the object") String id,
                             @ToolField("Fingerprint of the object as read; a change or removal names it") String seen,
                             @ToolField("The id Tiled shows for the object") int tmxId,
                             @ToolField("Name") String name,
                             @ToolField("Class") String type,
                             @ToolField("Shape") ObjectShape shape,
                             @ToolField("Horizontal position in pixels") double x,
                             @ToolField("Vertical position in pixels") double y,
                             @ToolField("Width in pixels") double width,
                             @ToolField("Height in pixels") double height,
                             @ToolField("Rotation in degrees, clockwise") double rotation,
                             @ToolField("Tile of a tile object with its flip bits; 0 for none") long gid,
                             @ToolField("Whether the object is shown") boolean visible,
                             @ToolField("Column of the cell the position lies in") int column,
                             @ToolField("Row of the cell the position lies in") int row,
                             @ToolField("Custom properties") List<PropertyView> properties) {
    }
}
