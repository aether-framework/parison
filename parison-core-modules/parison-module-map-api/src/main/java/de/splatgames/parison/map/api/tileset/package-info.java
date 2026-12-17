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
 * Tilesets: the tileset document, the tiles that carry something, their images, animations and collision shapes, and
 * how a map uses a tileset.
 *
 * <p>{@link Tileset} is either one {@link Image} cut into tiles or a collection of images, one per tile. A {@link Tile}
 * is listed only when it carries something: a class, properties, its own image and {@link TileRect},
 * {@link TileCollision} shapes or {@link Frame}s of an animation. {@link TilesetUse} is a tileset a map uses with its
 * first gid. {@link ImageVariant} gives an image another file under a value of a variant dimension.
 *
 * <p>The terrain of a tileset, Tiled's wang sets, is in {@link de.splatgames.parison.map.api.tileset.terrain}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Tileset
 */
package de.splatgames.parison.map.api.tileset;
