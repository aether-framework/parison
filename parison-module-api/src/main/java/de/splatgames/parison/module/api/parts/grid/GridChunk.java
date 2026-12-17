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

package de.splatgames.parison.module.api.parts.grid;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.codec.Codecs;
import de.splatgames.aether.datafixers.api.result.DataResult;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.Objects;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * The stored form of one chunk of a {@link Grid}: {@value #SIZE} by {@value #SIZE} cells of 32 bits each.
 *
 * <p>The cells are written row by row, each as an unsigned 32-bit little-endian number, compressed with deflate in the
 * zlib format (RFC 1950) and encoded in standard Base64 with padding, in the one string {@link #cells()}. As JSON a
 * chunk is {@code {"cells": "eJz..."}}: one short leaf, which every history and part limit takes whole. A chunk of
 * a tile layer holds a few hundred bytes; the largest a chunk can be, with every cell different, is about 5.5 KB.
 *
 * <p>A chunk always holds at least one cell that is not zero: a chunk whose cells are all zero is not stored at all,
 * and {@link #of(int[])} refuses it. Reading a grid, an absent chunk reads as zeros.
 *
 * <h2>Canonical form</h2>
 * Whatever compression the text was written with, the constructor decodes it, checks it and compresses the cells again
 * with this class's deflate settings, so two chunks with the same cells have the same text and are {@code equal}.
 * Browsers may therefore send chunks compressed with {@code CompressionStream("deflate")}, or not compressed at all
 * (stored deflate blocks), and the stored part is the same.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param cells the cells: deflated little-endian unsigned 32-bit values in Base64
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Grid
 */
public record GridChunk(@NotNull String cells) {

    /**
     * The cells per side of a chunk.
     */
    public static final int SIZE = 32;

    /**
     * The cells of a chunk.
     */
    public static final int CELLS = SIZE * SIZE;

    /**
     * The bytes of a chunk's cells before compression.
     */
    private static final int RAW_BYTES = CELLS * Integer.BYTES;

    /**
     * The most characters of Base64 a chunk's text may have: far more than the worst case of deflate over
     * {@value #RAW_BYTES} bytes, and small enough that a hostile text cannot cost more than a few microseconds to
     * reject.
     */
    private static final int MAX_TEXT_LENGTH = 16 * 1024;

    /**
     * The codec of a chunk: an object with the one property {@code cells}. Decoding checks the text and writes it in
     * the canonical form.
     */
    @NotNull
    public static final Codec<GridChunk> CODEC = Codecs.STRING.fieldOf("cells").codec().comapFlatMap(
            GridChunk::parse, GridChunk::cells);

    /**
     * Checks the text and replaces it with its canonical form.
     *
     * @throws NullPointerException     if {@code cells} is {@code null}
     * @throws IllegalArgumentException if the text is not Base64, not zlib-compressed, does not hold exactly
     *                                  {@value #RAW_BYTES} bytes, or holds only zeros
     */
    @SuppressWarnings("RequireJavadocComplete")
    public GridChunk {
        Objects.requireNonNull(cells, "cells");
        cells = encode(decode(cells));
    }

    /**
     * Returns the chunk of some cells.
     *
     * @param values the {@value #CELLS} cells, row by row; each read as an unsigned 32-bit number
     * @return the chunk
     * @throws NullPointerException     if {@code values} is {@code null}
     * @throws IllegalArgumentException if there are not exactly {@value #CELLS} values, or all of them are zero, which
     *                                  is no chunk; leave such a chunk out
     */
    @NotNull
    @Contract("_ -> new")
    public static GridChunk of(@NotNull final int[] values) {
        Objects.requireNonNull(values, "values");
        if (values.length != CELLS) {
            throw new IllegalArgumentException("A grid chunk has " + CELLS + " cells, not " + values.length);
        }
        return new GridChunk(encode(values));
    }

    /**
     * Decodes the cells of a chunk's text without writing the text in its canonical form, for a reader that only needs
     * the cells.
     *
     * @param text the text, compressed in any way
     * @return the {@value #CELLS} cells, row by row
     * @throws NullPointerException     if {@code text} is {@code null}
     * @throws IllegalArgumentException if the text is not a valid chunk, as for the constructor
     */
    @NotNull
    @Contract(pure = true)
    public static int[] valuesOf(@NotNull final String text) {
        return decode(Objects.requireNonNull(text, "text"));
    }

    /**
     * Tells whether any of some cells is not zero.
     *
     * @param values the cells
     * @return {@code true} if a cell is not zero
     * @throws NullPointerException if {@code values} is {@code null}
     */
    @Contract(pure = true)
    public static boolean hasCells(@NotNull final int[] values) {
        for (final int value : Objects.requireNonNull(values, "values")) {
            if (value != 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the cells, row by row.
     *
     * @return a new array of {@value #CELLS} cells; read each with {@link Integer#toUnsignedLong(int)} for its unsigned
     *         value
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public int[] values() {
        return decode(this.cells);
    }

    /**
     * Returns the number of cells that are not zero.
     *
     * @return the count, between 1 and {@value #CELLS}
     */
    @Contract(pure = true)
    public int filled() {
        int count = 0;
        for (final int value : this.values()) {
            if (value != 0) {
                count++;
            }
        }
        return count;
    }

    /**
     * Returns a bounded description of the chunk.
     *
     * @return the number of filled cells and the length of the text
     */
    @NotNull
    @Override
    public String toString() {
        return "GridChunk[" + this.filled() + " filled cells, " + this.cells.length() + " characters]";
    }

    /**
     * Decodes a chunk's text for the codec.
     *
     * @param text the text
     * @return the chunk, or the error of a text that is not a valid chunk
     */
    @NotNull
    private static DataResult<GridChunk> parse(@NotNull final String text) {
        try {
            return DataResult.success(new GridChunk(text));
        } catch (final IllegalArgumentException exception) {
            return DataResult.error(exception.getMessage());
        }
    }

    /**
     * Compresses cells into the canonical text.
     *
     * @param values the {@value #CELLS} cells
     * @return the text
     * @throws IllegalArgumentException if every cell is zero
     */
    @NotNull
    static String encode(@NotNull final int[] values) {
        if (!hasCells(values)) {
            throw new IllegalArgumentException("A grid chunk whose cells are all zero is not stored; leave it out");
        }
        final byte[] raw = new byte[RAW_BYTES];
        for (int index = 0; index < CELLS; index++) {
            final int value = values[index];
            final int at = index * Integer.BYTES;
            raw[at] = (byte) value;
            raw[at + 1] = (byte) (value >>> 8);
            raw[at + 2] = (byte) (value >>> 16);
            raw[at + 3] = (byte) (value >>> 24);
        }
        final Deflater deflater = new Deflater(Deflater.DEFAULT_COMPRESSION);
        try {
            deflater.setInput(raw);
            deflater.finish();
            final ByteArrayOutputStream out = new ByteArrayOutputStream(256);
            final byte[] buffer = new byte[1024];
            while (!deflater.finished()) {
                out.write(buffer, 0, deflater.deflate(buffer));
            }
            return Base64.getEncoder().encodeToString(out.toByteArray());
        } finally {
            deflater.end();
        }
    }

    /**
     * Decodes a chunk's text into cells.
     *
     * <p>The inflater stops after one byte more than a chunk holds, so a small text that inflates to a large amount
     * costs nothing beyond that.
     *
     * @param text the text
     * @return the {@value #CELLS} cells
     * @throws IllegalArgumentException if the text is not a valid chunk
     */
    @NotNull
    static int[] decode(@NotNull final String text) {
        if (text.length() > MAX_TEXT_LENGTH) {
            throw new IllegalArgumentException("A grid chunk's text has at most " + MAX_TEXT_LENGTH
                    + " characters; this one has " + text.length());
        }
        final byte[] compressed;
        try {
            compressed = Base64.getDecoder().decode(text);
        } catch (final IllegalArgumentException exception) {
            throw new IllegalArgumentException("A grid chunk's cells are not Base64: " + exception.getMessage(),
                    exception);
        }
        final byte[] raw = new byte[RAW_BYTES + 1];
        final Inflater inflater = new Inflater();
        int length = 0;
        try {
            inflater.setInput(compressed);
            while (length < raw.length && !inflater.finished()) {
                final int read = inflater.inflate(raw, length, raw.length - length);
                if (read == 0 && !inflater.finished()) {
                    throw new IllegalArgumentException("A grid chunk's cells end before " + RAW_BYTES + " bytes");
                }
                length += read;
            }
            if (!inflater.finished() || inflater.getRemaining() > 0) {
                throw new IllegalArgumentException("A grid chunk's cells hold more than " + RAW_BYTES + " bytes");
            }
        } catch (final DataFormatException exception) {
            throw new IllegalArgumentException("A grid chunk's cells are not zlib-compressed: "
                    + exception.getMessage(), exception);
        } finally {
            inflater.end();
        }
        if (length != RAW_BYTES) {
            throw new IllegalArgumentException("A grid chunk's cells hold " + length + " bytes, not " + RAW_BYTES);
        }
        final int[] values = new int[CELLS];
        for (int index = 0; index < CELLS; index++) {
            final int at = index * Integer.BYTES;
            values[index] = (raw[at] & 0xFF) | (raw[at + 1] & 0xFF) << 8 | (raw[at + 2] & 0xFF) << 16
                    | (raw[at + 3] & 0xFF) << 24;
        }
        if (!hasCells(values)) {
            throw new IllegalArgumentException("A grid chunk whose cells are all zero is not stored; leave it out");
        }
        return values;
    }
}
