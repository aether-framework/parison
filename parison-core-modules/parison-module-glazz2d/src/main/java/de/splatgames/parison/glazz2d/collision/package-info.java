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
 * The engine's collision: which pixels of a map are solid, and the files that carry them.
 *
 * <p>{@link de.splatgames.parison.glazz2d.collision.TileMask} is the collision mask of one tile, stored on the tile as
 * a payload; {@link de.splatgames.parison.glazz2d.collision.MaskSidecar} is the format "Glazz2D collision masks", the
 * masks of a tileset as the sidecar file the engine's bitfield builder reads. {@link
 * de.splatgames.parison.glazz2d.collision.CollisionPixels} reads the solid pixels of an area of a map from its
 * collision layers, and {@link de.splatgames.parison.glazz2d.collision.FootWalkability} blocks the cells where the
 * player's feet would touch one. {@link de.splatgames.parison.glazz2d.collision.Bitfields} is the 1-bit image of a
 * world chunk's collision that the world export writes.
 *
 * <p>All types in the package are stateless or immutable and thread-safe, unless their comment says otherwise.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.glazz2d.collision;
