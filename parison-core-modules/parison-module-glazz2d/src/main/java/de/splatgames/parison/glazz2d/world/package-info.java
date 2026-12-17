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
 * The format "Glazz2D world": a map split into the chunk files, the world file and the collision bitfields the engine
 * loads, byte for byte as the engine's pipeline has always written them.
 *
 * <p>{@link de.splatgames.parison.glazz2d.world.WorldExport} is the format and writes the export. {@link
 * de.splatgames.parison.glazz2d.world.ChunkSplit} splits the map's TMX file into chunks of 64 by 64 tiles and places
 * each object in its chunk, and {@link de.splatgames.parison.glazz2d.world.ContentBounds} finds the part of an infinite
 * map that holds something. {@link de.splatgames.parison.glazz2d.world.XmlTree} and {@link
 * de.splatgames.parison.glazz2d.world.JsonText} read and write XML and JSON text exactly as the engine's pipeline does;
 * the collision masks of {@code de.splatgames.parison.glazz2d.collision} use them as well.
 *
 * <p>All types in the package are stateless or immutable and thread-safe, unless their comment says otherwise.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.glazz2d.world;
