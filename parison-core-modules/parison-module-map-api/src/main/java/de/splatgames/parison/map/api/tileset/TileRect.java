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

package de.splatgames.parison.map.api.tileset;

/**
 * The part of a tile's own image that the tile shows, in pixels, as Tiled writes it from version 1.9 on.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param x      the left edge
 * @param y      the top edge
 * @param width  the width
 * @param height the height
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Tile#rect()
 */
public record TileRect(int x, int y, int width, int height) {

    /**
     * Validates the components.
     *
     * @throws IllegalArgumentException if a component is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TileRect {
        if (x < 0 || y < 0 || width < 0 || height < 0) {
            throw new IllegalArgumentException("A tile's rectangle has no negative edge or size");
        }
    }
}
