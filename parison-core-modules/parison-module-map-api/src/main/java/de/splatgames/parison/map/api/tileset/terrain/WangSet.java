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

package de.splatgames.parison.map.api.tileset.terrain;

import de.splatgames.parison.map.api.form.SourceForm;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tileset.Tileset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A wang set of a tileset, Tiled's terrain: colors, and which tiles show which color at their corners and edges.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name       the name
 * @param className  the class; empty for none
 * @param type       {@code corner}, {@code edge} or {@code mixed}
 * @param tile       the local id of the tile that stands for the set, or -1 for none
 * @param properties the custom properties, in order
 * @param colors     the colors, in order; a wang id names them from 1
 * @param tiles      the tiles with their wang ids, in the order written
 * @param form       how the file wrote the {@code <wangset>} element, where that is not Tiled's way
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Tileset#wangSets()
 */
public record WangSet(@NotNull String name,
                      @NotNull String className,
                      @NotNull String type,
                      int tile,
                      @NotNull @Unmodifiable List<Property> properties,
                      @NotNull @Unmodifiable List<WangColor> colors,
                      @NotNull @Unmodifiable List<WangTile> tiles,
                      @NotNull Optional<SourceForm> form) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element of one is {@code null}
     * @throws IllegalArgumentException if the tile is below -1 or the set has more than 254 colors
     */
    @SuppressWarnings("RequireJavadocComplete")
    public WangSet {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(className, "className");
        Objects.requireNonNull(type, "type");
        properties = List.copyOf(properties);
        colors = List.copyOf(colors);
        tiles = List.copyOf(tiles);
        Objects.requireNonNull(form, "form");
        if (tile < -1) {
            throw new IllegalArgumentException("A wang set's tile is -1 or a tile id, not " + tile);
        }
        if (colors.size() > 254) {
            throw new IllegalArgumentException("A wang set has at most 254 colors");
        }
    }
}
