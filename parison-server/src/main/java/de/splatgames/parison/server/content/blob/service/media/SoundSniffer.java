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

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import java.io.BufferedInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Tells sounds from other content by their bytes and computes their length from their structure, without decoding any
 * of it.
 *
 * <h2>Formats</h2>
 * The formats are those every current browser plays:
 * <ul>
 *   <li><b>WAV</b> ({@code audio/wav}): uncompressed samples, as PCM, as floating-point numbers or as A-law or mu-law.
 *       The chunks are walked to the end; the length is the size of the {@code data} chunk over the bytes of a
 *       second.</li>
 *   <li><b>Ogg</b> ({@code audio/ogg}) with one Vorbis or one Opus stream. The pages are walked to the end; the length
 *       is the position of the last page.</li>
 *   <li><b>MP3</b> ({@code audio/mpeg}): after an ID3 tag, if there is one, every frame is walked to the end, where
 *       only further tags and zeros may follow. The length is the sum of the frames.</li>
 * </ul>
 *
 * <h2>What does not check out</h2>
 * A sound that cannot be walked from its first to its last byte is not refused, unlike an image: it is described as a
 * plain file, which can only be downloaded. So no file is turned away for a player's quirk, and nothing the server has
 * not fully recognized is ever sent as a sound. The one refusal is a sound longer than {@value #MAX_DURATION_MS}
 * milliseconds.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MediaSniffer
 */
final class SoundSniffer {

    /**
     * The longest a sound may be, in milliseconds: one hour.
     */
    static final int MAX_DURATION_MS = 60 * 60 * 1_000;

    /**
     * The media type of WAV.
     */
    static final String WAV = "audio/wav";

    /**
     * The media type of Ogg.
     */
    static final String OGG = "audio/ogg";

    /**
     * The media type of MP3.
     */
    static final String MP3 = "audio/mpeg";

    /**
     * The size a recorder leaves in a WAV when it could not go back to write the real one.
     */
    private static final long UNKNOWN_SIZE = 0xFFFF_FFFFL;

    /**
     * The fewest MP3 frames that make a sound. Two bytes of a frame's start appear in other content by chance; this
     * many frames, each starting where the one before ends, do not.
     */
    private static final int MIN_FRAMES = 3;

    /**
     * The kilobits per second of MPEG 1 layer III, by the index in a frame's header.
     */
    private static final int[] RATES_1 = {0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320};

    /**
     * The kilobits per second of MPEG 2 and 2.5 layer III, by the index in a frame's header.
     */
    private static final int[] RATES_2 = {0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160};

    /**
     * The samples per second of MPEG 1, by the index in a frame's header. MPEG 2 has half and MPEG 2.5 a quarter.
     */
    private static final int[] SAMPLES = {44_100, 48_000, 32_000};

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private SoundSniffer() {
    }

    /**
     * Reads whether content is a sound, and how long it is.
     *
     * @param source opens the content from its start; called at most once
     * @param size   the content's size in bytes
     * @param head   the content's first bytes
     * @return the sound, or {@link MediaInfo#UNKNOWN} for anything else
     * @throws ApiException with status 422 and {@link ProblemType#SOUND_TOO_LONG} if the sound is too long
     * @throws IOException  if the content cannot be read
     */
    @NotNull
    static MediaInfo sniff(@NotNull final MediaSniffer.Source source, final long size, @NotNull final byte[] head)
            throws IOException {
        final String format = formatOf(head);
        if (format == null) {
            return MediaInfo.UNKNOWN;
        }
        final double seconds;
        try (Bytes bytes = new Bytes(source.open(), size)) {
            seconds = switch (format) {
                case WAV -> wav(bytes);
                case OGG -> ogg(bytes);
                default -> mp3(bytes);
            };
        } catch (final EOFException exception) {
            return MediaInfo.UNKNOWN;
        }
        if (!(seconds > 0)) {
            return MediaInfo.UNKNOWN;
        }
        final double millis = seconds * 1_000;
        if (millis > MAX_DURATION_MS) {
            throw ApiException.invalid(ProblemType.SOUND_TOO_LONG, "The sound is longer than "
                    + MAX_DURATION_MS / 60_000 + " minutes, the most a sound may have");
        }
        return MediaInfo.sound(format, Math.max(1, (int) Math.round(millis)));
    }

    /**
     * Tells the format by its first bytes.
     *
     * @param head the first bytes
     * @return the media type, or {@code null} if the bytes start no known sound
     */
    @Nullable
    private static String formatOf(@NotNull final byte[] head) {
        final String text = new String(head, 0, Math.min(head.length, 12), StandardCharsets.ISO_8859_1);
        if (text.startsWith("RIFF") && text.startsWith("WAVE", 8)) {
            return WAV;
        }
        if (text.startsWith("OggS")) {
            return OGG;
        }
        final boolean frame = head.length > 1 && (head[0] & 0xFF) == 0xFF && (head[1] & 0xE0) == 0xE0;
        return frame || text.startsWith("ID3") ? MP3 : null;
    }

    /**
     * Reads a WAV.
     *
     * @param bytes the content, at its start
     * @return the seconds, or 0 if it is no WAV browsers play
     * @throws IOException if the content ends early or cannot be read
     */
    private static double wav(@NotNull final Bytes bytes) throws IOException {
        bytes.skip(4);
        final long announced = bytes.little(4);
        final boolean open = announced == 0 || announced == UNKNOWN_SIZE;
        // Some programs leave out the last padding byte, others do not count it.
        if (!open && Math.abs(announced + 8 - bytes.size) > 1) {
            return 0;
        }
        bytes.skip(4);
        long perSecond = 0;
        long block = 0;
        long data = -1;
        while (bytes.left() >= 8) {
            final String type = bytes.text(4);
            final long length = bytes.little(4);
            if (type.equals("fmt ")) {
                if (perSecond != 0 || length < 16) {
                    return 0;
                }
                long format = bytes.little(2);
                final long channels = bytes.little(2);
                final long rate = bytes.little(4);
                bytes.skip(4);
                block = bytes.little(2);
                final long bits = bytes.little(2);
                long rest = length - 16;
                if (format == 0xFFFE && rest >= 24) {
                    // The extensible form names the real format after its size, its bits and its speakers.
                    bytes.skip(8);
                    format = bytes.little(2);
                    rest -= 10;
                }
                final boolean known = (format == 1 && bits >= 8 && bits <= 32)
                        || (format == 3 && (bits == 32 || bits == 64))
                        || ((format == 6 || format == 7) && bits == 8);
                if (!known || bits % 8 != 0 || channels < 1 || channels > 32 || rate < 1 || rate > 768_000
                        || block != channels * bits / 8) {
                    return 0;
                }
                perSecond = block * rate;
                bytes.skip(rest + (length & 1));
            } else if (type.equals("data")) {
                if (perSecond == 0 || data >= 0) {
                    return 0;
                }
                if (open && (length == 0 || length == UNKNOWN_SIZE)) {
                    data = bytes.left();
                    break;
                }
                data = length;
                bytes.skip(length);
                bytes.skip(Math.min(length & 1, bytes.left()));
            } else {
                bytes.skip(length);
                bytes.skip(Math.min(length & 1, bytes.left()));
            }
        }
        return data < block || perSecond == 0 || (bytes.left() > 1 && !open) ? 0 : (double) data / perSecond;
    }

    /**
     * Reads an Ogg with one Vorbis or Opus stream.
     *
     * @param bytes the content, at its start
     * @return the seconds, or 0 if it holds anything else
     * @throws IOException if the content ends early or cannot be read
     */
    private static double ogg(@NotNull final Bytes bytes) throws IOException {
        long serial = -1;
        long rate = 0;
        long skipped = 0;
        long end = 0;
        while (bytes.left() > 0) {
            if (!bytes.text(4).equals("OggS") || bytes.u8() != 0) {
                return 0;
            }
            final boolean first = (bytes.u8() & 2) != 0;
            final long low = bytes.little(4);
            final long position = (bytes.little(4) << 32) | low;
            final long stream = bytes.little(4);
            bytes.skip(8);
            long body = 0;
            for (int segment = bytes.u8(); segment > 0; segment--) {
                body += bytes.u8();
            }
            if (first != (serial < 0) || (serial >= 0 && stream != serial) || position < -1) {
                return 0;
            }
            if (first) {
                serial = stream;
                final String kind = bytes.text(8);
                if (kind.equals("OpusHead")) {
                    bytes.skip(2);
                    skipped = bytes.little(2);
                    rate = 48_000;
                    bytes.skip(body - 12);
                } else if (kind.startsWith("\u0001vorbis")) {
                    // The version's first byte is already read; the channels follow the other three.
                    bytes.skip(4);
                    rate = bytes.little(4);
                    bytes.skip(body - 16);
                } else {
                    return 0;
                }
            } else {
                bytes.skip(body);
                end = Math.max(end, position);
            }
        }
        return rate < 1 || rate > 768_000 ? 0 : (double) (end - skipped) / rate;
    }

    /**
     * Reads an MP3.
     *
     * @param bytes the content, at its start
     * @return the seconds, or 0 if it is no MP3
     * @throws IOException if the content ends early or cannot be read
     */
    private static double mp3(@NotNull final Bytes bytes) throws IOException {
        if (bytes.peek(3).equals("ID3")) {
            bytes.skip(5);
            final boolean footer = (bytes.u8() & 0x10) != 0;
            long length = footer ? 10 : 0;
            for (int shift = 21; shift >= 0; shift -= 7) {
                length += (long) (bytes.u8() & 0x7F) << shift;
            }
            bytes.skip(length);
        }
        int kind = -1;
        int rate = 0;
        long frames = 0;
        long samples = 0;
        while (bytes.left() >= 4) {
            final String start = bytes.peek(4);
            if (start.charAt(0) != 0xFF || (start.charAt(1) & 0xE0) != 0xE0) {
                break;
            }
            // The version, the layer and the samples per second never change inside one sound.
            final int own = ((start.charAt(1) & 0x1E) << 8) | (start.charAt(2) & 0x0C);
            final int version = (start.charAt(1) >> 3) & 3;
            final int bitrate = start.charAt(2) >> 4;
            final int sampling = (start.charAt(2) >> 2) & 3;
            if ((kind >= 0 && own != kind) || version == 1 || ((start.charAt(1) >> 1) & 3) != 1 || bitrate == 0
                    || bitrate == 15 || sampling == 3) {
                return 0;
            }
            kind = own;
            rate = SAMPLES[sampling] >> (version == 3 ? 0 : version == 2 ? 1 : 2);
            final int kilobits = (version == 3 ? RATES_1 : RATES_2)[bitrate];
            final int length = (version == 3 ? 144_000 : 72_000) * kilobits / rate + ((start.charAt(2) >> 1) & 1);
            if (length > bytes.left()) {
                // A download or a recording that was cut inside its last frame still plays.
                bytes.skip(bytes.left());
                break;
            }
            if (frames > 0 || !describes(bytes.peek(40))) {
                samples += version == 3 ? 1_152 : 576;
            }
            frames++;
            bytes.skip(length);
        }
        return frames < MIN_FRAMES || !onlyTags(bytes) ? 0 : (double) samples / rate;
    }

    /**
     * Tells whether an MP3's first frame only describes the file, as encoders write it, and is never heard.
     *
     * @param frame the frame's first bytes
     * @return {@code true} if it holds the mark of such a frame where one stands for its version and channels
     */
    private static boolean describes(@NotNull final String frame) {
        for (final int at : new int[] {13, 21, 36}) {
            if (frame.startsWith("Xing", at) || frame.startsWith("Info", at) || frame.startsWith("VBRI", at)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tells whether only tags and zeros follow the last frame of an MP3.
     *
     * @param bytes the content, after the last frame
     * @return {@code true} if nothing else follows
     * @throws IOException if a tag ends early or the content cannot be read
     */
    private static boolean onlyTags(@NotNull final Bytes bytes) throws IOException {
        while (bytes.left() > 0) {
            if (bytes.left() == 128 && bytes.peek(3).equals("TAG")) {
                return true;
            }
            if (bytes.peek(8).equals("APETAGEX")) {
                bytes.skip(12);
                final long length = bytes.little(4);
                bytes.skip(4);
                // The size counts the items and the footer; a header, which this mark is when one exists, is extra.
                final boolean header = (bytes.little(4) & 0x2000_0000L) != 0;
                bytes.skip(8 + (header ? length : 0));
            } else if (bytes.u8() != 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reads content from its start and knows how much is left.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Bytes implements AutoCloseable {

        /**
         * The content.
         */
        @NotNull
        private final BufferedInputStream input;

        /**
         * The content's size.
         */
        private final long size;

        /**
         * The bytes read or skipped so far.
         */
        private long position;

        /**
         * Wraps the content.
         *
         * @param input the content
         * @param size  the content's size
         */
        Bytes(@NotNull final InputStream input, final long size) {
            this.input = new BufferedInputStream(input, 64 * 1024);
            this.size = size;
        }

        /**
         * Returns how many bytes are left.
         *
         * @return the number of bytes
         */
        long left() {
            return this.size - this.position;
        }

        /**
         * Reads the next bytes as Latin-1 text without consuming them.
         *
         * @param count how many bytes
         * @return the text, shorter if the content ends before
         * @throws IOException if the content cannot be read
         */
        @NotNull
        String peek(final int count) throws IOException {
            this.input.mark(count);
            final byte[] next = this.input.readNBytes(count);
            this.input.reset();
            return new String(next, StandardCharsets.ISO_8859_1);
        }

        /**
         * Reads bytes as Latin-1 text.
         *
         * @param count how many bytes
         * @return the text
         * @throws EOFException if the content has fewer
         * @throws IOException  if the content cannot be read
         */
        @NotNull
        String text(final int count) throws IOException {
            final String text = this.peek(count);
            this.skip(count);
            return text;
        }

        /**
         * Reads one byte.
         *
         * @return the byte, 0 to 255
         * @throws EOFException at the end of the content
         * @throws IOException  if the content cannot be read
         */
        int u8() throws IOException {
            final int value = this.input.read();
            if (value < 0) {
                throw new EOFException();
            }
            this.position++;
            return value;
        }

        /**
         * Reads a number, least significant byte first.
         *
         * @param count how many bytes, at most 4
         * @return the number, never negative
         * @throws EOFException if the content has fewer
         * @throws IOException  if the content cannot be read
         */
        long little(final int count) throws IOException {
            long value = 0;
            for (int index = 0; index < count; index++) {
                value |= (long) this.u8() << (8 * index);
            }
            return value;
        }

        /**
         * Skips bytes.
         *
         * @param count how many bytes
         * @throws EOFException if the content has fewer, or the count is negative
         * @throws IOException  if the content cannot be read
         */
        void skip(final long count) throws IOException {
            if (count < 0 || count > this.left()) {
                throw new EOFException();
            }
            this.input.skipNBytes(count);
            this.position += count;
        }

        /**
         * Closes the content.
         *
         * @throws IOException if the content cannot be closed
         */
        @Override
        public void close() throws IOException {
            this.input.close();
        }
    }
}
