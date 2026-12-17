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

package de.splatgames.parison.map.api;

import de.splatgames.parison.map.api.layer.LayerKind;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What another module learns about one map from {@link Maps}: its document, its grid and its layers.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id          the map document's id
 * @param name        the document's name
 * @param orientation the orientation, such as {@code orthogonal}
 * @param width       the columns; meaningless for an infinite map
 * @param height      the rows; meaningless for an infinite map
 * @param tileWidth   the width of a grid cell in pixels
 * @param tileHeight  the height of a grid cell in pixels
 * @param infinite    whether the map has no fixed size
 * @param layers      the layers, each group before its layers, in drawing order
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Maps
 */
public record MapSummary(@NotNull String id,
                         @NotNull String name,
                         @NotNull String orientation,
                         int width,
                         int height,
                         int tileWidth,
                         int tileHeight,
                         boolean infinite,
                         @NotNull @Unmodifiable List<LayerSummary> layers) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or a layer is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MapSummary {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(orientation, "orientation");
        layers = List.copyOf(layers);
    }

    /**
     * One layer of a map as {@link Maps} describes it.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param id   the layer's stable id
     * @param name the layer's name
     * @param kind the layer's kind
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record LayerSummary(@NotNull String id, @NotNull String name, @NotNull LayerKind kind) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public LayerSummary {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(kind, "kind");
        }
    }
}
