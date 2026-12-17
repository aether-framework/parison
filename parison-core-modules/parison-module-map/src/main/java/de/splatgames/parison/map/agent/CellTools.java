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
import de.splatgames.parison.map.api.agent.CellWriting.CellsWritten;
import de.splatgames.parison.map.api.agent.CellWriting.EraseCells;
import de.splatgames.parison.map.api.agent.CellWriting.PaintCells;
import de.splatgames.parison.map.api.geometry.CellRect;
import de.splatgames.parison.map.api.layer.DataLayerSpec;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.module.api.tool.edit.CellEdits;
import de.splatgames.parison.module.api.tool.edit.ToolEdits;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * The cell tools of the Map module: paint and erase cells of one tile or data layer.
 *
 * <p>A call is checked whole before it proposes anything: the layer exists, holds cells and is not locked, every cell
 * lies in a finite map's bounds and names each coordinate once, every value is a tile of the map or fits the data
 * layer's bits, and every cell still holds the value the agent read. Any failure changes nothing. A call proposes one
 * edit per cell that changes, all of one layer, at most
 * {@value de.splatgames.parison.map.api.agent.MapReading#MAX_CELLS}, so Parison sends them as one live operation.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CellTools {

    /**
     * The bit of a cell that rotates a hexagonal tile by 120 degrees, which Tiled clears on other orientations.
     */
    private static final long HEXAGONAL_ROTATION = 0x1000_0000L;

    /**
     * The most changed cells a refusal names.
     */
    private static final int NAMED = 10;

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private CellTools() {
    }

    /**
     * Paints cells.
     *
     * @param call the call
     * @return how many cells change
     * @throws ToolFailure if the call cannot be written as asked; nothing changes then
     */
    @NotNull
    public static ToolResult<CellsWritten> paint(@NotNull final ToolCall<PaintCells> call) throws ToolFailure {
        final List<Cell> cells = new ArrayList<>(call.input().cells().size());
        for (final PaintCells.Paint paint : call.input().cells()) {
            cells.add(new Cell(paint.x(), paint.y(), paint.was(), paint.value()));
        }
        return write(call, call.input().map(), call.input().layer(), cells);
    }

    /**
     * Empties cells.
     *
     * @param call the call
     * @return how many cells change
     * @throws ToolFailure if the call cannot be written as asked; nothing changes then
     */
    @NotNull
    public static ToolResult<CellsWritten> erase(@NotNull final ToolCall<EraseCells> call) throws ToolFailure {
        final List<Cell> cells = new ArrayList<>(call.input().cells().size());
        for (final EraseCells.Erase erase : call.input().cells()) {
            cells.add(new Cell(erase.x(), erase.y(), erase.was(), 0));
        }
        return write(call, call.input().map(), call.input().layer(), cells);
    }

    /**
     * Checks cells against the map and proposes the ones that change.
     *
     * @param call    the call
     * @param mapId   the map's id
     * @param layerId the layer's id
     * @param cells   the cells with what the agent read and the value to write
     * @return how many cells change
     * @throws ToolFailure if the call cannot be written as asked
     */
    @NotNull
    private static ToolResult<CellsWritten> write(@NotNull final ToolCall<?> call,
                                                  @NotNull final String mapId,
                                                  @NotNull final String layerId,
                                                  @NotNull final List<Cell> cells) throws ToolFailure {
        if (cells.isEmpty()) {
            throw new ToolFailure("The call names no cells");
        }
        final MapReader reader = MapReader.of(call);
        final OpenMap map = reader.open(mapId);
        final MapHead head = map.head();
        final Layer layer = new LayerTree(head).requireWritable(layerId, LayerKind.TILES, LayerKind.DATA);
        final Set<Long> seen = new HashSet<>();
        int left = Integer.MAX_VALUE;
        int top = Integer.MAX_VALUE;
        int right = Integer.MIN_VALUE;
        int bottom = Integer.MIN_VALUE;
        for (final Cell cell : cells) {
            if (!seen.add(((long) cell.x() << 32) | (cell.y() & 0xFFFF_FFFFL))) {
                throw new ToolFailure("The cell " + cell.x() + "," + cell.y() + " is named twice; name each cell "
                        + "once");
            }
            checkPlace(head, layer, cell);
            checkValue(head, layer, cell.value());
            left = Math.min(left, cell.x());
            top = Math.min(top, cell.y());
            right = Math.max(right, cell.x());
            bottom = Math.max(bottom, cell.y());
        }
        final PartKind<GridChunk> kind = LayerTree.gridKind(layer);
        final Grid grid = reader.cells(map, kind, layer.id(), new CellRect(left, top, right - left + 1,
                bottom - top + 1));
        final List<String> changed = new ArrayList<>();
        for (final Cell cell : cells) {
            final long now = Integer.toUnsignedLong(grid.get(cell.x(), cell.y()));
            if (now != cell.was()) {
                if (changed.size() < NAMED) {
                    changed.add(cell.x() + "," + cell.y() + " holds " + now + ", not " + cell.was());
                } else if (changed.size() == NAMED) {
                    changed.add("more");
                }
            }
        }
        if (!changed.isEmpty()) {
            throw new ToolFailure("Cells changed since they were read, so nothing was written: "
                    + String.join("; ", changed) + ". Read them again with cells_read and decide anew");
        }
        final ToolEdits edits = call.edits();
        final CellEdits layerEdits = edits.cells(map.ref(), kind, layer.id());
        int written = 0;
        for (final Cell cell : cells) {
            if (cell.was() != cell.value()) {
                layerEdits.paint(cell.x(), cell.y(), cell.was(), cell.value());
                written++;
            }
        }
        return ToolResult.of(new CellsWritten(written, cells.size() - written), edits);
    }

    /**
     * Checks that a cell lies in a finite map's layer.
     *
     * @param head  the map's head
     * @param layer the layer
     * @param cell  the cell
     * @throws ToolFailure if the map is finite and the cell lies outside it
     */
    private static void checkPlace(@NotNull final MapHead head, @NotNull final Layer layer, @NotNull final Cell cell)
            throws ToolFailure {
        if (head.infinite()) {
            return;
        }
        final int width;
        final int height;
        if (layer.kind() == LayerKind.TILES) {
            width = layer.width();
            height = layer.height();
        } else {
            final int sub = Math.max(1, spec(layer).subdivision());
            width = (int) Math.min((long) head.width() * sub, Grid.MAX_COORDINATE);
            height = (int) Math.min((long) head.height() * sub, Grid.MAX_COORDINATE);
        }
        if (cell.x() < 0 || cell.y() < 0 || cell.x() >= width || cell.y() >= height) {
            throw new ToolFailure("The cell " + cell.x() + "," + cell.y() + " lies outside the layer, whose cells "
                    + "run from 0,0 to " + (width - 1) + "," + (height - 1));
        }
    }

    /**
     * Checks that a value can be written into a layer.
     *
     * @param head  the map's head
     * @param layer the layer
     * @param value the value; 0 empties the cell
     * @throws ToolFailure if the value names no tile of the map, or does not fit the data layer's bits
     */
    private static void checkValue(@NotNull final MapHead head, @NotNull final Layer layer, final long value)
            throws ToolFailure {
        if (value == 0) {
            return;
        }
        if (layer.kind() == LayerKind.DATA) {
            final int bits = spec(layer).bits();
            if (value >= 1L << bits) {
                throw new ToolFailure("The data layer " + layer.id() + " holds values of " + bits + " bits, up to "
                        + ((1L << bits) - 1) + "; " + value + " does not fit");
            }
            return;
        }
        final boolean hexagonal = "hexagonal".equals(head.orientation());
        final long gid = value & TilesetUse.MAX_GID;
        if ((!hexagonal && (value & HEXAGONAL_ROTATION) != 0) || gid == 0 || head.tilesetOf(gid) < 0) {
            throw new ToolFailure("The value " + value + " shows no tile of the map's tilesets; map_read lists "
                    + "the gids each tileset covers");
        }
    }

    /**
     * Returns what a data layer's cells mean.
     *
     * @param layer the data layer
     * @return its spec, or one bit per tile when it has none
     */
    @NotNull
    private static DataLayerSpec spec(@NotNull final Layer layer) {
        return layer.spec().orElse(new DataLayerSpec(1, 1, List.of()));
    }

    /**
     * One cell to write.
     *
     * @param x     the column
     * @param y     the row
     * @param was   the value the agent read
     * @param value the value to write
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Cell(int x, int y, long was, long value) {
    }
}
