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
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.jetbrains.annotations.NotNull;

/**
 * Writes small sounds of each format byte by byte, with the header fields the tests need.
 *
 * <p>WAV files are whole and play as silence. The packets of the Ogg files and the frames of the MP3 files hold no real
 * sound; the server never decodes it. Every other structure follows the format.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Sounds {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private Sounds() {
    }

    /**
     * Writes a WAV of silence: PCM, 8 bits, mono.
     *
     * @param rate   the samples per second
     * @param millis the length in milliseconds
     * @return the bytes
     */
    @NotNull
    public static byte[] wav(final int rate, final int millis) {
        final byte[] samples = new byte[(int) ((long) rate * millis / 1_000)];
        Arrays.fill(samples, (byte) 0x80);
        return wav(1, 1, rate, 8, samples.length, samples);
    }

    /**
     * Writes a WAV with chosen header fields.
     *
     * @param format    the format tag, 1 for PCM
     * @param channels  the channels
     * @param rate      the samples per second
     * @param bits      the bits of a sample
     * @param announced the size the data chunk announces
     * @param samples   the data
     * @return the bytes
     */
    @NotNull
    public static byte[] wav(final int format,
                             final int channels,
                             final int rate,
                             final int bits,
                             final int announced,
                             @NotNull final byte[] samples) {
        final int block = channels * bits / 8;
        return ByteBuffer.allocate(44 + samples.length + (samples.length & 1)).order(ByteOrder.LITTLE_ENDIAN)
                .put(ascii("RIFF")).putInt(announced == samples.length ? 36 + samples.length + (samples.length & 1)
                        : announced)
                .put(ascii("WAVEfmt ")).putInt(16).putShort((short) format).putShort((short) channels).putInt(rate)
                .putInt(rate * block).putShort((short) block).putShort((short) bits)
                .put(ascii("data")).putInt(announced).put(samples).array();
    }

    /**
     * Writes an Ogg Vorbis file of three pages.
     *
     * @param rate    the samples per second
     * @param samples the samples the last page ends at
     * @return the bytes
     */
    @NotNull
    public static byte[] vorbis(final int rate, final long samples) {
        final byte[] head = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN).put((byte) 1).put(ascii("vorbis"))
                .putInt(0).put((byte) 2).putInt(rate).putInt(0).putInt(128_000).putInt(0).put((byte) 0xB8)
                .put((byte) 1).array();
        return concat(page(2, 0, 7, head), page(0, -1, 7, new byte[600]), page(4, samples, 7, new byte[90]));
    }

    /**
     * Writes an Ogg Opus file of three pages.
     *
     * @param skipped the samples a player skips at the start
     * @param samples the samples the last page ends at, of 48,000 per second
     * @return the bytes
     */
    @NotNull
    public static byte[] opus(final int skipped, final long samples) {
        final byte[] head = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN).put(ascii("OpusHead"))
                .put((byte) 1).put((byte) 2).putShort((short) skipped).putInt(44_100).putShort((short) 0)
                .put((byte) 0).array();
        return concat(page(2, 0, 9, head), page(0, 0, 9, new byte[40]), page(4, samples, 9, new byte[300]));
    }

    /**
     * Writes one Ogg page.
     *
     * @param flags   2 for the first page of a stream, 4 for the last
     * @param granule the samples the page ends at, or -1 for none
     * @param serial  the stream's number
     * @param body    the page's content
     * @return the bytes
     */
    @NotNull
    public static byte[] page(final int flags, final long granule, final int serial, @NotNull final byte[] body) {
        final int segments = body.length / 255 + 1;
        final ByteBuffer page = ByteBuffer.allocate(27 + segments + body.length).order(ByteOrder.LITTLE_ENDIAN)
                .put(ascii("OggS")).put((byte) 0).put((byte) flags).putLong(granule).putInt(serial).putInt(0)
                .putInt(0).put((byte) segments);
        for (int segment = 1; segment < segments; segment++) {
            page.put((byte) 255);
        }
        return page.put((byte) (body.length % 255)).put(body).array();
    }

    /**
     * Writes an MP3 of 44,100 samples per second and 128 kbit/s, whose frames are 417 bytes of 1,152 samples each.
     *
     * @param frames the frames
     * @return the bytes
     */
    @NotNull
    public static byte[] mp3(final int frames) {
        final byte[] bytes = new byte[417 * frames];
        for (int frame = 0; frame < frames; frame++) {
            bytes[417 * frame] = (byte) 0xFF;
            bytes[417 * frame + 1] = (byte) 0xFB;
            bytes[417 * frame + 2] = (byte) 0x90;
        }
        return bytes;
    }

    /**
     * Writes the tag MP3 files start with.
     *
     * @param text what the tag holds
     * @return the bytes
     */
    @NotNull
    public static byte[] tag(@NotNull final String text) {
        return ByteBuffer.allocate(10 + text.length()).put(ascii("ID3")).put((byte) 4).put((byte) 0).put((byte) 0)
                .putInt(((text.length() & 0x3F80) << 1) | (text.length() & 0x7F)).put(ascii(text)).array();
    }

    /**
     * Joins bytes.
     *
     * @param parts the parts
     * @return the bytes of all parts in order
     */
    @NotNull
    public static byte[] concat(@NotNull final byte[]... parts) {
        final ByteArrayOutputStream joined = new ByteArrayOutputStream();
        for (final byte[] part : parts) {
            joined.writeBytes(part);
        }
        return joined.toByteArray();
    }

    /**
     * Encodes ASCII text.
     *
     * @param text the text
     * @return its bytes
     */
    @NotNull
    public static byte[] ascii(@NotNull final String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }
}
