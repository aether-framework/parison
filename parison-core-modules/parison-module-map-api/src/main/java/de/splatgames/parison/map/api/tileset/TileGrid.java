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

import de.splatgames.parison.map.api.form.SourceForm;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The grid Tiled overlays a tileset's tiles with in its tile collision and terrain editors, Tiled's {@code <grid>}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param orientation {@code orthogonal} or {@code isometric}
 * @param width       the width of a grid cell in pixels
 * @param height      the height of a grid cell in pixels
 * @param form        how the file wrote the element, where that is not Tiled's way
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Tileset#grid()
 */
public record TileGrid(@NotNull String orientation, int width, int height, @NotNull Optional<SourceForm> form) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if a size is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TileGrid {
        Objects.requireNonNull(orientation, "orientation");
        Objects.requireNonNull(form, "form");
        if (width < 0 || height < 0) {
            throw new IllegalArgumentException("A grid's cells have no negative size");
        }
    }
}
