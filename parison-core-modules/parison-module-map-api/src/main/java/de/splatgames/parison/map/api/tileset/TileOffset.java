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
 * The offset a tileset's tiles are drawn at, in pixels, Tiled's {@code <tileoffset>}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param x    the horizontal offset
 * @param y    the vertical offset, downward
 * @param form how the file wrote the element, where that is not Tiled's way
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Tileset#tileOffset()
 */
public record TileOffset(int x, int y, @NotNull Optional<SourceForm> form) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code form} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TileOffset {
        Objects.requireNonNull(form, "form");
    }
}
