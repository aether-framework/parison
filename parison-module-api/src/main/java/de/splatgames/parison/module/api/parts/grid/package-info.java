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
 * Grids of 32-bit cells without fixed bounds, such as the tile layers and data layers of a map, stored as parts of a
 * document in chunks.
 *
 * <p>A {@link Grid} holds the cells of one layer; {@link Grid#kind(String)} names the part kind whose parts are its
 * {@link GridChunk}s. A {@link GridRule} decides whether a live {@link GridEdit} may be applied.
 *
 * <p>Grid chunks and edits are immutable and thread-safe, and Parison calls a rule on any thread. A grid is mutable and
 * not thread-safe; keep it confined to one thread or copy it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.module.api.parts.DocumentParts
 */
package de.splatgames.parison.module.api.parts.grid;
