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
import de.splatgames.parison.server.platform.settings.service.FileLimits;
import java.io.BufferedInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Tells what stored content is from its bytes, and reads the size and frames of an image from its header, without
 * decoding any of it.
 *
 * <h2>Formats</h2>
 * The magic bytes decide, never a file name or a type a client claims:
 * <ul>
 *   <li><b>PNG</b> ({@code image/png}): the size from {@code IHDR}; the frames of an animated PNG counted from its
 *       {@code fcTL} chunks, which must match the count {@code acTL} declares. The chunks are walked to
 *       {@code IEND}, skipping their data.</li>
 *   <li><b>WebP</b> ({@code image/webp}): the size from {@code VP8 }, {@code VP8L} or the canvas of {@code VP8X};
 *       the frames are the {@code ANMF} chunks of an animated one. The chunks are walked to the end of the
 *       {@code RIFF}.</li>
 *   <li><b>JPEG</b> ({@code image/jpeg}): the size from the first frame header ({@code SOF0} to {@code SOF15}),
 *       one frame. The segments and the scans' entropy-coded data are walked to the end-of-image marker.</li>
 *   <li><b>GIF</b> ({@code image/gif}): the size from the logical screen, the frames counted by walking the
 *       blocks to the trailer.</li>
 * </ul>
 * WAV, Ogg and MP3 sounds are told by {@link SoundSniffer}, which also reads their length. Anything else is
 * {@value MediaInfo#OCTET_STREAM}, without a size, whatever its name says. SVG is never an image: it
 * is a document that can carry scripts, so it is stored and downloaded as a plain file only.
 *
 * <h2>Refusals</h2>
 * Content that starts like one of the four formats must be a sound image of it, or it is refused with a problem
 * document of status {@code 422}:
 * <ul>
 *   <li>{@link ProblemType#IMAGE_INVALID}: the header ends early or breaks the format.</li>
 *   <li>{@link ProblemType#IMAGE_TOO_LARGE}: the width or height of the image or of any of its frames is above
 *       {@link FileLimits#imageSide()}, width times height above {@link FileLimits#imagePixels()}, or the frames
 *       above {@link FileLimits#imageFrames()}. The headers decide, before any pixel is decoded, so a small file that
 *       claims a huge image costs nothing. A frame must also lie inside its image, or the image is unreadable.</li>
 *   <li>{@link ProblemType#IMAGE_POLYGLOT}: the content is also something else. Bytes after the end of a PNG, GIF or
 *       WebP, a ZIP archive's end record at the end of the file, or markup such as {@code <script} or {@code <html}
 *       in its first {@value #MARKUP_WINDOW} bytes. The one exception is narrow: cameras and phones store further
 *       images after a JPEG's end, so a JPEG may be followed by up to {@value #MAX_TRAILING_JPEGS} further whole
 *       JPEG images, each read to its end and held to the same limits, and by nothing else.</li>
 * </ul>
 * Content that starts like a sound is never refused for being broken or for being something else as well: it is then
 * a plain file. Only a sound that is too long is refused, with {@link ProblemType#SOUND_TOO_LONG}.
 *
 * <p>The sniffer reads the content once from the start, skipping what it does not need, and once more for the last
 * {@value #ZIP_WINDOW} bytes. It is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MediaInfo
 */
public final class MediaSniffer {

    /**
     * How many bytes at the start are searched for markup.
     */
    static final int MARKUP_WINDOW = 1024;

    /**
     * How many bytes at the end are searched for a ZIP archive's end record: the record and its longest comment.
     */
    static final int ZIP_WINDOW = 22 + 65_535;

    /**
     * The media type of PNG.
     */
    static final String PNG = "image/png";

    /**
     * The media type of WebP.
     */
    static final String WEBP = "image/webp";

    /**
     * The media type of JPEG.
     */
    static final String JPEG = "image/jpeg";

    /**
     * The media type of GIF.
     */
    static final String GIF = "image/gif";

    /**
     * The signature of PNG.
     */
    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    /**
     * The markup that refuses an image when it appears at its start, in lower case.
     */
    @NotNull
    private static final List<String> MARKUP = List.of("<script", "<html", "<!doctype", "<svg", "<iframe", "<body",
            "<object", "<embed");

    /**
     * The most further JPEG images that may follow a JPEG's end, as the multi-picture format of cameras and phones
     * stores them.
     */
    static final int MAX_TRAILING_JPEGS = 8;

    /**
     * The largest length a PNG chunk may announce.
     */
    private static final long MAX_CHUNK = 0x7FFF_FFFFL;

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private MediaSniffer() {
    }

    /**
     * Reads what content is.
     *
     * @param source opens the content from its start; called at most three times
     * @param size   the content's size in bytes
     * @param limits the limits an image is held to
     * @return what the content is
     * @throws NullPointerException if an argument is {@code null}
     * @throws ApiException         with status 422 and {@link ProblemType#IMAGE_INVALID},
     *                              {@link ProblemType#IMAGE_TOO_LARGE} or {@link ProblemType#IMAGE_POLYGLOT} if the
     *                              content starts like an image and is refused, or {@link ProblemType#SOUND_TOO_LONG}
     *                              if it is a sound longer than a sound may be
     * @throws IOException          if the content cannot be read
     */
    @NotNull
    public static MediaInfo sniff(@NotNull final Source source, final long size, @NotNull final FileLimits limits)
            throws IOException {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(limits, "limits");
        final MediaInfo info;
        try (Reader reader = new Reader(source.open(), size)) {
            final byte[] head = reader.peek((int) Math.min(size, MARKUP_WINDOW));
            final String format = formatOf(head);
            if (format == null) {
                final MediaInfo sound = markupIn(head) == null ? SoundSniffer.sniff(source, size, head)
                        : MediaInfo.UNKNOWN;
                return sound.isSound() && endsAsArchive(source, size) ? MediaInfo.UNKNOWN : sound;
            }
            reader.format = format;
            requireNoMarkup(format, head);
            info = switch (format) {
                case PNG -> png(reader, limits);
                case WEBP -> webp(reader, limits);
                case JPEG -> jpeg(reader, limits);
                default -> gif(reader, limits);
            };
        }
        if (endsAsArchive(source, size)) {
            throw ApiException.invalid(ProblemType.IMAGE_POLYGLOT, "The file is " + name(info.mediaType())
                    + " image that also ends as a ZIP archive, so it is not stored as an image");
        }
        return info;
    }

    /**
     * Tells the format by its magic bytes.
     *
     * @param head the first bytes
     * @return the media type, or {@code null} if the bytes start no known image
     */
    @Nullable
    static String formatOf(@NotNull final byte[] head) {
        if (startsWith(head, PNG_SIGNATURE)) {
            return PNG;
        }
        if (head.length >= 3 && (head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xD8 && (head[2] & 0xFF) == 0xFF) {
            return JPEG;
        }
        if (startsWith(head, ascii("GIF87a")) || startsWith(head, ascii("GIF89a"))) {
            return GIF;
        }
        if (head.length >= 12 && startsWith(head, ascii("RIFF"))
                && new String(head, 8, 4, StandardCharsets.ISO_8859_1).equals("WEBP")) {
            return WEBP;
        }
        return null;
    }

    /**
     * Reads a PNG: the size from {@code IHDR}, and the chunks to {@code IEND}. An animated PNG declares its frames in
     * {@code acTL} and describes each in an {@code fcTL}; the frames are counted from the {@code fcTL} chunks, which
     * must match the declaration, and each frame must lie inside the image.
     *
     * @param reader the content, at its start
     * @param limits the limits
     * @return the image
     * @throws ApiException as {@link #sniff} describes
     * @throws IOException  if the content cannot be read
     */
    @NotNull
    private static MediaInfo png(@NotNull final Reader reader, @NotNull final FileLimits limits) throws IOException {
        reader.skip(PNG_SIGNATURE.length);
        if (reader.u32be() != 13 || !reader.ascii(4).equals("IHDR")) {
            throw invalid(reader, "its first chunk is not a header of 13 bytes");
        }
        final long width = reader.u32be();
        final long height = reader.u32be();
        if (width < 1 || height < 1 || width > MAX_CHUNK || height > MAX_CHUNK) {
            throw invalid(reader, "its header gives a size of " + width + " x " + height);
        }
        requireSize(reader, width, height, limits);
        reader.skip(5 + 4);
        long declared = 0;
        long controls = 0;
        boolean data = false;
        while (true) {
            final long length = reader.u32be();
            if (length > MAX_CHUNK) {
                throw invalid(reader, "a chunk announces " + length + " bytes");
            }
            final String type = reader.ascii(4);
            if (type.equals("IEND")) {
                reader.skip(length + 4);
                break;
            }
            if (type.equals("acTL")) {
                if (length != 8 || declared != 0) {
                    throw invalid(reader, "its animation chunk has " + length + " bytes or appears twice");
                }
                declared = reader.u32be();
                if (declared < 1) {
                    throw invalid(reader, "it is animated with no frames");
                }
                requireFrames(reader, declared, limits);
                reader.skip(4 + 4);
            } else if (type.equals("fcTL")) {
                if (length != 26) {
                    throw invalid(reader, "a frame chunk has " + length + " bytes instead of 26");
                }
                controls++;
                requireFrames(reader, controls, limits);
                reader.skip(4);
                requireFrame(reader, reader.u32be(), reader.u32be(), reader.u32be(), reader.u32be(), width, height,
                        limits);
                reader.skip(6 + 4);
            } else {
                data |= type.equals("IDAT");
                reader.skip(length + 4);
            }
        }
        if (!data) {
            throw invalid(reader, "it has no image data");
        }
        if (declared != 0 && controls != declared) {
            throw invalid(reader, "it declares " + declared + " frames but describes " + controls);
        }
        requireEnd(reader);
        return MediaInfo.image(PNG, (int) width, (int) height, declared == 0 ? 1 : (int) declared);
    }

    /**
     * Reads a WebP: the size from its first chunk, and the chunks to the end. The frames of an animation are its
     * {@code ANMF} chunks, each of which must lie inside the canvas.
     *
     * @param reader the content, at its start
     * @param limits the limits
     * @return the image
     * @throws ApiException as {@link #sniff} describes
     * @throws IOException  if the content cannot be read
     */
    @NotNull
    private static MediaInfo webp(@NotNull final Reader reader, @NotNull final FileLimits limits) throws IOException {
        reader.skip(4);
        final long end = reader.u32le() + 8;
        reader.skip(4);
        if (end > reader.size) {
            throw invalid(reader, "it announces " + end + " bytes but has " + reader.size);
        }
        if (end < reader.size) {
            throw polyglot(reader, "it has " + (reader.size - end) + " bytes after its end");
        }
        final String first = reader.ascii(4);
        final long firstSize = reader.u32le();
        final long width;
        final long height;
        boolean animated = false;
        switch (first) {
            case "VP8 " -> {
                if (firstSize < 10) {
                    throw invalid(reader, "its image chunk is too short");
                }
                final int tag = reader.u8();
                reader.skip(2);
                if ((tag & 1) != 0 || reader.u8() != 0x9D || reader.u8() != 0x01 || reader.u8() != 0x2A) {
                    throw invalid(reader, "its image chunk does not start with a key frame");
                }
                width = reader.u16le() & 0x3FFF;
                height = reader.u16le() & 0x3FFF;
                reader.skip(padded(firstSize) - 10);
            }
            case "VP8L" -> {
                if (firstSize < 5 || reader.u8() != 0x2F) {
                    throw invalid(reader, "its lossless chunk has no signature");
                }
                final long bits = reader.u32le();
                if (bits >>> 29 != 0) {
                    throw invalid(reader, "its lossless chunk has an unknown version");
                }
                width = (bits & 0x3FFF) + 1;
                height = ((bits >>> 14) & 0x3FFF) + 1;
                reader.skip(padded(firstSize) - 5);
            }
            case "VP8X" -> {
                if (firstSize < 10) {
                    throw invalid(reader, "its extended header is too short");
                }
                animated = (reader.u8() & 0x02) != 0;
                reader.skip(3);
                width = reader.u24le() + 1;
                height = reader.u24le() + 1;
                reader.skip(padded(firstSize) - 10);
            }
            default -> throw invalid(reader, "its first chunk is " + printable(first) + ", not an image chunk");
        }
        if (width < 1 || height < 1) {
            throw invalid(reader, "its header gives a size of " + width + " x " + height);
        }
        requireSize(reader, width, height, limits);
        long frames = 0;
        while (reader.position < end) {
            final String type = reader.ascii(4);
            final long chunk = reader.u32le();
            if (type.equals("ANMF")) {
                if (!animated || chunk < 16) {
                    throw invalid(reader, "it has a frame chunk that does not belong to an animation");
                }
                frames++;
                requireFrames(reader, frames, limits);
                final long left = reader.u24le() * 2;
                final long top = reader.u24le() * 2;
                requireFrame(reader, reader.u24le() + 1, reader.u24le() + 1, left, top, width, height, limits);
                reader.skip(padded(chunk) - 12);
            } else {
                reader.skip(padded(chunk));
            }
        }
        if (reader.position != end) {
            throw invalid(reader, "its last chunk runs past its end");
        }
        if (animated && frames == 0) {
            throw invalid(reader, "it is animated with no frames");
        }
        return MediaInfo.image(WEBP, (int) width, (int) height, animated ? (int) frames : 1);
    }

    /**
     * Reads a JPEG: its segments to its first frame header, which gives the size, then its scans to the end-of-image
     * marker. Bytes after that marker are refused unless they are further whole JPEG images, at most
     * {@value #MAX_TRAILING_JPEGS} of them, as cameras and phones append (the multi-picture format); each of those is
     * read the same way and held to the same limits.
     *
     * @param reader the content, at its start
     * @param limits the limits
     * @return the image, with the size of the first image
     * @throws ApiException as {@link #sniff} describes
     * @throws IOException  if the content cannot be read
     */
    @NotNull
    private static MediaInfo jpeg(@NotNull final Reader reader, @NotNull final FileLimits limits) throws IOException {
        final long[] size = jpegImage(reader, limits);
        int trailing = 0;
        while (reader.position < reader.size) {
            final byte[] next = reader.peek((int) Math.min(2, reader.size - reader.position));
            if (next.length < 2 || (next[0] & 0xFF) != 0xFF || (next[1] & 0xFF) != 0xD8) {
                throw polyglot(reader, "it has " + (reader.size - reader.position) + " bytes after its end that are "
                        + "no further JPEG image");
            }
            trailing++;
            if (trailing > MAX_TRAILING_JPEGS) {
                throw polyglot(reader, "it carries more than " + MAX_TRAILING_JPEGS + " further images after its "
                        + "end");
            }
            jpegImage(reader, limits);
        }
        requireEnd(reader);
        return MediaInfo.image(JPEG, (int) size[0], (int) size[1], 1);
    }

    /**
     * Reads one JPEG image from its start-of-image marker to its end-of-image marker.
     *
     * @param reader the content, at a start-of-image marker
     * @param limits the limits
     * @return the width and height of its first frame header
     * @throws ApiException as {@link #sniff} describes
     * @throws IOException  if the content cannot be read
     */
    @NotNull
    private static long[] jpegImage(@NotNull final Reader reader, @NotNull final FileLimits limits)
            throws IOException {
        reader.skip(2);
        long[] size = null;
        int marker = nextMarker(reader);
        while (true) {
            if ((marker >= 0xD0 && marker <= 0xD7) || marker == 0x01) {
                marker = nextMarker(reader);
                continue;
            }
            if (marker == 0xD9) {
                if (size == null) {
                    throw invalid(reader, "it ends before any frame header");
                }
                return size;
            }
            if (marker == 0x00 || marker == 0xD8) {
                throw invalid(reader, "it has a marker out of place");
            }
            final int length = reader.u16be();
            if (length < 2) {
                throw invalid(reader, "a segment announces " + length + " bytes");
            }
            if (frameHeader(marker)) {
                if (length < 8) {
                    throw invalid(reader, "its frame header is too short");
                }
                reader.skip(1);
                final int height = reader.u16be();
                final int width = reader.u16be();
                if (width < 1 || height < 1) {
                    throw invalid(reader, "its frame header gives a size of " + width + " x " + height);
                }
                requireSize(reader, width, height, limits);
                if (size == null) {
                    size = new long[] {width, height};
                }
                reader.skip(length - 7);
                marker = nextMarker(reader);
            } else if (marker == 0xDA) {
                if (size == null) {
                    throw invalid(reader, "it has no frame header before its image data");
                }
                reader.skip(length - 2);
                marker = afterScan(reader);
            } else {
                reader.skip(length - 2);
                marker = nextMarker(reader);
            }
        }
    }

    /**
     * Reads the next JPEG marker, which must follow at once, skipping fill bytes.
     *
     * @param reader the content, at a marker
     * @return the marker's code
     * @throws ApiException with {@link ProblemType#IMAGE_INVALID} if no marker follows or the content ends
     * @throws IOException  if the content cannot be read
     */
    private static int nextMarker(@NotNull final Reader reader) throws IOException {
        if (reader.u8() != 0xFF) {
            throw invalid(reader, "a segment does not start with a marker");
        }
        int marker = reader.u8();
        while (marker == 0xFF) {
            marker = reader.u8();
        }
        return marker;
    }

    /**
     * Reads past the entropy-coded data of a JPEG scan, to the marker that ends it; stuffed bytes ({@code FF 00})
     * and restart markers belong to the scan.
     *
     * @param reader the content, inside a scan's data
     * @return the code of the marker after the scan
     * @throws ApiException with {@link ProblemType#IMAGE_INVALID} if the content ends inside the scan
     * @throws IOException  if the content cannot be read
     */
    private static int afterScan(@NotNull final Reader reader) throws IOException {
        while (true) {
            if (reader.u8() != 0xFF) {
                continue;
            }
            int marker = reader.u8();
            while (marker == 0xFF) {
                marker = reader.u8();
            }
            if (marker != 0x00 && !(marker >= 0xD0 && marker <= 0xD7)) {
                return marker;
            }
        }
    }

    /**
     * Tells whether a JPEG marker starts a frame header: {@code SOF0} to {@code SOF15} without {@code DHT},
     * {@code JPG} and {@code DAC}.
     *
     * @param marker the marker
     * @return {@code true} for a frame header
     */
    private static boolean frameHeader(final int marker) {
        return marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC;
    }

    /**
     * Reads a GIF: the logical screen, and the blocks to the trailer, counting the frames and holding each frame's
     * size to the limits and to the screen.
     *
     * @param reader the content, at its start
     * @param limits the limits
     * @return the image
     * @throws ApiException as {@link #sniff} describes
     * @throws IOException  if the content cannot be read
     */
    @NotNull
    private static MediaInfo gif(@NotNull final Reader reader, @NotNull final FileLimits limits) throws IOException {
        reader.skip(6);
        final int width = reader.u16le();
        final int height = reader.u16le();
        if (width < 1 || height < 1) {
            throw invalid(reader, "its logical screen is " + width + " x " + height);
        }
        requireSize(reader, width, height, limits);
        final int packed = reader.u8();
        reader.skip(2);
        if ((packed & 0x80) != 0) {
            reader.skip(3L << ((packed & 0x07) + 1));
        }
        long frames = 0;
        while (true) {
            final int block = reader.u8();
            if (block == 0x3B) {
                break;
            }
            if (block == 0x21) {
                reader.skip(1);
                skipSubBlocks(reader);
            } else if (block == 0x2C) {
                frames++;
                requireFrames(reader, frames, limits);
                final int left = reader.u16le();
                final int top = reader.u16le();
                requireFrame(reader, reader.u16le(), reader.u16le(), left, top, width, height, limits);
                final int local = reader.u8();
                if ((local & 0x80) != 0) {
                    reader.skip(3L << ((local & 0x07) + 1));
                }
                reader.skip(1);
                skipSubBlocks(reader);
            } else {
                throw invalid(reader, "it has an unknown block 0x" + Integer.toHexString(block));
            }
        }
        if (frames == 0) {
            throw invalid(reader, "it has no frames");
        }
        requireEnd(reader);
        return MediaInfo.image(GIF, width, height, (int) frames);
    }

    /**
     * Refuses a frame of an animation that is empty, breaks the limits or lies outside its image.
     *
     * @param reader      the content, for the format's name
     * @param frameWidth  the frame's width
     * @param frameHeight the frame's height
     * @param left        the frame's left edge in the image
     * @param top         the frame's top edge in the image
     * @param width       the image's width
     * @param height      the image's height
     * @param limits      the limits
     * @throws ApiException with {@link ProblemType#IMAGE_TOO_LARGE} if the frame breaks the limits, or
     *                      {@link ProblemType#IMAGE_INVALID} if it is empty or lies outside the image
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    private static void requireFrame(@NotNull final Reader reader,
                                     final long frameWidth,
                                     final long frameHeight,
                                     final long left,
                                     final long top,
                                     final long width,
                                     final long height,
                                     @NotNull final FileLimits limits) {
        if (frameWidth < 1 || frameHeight < 1) {
            throw invalid(reader, "a frame has a size of " + frameWidth + " x " + frameHeight);
        }
        requireSize(reader, frameWidth, frameHeight, limits);
        if (left + frameWidth > width || top + frameHeight > height) {
            throw invalid(reader, "a frame of " + frameWidth + " x " + frameHeight + " at " + left + ", " + top
                    + " lies outside the image of " + width + " x " + height);
        }
    }

    /**
     * Skips the data sub-blocks of a GIF block, up to and with the empty one that ends them.
     *
     * @param reader the content, at the first sub-block
     * @throws ApiException with {@link ProblemType#IMAGE_INVALID} if the content ends first
     * @throws IOException  if the content cannot be read
     */
    private static void skipSubBlocks(@NotNull final Reader reader) throws IOException {
        int length = reader.u8();
        while (length != 0) {
            reader.skip(length);
            length = reader.u8();
        }
    }

    /**
     * Refuses markup at the start of an image.
     *
     * @param format the image's media type
     * @param head   the first bytes
     * @throws ApiException with {@link ProblemType#IMAGE_POLYGLOT} if the bytes hold markup
     */
    private static void requireNoMarkup(@NotNull final String format, @NotNull final byte[] head) {
        final String markup = markupIn(head);
        if (markup != null) {
            throw ApiException.invalid(ProblemType.IMAGE_POLYGLOT, "The file starts as " + name(format)
                    + " image but holds the markup " + markup + " near its start, so it is not stored as an image");
        }
    }

    /**
     * Looks for markup in the first bytes of content.
     *
     * @param head the first bytes
     * @return the markup found, or {@code null} if there is none
     */
    @Nullable
    private static String markupIn(@NotNull final byte[] head) {
        final String text = new String(head, StandardCharsets.ISO_8859_1).toLowerCase(Locale.ROOT);
        return MARKUP.stream().filter(text::contains).findFirst().orElse(null);
    }

    /**
     * Tells whether the last bytes of content end a ZIP archive.
     *
     * @param source opens the content
     * @param size   the content's size
     * @return {@code true} if a ZIP end record ends exactly at the end of the file, as a ZIP reader looks for it
     * @throws IOException if the content cannot be read
     */
    private static boolean endsAsArchive(@NotNull final Source source, final long size) throws IOException {
        final int window = (int) Math.min(size, ZIP_WINDOW);
        final byte[] tail;
        try (InputStream input = source.open()) {
            input.skipNBytes(size - window);
            tail = input.readNBytes(window);
        } catch (final EOFException exception) {
            return false;
        }
        for (int at = tail.length - 22; at >= 0; at--) {
            if (tail[at] == 'P' && tail[at + 1] == 'K' && tail[at + 2] == 5 && tail[at + 3] == 6) {
                final int comment = (tail[at + 20] & 0xFF) | (tail[at + 21] & 0xFF) << 8;
                if (at + 22 + comment == tail.length) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Refuses an image whose size breaks the limits.
     *
     * @param reader the content, for the format's name
     * @param width  the width
     * @param height the height
     * @param limits the limits
     * @throws ApiException with {@link ProblemType#IMAGE_TOO_LARGE} if a side or the pixels are above the limits
     */
    private static void requireSize(@NotNull final Reader reader,
                                    final long width,
                                    final long height,
                                    @NotNull final FileLimits limits) {
        if (width > limits.imageSide() || height > limits.imageSide()) {
            throw ApiException.invalid(ProblemType.IMAGE_TOO_LARGE, "The " + bare(reader.format) + " image is "
                    + width + " x " + height + " pixels; a side may have at most " + limits.imageSide() + " pixels");
        }
        if (width * height > limits.imagePixels()) {
            throw ApiException.invalid(ProblemType.IMAGE_TOO_LARGE, "The " + bare(reader.format) + " image is "
                    + width + " x " + height + " pixels; an image may have at most " + limits.imagePixels()
                    + " pixels");
        }
    }

    /**
     * Refuses an animation with more frames than the limit.
     *
     * @param reader the content, for the format's name
     * @param frames the frames found so far
     * @param limits the limits
     * @throws ApiException with {@link ProblemType#IMAGE_TOO_LARGE} if the frames are above the limit
     */
    private static void requireFrames(@NotNull final Reader reader,
                                      final long frames,
                                      @NotNull final FileLimits limits) {
        if (frames > limits.imageFrames()) {
            throw ApiException.invalid(ProblemType.IMAGE_TOO_LARGE, "The " + bare(reader.format) + " image has "
                    + "more than " + limits.imageFrames() + " frames; an image may have at most "
                    + limits.imageFrames());
        }
    }

    /**
     * Refuses bytes after the end of an image.
     *
     * @param reader the content, at the image's end
     * @throws ApiException with {@link ProblemType#IMAGE_POLYGLOT} if bytes follow
     * @throws IOException  if the content cannot be read
     */
    private static void requireEnd(@NotNull final Reader reader) throws IOException {
        if (reader.position < reader.size || reader.input.read() >= 0) {
            throw polyglot(reader, "it has " + Math.max(1, reader.size - reader.position) + " bytes after its end");
        }
    }

    /**
     * Returns the refusal of a header that ends early or breaks the format.
     *
     * @param reader the content
     * @param why    what is wrong, as the end of a sentence
     * @return the exception
     */
    @NotNull
    private static ApiException invalid(@NotNull final Reader reader, @NotNull final String why) {
        return ApiException.invalid(ProblemType.IMAGE_INVALID, "The file starts as " + name(reader.format)
                + " image but cannot be read as one: " + why);
    }

    /**
     * Returns the refusal of an image that is also something else.
     *
     * @param reader the content
     * @param why    what else it holds, as the end of a sentence
     * @return the exception
     */
    @NotNull
    private static ApiException polyglot(@NotNull final Reader reader, @NotNull final String why) {
        return ApiException.invalid(ProblemType.IMAGE_POLYGLOT, "The file is " + name(reader.format) + " image, but "
                + why + ", so it is not stored as an image");
    }

    /**
     * Returns the name of a format with its article.
     *
     * @param format the media type
     * @return for example {@code a PNG}
     */
    @NotNull
    private static String name(@NotNull final String format) {
        return switch (format) {
            case PNG -> "a PNG";
            case WEBP -> "a WebP";
            case JPEG -> "a JPEG";
            default -> "a GIF";
        };
    }

    /**
     * Returns the name of a format.
     *
     * @param format the media type
     * @return for example {@code PNG}
     */
    @NotNull
    private static String bare(@NotNull final String format) {
        return name(format).substring(2);
    }

    /**
     * Rounds a RIFF chunk's size up to the even number of bytes it takes.
     *
     * @param size the chunk's size
     * @return the size with its padding byte
     */
    private static long padded(final long size) {
        return size + (size & 1);
    }

    /**
     * Shows four bytes of a chunk type safely in a message.
     *
     * @param type the type as Latin-1 text
     * @return the type in quotes, with anything not printable as {@code ?}
     */
    @NotNull
    private static String printable(@NotNull final String type) {
        final StringBuilder text = new StringBuilder("\"");
        for (int index = 0; index < type.length(); index++) {
            final char character = type.charAt(index);
            text.append(character >= 0x20 && character < 0x7F ? character : '?');
        }
        return text.append('"').toString();
    }

    /**
     * Tells whether bytes start with a prefix.
     *
     * @param bytes  the bytes
     * @param prefix the prefix
     * @return {@code true} if they do
     */
    private static boolean startsWith(@NotNull final byte[] bytes, @NotNull final byte[] prefix) {
        if (bytes.length < prefix.length) {
            return false;
        }
        for (int index = 0; index < prefix.length; index++) {
            if (bytes[index] != prefix[index]) {
                return false;
            }
        }
        return true;
    }

    /**
     * Encodes ASCII text.
     *
     * @param text the text
     * @return its bytes
     */
    @NotNull
    private static byte[] ascii(@NotNull final String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    /**
     * Opens content from its start.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Source {

        /**
         * Opens the content.
         *
         * @return the stream, from the first byte; the caller closes it
         * @throws IOException if the content cannot be opened
         */
        @NotNull
        InputStream open() throws IOException;
    }

    /**
     * Reads the content from its start, counting where it is and refusing to read past the size.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Reader implements AutoCloseable {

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
         * The media type of the format being read, for messages.
         */
        @NotNull
        private String format = PNG;

        /**
         * Wraps the content.
         *
         * @param input the content
         * @param size  the content's size
         */
        Reader(@NotNull final InputStream input, final long size) {
            this.input = new BufferedInputStream(input, 64 * 1024);
            this.size = size;
        }

        /**
         * Returns the first bytes without consuming them.
         *
         * @param count how many bytes, at most the buffer's size
         * @return the bytes, fewer if the content is shorter
         * @throws IOException if the content cannot be read
         */
        @NotNull
        byte[] peek(final int count) throws IOException {
            this.input.mark(count);
            final byte[] head = this.input.readNBytes(count);
            this.input.reset();
            return head;
        }

        /**
         * Reads one byte.
         *
         * @return the byte, 0 to 255
         * @throws ApiException with {@link ProblemType#IMAGE_INVALID} at the end of the content
         * @throws IOException  if the content cannot be read
         */
        int u8() throws IOException {
            final int value = this.position < this.size ? this.input.read() : -1;
            if (value < 0) {
                throw this.truncated();
            }
            this.position++;
            return value;
        }

        /**
         * Reads a 16-bit number, most significant byte first.
         *
         * @return the number
         * @throws ApiException with {@link ProblemType#IMAGE_INVALID} at the end of the content
         * @throws IOException  if the content cannot be read
         */
        int u16be() throws IOException {
            return this.u8() << 8 | this.u8();
        }

        /**
         * Reads a 16-bit number, least significant byte first.
         *
         * @return the number
         * @throws ApiException with {@link ProblemType#IMAGE_INVALID} at the end of the content
         * @throws IOException  if the content cannot be read
         */
        int u16le() throws IOException {
            return this.u8() | this.u8() << 8;
        }

        /**
         * Reads a 24-bit number, least significant byte first.
         *
         * @return the number
         * @throws ApiException with {@link ProblemType#IMAGE_INVALID} at the end of the content
         * @throws IOException  if the content cannot be read
         */
        long u24le() throws IOException {
            return this.u8() | this.u8() << 8 | (long) this.u8() << 16;
        }

        /**
         * Reads a 32-bit number, most significant byte first.
         *
         * @return the number, 0 to {@code 2^32 - 1}
         * @throws ApiException with {@link ProblemType#IMAGE_INVALID} at the end of the content
         * @throws IOException  if the content cannot be read
         */
        long u32be() throws IOException {
            return (long) this.u16be() << 16 | this.u16be();
        }

        /**
         * Reads a 32-bit number, least significant byte first.
         *
         * @return the number, 0 to {@code 2^32 - 1}
         * @throws ApiException with {@link ProblemType#IMAGE_INVALID} at the end of the content
         * @throws IOException  if the content cannot be read
         */
        long u32le() throws IOException {
            return this.u16le() | (long) this.u16le() << 16;
        }

        /**
         * Reads bytes as Latin-1 text.
         *
         * @param count how many bytes
         * @return the text
         * @throws ApiException with {@link ProblemType#IMAGE_INVALID} at the end of the content
         * @throws IOException  if the content cannot be read
         */
        @NotNull
        String ascii(final int count) throws IOException {
            final byte[] bytes = new byte[count];
            for (int index = 0; index < count; index++) {
                bytes[index] = (byte) this.u8();
            }
            return new String(bytes, StandardCharsets.ISO_8859_1);
        }

        /**
         * Skips bytes.
         *
         * @param count how many bytes; not negative
         * @throws ApiException with {@link ProblemType#IMAGE_INVALID} if the content has fewer
         * @throws IOException  if the content cannot be read
         */
        void skip(final long count) throws IOException {
            if (count < 0 || count > this.size - this.position) {
                throw this.truncated();
            }
            try {
                this.input.skipNBytes(count);
            } catch (final EOFException exception) {
                throw this.truncated();
            }
            this.position += count;
        }

        /**
         * Returns the refusal of content that ends inside its header.
         *
         * @return the exception
         */
        @NotNull
        private ApiException truncated() {
            return invalid(this, "it ends after " + this.position + " bytes, before the image does");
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
