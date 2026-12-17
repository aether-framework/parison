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

package de.splatgames.parison.module.api.media;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import org.jetbrains.annotations.NotNull;

/**
 * Builds PNG and WebP files byte by byte for the screenshot tests, so each test states exactly which chunks a file
 * has.
 *
 * <p>The PNG files are real pictures of one gray: their image data is a valid zlib stream of filtered rows. The WebP
 * files carry real headers around a placeholder bitstream, which is all the check reads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Pictures {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private Pictures() {
    }

    /**
     * Returns a still PNG of one gray.
     *
     * @param width  the width in pixels
     * @param height the height in pixels
     * @return the file
     */
    @NotNull
    public static byte[] png(final int width, final int height) {
        return png(header(width, height, 0, 8), chunk("tEXt", "Comment\0made for a test".getBytes(
                StandardCharsets.ISO_8859_1)), chunk("IDAT", grayRows(width, height)), chunk("IEND", new byte[0]));
    }

    /**
     * Returns a PNG made of a signature and the given chunks.
     *
     * @param chunks the chunks, each made by {@link #chunk(String, byte[])}
     * @return the file
     */
    @NotNull
    public static byte[] png(@NotNull final byte[]... chunks) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
        for (final byte[] chunk : chunks) {
            out.writeBytes(chunk);
        }
        return out.toByteArray();
    }

    /**
     * Returns a PNG header chunk.
     *
     * @param width  the width
     * @param height the height
     * @param color  the color type
     * @param depth  the bit depth
     * @return the chunk
     */
    @NotNull
    public static byte[] header(final int width, final int height, final int color, final int depth) {
        final ByteBuffer data = ByteBuffer.allocate(13);
        data.putInt(width).putInt(height).put((byte) depth).put((byte) color).put((byte) 0).put((byte) 0)
                .put((byte) 0);
        return chunk("IHDR", data.array());
    }

    /**
     * Returns one PNG chunk with its length and checksum.
     *
     * @param type the four-letter type
     * @param data the data
     * @return the chunk
     */
    @NotNull
    public static byte[] chunk(@NotNull final String type, @NotNull final byte[] data) {
        final byte[] typeBytes = type.getBytes(StandardCharsets.US_ASCII);
        final CRC32 crc = new CRC32();
        crc.update(typeBytes);
        crc.update(data);
        final ByteBuffer chunk = ByteBuffer.allocate(12 + data.length);
        chunk.putInt(data.length).put(typeBytes).put(data).putInt((int) crc.getValue());
        return chunk.array();
    }

    /**
     * Returns the compressed rows of a gray picture.
     *
     * @param width  the width
     * @param height the height
     * @return the zlib stream
     */
    @NotNull
    private static byte[] grayRows(final int width, final int height) {
        final byte[] raw = new byte[(width + 1) * height];
        for (int row = 0; row < height; row++) {
            for (int column = 1; column <= width; column++) {
                raw[row * (width + 1) + column] = (byte) 0x80;
            }
        }
        final Deflater deflater = new Deflater(9);
        deflater.setInput(raw);
        deflater.finish();
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final byte[] buffer = new byte[4096];
        while (!deflater.finished()) {
            out.write(buffer, 0, deflater.deflate(buffer));
        }
        deflater.end();
        return out.toByteArray();
    }

    /**
     * Returns a simple lossy WebP: one {@code VP8 } chunk.
     *
     * @param width  the width
     * @param height the height
     * @return the file
     */
    @NotNull
    public static byte[] webp(final int width, final int height) {
        return riff(lossy(width, height));
    }

    /**
     * Returns a WebP made of a RIFF header and the given chunks.
     *
     * @param chunks the chunks, each made by {@link #webpChunk(String, byte[])}
     * @return the file, with the RIFF size of its content
     */
    @NotNull
    public static byte[] riff(@NotNull final byte[]... chunks) {
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes("WEBP".getBytes(StandardCharsets.US_ASCII));
        for (final byte[] chunk : chunks) {
            body.writeBytes(chunk);
        }
        final ByteBuffer file = ByteBuffer.allocate(8 + body.size()).order(ByteOrder.LITTLE_ENDIAN);
        file.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(body.size()).put(body.toByteArray());
        return file.array();
    }

    /**
     * Returns one WebP chunk, padded to an even length.
     *
     * @param type the four-character type
     * @param data the data
     * @return the chunk
     */
    @NotNull
    public static byte[] webpChunk(@NotNull final String type, @NotNull final byte[] data) {
        final ByteBuffer chunk = ByteBuffer.allocate(8 + data.length + (data.length & 1))
                .order(ByteOrder.LITTLE_ENDIAN);
        chunk.put(type.getBytes(StandardCharsets.US_ASCII)).putInt(data.length).put(data);
        return chunk.array();
    }

    /**
     * Returns a lossy image chunk: a key frame header and a placeholder bitstream.
     *
     * @param width  the width
     * @param height the height
     * @return the chunk
     */
    @NotNull
    public static byte[] lossy(final int width, final int height) {
        final ByteBuffer data = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN);
        data.put((byte) 0x10).put((byte) 0x02).put((byte) 0x00).put((byte) 0x9D).put((byte) 0x01).put((byte) 0x2A)
                .putShort((short) width).putShort((short) height);
        return webpChunk("VP8 ", data.array());
    }

    /**
     * Returns a lossless image chunk: a header and a placeholder bitstream.
     *
     * @param width  the width
     * @param height the height
     * @return the chunk
     */
    @NotNull
    public static byte[] lossless(final int width, final int height) {
        final ByteBuffer data = ByteBuffer.allocate(21).order(ByteOrder.LITTLE_ENDIAN);
        data.put((byte) 0x2F).putInt((width - 1) | ((height - 1) << 14) | (1 << 28));
        return webpChunk("VP8L", data.array());
    }

    /**
     * Returns an extended header chunk.
     *
     * @param flags  the feature flags
     * @param width  the canvas width
     * @param height the canvas height
     * @return the chunk
     */
    @NotNull
    public static byte[] extended(final int flags, final int width, final int height) {
        final byte[] data = new byte[10];
        data[0] = (byte) flags;
        data[4] = (byte) (width - 1);
        data[5] = (byte) ((width - 1) >> 8);
        data[6] = (byte) ((width - 1) >> 16);
        data[7] = (byte) (height - 1);
        data[8] = (byte) ((height - 1) >> 8);
        data[9] = (byte) ((height - 1) >> 16);
        return webpChunk("VP8X", data);
    }
}
