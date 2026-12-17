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

package de.splatgames.parison.map.api.extension;

import de.splatgames.parison.map.api.geometry.CellRect;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * The cells of an area a {@link WalkabilitySource} marks as blocked.
 *
 * <p>Marks outside {@link #area()} are ignored. Instances are confined to the call that hands them over; Parison
 * implements the interface.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface BlockedCells {

    /**
     * Returns the area to mark.
     *
     * @return the area
     */
    @NotNull
    CellRect area();

    /**
     * Blocks a cell.
     *
     * @param x the column
     * @param y the row
     */
    void block(final int x, final int y);

    /**
     * Blocks every cell of a rectangle that lies in the area.
     *
     * @param cells the rectangle
     * @throws NullPointerException if {@code cells} is {@code null}
     */
    void block(@NotNull final CellRect cells);

    /**
     * Tells whether a cell is blocked so far, by the built-in sources or one asked before.
     *
     * @param x the column
     * @param y the row
     * @return {@code true} if the cell is blocked or lies outside the area
     */
    boolean blocked(final int x, final int y);
}
