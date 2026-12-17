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

import de.splatgames.parison.module.api.testing.ModuleTester;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A checked clip file and its poster: one variant of a {@link ClipDefinition}, read from the jar and found to be a
 * short silent video of a size Parison shows.
 *
 * <p>The file is checked by its content, never by its name, and only as far as its headers: the container's structure
 * is walked to find its one track, its codec, its size and its duration, but no frame is decoded, so the check needs
 * no media library. The browser decodes the video; the limits below bound what it has to.
 * {@link #check(ClipDefinition, ScreenshotDefinition.Variant, Format, byte[], Screenshot.Format, byte[])} refuses:
 * <ul>
 *   <li>a file above {@value #MAX_BYTES} bytes;</li>
 *   <li>a file that is neither a WebM nor an MP4 file, or whose content is the other format than its name says;</li>
 *   <li>a file with any track but its one video track: a clip has no sound, so nothing in the news ever plays
 *       sound, and no subtitles or second picture;</li>
 *   <li>a video track of another codec than VP8, VP9 or AV1 in WebM, or H.264 or AV1 in MP4, which every browser
 *       Parison supports plays;</li>
 *   <li>a picture that is not 16:10 within one pixel, or below {@value #MIN_WIDTH} or above {@value #MAX_WIDTH}
 *       pixels wide;</li>
 *   <li>a file without a duration, or one above {@value #MAX_SECONDS} seconds: a clip shows one gesture, not a
 *       tutorial;</li>
 *   <li>a WebM whose elements are cut off or of unknown size anywhere but the segment and its clusters, or an MP4
 *       whose boxes are cut off or which has no {@code moov} box.</li>
 * </ul>
 * The poster is a still picture checked by the rules of {@link Screenshot}: a PNG or WebP of 16:10, at least
 * {@value Screenshot#MIN_WIDTH} pixels wide.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClipSpec
 * @see ModuleTester#releases()
 */
public final class Clip {

    /**
     * The largest clip file accepted, in bytes.
     */
    public static final int MAX_BYTES = 6 * 1024 * 1024;

    /**
     * The smallest width accepted, in pixels.
     */
    public static final int MIN_WIDTH = 1280;

    /**
     * The largest width accepted, in pixels.
     */
    public static final int MAX_WIDTH = 1920;

    /**
     * The longest clip accepted, in seconds.
     */
    public static final int MAX_SECONDS = 20;

    /**
     * The WebM codecs a clip may use.
     */
    private static final Set<String> WEBM_CODECS = Set.of("V_VP8", "V_VP9", "V_AV1");

    /**
     * The MP4 sample entries a clip may use: H.264 and AV1.
     */
    private static final Set<String> MP4_CODECS = Set.of("avc1", "avc3", "av01");

    /**
     * The EBML id of the EBML header.
     */
    private static final long EBML = 0x1A45DFA3L;

    /**
     * The EBML id of the document type in the header.
     */
    private static final long DOC_TYPE = 0x4282L;

    /**
     * The EBML id of the segment.
     */
    private static final long SEGMENT = 0x18538067L;

    /**
     * The EBML id of the segment information.
     */
    private static final long INFO = 0x1549A966L;

    /**
     * The EBML id of the time scale in the segment information.
     */
    private static final long TIMECODE_SCALE = 0x2AD7B1L;

    /**
     * The EBML id of the duration in the segment information.
     */
    private static final long DURATION = 0x4489L;

    /**
     * The EBML id of the tracks.
     */
    private static final long TRACKS = 0x1654AE6BL;

    /**
     * The EBML id of one track.
     */
    private static final long TRACK_ENTRY = 0xAEL;

    /**
     * The EBML id of a track's type.
     */
    private static final long TRACK_TYPE = 0x83L;

    /**
     * The EBML id of a track's codec.
     */
    private static final long CODEC_ID = 0x86L;

    /**
     * The EBML id of a track's video settings.
     */
    private static final long VIDEO = 0xE0L;

    /**
     * The EBML id of the width of a video track.
     */
    private static final long PIXEL_WIDTH = 0xB0L;

    /**
     * The EBML id of the height of a video track.
     */
    private static final long PIXEL_HEIGHT = 0xBAL;

    /**
     * The EBML id of a cluster, the first element of the video data.
     */
    private static final long CLUSTER = 0x1F43B675L;

    /**
     * The size of an EBML element whose size is unknown: every value bit set.
     */
    private static final long UNKNOWN = -1L;

    /**
     * The definition the file belongs to.
     */
    @NotNull
    private final ClipDefinition definition;

    /**
     * The variant the file is.
     */
    @NotNull
    private final ScreenshotDefinition.Variant variant;

    /**
     * The file's format.
     */
    @NotNull
    private final Format format;

    /**
     * The width in pixels.
     */
    private final int width;

    /**
     * The height in pixels.
     */
    private final int height;

    /**
     * The duration in milliseconds.
     */
    private final long durationMillis;

    /**
     * The file's bytes, owned by this instance.
     */
    @NotNull
    private final byte[] content;

    /**
     * The poster's format.
     */
    @NotNull
    private final Screenshot.Format posterFormat;

    /**
     * The poster's bytes, owned by this instance.
     */
    @NotNull
    private final byte[] poster;

    /**
     * Creates a checked clip.
     *
     * @param definition     the definition
     * @param variant        the variant
     * @param format         the format
     * @param size           the width and the height in pixels
     * @param durationMillis the duration in milliseconds
     * @param content        the bytes, already copied
     * @param posterFormat   the poster's format
     * @param poster         the poster's bytes, already copied
     */
    private Clip(@NotNull final ClipDefinition definition,
                 @NotNull final ScreenshotDefinition.Variant variant,
                 @NotNull final Format format,
                 @NotNull final int[] size,
                 final long durationMillis,
                 @NotNull final byte[] content,
                 @NotNull final Screenshot.Format posterFormat,
                 @NotNull final byte[] poster) {
        this.definition = definition;
        this.variant = variant;
        this.format = format;
        this.width = size[0];
        this.height = size[1];
        this.durationMillis = durationMillis;
        this.content = content;
        this.posterFormat = posterFormat;
        this.poster = poster;
    }

    /**
     * Checks one variant's clip file and poster and returns the checked clip.
     *
     * @param definition   the declared clip
     * @param variant      the variant the files are, one of {@link ClipDefinition#variants()}
     * @param format       the format the clip file's name says, its extension
     * @param content      the clip file's bytes; they are copied
     * @param posterFormat the format the poster's name says
     * @param poster       the poster's bytes; they are copied
     * @return the checked clip, with the size and duration read from the file
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a file breaks a rule of the class description; the message names the file,
     *                                  what is wrong and how to fix it
     */
    @NotNull
    @Contract("_, _, _, _, _, _ -> new")
    public static Clip check(@NotNull final ClipDefinition definition,
                             @NotNull final ScreenshotDefinition.Variant variant,
                             @NotNull final Format format,
                             @NotNull final byte[] content,
                             @NotNull final Screenshot.Format posterFormat,
                             @NotNull final byte[] poster) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(variant, "variant");
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(posterFormat, "posterFormat");
        Objects.requireNonNull(poster, "poster");
        final String entry = definition.entry(variant, format);
        if (content.length > MAX_BYTES) {
            throw refused(entry, "is " + content.length + " bytes; a clip has at most " + MAX_BYTES + " bytes, so "
                    + "make it shorter or encode it at a lower bit rate");
        }
        final Format actual = Format.of(content);
        if (actual == null) {
            throw refused(entry, "is neither a WebM nor an MP4 file; save it in one of these formats");
        }
        if (actual != format) {
            throw refused(entry, "is a " + actual.label() + " file; name it ." + actual.extension());
        }
        final long[] read = actual == Format.WEBM ? webm(entry, content) : mp4(entry, content);
        final int width = (int) read[0];
        final int height = (int) read[1];
        final long millis = read[2];
        if (width < MIN_WIDTH || width > MAX_WIDTH) {
            throw refused(entry, "is " + width + " by " + height + " pixels; a clip is " + MIN_WIDTH + " to "
                    + MAX_WIDTH + " pixels wide, for example 1440 by 900");
        }
        if (Math.abs((long) height * Screenshot.RATIO_WIDTH - (long) width * Screenshot.RATIO_HEIGHT)
                > Screenshot.RATIO_WIDTH) {
            throw refused(entry, "is " + width + " by " + height + " pixels; every clip is 16:10, so at " + width
                    + " pixels wide it is " + Math.round(width * (double) Screenshot.RATIO_HEIGHT
                    / Screenshot.RATIO_WIDTH) + " pixels high");
        }
        if (millis <= 0) {
            throw refused(entry, "has no duration; write the duration into the file, which some recorders leave out");
        }
        if (millis > MAX_SECONDS * 1000L) {
            throw refused(entry, "is " + (millis / 1000.0) + " seconds long; a clip is at most " + MAX_SECONDS
                    + " seconds, so show one gesture");
        }
        Screenshot.checkStill(definition.posterEntry(variant, posterFormat), posterFormat, poster);
        return new Clip(definition, variant, actual, new int[] {width, height}, millis, content.clone(),
                posterFormat, poster.clone());
    }

    /**
     * Reads and checks the files of every variant of several clips, as Parison does when it loads their owner.
     *
     * <p>For each variant exactly one of the WebM and the MP4 name must exist, and exactly one of the PNG and the
     * WebP poster. Every variant must pass {@link #check(ClipDefinition, ScreenshotDefinition.Variant, Format,
     * byte[], Screenshot.Format, byte[])} and have the width and height of the clip's first variant, and all files
     * together have at most {@value ClipDefinition#MAX_TOTAL_BYTES} bytes. A clip with a problem is left out as a
     * whole, with the problem in {@link Files#problems()}, and the others are kept.
     *
     * @param definitions the declared clips, in declaration order
     * @param files       returns the bytes of a jar entry, or {@code null} if there is no such file; it may stop
     *                    reading after {@value #MAX_BYTES} plus one bytes
     * @return the checked files by clip name, in declaration order, and the problems
     * @throws NullPointerException if an argument is or contains {@code null}
     */
    @NotNull
    public static Files checkFiles(@NotNull final Collection<ClipDefinition> definitions,
                                   @NotNull final Function<String, byte[]> files) {
        Objects.requireNonNull(definitions, "definitions");
        Objects.requireNonNull(files, "files");
        final Map<String, List<Clip>> checked = new LinkedHashMap<>();
        final List<String> problems = new ArrayList<>();
        long total = 0;
        for (final ClipDefinition definition : definitions) {
            Objects.requireNonNull(definition, "definitions element");
            final List<Clip> variants = new ArrayList<>();
            final List<String> own = new ArrayList<>();
            for (final ScreenshotDefinition.Variant variant : definition.variants()) {
                final byte[] webm = files.apply(definition.entry(variant, Format.WEBM));
                final byte[] mp4 = files.apply(definition.entry(variant, Format.MP4));
                final byte[] png = files.apply(definition.posterEntry(variant, Screenshot.Format.PNG));
                final byte[] webp = files.apply(definition.posterEntry(variant, Screenshot.Format.WEBP));
                if (webm != null && mp4 != null) {
                    own.add("The clip " + definition.name() + " has both " + definition.entry(variant, Format.WEBM)
                            + " and " + definition.entry(variant, Format.MP4) + "; keep one");
                    continue;
                }
                if (webm == null && mp4 == null) {
                    own.add("The clip " + definition.name() + " has no file for its variant " + variant + "; put "
                            + definition.entry(variant, Format.WEBM) + " or " + definition.entry(variant, Format.MP4)
                            + " into the jar");
                    continue;
                }
                if (png != null && webp != null) {
                    own.add("The clip " + definition.name() + " has both " + definition.posterEntry(variant,
                            Screenshot.Format.PNG) + " and " + definition.posterEntry(variant,
                            Screenshot.Format.WEBP) + "; keep one");
                    continue;
                }
                if (png == null && webp == null) {
                    own.add("The clip " + definition.name() + " has no poster for its variant " + variant + "; put "
                            + definition.posterEntry(variant, Screenshot.Format.WEBP) + ", a still of the clip, "
                            + "into the jar");
                    continue;
                }
                try {
                    final Clip clip = check(definition, variant, webm != null ? Format.WEBM : Format.MP4,
                            webm != null ? webm : Objects.requireNonNull(mp4), png != null ? Screenshot.Format.PNG
                                    : Screenshot.Format.WEBP, png != null ? png : Objects.requireNonNull(webp));
                    if (!variants.isEmpty() && (clip.width() != variants.getFirst().width()
                            || clip.height() != variants.getFirst().height())) {
                        own.add("The clip " + clip.entry() + " is " + clip.width() + " by " + clip.height()
                                + " pixels, but " + variants.getFirst().entry() + " is " + variants.getFirst().width()
                                + " by " + variants.getFirst().height() + "; record every variant at the same size");
                        continue;
                    }
                    variants.add(clip);
                } catch (final IllegalArgumentException exception) {
                    own.add(Objects.requireNonNull(exception.getMessage()));
                }
            }
            final long size = variants.stream().mapToLong(clip -> (long) clip.size() + clip.posterSize()).sum();
            if (own.isEmpty() && total + size > ClipDefinition.MAX_TOTAL_BYTES) {
                own.add("The clip " + definition.name() + " would bring the clips to " + (total + size) + " bytes; all "
                        + "clips together have at most " + ClipDefinition.MAX_TOTAL_BYTES + " bytes");
            }
            if (own.isEmpty()) {
                total += size;
                checked.put(definition.name(), List.copyOf(variants));
            } else {
                problems.addAll(own);
            }
        }
        return new Files(checked, problems);
    }

    /**
     * Returns the definition the file belongs to.
     *
     * @return the definition
     */
    @NotNull
    public ClipDefinition definition() {
        return this.definition;
    }

    /**
     * Returns the variant the file is.
     *
     * @return the variant
     */
    @NotNull
    public ScreenshotDefinition.Variant variant() {
        return this.variant;
    }

    /**
     * Returns the file's format, read from its content.
     *
     * @return the format
     */
    @NotNull
    public Format format() {
        return this.format;
    }

    /**
     * Returns the width.
     *
     * @return the width in pixels
     */
    public int width() {
        return this.width;
    }

    /**
     * Returns the height.
     *
     * @return the height in pixels
     */
    public int height() {
        return this.height;
    }

    /**
     * Returns the duration.
     *
     * @return the duration in milliseconds, above zero and at most {@value #MAX_SECONDS} seconds
     */
    public long durationMillis() {
        return this.durationMillis;
    }

    /**
     * Returns the size of the clip file.
     *
     * @return the number of bytes
     */
    public int size() {
        return this.content.length;
    }

    /**
     * Returns the jar entry of the clip file.
     *
     * @return for example {@code META-INF/parison/clips/animate-tiles.de.webm}
     */
    @NotNull
    public String entry() {
        return this.definition.entry(this.variant, this.format);
    }

    /**
     * Returns the clip file's bytes.
     *
     * @return a copy of the bytes, as they were checked
     */
    @NotNull
    public byte[] bytes() {
        return this.content.clone();
    }

    /**
     * Returns the poster's format.
     *
     * @return the format
     */
    @NotNull
    public Screenshot.Format posterFormat() {
        return this.posterFormat;
    }

    /**
     * Returns the size of the poster.
     *
     * @return the number of bytes
     */
    public int posterSize() {
        return this.poster.length;
    }

    /**
     * Returns the jar entry of the poster.
     *
     * @return for example {@code META-INF/parison/clips/animate-tiles.de.poster.webp}
     */
    @NotNull
    public String posterEntry() {
        return this.definition.posterEntry(this.variant, this.posterFormat);
    }

    /**
     * Returns the poster's bytes.
     *
     * @return a copy of the bytes, as they were checked
     */
    @NotNull
    public byte[] posterBytes() {
        return this.poster.clone();
    }

    /**
     * Describes the clip by its file, size and duration.
     *
     * @return for example {@code Clip[META-INF/parison/clips/animate-tiles.webm 1440x900 9.5 s]}
     */
    @NotNull
    @Override
    public String toString() {
        return "Clip[" + this.entry() + " " + this.width + "x" + this.height + " " + (this.durationMillis / 1000.0)
                + " s]";
    }

    /**
     * Reads the size and duration of a WebM file and checks its structure.
     *
     * @param entry   the file's jar entry, for messages
     * @param content the bytes, which start with an EBML header
     * @return the width, the height and the duration in milliseconds, {@code 0} when it declares none
     * @throws IllegalArgumentException if the file breaks a rule
     */
    @NotNull
    private static long[] webm(@NotNull final String entry, @NotNull final byte[] content) {
        final Ebml header = Ebml.read(entry, content, 0, content.length);
        if (header.id() != EBML || header.size() == UNKNOWN) {
            throw refused(entry, "does not start with a complete EBML header; save it as WebM");
        }
        String docType = null;
        for (int position = header.dataStart(); position < header.end(); ) {
            final Ebml child = Ebml.read(entry, content, position, header.end());
            if (child.id() == DOC_TYPE) {
                docType = new String(content, child.dataStart(), child.dataLength(), StandardCharsets.US_ASCII).strip();
            }
            position = child.end();
        }
        if (!"webm".equals(docType)) {
            throw refused(entry, "is a Matroska file of the type " + docType + "; save it as WebM");
        }
        final Ebml segment = Ebml.read(entry, content, header.end(), content.length);
        if (segment.id() != SEGMENT) {
            throw refused(entry, "has no segment after its header");
        }
        final int segmentEnd = segment.size() == UNKNOWN ? content.length : segment.end();
        long scale = 1_000_000L;
        double duration = -1;
        boolean info = false;
        final List<long[]> tracks = new ArrayList<>();
        final List<String> codecs = new ArrayList<>();
        for (int position = segment.dataStart(); position < segmentEnd; ) {
            final Ebml child = Ebml.read(entry, content, position, segmentEnd);
            if (child.id() == CLUSTER) {
                break;
            }
            if (child.size() == UNKNOWN) {
                throw refused(entry, "has an element of unknown size before its first cluster");
            }
            if (child.id() == INFO) {
                info = true;
                for (int inner = child.dataStart(); inner < child.end(); ) {
                    final Ebml field = Ebml.read(entry, content, inner, child.end());
                    if (field.id() == TIMECODE_SCALE) {
                        scale = unsigned(entry, content, field);
                    } else if (field.id() == DURATION) {
                        duration = floating(entry, content, field);
                    }
                    inner = field.end();
                }
            } else if (child.id() == TRACKS) {
                for (int inner = child.dataStart(); inner < child.end(); ) {
                    final Ebml track = Ebml.read(entry, content, inner, child.end());
                    if (track.id() == TRACK_ENTRY) {
                        tracks.add(webmTrack(entry, content, track, codecs));
                    }
                    inner = track.end();
                }
            }
            position = child.end();
        }
        if (!info) {
            throw refused(entry, "has no segment information before its first cluster");
        }
        if (tracks.size() != 1) {
            throw refused(entry, "has " + tracks.size() + " tracks; a clip has one video track and no sound");
        }
        final long[] track = tracks.getFirst();
        if (track[0] != 1) {
            throw refused(entry, "has a track that is no video; a clip has one video track and no sound");
        }
        if (!WEBM_CODECS.contains(codecs.getFirst())) {
            throw refused(entry, "uses the codec " + codecs.getFirst() + "; a WebM clip uses VP8, VP9 or AV1");
        }
        if (track[1] <= 0 || track[2] <= 0) {
            throw refused(entry, "names no width and height of its video track");
        }
        final long millis = duration <= 0 || scale <= 0 ? 0 : Math.round(duration * scale / 1_000_000.0);
        return new long[] {track[1], track[2], millis};
    }

    /**
     * Reads one WebM track entry.
     *
     * @param entry   the file's jar entry, for messages
     * @param content the bytes
     * @param track   the track entry element
     * @param codecs  receives the track's codec id, or an empty text if it names none
     * @return the track type, the width and the height, {@code 0} for what it does not name
     * @throws IllegalArgumentException if the element is cut off
     */
    @NotNull
    private static long[] webmTrack(@NotNull final String entry,
                                    @NotNull final byte[] content,
                                    @NotNull final Ebml track,
                                    @NotNull final List<String> codecs) {
        long type = 0;
        long width = 0;
        long height = 0;
        String codec = "";
        for (int position = track.dataStart(); position < track.end(); ) {
            final Ebml field = Ebml.read(entry, content, position, track.end());
            if (field.id() == TRACK_TYPE) {
                type = unsigned(entry, content, field);
            } else if (field.id() == CODEC_ID) {
                codec = new String(content, field.dataStart(), field.dataLength(), StandardCharsets.US_ASCII).strip();
            } else if (field.id() == VIDEO) {
                for (int inner = field.dataStart(); inner < field.end(); ) {
                    final Ebml video = Ebml.read(entry, content, inner, field.end());
                    if (video.id() == PIXEL_WIDTH) {
                        width = unsigned(entry, content, video);
                    } else if (video.id() == PIXEL_HEIGHT) {
                        height = unsigned(entry, content, video);
                    }
                    inner = video.end();
                }
            }
            position = field.end();
        }
        codecs.add(codec.replace("\0", ""));
        return new long[] {type, Math.min(width, Integer.MAX_VALUE), Math.min(height, Integer.MAX_VALUE)};
    }

    /**
     * Reads an EBML unsigned integer element.
     *
     * @param entry   the file's jar entry, for messages
     * @param content the bytes
     * @param element the element
     * @return the value
     * @throws IllegalArgumentException if the element has more than eight bytes
     */
    private static long unsigned(@NotNull final String entry, @NotNull final byte[] content,
                                 @NotNull final Ebml element) {
        if (element.dataLength() > 8) {
            throw refused(entry, "has an integer of " + element.dataLength() + " bytes");
        }
        long value = 0;
        for (int index = 0; index < element.dataLength(); index++) {
            value = (value << 8) | (content[element.dataStart() + index] & 0xFF);
        }
        return value;
    }

    /**
     * Reads an EBML float element.
     *
     * @param entry   the file's jar entry, for messages
     * @param content the bytes
     * @param element the element
     * @return the value
     * @throws IllegalArgumentException if the element has neither four nor eight bytes
     */
    private static double floating(@NotNull final String entry, @NotNull final byte[] content,
                                   @NotNull final Ebml element) {
        final long bits = unsigned(entry, content, element);
        if (element.dataLength() == 4) {
            return Float.intBitsToFloat((int) bits);
        }
        if (element.dataLength() == 8) {
            return Double.longBitsToDouble(bits);
        }
        if (element.dataLength() == 0) {
            return 0;
        }
        throw refused(entry, "has a duration of " + element.dataLength() + " bytes; a float has four or eight");
    }

    /**
     * Reads the size and duration of an MP4 file and checks its structure.
     *
     * @param entry   the file's jar entry, for messages
     * @param content the bytes, whose first box is {@code ftyp}
     * @return the width, the height and the duration in milliseconds, {@code 0} when it declares none
     * @throws IllegalArgumentException if the file breaks a rule
     */
    @NotNull
    private static long[] mp4(@NotNull final String entry, @NotNull final byte[] content) {
        Box moov = null;
        for (int position = 0; position < content.length; ) {
            final Box box = Box.read(entry, content, position, content.length);
            if (box.type().equals("moov")) {
                if (moov != null) {
                    throw refused(entry, "has more than one moov box");
                }
                moov = box;
            }
            position = box.end();
        }
        if (moov == null) {
            throw refused(entry, "has no moov box; save it with its index, for example as a fast-start MP4");
        }
        long timescale = 0;
        long duration = 0;
        final List<Box> tracks = new ArrayList<>();
        for (int position = moov.dataStart(); position < moov.end(); ) {
            final Box box = Box.read(entry, content, position, moov.end());
            if (box.type().equals("mvhd")) {
                final boolean wide = box.byteAt(content, 0) == 1;
                final int at = box.dataStart() + (wide ? 20 : 12);
                need(entry, box, at + (wide ? 12 : 8));
                timescale = u32(content, at);
                duration = wide ? u64(content, at + 4) : u32(content, at + 4);
            } else if (box.type().equals("trak")) {
                tracks.add(box);
            }
            position = box.end();
        }
        if (tracks.size() != 1) {
            throw refused(entry, "has " + tracks.size() + " tracks; a clip has one video track and no sound");
        }
        final long[] video = mp4Track(entry, content, tracks.getFirst());
        final long millis = timescale <= 0 ? 0 : duration * 1000 / timescale;
        return new long[] {video[0], video[1], millis};
    }

    /**
     * Reads one MP4 track.
     *
     * @param entry   the file's jar entry, for messages
     * @param content the bytes
     * @param trak    the track box
     * @return the width and the height
     * @throws IllegalArgumentException if the track is no video of a codec a clip may use, or is cut off
     */
    @NotNull
    private static long[] mp4Track(@NotNull final String entry, @NotNull final byte[] content,
                                   @NotNull final Box trak) {
        long width = 0;
        long height = 0;
        String handler = null;
        String codec = null;
        for (int position = trak.dataStart(); position < trak.end(); ) {
            final Box box = Box.read(entry, content, position, trak.end());
            if (box.type().equals("tkhd")) {
                final boolean wide = box.byteAt(content, 0) == 1;
                final int at = box.dataStart() + (wide ? 88 : 76);
                need(entry, box, at + 8);
                width = u32(content, at) >>> 16;
                height = u32(content, at + 4) >>> 16;
            } else if (box.type().equals("mdia")) {
                for (int inner = box.dataStart(); inner < box.end(); ) {
                    final Box part = Box.read(entry, content, inner, box.end());
                    if (part.type().equals("hdlr")) {
                        need(entry, part, part.dataStart() + 12);
                        handler = new String(content, part.dataStart() + 8, 4, StandardCharsets.US_ASCII);
                    } else if (part.type().equals("minf")) {
                        codec = mp4Codec(entry, content, part);
                    }
                    inner = part.end();
                }
            }
            position = box.end();
        }
        if (!"vide".equals(handler)) {
            throw refused(entry, "has a track that is no video; a clip has one video track and no sound");
        }
        if (codec == null || !MP4_CODECS.contains(codec)) {
            throw refused(entry, "uses the codec " + codec + "; an MP4 clip uses H.264 or AV1");
        }
        if (width <= 0 || height <= 0) {
            throw refused(entry, "names no width and height of its video track");
        }
        return new long[] {width, height};
    }

    /**
     * Finds the sample entry of an MP4 track's media information.
     *
     * @param entry   the file's jar entry, for messages
     * @param content the bytes
     * @param minf    the media information box
     * @return the four characters of the first sample entry, or {@code null} if there is none
     * @throws IllegalArgumentException if a box is cut off
     */
    @Nullable
    private static String mp4Codec(@NotNull final String entry, @NotNull final byte[] content,
                                   @NotNull final Box minf) {
        for (int position = minf.dataStart(); position < minf.end(); ) {
            final Box stbl = Box.read(entry, content, position, minf.end());
            if (stbl.type().equals("stbl")) {
                for (int inner = stbl.dataStart(); inner < stbl.end(); ) {
                    final Box stsd = Box.read(entry, content, inner, stbl.end());
                    if (stsd.type().equals("stsd")) {
                        need(entry, stsd, stsd.dataStart() + 16);
                        return new String(content, stsd.dataStart() + 12, 4, StandardCharsets.US_ASCII);
                    }
                    inner = stsd.end();
                }
            }
            position = stbl.end();
        }
        return null;
    }

    /**
     * Makes sure a box holds the bytes up to a position.
     *
     * @param entry    the file's jar entry, for messages
     * @param box      the box
     * @param position the position after the last byte read
     * @throws IllegalArgumentException if the box ends before it
     */
    private static void need(@NotNull final String entry, @NotNull final Box box, final int position) {
        if (position > box.end()) {
            throw refused(entry, "has a " + box.type() + " box that is cut off");
        }
    }

    /**
     * Reads a big-endian unsigned 32-bit number.
     *
     * @param content  the bytes
     * @param position where the number starts
     * @return the number
     */
    private static long u32(@NotNull final byte[] content, final int position) {
        return ((long) (content[position] & 0xFF) << 24) | ((content[position + 1] & 0xFF) << 16)
                | ((content[position + 2] & 0xFF) << 8) | (content[position + 3] & 0xFF);
    }

    /**
     * Reads a big-endian 64-bit number, capped at the largest positive value.
     *
     * @param content  the bytes
     * @param position where the number starts
     * @return the number
     */
    private static long u64(@NotNull final byte[] content, final int position) {
        final long value = (u32(content, position) << 32) | u32(content, position + 4);
        return value < 0 ? Long.MAX_VALUE : value;
    }

    /**
     * Builds the exception for a refused file.
     *
     * @param entry  the file's jar entry
     * @param reason what is wrong, as a predicate of the file
     * @return the exception
     */
    @NotNull
    private static IllegalArgumentException refused(@NotNull final String entry, @NotNull final String reason) {
        return new IllegalArgumentException("The clip " + entry + " " + reason);
    }

    /**
     * One EBML element: its id, its declared size and where its data lies.
     *
     * @param id        the element id with its length marker
     * @param size      the data size, or {@link #UNKNOWN}
     * @param dataStart where the data starts
     * @param end       where the element ends; the end of the parent for an element of unknown size
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Ebml(long id, long size, int dataStart, int end) {

        /**
         * Reads the head of an element.
         *
         * @param entry    the file's jar entry, for messages
         * @param content  the bytes
         * @param position where the element starts
         * @param limit    where its parent ends
         * @return the element
         * @throws IllegalArgumentException if the element is cut off or malformed
         */
        @NotNull
        static Ebml read(@NotNull final String entry, @NotNull final byte[] content, final int position,
                         final int limit) {
            final int idLength = length(entry, content, position, limit, 4);
            long id = 0;
            for (int index = 0; index < idLength; index++) {
                id = (id << 8) | (content[position + index] & 0xFF);
            }
            final int sizeAt = position + idLength;
            final int sizeLength = length(entry, content, sizeAt, limit, 8);
            long size = content[sizeAt] & (0xFF >> sizeLength);
            boolean unknown = size == (0xFF >> sizeLength);
            for (int index = 1; index < sizeLength; index++) {
                final int part = content[sizeAt + index] & 0xFF;
                unknown &= part == 0xFF;
                size = (size << 8) | part;
            }
            final int dataStart = sizeAt + sizeLength;
            if (unknown) {
                return new Ebml(id, UNKNOWN, dataStart, limit);
            }
            if (size > limit - dataStart) {
                throw refused(entry, "has an element that is cut off");
            }
            return new Ebml(id, size, dataStart, (int) (dataStart + size));
        }

        /**
         * Reads the length of a variable-length number from its first byte.
         *
         * @param entry    the file's jar entry, for messages
         * @param content  the bytes
         * @param position where the number starts
         * @param limit    where its parent ends
         * @param maximum  the most bytes the number may have
         * @return the number of bytes
         * @throws IllegalArgumentException if the number is cut off or longer than allowed
         */
        private static int length(@NotNull final String entry, @NotNull final byte[] content, final int position,
                                  final int limit, final int maximum) {
            if (position >= limit) {
                throw refused(entry, "has an element that is cut off");
            }
            final int first = content[position] & 0xFF;
            final int length = Integer.numberOfLeadingZeros(first) - 23;
            if (first == 0 || length > maximum || position + length > limit) {
                throw refused(entry, "has a malformed element");
            }
            return length;
        }

        /**
         * Returns the length of the data.
         *
         * @return the number of bytes of the data, up to the end for an element of unknown size
         */
        int dataLength() {
            return this.end - this.dataStart;
        }
    }

    /**
     * One MP4 box: its type and where its data lies.
     *
     * @param type      the four characters of its type
     * @param dataStart where the data starts
     * @param end       where the box ends
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Box(@NotNull String type, int dataStart, int end) {

        /**
         * Reads the head of a box.
         *
         * @param entry    the file's jar entry, for messages
         * @param content  the bytes
         * @param position where the box starts
         * @param limit    where its parent ends
         * @return the box
         * @throws IllegalArgumentException if the box is cut off or malformed
         */
        @NotNull
        static Box read(@NotNull final String entry, @NotNull final byte[] content, final int position,
                        final int limit) {
            if (position + 8 > limit) {
                throw refused(entry, "has a box that is cut off");
            }
            long size = u32(content, position);
            final String type = new String(content, position + 4, 4, StandardCharsets.US_ASCII);
            int header = 8;
            if (size == 1) {
                if (position + 16 > limit) {
                    throw refused(entry, "has a box that is cut off");
                }
                size = u64(content, position + 8);
                header = 16;
            } else if (size == 0) {
                size = (long) limit - position;
            }
            if (size < header || size > limit - position) {
                throw refused(entry, "has a " + type + " box that is cut off");
            }
            return new Box(type, position + header, (int) (position + size));
        }

        /**
         * Reads one byte of the box's data.
         *
         * @param content the bytes
         * @param offset  the offset into the data
         * @return the byte, or {@code -1} if the box has no such byte
         */
        int byteAt(@NotNull final byte[] content, final int offset) {
            return this.dataStart + offset < this.end ? content[this.dataStart + offset] & 0xFF : -1;
        }
    }

    /**
     * The outcome of {@link #checkFiles(Collection, Function)}: the clips whose files all passed, and what is wrong
     * with the others.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param checked  the checked variants by clip name, in declaration order of the clips and of
     *                 {@link ClipDefinition#variants()}
     * @param problems one sentence per problem; empty if every clip passed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Files(@NotNull @Unmodifiable Map<String, List<Clip>> checked,
                        @NotNull @Unmodifiable List<String> problems) {

        /**
         * Validates the components and copies them.
         *
         * @throws NullPointerException if a component is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Files {
            final Map<String, List<Clip>> copy = new LinkedHashMap<>();
            Objects.requireNonNull(checked, "checked").forEach((name, variants) -> copy.put(
                    Objects.requireNonNull(name, "name"), List.copyOf(variants)));
            checked = Collections.unmodifiableMap(copy);
            problems = List.copyOf(Objects.requireNonNull(problems, "problems"));
        }
    }

    /**
     * A file format of clips.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Format {

        /**
         * WebM, {@code .webm}: VP8, VP9 or AV1.
         */
        WEBM("webm", "video/webm", "WebM"),

        /**
         * MP4, {@code .mp4}: H.264 or AV1.
         */
        MP4("mp4", "video/mp4", "MP4");

        /**
         * The file name extension, without its dot.
         */
        @NotNull
        private final String extension;

        /**
         * The media type the file is served with.
         */
        @NotNull
        private final String mediaType;

        /**
         * The name of the format in messages.
         */
        @NotNull
        private final String label;

        /**
         * Creates a format.
         *
         * @param extension the file name extension
         * @param mediaType the media type
         * @param label     the name in messages
         */
        Format(@NotNull final String extension, @NotNull final String mediaType, @NotNull final String label) {
            this.extension = extension;
            this.mediaType = mediaType;
            this.label = label;
        }

        /**
         * Returns the file name extension.
         *
         * @return {@code webm} or {@code mp4}
         */
        @NotNull
        public String extension() {
            return this.extension;
        }

        /**
         * Returns the media type the file is served with.
         *
         * @return {@code video/webm} or {@code video/mp4}
         */
        @NotNull
        public String mediaType() {
            return this.mediaType;
        }

        /**
         * Returns the name of the format in messages.
         *
         * @return {@code WebM} or {@code MP4}
         */
        @NotNull
        String label() {
            return this.label;
        }

        /**
         * Tells the format of a file from its first bytes.
         *
         * @param content the file's bytes
         * @return the format, or {@code null} if the bytes start neither a WebM nor an MP4 file
         * @throws NullPointerException if {@code content} is {@code null}
         */
        @Nullable
        public static Format of(@NotNull final byte[] content) {
            Objects.requireNonNull(content, "content");
            if (content.length >= 4 && (content[0] & 0xFF) == 0x1A && (content[1] & 0xFF) == 0x45
                    && (content[2] & 0xFF) == 0xDF && (content[3] & 0xFF) == 0xA3) {
                return WEBM;
            }
            if (content.length >= 12 && content[4] == 'f' && content[5] == 't' && content[6] == 'y'
                    && content[7] == 'p') {
                return MP4;
            }
            return null;
        }
    }
}
