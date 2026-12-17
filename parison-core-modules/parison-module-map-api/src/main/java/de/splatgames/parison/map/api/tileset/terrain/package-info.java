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
 * The terrain of a tileset, Tiled's wang sets: colors such as grass or sand, and which tiles show which color at their
 * corners and edges.
 *
 * <p>A {@link WangSet} of a {@link de.splatgames.parison.map.api.tileset.Tileset} holds its {@link WangColor}s and one
 * {@link WangTile} per tile that shows any of them. Tiled's terrain tools read them to pick the tile that fits its
 * neighbors.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WangSet
 */
package de.splatgames.parison.map.api.tileset.terrain;
