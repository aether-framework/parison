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
 * The layers of a map: the layer tree, what each kind of layer holds, and how a tile layer writes its cells.
 *
 * <p>{@link Layer} is one node of the tree, of a {@link LayerKind}: tiles, objects, an image, a group or data. The
 * cells of a tile or data layer and the objects of an object layer do not live in the record but in the map's parts;
 * the record holds what the layer is.
 *
 * <p>{@link TileData}, {@link ChunkRect} and {@link KeptData} describe how a TMX file wrote a tile layer's cells, so
 * the file comes out the same. {@link DataLayerSpec} and {@link LegendEntry} say what the small values of a data layer
 * mean, a kind of layer Tiled does not have.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Layer
 */
package de.splatgames.parison.map.api.layer;
