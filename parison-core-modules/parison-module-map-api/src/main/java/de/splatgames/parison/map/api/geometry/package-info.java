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

/**
 * Cells and rectangles of cells on a map's grid, the coordinates the service {@link de.splatgames.parison.map.api.Maps}
 * answers in.
 *
 * <p>{@link CellPoint} names one cell by column and row, {@link CellRect} a rectangle of them. Both count cells as
 * Tiled numbers them for the map's orientation; on an infinite map they may be negative.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CellRect
 */
package de.splatgames.parison.map.api.geometry;
