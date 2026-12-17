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
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Which wang colors one tile shows at its corners and edges.
 *
 * <p>The wang id lists eight color indexes clockwise from the top edge, separated by commas, as Tiled writes it; 0 is
 * no color.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param tileId the tile's local id
 * @param wangId the eight color indexes as written, such as {@code 0,1,0,1,0,1,0,1}
 * @param form   how the file wrote the {@code <wangtile>} element, where that is not Tiled's way
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WangSet#tiles()
 */
public record WangTile(int tileId, @NotNull String wangId, @NotNull Optional<SourceForm> form) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if the tile id is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public WangTile {
        Objects.requireNonNull(wangId, "wangId");
        Objects.requireNonNull(form, "form");
        if (tileId < 0) {
            throw new IllegalArgumentException("A wang tile's tile id is at least 0, not " + tileId);
        }
    }
}
