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

package de.splatgames.parison.map.tiled;

import de.splatgames.parison.module.api.format.DecodeBudget;
import org.jetbrains.annotations.NotNull;

/**
 * The cells one file may decode, claimed before anything is allocated for them.
 *
 * <p>A TMX file says how many cells each layer and chunk has; compressed data can claim far more than the file holds.
 * Every layer and chunk claims its cells here before its data is decoded or its cells are placed: at most
 * {@value #MAX_CELLS} for the whole file, which as 32-bit cells is the 48 MiB the server lets a document handled whole
 * hold, and eight bytes per cell (the decoded array and the grid it fills) from the budget the import or export shares
 * among all its documents. A claim that does not fit refuses the file with a message, before memory is spent.
 *
 * <p>A budget belongs to one call of a format and one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CellBudget {

    /**
     * The most cells one file may decode: 12 Mi, 48 MiB of 32-bit cells.
     */
    public static final long MAX_CELLS = 12L * 1024 * 1024;

    /**
     * The bytes one decoded cell holds while it is read: the decoded array and the grid.
     */
    private static final long BYTES_PER_CELL = 8;

    /**
     * The budget of the import or export.
     */
    @NotNull
    private final DecodeBudget shared;

    /**
     * The cells this file may still decode.
     */
    private long left = MAX_CELLS;

    /**
     * Creates the budget of one file.
     *
     * @param shared the budget of the import or export
     */
    CellBudget(@NotNull final DecodeBudget shared) {
        this.shared = shared;
    }

    /**
     * Claims cells before they are decoded.
     *
     * @param cells the cells about to be decoded
     * @param what  what claims them, for the message, such as {@code <layer> Ground}
     * @throws TiledException if the file or the import has no room for them
     */
    public void claim(final long cells, @NotNull final String what) {
        if (cells < 0 || cells > this.left) {
            throw new TiledException(what + " holds " + cells + " cells, more than the " + MAX_CELLS
                    + " a file may hold in all");
        }
        if (!this.shared.claim(cells * BYTES_PER_CELL)) {
            throw new TiledException(what + " holds " + cells + " cells, more than the import has room for");
        }
        this.left -= cells;
    }
}
