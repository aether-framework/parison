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

import de.splatgames.parison.map.agent.MapReader.OpenMap;
import de.splatgames.parison.map.api.agent.MapReading;
import de.splatgames.parison.map.api.agent.MapReading.Area;
import de.splatgames.parison.map.api.agent.MapReading.CellsRead;
import de.splatgames.parison.map.api.agent.MapReading.LayerInfo;
import de.splatgames.parison.map.api.agent.MapReading.ListMaps;
import de.splatgames.parison.map.api.agent.MapReading.MapInfo;
import de.splatgames.parison.map.api.agent.MapReading.MapList;
import de.splatgames.parison.map.api.agent.MapReading.ObjectView;
import de.splatgames.parison.map.api.agent.MapReading.ObjectsRead;
import de.splatgames.parison.map.api.agent.MapReading.ReadCells;
import de.splatgames.parison.map.api.agent.MapReading.ReadMap;
import de.splatgames.parison.map.api.agent.MapReading.ReadObjects;
import de.splatgames.parison.map.api.agent.MapReading.TilesetInfo;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.geometry.CellRect;
import de.splatgames.parison.map.api.layer.DataLayerSpec;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import de.splatgames.parison.map.service.MapGeometry;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolResult;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * The reading tools of the Map module: list maps, read a map's head, the cells of a region and objects.
 *
 * <p>Each reads only what its answer needs: a region of cells reads the chunks that overlap it, objects are read
 * layer by layer. The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ReadTools {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private ReadTools() {
    }

    /**
     * Lists the maps the caller may read whose name contains a text.
     *
     * @param call the call
     * @return the maps, by name
     */
    @NotNull
    public static ToolResult<MapList> maps(@NotNull final ToolCall<ListMaps> call) {
        final String text = call.input().name().toLowerCase(Locale.ROOT);
        final List<MapList.Listed> found = new ArrayList<>();
        boolean more = false;
        for (final ListedDocument map : MapReader.of(call).maps()) {
            if (!map.name().toLowerCase(Locale.ROOT).contains(text)) {
                continue;
            }
            if (found.size() == call.input().limit()) {
                more = true;
                break;
            }
            found.add(new MapList.Listed(map.id(), map.name()));
        }
        return ToolResult.of(new MapList(found, more));
    }

    /**
     * Reads a map's size, layers, tilesets and properties.
     *
     * @param call the call
     * @return the map's head as agents see it
     * @throws ToolFailure if the caller has no such map to read
     */
    @NotNull
    public static ToolResult<MapInfo> map(@NotNull final ToolCall<ReadMap> call) throws ToolFailure {
        final OpenMap map = MapReader.of(call).open(call.input().map());
        final MapHead head = map.head();
        final LayerTree tree = new LayerTree(head);
        final List<LayerInfo> layers = new ArrayList<>();
        for (final Layer layer : tree.layers()) {
            final DataLayerSpec spec = layer.kind() == LayerKind.DATA ? layer.spec().orElse(new DataLayerSpec(1, 1,
                    List.of())) : null;
            layers.add(new LayerInfo(layer.id(), layer.name(), layer.kind(), tree.group(layer.id()), layer.visible(),
                    tree.locked(layer.id()), spec == null ? 1 : Math.max(1, spec.subdivision()),
                    spec == null ? 0 : spec.bits()));
        }
        final List<TilesetInfo> tilesets = new ArrayList<>();
        for (int index = 0; index < head.tilesets().size(); index++) {
            final TilesetUse use = head.tilesets().get(index);
            tilesets.add(new TilesetInfo(tilesetName(use), use.firstGid(), head.rangeEnd(index) - 1));
        }
        return ToolResult.of(new MapInfo(map.id(), map.name(), head.orientation(), head.width(), head.height(),
                head.tileWidth(), head.tileHeight(), head.infinite(), layers, tilesets,
                ObjectViews.properties(head.properties())));
    }

    /**
     * Reads the cells of a rectangle of one tile or data layer.
     *
     * @param call the call
     * @return the cells, row by row
     * @throws ToolFailure if the caller has no such map, the layer holds no cells, or the region is too large
     */
    @NotNull
    public static ToolResult<CellsRead> cells(@NotNull final ToolCall<ReadCells> call) throws ToolFailure {
        final ReadCells input = call.input();
        if ((long) input.width() * input.height() > MapReading.MAX_CELLS) {
            throw new ToolFailure("A region holds at most " + MapReading.MAX_CELLS + " cells; " + input.width()
                    + " by " + input.height() + " is " + (long) input.width() * input.height()
                    + ". Read it in smaller pieces");
        }
        final MapReader reader = MapReader.of(call);
        final OpenMap map = reader.open(input.map());
        final Layer layer = new LayerTree(map.head()).require(input.layer(), LayerKind.TILES, LayerKind.DATA);
        final CellRect area = region(input.x(), input.y(), input.width(), input.height());
        final Grid grid = reader.cells(map, LayerTree.gridKind(layer), layer.id(), area);
        final List<List<Long>> rows = new ArrayList<>(area.height());
        int filled = 0;
        for (int row = 0; row < area.height(); row++) {
            final List<Long> values = new ArrayList<>(area.width());
            for (int column = 0; column < area.width(); column++) {
                final long value = Integer.toUnsignedLong(grid.get(area.x() + column, area.y() + row));
                if (value != 0) {
                    filled++;
                }
                values.add(value);
            }
            rows.add(values);
        }
        return ToolResult.of(new CellsRead(map.id(), layer.id(), area.x(), area.y(), rows, filled));
    }

    /**
     * Reads objects by layer, region and name.
     *
     * @param call the call
     * @return the objects, by layer and in their order
     * @throws ToolFailure if the caller has no such map, or the layer is no object layer
     */
    @NotNull
    public static ToolResult<ObjectsRead> objects(@NotNull final ToolCall<ReadObjects> call) throws ToolFailure {
        final ReadObjects input = call.input();
        final MapReader reader = MapReader.of(call);
        final OpenMap map = reader.open(input.map());
        final LayerTree tree = new LayerTree(map.head());
        final List<Layer> layers = new ArrayList<>();
        if (input.layer().isPresent()) {
            layers.add(tree.require(input.layer().get(), LayerKind.OBJECTS));
        } else {
            tree.layers().stream().filter(layer -> layer.kind() == LayerKind.OBJECTS).forEach(layers::add);
        }
        final CellRect area = input.area().map(ReadTools::region).orElse(null);
        final String name = input.name().map(text -> text.toLowerCase(Locale.ROOT)).orElse("");
        final MapGeometry geometry = new MapGeometry(map.head());
        final List<ObjectView> found = new ArrayList<>();
        for (final Layer layer : layers) {
            final List<Map.Entry<String, MapObject>> ordered = new ArrayList<>(reader.objects(map, layer.id())
                    .objects().entrySet());
            ordered.sort(Comparator.comparing((Map.Entry<String, MapObject> entry) -> entry.getValue().order())
                    .thenComparing(Map.Entry::getKey));
            for (final Map.Entry<String, MapObject> entry : ordered) {
                final MapObject object = entry.getValue();
                final CellPoint cell = geometry.cellOf(object);
                if ((area != null && !area.contains(cell)) || (!name.isEmpty()
                        && !object.name().toLowerCase(Locale.ROOT).contains(name)
                        && !object.type().toLowerCase(Locale.ROOT).contains(name))) {
                    continue;
                }
                if (found.size() == input.limit()) {
                    return ToolResult.of(new ObjectsRead(found, true));
                }
                found.add(ObjectViews.view(layer.id(), entry.getKey(), object, cell));
            }
        }
        return ToolResult.of(new ObjectsRead(found, false));
    }

    /**
     * Returns an area as a rectangle of cells.
     *
     * @param area the area
     * @return the rectangle
     * @throws IllegalArgumentException never for an area within its bounds
     */
    @NotNull
    private static CellRect region(@NotNull final Area area) {
        return new CellRect(area.x(), area.y(), area.width(), area.height());
    }

    /**
     * Returns a region of cells inside the grid.
     *
     * @param x      the left column
     * @param y      the top row
     * @param width  the columns
     * @param height the rows
     * @return the region
     * @throws ToolFailure if the region reaches beyond the grid
     */
    @NotNull
    static CellRect region(final int x, final int y, final int width, final int height) throws ToolFailure {
        if ((long) x + width > Grid.MAX_COORDINATE || (long) y + height > Grid.MAX_COORDINATE) {
            throw new ToolFailure("The region at " + x + "," + y + " of " + width + " by " + height
                    + " reaches beyond the largest cell, " + (Grid.MAX_COORDINATE - 1));
        }
        return new CellRect(x, y, width, height);
    }

    /**
     * Names a tileset of a map.
     *
     * @param use the tileset's use
     * @return its embedded name, or its file name
     */
    @NotNull
    private static String tilesetName(@NotNull final TilesetUse use) {
        if (use.embedded().isPresent() && !use.embedded().get().name().isEmpty()) {
            return use.embedded().get().name();
        }
        final String source = use.source();
        return source.substring(Math.max(source.lastIndexOf('/'), source.lastIndexOf('\\')) + 1);
    }
}
