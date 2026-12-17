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
 * The API of the Map module for other modules: the records of tile maps, tilesets, worlds and project types, their
 * document types, the part and reference kinds, and the service {@link Maps}.
 *
 * <p>The model holds Tiled's model completely: every orientation, finite and infinite maps, tile, object, image and
 * group layers, every object shape, properties of every type in their order, tilesets with images, animations, wang
 * sets and collision shapes, worlds and custom types. It adds what Tiled lacks: stable ids beside Tiled's integer ids,
 * typed references to files and documents, data layers and variants. How a file was written beyond what it means is
 * kept in {@link de.splatgames.parison.map.api.form}, so a file read and written again is the same, byte for byte.
 *
 * <p>This package is the front door: the constants of {@link MapApi}, the service {@link Maps}, what it is asked with
 * (walkers, location queries) and what it answers with (summaries, locations and references to them, regions, routes,
 * walkability and problems). The records of the model are sorted into sub-packages:
 * <ul>
 *   <li>{@link de.splatgames.parison.map.api.tilemap}: the map document, its head and variants;</li>
 *   <li>{@link de.splatgames.parison.map.api.layer}: the layer tree and how a layer writes its cells;</li>
 *   <li>{@link de.splatgames.parison.map.api.object}: objects and their shapes;</li>
 *   <li>{@link de.splatgames.parison.map.api.property}: custom properties and a project's custom types;</li>
 *   <li>{@link de.splatgames.parison.map.api.schema}: the typed property schemas;</li>
 *   <li>{@link de.splatgames.parison.map.api.tileset} and {@link de.splatgames.parison.map.api.tileset.terrain}:
 *       tilesets, their tiles and wang sets;</li>
 *   <li>{@link de.splatgames.parison.map.api.world}: worlds of maps placed beside each other;</li>
 *   <li>{@link de.splatgames.parison.map.api.geometry}: cells and rectangles of cells;</li>
 *   <li>{@link de.splatgames.parison.map.api.extension}: what other modules contribute to maps;</li>
 *   <li>{@link de.splatgames.parison.map.api.agent}: the tools, resource and prompt the Map module offers agents;</li>
 *   <li>{@link de.splatgames.parison.map.api.form}: how a file was written, so it comes out byte for byte.</li>
 * </ul>
 * {@code de.splatgames.parison.map.api.internal} holds helpers the records share; it is not for modules.
 *
 * <p>The packages hold records, enums, interfaces and constants, nothing that runs but the records' validation and
 * codecs. The Map module packs them into its own jar; a module that reads maps compiles against the artifact
 * {@code parison-module-map-api} with {@code provided} scope and never bundles any of them, or the server refuses
 * its jar.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MapApi
 */
package de.splatgames.parison.map.api;
