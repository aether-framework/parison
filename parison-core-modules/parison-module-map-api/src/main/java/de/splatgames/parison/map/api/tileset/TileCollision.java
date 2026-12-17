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

import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The collision shapes of a tile, as Tiled's tile collision editor keeps them: an object layer inside the tile.
 *
 * <p>The objects' positions are relative to the tile's top-left corner, in its pixels.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param layer   the object layer's attributes, of the kind {@link LayerKind#OBJECTS}
 * @param objects the shapes, in the order written
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Tile#collision()
 */
public record TileCollision(@NotNull Layer layer, @NotNull @Unmodifiable List<MapObject> objects) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an object is {@code null}
     * @throws IllegalArgumentException if the layer is not an object layer
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TileCollision {
        Objects.requireNonNull(layer, "layer");
        objects = List.copyOf(objects);
        if (layer.kind() != LayerKind.OBJECTS) {
            throw new IllegalArgumentException("A tile's collision shapes are an object layer, not " + layer.kind());
        }
    }
}
