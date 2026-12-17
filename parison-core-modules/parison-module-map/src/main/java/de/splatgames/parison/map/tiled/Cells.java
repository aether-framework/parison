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

package de.splatgames.parison.map.tiled;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;
import org.jetbrains.annotations.NotNull;

/**
 * The cells of tile data as Tiled writes them: CSV, or base64 of little-endian 32-bit numbers, uncompressed or
 * compressed with zlib or gzip.
 *
 * <p>Tiled lays out CSV with one row per line, a comma after every number but the last, and a line break before and
 * after the numbers; base64 between a line break with three spaces and a line break with two. Those are the texts
 * {@link #csv(int[], int)} and {@link #base64(int[], Optional, int)} return; a file whose text differs keeps its own
 * through the layer's kept data. Decompression stops at the size the cells need, so a crafted stream cannot expand
 * beyond it.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Cells {

    /**
     * The line before base64 data, as Tiled writes it.
     */
    @NotNull
    static final String BASE64_BEFORE = "\n   ";

    /**
     * The line after base64 data, as Tiled writes it.
     */
    @NotNull
    static final String BASE64_AFTER = "\n  ";

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private Cells() {
    }

    /**
     * Reads CSV cells.
     *
     * @param text  the text between the tags
     * @param count the number of cells expected
     * @return the cells, row by row
     * @throws TiledException if a number is not an unsigned 32-bit number or the count differs
     */
    @NotNull
    public static int[] parseCsv(@NotNull final String text, final int count) {
        final int[] cells = new int[count];
        int index = 0;
        long value = 0;
        boolean digits = false;
        for (int position = 0; position <= text.length(); position++) {
            final char character = position < text.length() ? text.charAt(position) : ',';
            if (character >= '0' && character <= '9') {
                value = value * 10 + (character - '0');
                if (value > 0xFFFF_FFFFL) {
                    throw new TiledException("<data> holds a number above 4294967295");
                }
                digits = true;
            } else if (character == ',' || position == text.length()) {
                if (digits) {
                    if (index >= count) {
                        throw new TiledException("<data> holds more than the " + count + " cells of its layer");
                    }
                    cells[index++] = (int) value;
                } else if (position < text.length()) {
                    throw new TiledException("<data> holds an empty value in its CSV");
                }
                value = 0;
                digits = false;
            } else if (!Character.isWhitespace(character)) {
                throw new TiledException("<data> holds \"" + character + "\" in its CSV");
            }
        }
        if (index != count) {
            throw new TiledException("<data> holds " + index + " cells, but its layer has " + count);
        }
        return cells;
    }

    /**
     * Writes cells as CSV, as Tiled lays it out.
     *
     * @param cells the cells, row by row
     * @param width the cells per row, at least 1
     * @return the text between the tags
     */
    @NotNull
    public static String csv(@NotNull final int[] cells, final int width) {
        final StringBuilder text = new StringBuilder(cells.length * 3 + 2);
        text.append('\n');
        for (int index = 0; index < cells.length; index++) {
            text.append(Integer.toUnsignedString(cells[index]));
            if (index < cells.length - 1) {
                text.append(',');
                if ((index + 1) % width == 0) {
                    text.append('\n');
                }
            }
        }
        return text.append('\n').toString();
    }

    /**
     * Reads base64 cells.
     *
     * @param text        the text between the tags
     * @param compression {@code zlib}, {@code gzip}, or empty
     * @param count       the number of cells expected
     * @return the cells, row by row
     * @throws TiledException if the text is not base64, the compression is not supported or broken, or the count
     *                        differs
     */
    @NotNull
    public static int[] parseBase64(@NotNull final String text, @NotNull final Optional<String> compression,
                                    final int count) {
        final byte[] packed;
        try {
            packed = Base64.getDecoder().decode(withoutSpace(text));
        } catch (final IllegalArgumentException exception) {
            throw new TiledException("<data> is not base64: " + exception.getMessage());
        }
        final byte[] bytes;
        if (compression.isEmpty()) {
            bytes = packed;
        } else {
            bytes = switch (compression.get()) {
                case "zlib" -> inflate(packed, false, count * 4L, 0);
                case "gzip" -> gunzip(packed, count * 4L);
                case "zstd" -> throw new TiledException("<data> is compressed with zstd, which Parison does not read; "
                        + "save the map in Tiled with zlib, gzip, base64 without compression or CSV and import it "
                        + "again");
                default -> throw new TiledException("<data> is compressed with \"" + compression.get()
                        + "\", which Tiled does not write");
            };
        }
        if (bytes.length != count * 4L) {
            throw new TiledException("<data> holds " + bytes.length / 4 + " cells, but its layer has " + count);
        }
        final int[] cells = new int[count];
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(cells);
        return cells;
    }

    /**
     * Writes cells as base64, as Tiled lays it out.
     *
     * @param cells       the cells, row by row
     * @param compression {@code zlib}, {@code gzip}, or empty
     * @param level       the compression level, or -1 for the default
     * @return the text between the tags
     */
    @NotNull
    public static String base64(@NotNull final int[] cells, @NotNull final Optional<String> compression,
                                final int level) {
        final ByteBuffer buffer = ByteBuffer.allocate(cells.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        buffer.asIntBuffer().put(cells);
        final byte[] bytes = buffer.array();
        final byte[] packed = compression.isEmpty() ? bytes
                : "gzip".equals(compression.get()) ? gzip(bytes, level) : deflate(bytes, level, false);
        return BASE64_BEFORE + Base64.getEncoder().encodeToString(packed) + BASE64_AFTER;
    }

    /**
     * Returns the hash a kept text of cells is bound to.
     *
     * @param cells the cells, row by row
     * @return the SHA-256 of the cells as little-endian 32-bit numbers, in lower-case hexadecimal
     */
    @NotNull
    public static String hash(@NotNull final int[] cells) {
        final ByteBuffer buffer = ByteBuffer.allocate(cells.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        buffer.asIntBuffer().put(cells);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(buffer.array()));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Every Java runtime has SHA-256", exception);
        }
    }

    /**
     * Compresses bytes with deflate.
     *
     * @param bytes the bytes
     * @param level the level, or -1 for the default
     * @param raw   whether to leave out the zlib header and checksum
     * @return the compressed bytes
     */
    @NotNull
    private static byte[] deflate(@NotNull final byte[] bytes, final int level, final boolean raw) {
        final Deflater deflater = new Deflater(level < 0 ? Deflater.DEFAULT_COMPRESSION : Math.min(level, 9), raw);
        try {
            deflater.setInput(bytes);
            deflater.finish();
            final ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(64, bytes.length / 4));
            final byte[] chunk = new byte[8192];
            while (!deflater.finished()) {
                final int count = deflater.deflate(chunk);
                out.write(chunk, 0, count);
            }
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }

    /**
     * Compresses bytes into a gzip stream with the header zlib writes: no name, no time, the Unix system byte.
     *
     * @param bytes the bytes
     * @param level the level, or -1 for the default
     * @return the gzip stream
     */
    @NotNull
    private static byte[] gzip(@NotNull final byte[] bytes, final int level) {
        final byte[] body = deflate(bytes, level, true);
        final CRC32 crc = new CRC32();
        crc.update(bytes);
        final int effective = level < 0 ? 6 : level;
        final byte flags = (byte) (effective == 9 ? 2 : effective < 2 ? 4 : 0);
        final ByteBuffer out = ByteBuffer.allocate(10 + body.length + 8).order(ByteOrder.LITTLE_ENDIAN);
        out.put(new byte[] {0x1f, (byte) 0x8b, 8, 0, 0, 0, 0, 0, flags, 3});
        out.put(body);
        out.putInt((int) crc.getValue());
        out.putInt(bytes.length);
        return out.array();
    }

    /**
     * Returns the deflate body of a gzip stream, past its header.
     *
     * @param stream the gzip stream
     * @return the raw deflate data and the trailer after it
     * @throws TiledException if the header is broken
     */
    @NotNull
    private static byte[] gunzipBody(@NotNull final byte[] stream) {
        if (stream.length < 18 || (stream[0] & 0xff) != 0x1f || (stream[1] & 0xff) != 0x8b || stream[2] != 8) {
            throw new TiledException("<data> is not a gzip stream");
        }
        final int flags = stream[3] & 0xff;
        int position = 10;
        if ((flags & 4) != 0) {
            position += 2 + ((stream[position] & 0xff) | (stream[position + 1] & 0xff) << 8);
        }
        if ((flags & 8) != 0) {
            position = skipZero(stream, position);
        }
        if ((flags & 16) != 0) {
            position = skipZero(stream, position);
        }
        if ((flags & 2) != 0) {
            position += 2;
        }
        if (position >= stream.length) {
            throw new TiledException("<data> is not a gzip stream");
        }
        final byte[] body = new byte[stream.length - position];
        System.arraycopy(stream, position, body, 0, body.length);
        return body;
    }

    /**
     * Skips a zero-terminated field of a gzip header.
     *
     * @param stream   the stream
     * @param position where the field starts
     * @return the position after its zero
     */
    private static int skipZero(@NotNull final byte[] stream, final int position) {
        int index = position;
        while (index < stream.length && stream[index] != 0) {
            index++;
        }
        return index + 1;
    }

    /**
     * Decompresses a gzip stream and checks its trailer: the CRC-32 and the size of what it holds.
     *
     * @param stream the gzip stream
     * @param limit  the size the result must have
     * @return the bytes
     * @throws TiledException if the stream is broken, expands beyond the limit, or its trailer does not match
     */
    @NotNull
    private static byte[] gunzip(@NotNull final byte[] stream, final long limit) {
        final byte[] body = gunzipBody(stream);
        final byte[] bytes = inflate(body, true, limit, 8);
        final ByteBuffer trailer = ByteBuffer.wrap(body, body.length - 8, 8).order(ByteOrder.LITTLE_ENDIAN);
        final CRC32 crc = new CRC32();
        crc.update(bytes);
        if (trailer.getInt() != (int) crc.getValue() || trailer.getInt() != bytes.length) {
            throw new TiledException("<data> holds a gzip stream whose checksum or size does not match its data");
        }
        return bytes;
    }

    /**
     * Removes the white space XML puts around and inside base64 text.
     *
     * @param text the text
     * @return the text without spaces, tabs and line breaks
     */
    @NotNull
    private static String withoutSpace(@NotNull final String text) {
        final StringBuilder kept = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character != ' ' && character != '\n' && character != '\r' && character != '\t') {
                kept.append(character);
            }
        }
        return kept.toString();
    }

    /**
     * Decompresses deflate data, stopping at a size.
     *
     * @param packed   the compressed bytes
     * @param raw      whether the data has no zlib header
     * @param limit    the size the result must have
     * @param trailing the bytes that must follow the compressed stream: 0 for zlib, the 8 of gzip's trailer
     * @return the bytes, at most the limit
     * @throws TiledException if the data is broken, expands beyond the limit, or other bytes follow the stream
     */
    @NotNull
    private static byte[] inflate(@NotNull final byte[] packed, final boolean raw, final long limit,
                                  final int trailing) {
        final Inflater inflater = new Inflater(raw);
        try {
            inflater.setInput(packed);
            final ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(limit, 1 << 20));
            final byte[] chunk = new byte[8192];
            while (!inflater.finished()) {
                final int count = inflater.inflate(chunk);
                if (count == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
                    throw new TiledException("<data> ends before its compressed stream does");
                }
                out.write(chunk, 0, count);
                if (out.size() > limit) {
                    throw new TiledException("<data> expands to more than the cells of its layer");
                }
            }
            if (inflater.getRemaining() != trailing) {
                throw new TiledException("<data> holds other bytes after its compressed stream");
            }
            return out.toByteArray();
        } catch (final DataFormatException exception) {
            throw new TiledException("<data> holds broken compressed data: " + exception.getMessage());
        } finally {
            inflater.end();
        }
    }
}
