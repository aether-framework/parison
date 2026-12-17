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

package de.splatgames.parison.server.content.blob.service.media;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.jetbrains.annotations.NotNull;

/**
 * Writes small images of each format byte by byte, with the header fields the tests need, for the sniffer's tests.
 *
 * <p>The pixel data is not real image data; the sniffer never decodes it. Every other structure follows the format.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Images {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private Images() {
    }

    /**
     * Writes a PNG, animated with frames as large as the image if it has frames.
     *
     * @param width  the width in its header
     * @param height the height in its header
     * @param frames the frames of its animation, or 0 for a still image
     * @return the bytes
     */
    @NotNull
    public static byte[] png(final long width, final long height, final int frames) {
        final long[][] each = new long[frames][];
        for (int frame = 0; frame < frames; frame++) {
            each[frame] = new long[] {width, height, 0, 0};
        }
        return png(width, height, frames, each);
    }

    /**
     * Writes an animated PNG with a frame chunk per frame.
     *
     * @param width    the width in its header
     * @param height   the height in its header
     * @param declared the frames its animation chunk declares, or 0 for none
     * @param frames   each frame's width, height, left and top
     * @return the bytes
     */
    @NotNull
    static byte[] png(final long width, final long height, final int declared, @NotNull final long[][] frames) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
        final ByteArrayOutputStream header = new ByteArrayOutputStream();
        be32(header, width);
        be32(header, height);
        header.writeBytes(new byte[] {8, 6, 0, 0, 0});
        chunk(out, "IHDR", header.toByteArray());
        if (declared > 0) {
            final ByteArrayOutputStream animation = new ByteArrayOutputStream();
            be32(animation, declared);
            be32(animation, 0);
            chunk(out, "acTL", animation.toByteArray());
        }
        for (int frame = 0; frame < frames.length; frame++) {
            final ByteArrayOutputStream control = new ByteArrayOutputStream();
            be32(control, frame * 2L);
            for (final long value : frames[frame]) {
                be32(control, value);
            }
            control.writeBytes(new byte[] {0, 1, 0, 10, 0, 0});
            chunk(out, "fcTL", control.toByteArray());
            if (frame == 0) {
                chunk(out, "IDAT", new byte[] {0x78, (byte) 0x9C, 0x63, 0, 0, 0, 1, 0, 1});
            } else {
                chunk(out, "fdAT", new byte[] {0, 0, 0, (byte) (frame * 2 + 1), 0x78, (byte) 0x9C, 0x63, 0});
            }
        }
        if (frames.length == 0) {
            chunk(out, "IDAT", new byte[] {0x78, (byte) 0x9C, 0x63, 0, 0, 0, 1, 0, 1});
        }
        chunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    /**
     * Writes a PNG that hides a ZIP archive in an ancillary chunk, with the archive's comment length stretched over
     * the rest of the file, so a ZIP reader finds the archive's end record at the file's end.
     *
     * @return the bytes
     */
    @NotNull
    static byte[] pngWithZipInside() {
        final byte[] zip = zip();
        zip[zip.length - 2] = 16;
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final byte[] png = png(4, 4, 0);
        out.writeBytes(Arrays.copyOf(png, png.length - 12));
        chunk(out, "zIPx", zip);
        out.writeBytes(Arrays.copyOfRange(png, png.length - 12, png.length));
        return out.toByteArray();
    }

    /**
     * Writes a GIF with a global color table.
     *
     * @param width   the width of its logical screen
     * @param height  the height of its logical screen
     * @param frames  how many frames it has
     * @param comment a comment extension's text, or empty for none
     * @return the bytes
     */
    @NotNull
    static byte[] gif(final int width, final int height, final int frames, @NotNull final String comment) {
        return gif(width, height, frames, comment, width, height);
    }

    /**
     * Writes a GIF whose frames have their own size, at the top left of the screen.
     *
     * @param width       the width of its logical screen
     * @param height      the height of its logical screen
     * @param frames      how many frames it has
     * @param comment     a comment extension's text, or empty for none
     * @param frameWidth  each frame's width
     * @param frameHeight each frame's height
     * @return the bytes
     */
    @NotNull
    static byte[] gif(final int width,
                      final int height,
                      final int frames,
                      @NotNull final String comment,
                      final int frameWidth,
                      final int frameHeight) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes("GIF89a".getBytes(StandardCharsets.US_ASCII));
        le16(out, width);
        le16(out, height);
        out.writeBytes(new byte[] {(byte) 0x80, 0, 0, 0, 0, 0, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF});
        if (!comment.isEmpty()) {
            final byte[] text = comment.getBytes(StandardCharsets.US_ASCII);
            out.writeBytes(new byte[] {0x21, (byte) 0xFE, (byte) text.length});
            out.writeBytes(text);
            out.write(0);
        }
        for (int frame = 0; frame < frames; frame++) {
            out.writeBytes(new byte[] {0x21, (byte) 0xF9, 4, 0, 10, 0, 0, 0});
            out.write(0x2C);
            le16(out, 0);
            le16(out, 0);
            le16(out, frameWidth);
            le16(out, frameHeight);
            out.writeBytes(new byte[] {0, 2, 2, 0x4C, 0x01, 0});
        }
        out.write(0x3B);
        return out.toByteArray();
    }

    /**
     * Writes a JPEG: a JFIF segment, a frame header, a scan and its end.
     *
     * @param width  the width in its frame header
     * @param height the height in its frame header
     * @return the bytes
     */
    @NotNull
    static byte[] jpeg(final int width, final int height) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[] {(byte) 0xFF, (byte) 0xD8});
        out.writeBytes(new byte[] {(byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F', 0, 1, 1, 0, 0, 1, 0, 1, 0,
            0});
        out.writeBytes(new byte[] {(byte) 0xFF, (byte) 0xC0, 0, 11, 8});
        be16(out, height);
        be16(out, width);
        out.writeBytes(new byte[] {1, 1, 0x11, 0});
        out.writeBytes(new byte[] {(byte) 0xFF, (byte) 0xDA, 0, 8, 1, 1, 0, 0, 0x3F, 0, 0x12, 0x34, (byte) 0xFF,
            (byte) 0xD9});
        return out.toByteArray();
    }

    /**
     * Writes a progressive JPEG: two scans whose data holds stuffed bytes and a restart marker.
     *
     * @param width  the width in its frame header
     * @param height the height in its frame header
     * @return the bytes
     */
    @NotNull
    static byte[] jpegProgressive(final int width, final int height) {
        final byte[] plain = jpeg(width, height);
        final byte[] head = Arrays.copyOf(plain, plain.length - 4);
        return concat(head, new byte[] {(byte) 0xFF, 0x00, 0x21, (byte) 0xFF, (byte) 0xD0, 0x22},
                new byte[] {(byte) 0xFF, (byte) 0xDA, 0, 8, 1, 1, 0, 0, 0x3F, 0, 0x55, (byte) 0xFF, 0x00},
                new byte[] {(byte) 0xFF, (byte) 0xD9});
    }

    /**
     * Writes a JPEG's segments up to and with its frame header, without scan data or an end.
     *
     * @param width  the width in its frame header
     * @param height the height in its frame header
     * @return the bytes
     */
    @NotNull
    static byte[] jpegHeaderOnly(final int width, final int height) {
        final byte[] plain = jpeg(width, height);
        return Arrays.copyOf(plain, 2 + 18 + 13);
    }

    /**
     * Writes a lossless WebP.
     *
     * @param width  the width, 1 to 16384
     * @param height the height, 1 to 16384
     * @return the bytes
     */
    @NotNull
    static byte[] webpLossless(final int width, final int height) {
        final ByteArrayOutputStream chunk = new ByteArrayOutputStream();
        chunk.write(0x2F);
        le32(chunk, (width - 1) | (long) (height - 1) << 14);
        chunk.writeBytes(new byte[] {0, 0, 0});
        return riff(riffChunk("VP8L", chunk.toByteArray()));
    }

    /**
     * Writes a lossy WebP.
     *
     * @param width  the width, 1 to 16383
     * @param height the height, 1 to 16383
     * @return the bytes
     */
    @NotNull
    static byte[] webpLossy(final int width, final int height) {
        final ByteArrayOutputStream chunk = new ByteArrayOutputStream();
        chunk.writeBytes(new byte[] {0x50, 0x02, 0x00, (byte) 0x9D, 0x01, 0x2A});
        le16(chunk, width);
        le16(chunk, height);
        chunk.writeBytes(new byte[] {0, 0, 0, 0, 0});
        return riff(riffChunk("VP8 ", chunk.toByteArray()));
    }

    /**
     * Writes an extended WebP, animated if it has frames.
     *
     * @param width  the canvas width
     * @param height the canvas height
     * @param frames the animation frames, or 0 for a still image with one lossless chunk
     * @return the bytes
     */
    @NotNull
    static byte[] webpExtended(final int width, final int height, final int frames) {
        return webpExtended(width, height, frames, 1, 1);
    }

    /**
     * Writes an extended WebP whose animation frames have their own size, at the top left of the canvas.
     *
     * @param width       the canvas width
     * @param height      the canvas height
     * @param frames      the animation frames, or 0 for a still image with one lossless chunk
     * @param frameWidth  each frame's width
     * @param frameHeight each frame's height
     * @return the bytes
     */
    @NotNull
    static byte[] webpExtended(final int width,
                               final int height,
                               final int frames,
                               final int frameWidth,
                               final int frameHeight) {
        final ByteArrayOutputStream header = new ByteArrayOutputStream();
        header.write(frames > 0 ? 0x02 : 0);
        header.writeBytes(new byte[] {0, 0, 0});
        le24(header, width - 1);
        le24(header, height - 1);
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(riffChunk("VP8X", header.toByteArray()));
        if (frames > 0) {
            body.writeBytes(riffChunk("ANIM", new byte[6]));
            for (int frame = 0; frame < frames; frame++) {
                final ByteArrayOutputStream anmf = new ByteArrayOutputStream();
                le24(anmf, 0);
                le24(anmf, 0);
                le24(anmf, frameWidth - 1);
                le24(anmf, frameHeight - 1);
                anmf.writeBytes(new byte[5]);
                body.writeBytes(riffChunk("ANMF", anmf.toByteArray()));
            }
        } else {
            body.writeBytes(riffChunk("VP8L", new byte[] {0x2F, 0, 0, 0, 0}));
        }
        return riff(body.toByteArray());
    }

    /**
     * Writes a ZIP archive with one empty file, as appended to an image to make a polyglot.
     *
     * @return the bytes
     */
    @NotNull
    static byte[] zip() {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("payload.txt"));
            zip.closeEntry();
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return bytes.toByteArray();
    }

    /**
     * Joins byte arrays.
     *
     * @param parts the arrays
     * @return the bytes one after another
     */
    @NotNull
    static byte[] concat(@NotNull final byte[]... parts) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (final byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    /**
     * Wraps chunks in a {@code RIFF} header of type {@code WEBP}.
     *
     * @param body the chunks
     * @return the file
     */
    @NotNull
    private static byte[] riff(@NotNull final byte[] body) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes("RIFF".getBytes(StandardCharsets.US_ASCII));
        le32(out, body.length + 4L);
        out.writeBytes("WEBP".getBytes(StandardCharsets.US_ASCII));
        out.writeBytes(body);
        return out.toByteArray();
    }

    /**
     * Writes one RIFF chunk with its padding byte.
     *
     * @param type the four-character type
     * @param data the chunk's data
     * @return the chunk
     */
    @NotNull
    private static byte[] riffChunk(@NotNull final String type, @NotNull final byte[] data) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(type.getBytes(StandardCharsets.US_ASCII));
        le32(out, data.length);
        out.writeBytes(data);
        if (data.length % 2 == 1) {
            out.write(0);
        }
        return out.toByteArray();
    }

    /**
     * Writes one PNG chunk with its checksum.
     *
     * @param out  receives the chunk
     * @param type the four-character type
     * @param data the chunk's data
     */
    private static void chunk(@NotNull final ByteArrayOutputStream out,
                              @NotNull final String type,
                              @NotNull final byte[] data) {
        be32(out, data.length);
        final byte[] name = type.getBytes(StandardCharsets.US_ASCII);
        out.writeBytes(name);
        out.writeBytes(data);
        final CRC32 crc = new CRC32();
        crc.update(name);
        crc.update(data);
        be32(out, crc.getValue());
    }

    /**
     * Writes a 16-bit number, most significant byte first.
     *
     * @param out   the target
     * @param value the number
     */
    private static void be16(@NotNull final ByteArrayOutputStream out, final int value) {
        out.write(value >>> 8 & 0xFF);
        out.write(value & 0xFF);
    }

    /**
     * Writes a 32-bit number, most significant byte first.
     *
     * @param out   the target
     * @param value the number
     */
    private static void be32(@NotNull final ByteArrayOutputStream out, final long value) {
        out.write((int) (value >>> 24 & 0xFF));
        out.write((int) (value >>> 16 & 0xFF));
        out.write((int) (value >>> 8 & 0xFF));
        out.write((int) (value & 0xFF));
    }

    /**
     * Writes a 16-bit number, least significant byte first.
     *
     * @param out   the target
     * @param value the number
     */
    private static void le16(@NotNull final ByteArrayOutputStream out, final int value) {
        out.write(value & 0xFF);
        out.write(value >>> 8 & 0xFF);
    }

    /**
     * Writes a 24-bit number, least significant byte first.
     *
     * @param out   the target
     * @param value the number
     */
    private static void le24(@NotNull final ByteArrayOutputStream out, final int value) {
        out.write(value & 0xFF);
        out.write(value >>> 8 & 0xFF);
        out.write(value >>> 16 & 0xFF);
    }

    /**
     * Writes a 32-bit number, least significant byte first.
     *
     * @param out   the target
     * @param value the number
     */
    private static void le32(@NotNull final ByteArrayOutputStream out, final long value) {
        out.write((int) (value & 0xFF));
        out.write((int) (value >>> 8 & 0xFF));
        out.write((int) (value >>> 16 & 0xFF));
        out.write((int) (value >>> 24 & 0xFF));
    }
}
