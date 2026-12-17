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

package de.splatgames.parison.map.api.layer;

import de.splatgames.parison.map.api.MapApi;

/**
 * The kinds of layer a map has: Tiled's four, and data layers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Layer
 */
public enum LayerKind {

    /**
     * A grid of tiles, Tiled's {@code <layer>}; its cells live in a grid of the kind {@link MapApi#TILES}.
     */
    TILES,

    /**
     * Objects, Tiled's {@code <objectgroup>}; they live in an object set of the kind {@link MapApi#OBJECTS}.
     */
    OBJECTS,

    /**
     * One image, Tiled's {@code <imagelayer>}.
     */
    IMAGE,

    /**
     * A group of layers, Tiled's {@code <group>}; its offset, opacity, visibility and tint apply to its layers.
     */
    GROUP,

    /**
     * A grid of small values with a meaning, such as collision; its cells live in a grid of the kind
     * {@link MapApi#DATA}. Tiled has no such layer, so a TMX file leaves it out.
     */
    DATA
}
