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
 * One frame of a tile's animation: the tile shown and for how long.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param tileId   the local id of the tile shown, in the same tileset
 * @param duration the time it is shown, in milliseconds
 * @param form     how the file wrote the {@code <frame>} element, where that is not Tiled's way
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Tile#animation()
 */
public record Frame(int tileId, int duration, @NotNull Optional<SourceForm> form) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code form} is {@code null}
     * @throws IllegalArgumentException if the tile id or the duration is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Frame {
        Objects.requireNonNull(form, "form");
        if (tileId < 0 || duration < 0) {
            throw new IllegalArgumentException("A frame's tile id and duration are at least 0");
        }
    }
}
