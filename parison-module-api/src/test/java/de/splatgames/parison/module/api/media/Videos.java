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
import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNull;

/**
 * Builds WebM and MP4 files byte by byte for the clip tests, so each test states exactly which elements or boxes a file
 * has.
 *
 * <p>The files carry real container headers around placeholder frame data, which is all the check reads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Videos {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private Videos() {
    }

    /**
     * Returns a WebM file with one VP9 track and a duration.
     *
     * @param width  the width in pixels
     * @param height the height in pixels
     * @param millis the duration in milliseconds
     * @return the file
     */
    @NotNull
    public static byte[] webm(final int width, final int height, final long millis) {
        return webm(info(millis), tracks(track(1, "V_VP9", width, height)));
    }

    /**
     * Returns a WebM file made of its header, a segment of unknown size holding the given elements, and a cluster.
     *
     * @param elements the elements of the segment before its cluster
     * @return the file
     */
    @NotNull
    public static byte[] webm(@NotNull final byte[]... elements) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(element(0x1A45DFA3L, concat(element(0x4286L, uint(1)), element(0x4282L,
                "webm".getBytes(StandardCharsets.US_ASCII)))));
        out.writeBytes(new byte[] {0x18, 0x53, (byte) 0x80, 0x67, 0x01, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF,
            (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF});
        for (final byte[] element : elements) {
            out.writeBytes(element);
        }
        out.writeBytes(new byte[] {0x1F, 0x43, (byte) 0xB6, 0x75, 0x01, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF,
            (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xE7, (byte) 0x81, 0x00});
        return out.toByteArray();
    }

    /**
     * Returns the segment information with the default time scale and a duration.
     *
     * @param millis the duration in milliseconds, or a negative number for none
     * @return the element
     */
    @NotNull
    public static byte[] info(final long millis) {
        final byte[] scale = element(0x2AD7B1L, uint(1_000_000));
        if (millis < 0) {
            return element(0x1549A966L, scale);
        }
        return element(0x1549A966L, concat(scale, element(0x4489L, ByteBuffer.allocate(8)
                .putDouble((double) millis).array())));
    }

    /**
     * Returns the tracks element.
     *
     * @param entries the track entries, each made by {@link #track(int, String, int, int)}
     * @return the element
     */
    @NotNull
    public static byte[] tracks(@NotNull final byte[]... entries) {
        return element(0x1654AE6BL, concat(entries));
    }

    /**
     * Returns one track entry.
     *
     * @param type   the track type, {@code 1} for video and {@code 2} for audio
     * @param codec  the codec id, for example {@code V_VP9}
     * @param width  the width in pixels, or {@code 0} for no video settings
     * @param height the height in pixels
     * @return the element
     */
    @NotNull
    public static byte[] track(final int type, @NotNull final String codec, final int width, final int height) {
        final byte[] head = concat(element(0xD7L, uint(1)), element(0x83L, uint(type)), element(0x86L,
                codec.getBytes(StandardCharsets.US_ASCII)));
        return element(0xAEL, width == 0 ? head : concat(head, element(0xE0L, concat(element(0xB0L, uint(width)),
                element(0xBAL, uint(height))))));
    }

    /**
     * Returns an MP4 file with one H.264 video track.
     *
     * @param width  the width in pixels
     * @param height the height in pixels
     * @param millis the duration in milliseconds
     * @return the file
     */
    @NotNull
    public static byte[] mp4(final int width, final int height, final long millis) {
        return mp4(box("moov", concat(mvhd(millis), trak("vide", "avc1", width, height))));
    }

    /**
     * Returns an MP4 file made of its {@code ftyp} box, the given boxes and an {@code mdat} box.
     *
     * @param boxes the boxes between them
     * @return the file
     */
    @NotNull
    public static byte[] mp4(@NotNull final byte[]... boxes) {
        return concat(box("ftyp", concat("isom".getBytes(StandardCharsets.US_ASCII), new byte[4],
                "isomavc1".getBytes(StandardCharsets.US_ASCII))), concat(boxes), box("mdat", new byte[64]));
    }

    /**
     * Returns a movie header of version 0 with a time scale of 1000.
     *
     * @param millis the duration in milliseconds
     * @return the box
     */
    @NotNull
    public static byte[] mvhd(final long millis) {
        final ByteBuffer data = ByteBuffer.allocate(100);
        data.putInt(0).putInt(0).putInt(0).putInt(1000).putInt((int) millis);
        return box("mvhd", data.array());
    }

    /**
     * Returns a track.
     *
     * @param handler the handler type, {@code vide} or {@code soun}
     * @param codec   the four characters of the sample entry, for example {@code avc1}
     * @param width   the width in pixels
     * @param height  the height in pixels
     * @return the box
     */
    @NotNull
    public static byte[] trak(@NotNull final String handler, @NotNull final String codec, final int width,
                              final int height) {
        final ByteBuffer tkhd = ByteBuffer.allocate(84);
        tkhd.position(76);
        tkhd.putInt(width << 16).putInt(height << 16);
        final byte[] hdlr = concat(new byte[8], handler.getBytes(StandardCharsets.US_ASCII), new byte[13]);
        final byte[] stsd = concat(new byte[] {0, 0, 0, 0, 0, 0, 0, 1}, box(codec, new byte[78]));
        return box("trak", concat(box("tkhd", tkhd.array()), box("mdia", concat(box("hdlr", hdlr), box("minf",
                box("stbl", box("stsd", stsd)))))));
    }

    /**
     * Returns an MP4 box.
     *
     * @param type the four characters of its type
     * @param data its data
     * @return the box
     */
    @NotNull
    public static byte[] box(@NotNull final String type, @NotNull final byte[] data) {
        return concat(ByteBuffer.allocate(4).putInt(8 + data.length).array(), type.getBytes(
                StandardCharsets.US_ASCII), data);
    }

    /**
     * Returns an EBML element with an eight-byte size.
     *
     * @param id   the element id with its length marker
     * @param data its data
     * @return the element
     */
    @NotNull
    public static byte[] element(final long id, @NotNull final byte[] data) {
        final int idLength = id > 0xFFFFFFL ? 4 : id > 0xFFFFL ? 3 : id > 0xFFL ? 2 : 1;
        final ByteBuffer out = ByteBuffer.allocate(idLength + 8 + data.length);
        for (int index = idLength - 1; index >= 0; index--) {
            out.put((byte) (id >>> (8 * index)));
        }
        out.put((byte) 0x01);
        for (int index = 6; index >= 0; index--) {
            out.put((byte) ((long) data.length >>> (8 * index)));
        }
        out.put(data);
        return out.array();
    }

    /**
     * Returns an unsigned integer as four bytes.
     *
     * @param value the value
     * @return the bytes
     */
    @NotNull
    private static byte[] uint(final long value) {
        return ByteBuffer.allocate(4).putInt((int) value).array();
    }

    /**
     * Joins byte arrays.
     *
     * @param parts the arrays
     * @return their bytes one after the other
     */
    @NotNull
    public static byte[] concat(@NotNull final byte[]... parts) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (final byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }
}
