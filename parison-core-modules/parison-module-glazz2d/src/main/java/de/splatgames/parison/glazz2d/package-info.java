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
 * The Glazz2D module of Parison: the Glazz2D engine's view of a map, added to the Map module through its extension
 * points and nothing else.
 *
 * <p>{@link de.splatgames.parison.glazz2d.Glazz2dModule} declares the module; {@link
 * de.splatgames.parison.glazz2d.Glazz2dOnMaps} contributes the layer roles, the per-tile collision masks, the
 * walkability of the player's feet, the map contract's checks, and the formats "Glazz2D world" and "Glazz2D collision
 * masks". The world format splits a map into the chunk files and collision bitfields the engine loads, byte for byte
 * as the engine's pipeline has always written them.
 *
 * <p>The work itself lies in the sub-packages: {@code collision} (the tile masks, the solid pixels of a map and the
 * walkability of the player's feet), {@code contract} (the map contract and its checks), {@code engine} (the engine's
 * data files kept beside the maps) and {@code world} (the world format and its chunk split).
 *
 * <p>All types in the package are stateless or immutable and thread-safe, unless their comment says otherwise.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.glazz2d.Glazz2dModule
 */
package de.splatgames.parison.glazz2d;
