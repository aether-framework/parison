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
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * How a tile layer writes its cells into a TMX file: the encoding, the compression and, for an infinite map, the
 * chunks.
 *
 * <p>The cells themselves live in the layer's {@link de.splatgames.parison.module.api.parts.grid.Grid}; this record
 * only says how they are written. Tiled writes CSV with one row per line, or base64 of little-endian 32-bit numbers,
 * uncompressed or compressed with zlib or gzip; the deprecated form of one {@code <tile>} element per cell is the
 * encoding {@code xml}. zstd is not supported, since it needs a library Parison does not have.
 *
 * <p>{@link #kept()} holds the text of data the file wrote differently from how Parison writes the same cells, such as
 * base64 that another zlib compressed into other bytes. Each kept text names the cells it stands for by a hash and is
 * written only while the cells are unchanged.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param encoding    {@code csv}, {@code base64} or {@code xml}
 * @param compression {@code zlib} or {@code gzip} for base64, if compressed
 * @param chunks      the chunks of an infinite map's layer, in the order written; empty for a finite map
 * @param kept        the texts of data written differently from Parison's way
 * @param form        how the file wrote the {@code <data>} element, where that is not Tiled's way
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ChunkRect
 * @see KeptData
 */
public record TileData(@NotNull String encoding,
                       @NotNull Optional<String> compression,
                       @NotNull @Unmodifiable List<ChunkRect> chunks,
                       @NotNull @Unmodifiable List<KeptData> kept,
                       @NotNull Optional<SourceForm> form) {

    /**
     * The encodings a layer may have.
     */
    @NotNull
    private static final Set<String> ENCODINGS = Set.of("csv", "base64", "xml");

    /**
     * The compressions base64 data may have.
     */
    @NotNull
    private static final Set<String> COMPRESSIONS = Set.of("zlib", "gzip");

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element of one is {@code null}
     * @throws IllegalArgumentException if the encoding or the compression is not supported, or data that is not
     *                                  base64 is compressed
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TileData {
        Objects.requireNonNull(encoding, "encoding");
        Objects.requireNonNull(compression, "compression");
        chunks = List.copyOf(chunks);
        kept = List.copyOf(kept);
        Objects.requireNonNull(form, "form");
        if (!ENCODINGS.contains(encoding)) {
            throw new IllegalArgumentException("\"" + encoding + "\" is no supported encoding; use csv, base64 or xml");
        }
        if (compression.isPresent() && (!"base64".equals(encoding) || !COMPRESSIONS.contains(compression.get()))) {
            throw new IllegalArgumentException("Only base64 data is compressed, with zlib or gzip");
        }
    }

    /**
     * Returns CSV, the encoding Tiled writes by default.
     *
     * @return CSV data without chunks, kept texts or form
     */
    @NotNull
    @Contract(pure = true)
    public static TileData csv() {
        return new TileData("csv", Optional.empty(), List.of(), List.of(), Optional.empty());
    }
}
