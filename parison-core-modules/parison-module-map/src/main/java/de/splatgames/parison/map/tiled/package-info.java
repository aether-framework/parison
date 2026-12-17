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
 * Tiled's file formats for maps, tilesets, worlds and project types: TMX, TSX, {@code .world} and
 * {@code .tiled-project}, read into the Map module's records and written back byte for byte.
 *
 * <p>Each format is one class: {@link de.splatgames.parison.map.tiled.TmxFormat} for maps,
 * {@link de.splatgames.parison.map.tiled.TsxFormat} for tilesets (both also for Tiled 1.9 and 1.8, chosen by
 * {@link de.splatgames.parison.map.tiled.Target}), {@link de.splatgames.parison.map.tiled.WorldFormat} and
 * {@link de.splatgames.parison.map.tiled.ProjectFormat}. They share what every Tiled file needs: the context of one
 * read or write with its paths and references ({@link de.splatgames.parison.map.tiled.Io}), the budget of cells a file
 * may decode ({@link de.splatgames.parison.map.tiled.CellBudget}), tile data in CSV and base64
 * ({@link de.splatgames.parison.map.tiled.Cells}), numbers as Qt writes them
 * ({@link de.splatgames.parison.map.tiled.TiledNumbers}), and the object ids of {@code object} properties
 * ({@link de.splatgames.parison.map.tiled.ObjectRefs}). The XML files are read and written by
 * {@link de.splatgames.parison.map.tiled.xml}, the JSON files by {@link de.splatgames.parison.map.tiled.json}.
 *
 * <p>A file that cannot be read throws {@link de.splatgames.parison.map.tiled.TiledException} inside the readers; each
 * format catches it and answers with an error result naming the file. The formats are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.map.tiled.TmxFormat
 */
package de.splatgames.parison.map.tiled;
