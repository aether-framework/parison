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

import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

/**
 * The text of tile data that a file wrote differently from how Parison writes the same cells, kept so that the file
 * comes out byte for byte while the cells are unchanged.
 *
 * <p>Another zlib or gzip may compress the same cells into other bytes, and another tool may lay out CSV in other
 * lines. The text is written instead of Parison's own only while the cells it covers still have the hash it was read
 * with, the SHA-256 of the cells as little-endian 32-bit numbers, row by row.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param at    the chunk the text belongs to, as {@code <x>,<y>} in tiles; empty for the data of a finite layer
 * @param text  the text between the element's tags, as written
 * @param cells the SHA-256 of the cells, as 64 lower-case hexadecimal digits
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TileData#kept()
 */
public record KeptData(@NotNull String at, @NotNull String text, @NotNull String cells) {

    /**
     * What a hash looks like.
     */
    @NotNull
    private static final Pattern HASH = Pattern.compile("[0-9a-f]{64}");

    /**
     * What a chunk's place looks like.
     */
    @NotNull
    private static final Pattern AT = Pattern.compile("|-?[0-9]{1,8},-?[0-9]{1,8}");

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if the place or the hash has the wrong form
     */
    @SuppressWarnings("RequireJavadocComplete")
    public KeptData {
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(cells, "cells");
        if (!AT.matcher(at).matches()) {
            throw new IllegalArgumentException("\"" + at + "\" is no chunk place; use <x>,<y> or nothing");
        }
        if (!HASH.matcher(cells).matches()) {
            throw new IllegalArgumentException("A hash of cells is 64 lower-case hexadecimal digits");
        }
    }
}
