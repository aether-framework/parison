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
 * The Map module of Parison: tile maps, tilesets, worlds and project types, and their Tiled formats.
 *
 * <p>{@link de.splatgames.parison.map.MapModule} declares the module; the records it stores are those of the API
 * package {@link de.splatgames.parison.map.api}, built as its own artifact and packed into the module's jar. The
 * formats of {@link de.splatgames.parison.map.tiled} read Tiled's files into those records and write them back byte
 * for byte; {@link de.splatgames.parison.map.service} answers the questions other modules ask about maps. This package
 * holds the module's declaration with its data versions, edit rules, activities and release notes.
 *
 * <p>All types in the package are stateless or immutable, and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.map.MapModule
 */
package de.splatgames.parison.map;
