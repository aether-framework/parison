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
package de.splatgames.parison.module.api.tool.edit;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Adds painted cells of one layer of a grid to a call's {@link ToolEdits}.
 *
 * <p>Painting works as it does for people: the last write of a cell wins, and whoever painted the cell before is told,
 * naming the agent. The base still matters: where the host keeps the agent's cells as a suggestion, a suggestion whose
 * cells no longer hold their base is out of date and cannot be accepted.
 *
 * <p>Instances are confined to the call's thread. Parison implements the interface.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Edit.CellEdit
 */
@ApiStatus.NonExtendable
public interface CellEdits {

    /**
     * Paints one cell.
     *
     * @param x     the column
     * @param y     the row
     * @param base  the value the tool read in the cell, an unsigned 32-bit number; 0 for an empty cell
     * @param value the new value, an unsigned 32-bit number; 0 clears the cell
     * @return these cell edits
     * @throws IllegalArgumentException if {@code base} or {@code value} is outside 0 to {@link Edit.CellEdit#MAX_VALUE}
     */
    @NotNull
    @Contract("_, _, _, _ -> this")
    CellEdits paint(final int x, final int y, final long base, final long value);
}
