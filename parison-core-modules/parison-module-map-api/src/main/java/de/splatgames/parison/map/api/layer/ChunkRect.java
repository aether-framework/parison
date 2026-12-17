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

import de.splatgames.parison.map.api.form.SourceForm;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * One {@code <chunk>} an infinite map's layer wrote, in tiles.
 *
 * <p>A writer writes these chunks in their order, with the cells they cover, and then the cells outside every one
 * of them in chunks of the map's chunk size, so cells painted later are never lost.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param x      the leftmost column
 * @param y      the top row
 * @param width  the columns, at least 1
 * @param height the rows, at least 1
 * @param form   how the file wrote the chunk element, where that is not Tiled's way
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TileData#chunks()
 */
public record ChunkRect(int x, int y, int width, int height, @NotNull Optional<SourceForm> form) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code form} is {@code null}
     * @throws IllegalArgumentException if the size is below 1 or above 4096 on an axis
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ChunkRect {
        Objects.requireNonNull(form, "form");
        if (width < 1 || height < 1 || width > 4096 || height > 4096) {
            throw new IllegalArgumentException("A chunk has 1 to 4096 columns and rows, not " + width + " by "
                    + height);
        }
    }
}
