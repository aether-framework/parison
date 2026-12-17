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

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.List;

/**
 * The inputs and outputs of the Map module's cell tools: {@link MapAgent#CELLS_PAINT} and
 * {@link MapAgent#CELLS_ERASE}.
 *
 * <p>Every cell names the value it held when the agent read it ({@code was}). A call whose cells no longer all hold
 * what the agent read changes nothing and names the cells that changed, so an agent never paints over a stroke it has
 * not seen; it reads them again and decides. A call writes at most {@value MapReading#MAX_CELLS} cells of one layer,
 * which travel as one live operation: the people looking at the map see them arrive at once, like one stroke.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CellWriting {

    /**
     * The greatest cell value: an unsigned 32-bit number.
     */
    public static final long MAX_VALUE = 0xFFFF_FFFFL;

    /**
     * Prevents instantiation; the class only holds records.
     */
    private CellWriting() {
    }

    /**
     * The input of {@link MapAgent#CELLS_PAINT}.
     *
     * @param map   the map's id
     * @param layer the tile or data layer's id
     * @param cells the cells to paint, each once
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record PaintCells(@ToolField("Id of the map") String map,
                             @ToolField("Id of a tile or data layer, as map_read returned it") String layer,
                             @ToolField(value = "The cells to paint, each cell at most once, at most 4096",
                                     maxItems = MapReading.MAX_CELLS) List<Paint> cells) {

        /**
         * One cell to paint.
         *
         * @param x     the column
         * @param y     the row
         * @param was   the value the cell held when it was read; 0 for an empty cell
         * @param value the value to paint, not 0
         * @author Erik Pförtner
         * @since 0.1.0
         */
        public record Paint(@ToolField(value = "Column", min = -16_777_216, max = 16_777_215) int x,
                            @ToolField(value = "Row", min = -16_777_216, max = 16_777_215) int y,
                            @ToolField(value = "The value the cell held when read; 0 for an empty cell", min = 0,
                                    max = MAX_VALUE) long was,
                            @ToolField(value = "The value to paint: a tile's gid with its flip bits, or a data "
                                    + "value; not 0, which cells_erase writes", min = 1, max = MAX_VALUE,
                                    example = "17") long value) {
        }
    }

    /**
     * The input of {@link MapAgent#CELLS_ERASE}.
     *
     * @param map   the map's id
     * @param layer the tile or data layer's id
     * @param cells the cells to empty, each once
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record EraseCells(@ToolField("Id of the map") String map,
                             @ToolField("Id of a tile or data layer, as map_read returned it") String layer,
                             @ToolField(value = "The cells to empty, each cell at most once, at most 4096",
                                     maxItems = MapReading.MAX_CELLS) List<Erase> cells) {

        /**
         * One cell to empty.
         *
         * @param x   the column
         * @param y   the row
         * @param was the value the cell held when it was read
         * @author Erik Pförtner
         * @since 0.1.0
         */
        public record Erase(@ToolField(value = "Column", min = -16_777_216, max = 16_777_215) int x,
                            @ToolField(value = "Row", min = -16_777_216, max = 16_777_215) int y,
                            @ToolField(value = "The value the cell held when read", min = 0, max = MAX_VALUE)
                            long was) {
        }
    }

    /**
     * The output of both cell tools.
     *
     * @param written   how many cells the call proposed to change
     * @param unchanged how many cells already held the value asked for, and were left alone
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record CellsWritten(@ToolField("How many cells the call changes") int written,
                               @ToolField("How many cells already held the value asked for") int unchanged) {
    }
}
