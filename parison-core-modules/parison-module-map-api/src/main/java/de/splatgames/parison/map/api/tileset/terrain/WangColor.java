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
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One color of a wang set, such as grass or sand.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name        the name
 * @param className   the class; empty for none
 * @param color       the color it is shown in, as Tiled writes it
 * @param tile        the local id of the tile that stands for the color, or -1 for none
 * @param probability the chance the terrain tools pick the color
 * @param properties  the custom properties, in order
 * @param form        how the file wrote the {@code <wangcolor>} element, where that is not Tiled's way
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WangSet#colors()
 */
public record WangColor(@NotNull String name,
                        @NotNull String className,
                        @NotNull String color,
                        int tile,
                        double probability,
                        @NotNull @Unmodifiable List<Property> properties,
                        @NotNull Optional<SourceForm> form) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element of one is {@code null}
     * @throws IllegalArgumentException if the tile is below -1 or the probability is not finite
     */
    @SuppressWarnings("RequireJavadocComplete")
    public WangColor {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(className, "className");
        Objects.requireNonNull(color, "color");
        properties = List.copyOf(properties);
        Objects.requireNonNull(form, "form");
        if (tile < -1) {
            throw new IllegalArgumentException("A wang color's tile is -1 or a tile id, not " + tile);
        }
        if (!Double.isFinite(probability)) {
            throw new IllegalArgumentException("A wang color's probability is finite");
        }
    }
}
