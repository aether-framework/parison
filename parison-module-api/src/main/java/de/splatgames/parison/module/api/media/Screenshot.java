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
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.zip.CRC32;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A checked screenshot file: one variant of a {@link ScreenshotDefinition}, read from the jar and found to be a still
 * PNG or WebP picture of a size Parison shows.
 *
 * <p>The file is checked by its content, never by its name: its first bytes say which format it is, and the format's
 * headers are read far enough to know its size and that it is one still picture. The pixels are not decoded, so the
 * check costs a pass over the bytes and needs no image library; the browser decodes them, and the limits below bound
 * what it has to. Every variant of a screenshot has the same width and height as its first file, which Parison checks
 * when it reads them together. {@link #check(ScreenshotDefinition, ScreenshotDefinition.Variant, Format, byte[])}
 * refuses:
 * <ul>
 *   <li>a file above {@value #MAX_BYTES} bytes;</li>
 *   <li>a file that is neither a PNG nor a WebP, or whose content is the other format than its name says;</li>
 *   <li>a picture that is not 16:10, the one aspect ratio of every screenshot, so cards of news line up: the height
 *       is the width times 10/16, give or take one pixel for rounding;</li>
 *   <li>a width below {@value #MIN_WIDTH} or above {@value #MAX_WIDTH} pixels: wide enough to read, and up to twice
 *       the size a card shows it at, for sharp high-density screens;</li>
 *   <li>a moving picture: an animated PNG ({@code acTL}, {@code fcTL} or {@code fdAT} chunks) or an animated WebP
 *       (the animation flag, {@code ANIM} or {@code ANMF} chunks), which would loop without a pause control;</li>
 *   <li>a PNG whose chunks are cut off, carry a wrong checksum, come in a wrong order, include an unknown critical
 *       chunk, or are followed by anything after {@code IEND};</li>
 *   <li>a WebP whose RIFF size does not match the file, whose chunks are cut off, which has no image or more than one,
 *       or whose image size differs from its canvas.</li>
 * </ul>
 * Metadata, such as text, time and color profile chunks, is passed over: it neither counts against a file nor is
 * read. The bytes are served as they are, so keep personal data out of the files.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScreenshotSpec
 * @see ModuleTester#releases()
 */
public final class Screenshot {

    /**
     * The largest screenshot file accepted, in bytes.
     */
    public static final int MAX_BYTES = 1024 * 1024;

    /**
     * The smallest width accepted, in pixels; the height follows from the aspect ratio.
     */
    public static final int MIN_WIDTH = 1200;

    /**
     * The largest width accepted, in pixels: 2880 by 1800 is twice a screen of 1440 by 900.
     */
    public static final int MAX_WIDTH = 2880;

    /**
     * The width part of the one aspect ratio, 16:10.
     */
    public static final int RATIO_WIDTH = 16;

    /**
     * The height part of the one aspect ratio, 16:10.
     */
    public static final int RATIO_HEIGHT = 10;

    /**
     * The first eight bytes of every PNG file.
     */
    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    /**
     * The PNG chunks that make a picture move.
     */
    private static final Set<String> PNG_ANIMATION = Set.of("acTL", "fcTL", "fdAT");

    /**
     * The critical PNG chunks a still picture may have.
     */
    private static final Set<String> PNG_CRITICAL = Set.of("IHDR", "PLTE", "IDAT", "IEND");

    /**
     * The flag of the WebP extended header that marks an animation.
     */
    private static final int WEBP_ANIMATION_FLAG = 0x02;

    /**
     * The definition the file belongs to.
     */
    @NotNull
    private final ScreenshotDefinition definition;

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
     * The file's bytes, owned by this instance.
     */
    @NotNull
    private final byte[] content;

    /**
     * Creates a checked screenshot.
     *
     * @param definition the definition
     * @param variant    the variant
     * @param format     the format
     * @param width      the width in pixels
     * @param height     the height in pixels
     * @param content    the bytes, already copied
     */
    private Screenshot(@NotNull final ScreenshotDefinition definition,
                       @NotNull final ScreenshotDefinition.Variant variant,
                       @NotNull final Format format,
                       final int width,
                       final int height,
                       @NotNull final byte[] content) {
        this.definition = definition;
        this.variant = variant;
        this.format = format;
        this.width = width;
        this.height = height;
        this.content = content;
    }

    /**
     * Checks one variant's file and returns the checked screenshot.
     *
     * @param definition the declared screenshot
     * @param variant    the variant the file is, one of {@link ScreenshotDefinition#variants()}
     * @param format     the format the file's name says, its extension
     * @param content    the file's bytes; they are copied
     * @return the checked screenshot, with the size read from the file
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the file breaks a rule of the class description; the message names the
     *                                  file, what is wrong and how to fix it
     */
    @NotNull
    @Contract("_, _, _, _ -> new")
    public static Screenshot check(@NotNull final ScreenshotDefinition definition,
                                   @NotNull final ScreenshotDefinition.Variant variant,
                                   @NotNull final Format format,
                                   @NotNull final byte[] content) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(variant, "variant");
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(content, "content");
        final String entry = definition.entry(variant, format);
        final int[] size = checkStill(entry, format, content);
        return new Screenshot(definition, variant, format, size[0], size[1], content.clone());
    }

    /**
     * Checks the bytes of one still picture by the rules of the class description, for a screenshot or for the
     * poster of a {@link Clip}.
     *
     * @param entry   the file's jar entry, for messages
     * @param format  the format the file's name says, its extension
     * @param content the file's bytes; they are not kept
     * @return the width and the height in pixels
     * @throws IllegalArgumentException if the file breaks a rule; the message names the file, what is wrong and how
     *                                  to fix it
     */
    @NotNull
    static int[] checkStill(@NotNull final String entry,
                            @NotNull final Format format,
                            @NotNull final byte[] content) {
        if (content.length > MAX_BYTES) {
            throw new IllegalArgumentException("The screenshot " + entry + " is " + content.length + " bytes; a "
                    + "screenshot has at most " + MAX_BYTES + " bytes, so save it smaller or as a lossy WebP");
        }
        final Format actual = Format.of(content);
        if (actual == null) {
            throw new IllegalArgumentException("The screenshot " + entry + " is neither a PNG nor a WebP file; save "
                    + "it in one of these formats");
        }
        if (actual != format) {
            throw new IllegalArgumentException("The screenshot " + entry + " is a " + actual.label() + " file; name "
                    + "it ." + actual.extension());
        }
        final int[] size = actual == Format.PNG ? png(entry, content) : webp(entry, content);
        final int width = size[0];
        final int height = size[1];
        if (width < MIN_WIDTH || width > MAX_WIDTH) {
            throw new IllegalArgumentException("The screenshot " + entry + " is " + width + " by " + height
                    + " pixels; a screenshot is " + MIN_WIDTH + " to " + MAX_WIDTH + " pixels wide, for example "
                    + "1440 by 900 or 2880 by 1800");
        }
        if (Math.abs((long) height * RATIO_WIDTH - (long) width * RATIO_HEIGHT) > RATIO_WIDTH) {
            throw new IllegalArgumentException("The screenshot " + entry + " is " + width + " by " + height
                    + " pixels; every screenshot is 16:10, so at " + width + " pixels wide it is "
                    + Math.round(width * (double) RATIO_HEIGHT / RATIO_WIDTH) + " pixels high");
        }
        return new int[] {width, height};
    }

    /**
     * Reads and checks the files of every variant of several screenshots, as Parison does when it loads their owner.
     *
     * <p>For each variant the PNG name is tried first, then the WebP name; exactly one of them must exist. Every
     * variant must pass {@link #check(ScreenshotDefinition, ScreenshotDefinition.Variant, Format, byte[])} and have
     * the width and height of the screenshot's first variant, and all files together have at most
     * {@value ScreenshotDefinition#MAX_TOTAL_BYTES} bytes. A screenshot with a problem is left out as a whole, with
     * the problem in {@link Files#problems()}, and the others are kept; once the total is reached, every further
     * screenshot is left out.
     *
     * @param definitions the declared screenshots, in declaration order
     * @param files       returns the bytes of a jar entry, or {@code null} if there is no such file; it may stop
     *                    reading after {@value #MAX_BYTES} plus one bytes
     * @return the checked files by screenshot name, in declaration order, and the problems
     * @throws NullPointerException if an argument is or contains {@code null}
     */
    @NotNull
    public static Files checkFiles(@NotNull final Collection<ScreenshotDefinition> definitions,
                                   @NotNull final Function<String, byte[]> files) {
        Objects.requireNonNull(definitions, "definitions");
        Objects.requireNonNull(files, "files");
        final Map<String, List<Screenshot>> checked = new LinkedHashMap<>();
        final List<String> problems = new ArrayList<>();
        long total = 0;
        for (final ScreenshotDefinition definition : definitions) {
            Objects.requireNonNull(definition, "definitions element");
            final List<Screenshot> variants = new ArrayList<>();
            final List<String> own = new ArrayList<>();
            for (final ScreenshotDefinition.Variant variant : definition.variants()) {
                final byte[] png = files.apply(definition.entry(variant, Format.PNG));
                final byte[] webp = files.apply(definition.entry(variant, Format.WEBP));
                if (png != null && webp != null) {
                    own.add("The screenshot " + definition.name() + " has both " + definition.entry(variant,
                            Format.PNG) + " and " + definition.entry(variant, Format.WEBP) + "; keep one");
                    continue;
                }
                if (png == null && webp == null) {
                    own.add("The screenshot " + definition.name() + " has no file for its variant " + variant
                            + "; put " + definition.entry(variant, Format.PNG) + " or "
                            + definition.entry(variant, Format.WEBP) + " into the jar");
                    continue;
                }
                try {
                    final Screenshot screenshot = png != null ? check(definition, variant, Format.PNG, png)
                            : check(definition, variant, Format.WEBP, Objects.requireNonNull(webp));
                    if (!variants.isEmpty() && (screenshot.width() != variants.getFirst().width()
                            || screenshot.height() != variants.getFirst().height())) {
                        own.add("The screenshot " + screenshot.entry() + " is " + screenshot.width() + " by "
                                + screenshot.height() + " pixels, but " + variants.getFirst().entry() + " is "
                                + variants.getFirst().width() + " by " + variants.getFirst().height() + "; capture "
                                + "every variant at the same size");
                        continue;
                    }
                    variants.add(screenshot);
                } catch (final IllegalArgumentException exception) {
                    own.add(Objects.requireNonNull(exception.getMessage()));
                }
            }
            final long size = variants.stream().mapToLong(Screenshot::size).sum();
            if (own.isEmpty() && total + size > ScreenshotDefinition.MAX_TOTAL_BYTES) {
                own.add("The screenshot " + definition.name() + " would bring the screenshots to " + (total + size)
                        + " bytes; all screenshots together have at most " + ScreenshotDefinition.MAX_TOTAL_BYTES
                        + " bytes");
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
    public ScreenshotDefinition definition() {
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
     * Returns the size of the file.
     *
     * @return the number of bytes
     */
    public int size() {
        return this.content.length;
    }

    /**
     * Returns the jar entry of the file.
     *
     * @return for example {@code META-INF/parison/screenshots/paint-bucket.de.png}
     */
    @NotNull
    public String entry() {
        return this.definition.entry(this.variant, this.format);
    }

    /**
     * Returns the file's bytes.
     *
     * @return a copy of the bytes, as they were checked
     */
    @NotNull
    public byte[] bytes() {
        return this.content.clone();
    }

    /**
     * Describes the screenshot by its file and size.
     *
     * @return for example {@code Screenshot[META-INF/parison/screenshots/paint-bucket.png 1280x800]}
     */
    @NotNull
    @Override
    public String toString() {
        return "Screenshot[" + this.entry() + " " + this.width + "x" + this.height + "]";
    }

    /**
     * Reads the size of a PNG file and checks its chunks.
     *
     * @param entry   the file's jar entry, for messages
     * @param content the bytes, which start with the PNG signature
     * @return the width and the height
     * @throws IllegalArgumentException if the file breaks a rule
     */
    @NotNull
    private static int[] png(@NotNull final String entry, @NotNull final byte[] content) {
        int position = PNG_SIGNATURE.length;
        int width = 0;
        int height = 0;
        int index = 0;
        boolean palette = false;
        boolean needsPalette = false;
        boolean data = false;
        boolean dataEnded = false;
        boolean end = false;
        while (position < content.length) {
            if (end) {
                throw refused(entry, "has data after its IEND chunk");
            }
            if (content.length - position < 12) {
                throw refused(entry, "ends inside a chunk");
            }
            final long length = u32be(content, position);
            if (length > content.length - position - 12L) {
                throw refused(entry, "has a chunk longer than the rest of the file");
            }
            final String type = chunkType(entry, content, position + 4, true);
            final int start = position + 8;
            final int next = start + (int) length + 4;
            final CRC32 crc = new CRC32();
            crc.update(content, position + 4, (int) length + 4);
            if (crc.getValue() != u32be(content, start + (int) length)) {
                throw refused(entry, "has a wrong checksum in its " + type + " chunk");
            }
            if (index == 0 && !type.equals("IHDR")) {
                throw refused(entry, "does not start with an IHDR chunk");
            }
            if (PNG_ANIMATION.contains(type)) {
                throw refused(entry, "is an animated PNG; Parison shows still screenshots only, so save one frame");
            }
            if (Character.isUpperCase(type.charAt(0)) && !PNG_CRITICAL.contains(type)) {
                throw refused(entry, "has the unknown critical chunk " + type);
            }
            if (data && !type.equals("IDAT")) {
                dataEnded = true;
            }
            switch (type) {
                case "IHDR" -> {
                    if (index != 0 || length != 13) {
                        throw refused(entry, "has a misplaced or malformed IHDR chunk");
                    }
                    width = (int) Math.min(u32be(content, start), Integer.MAX_VALUE);
                    height = (int) Math.min(u32be(content, start + 4), Integer.MAX_VALUE);
                    final int depth = content[start + 8] & 0xFF;
                    final int color = content[start + 9] & 0xFF;
                    if (!validDepth(color, depth) || content[start + 10] != 0 || content[start + 11] != 0
                            || (content[start + 12] & 0xFF) > 1) {
                        throw refused(entry, "has a header with an invalid color type, bit depth, compression, "
                                + "filter or interlace method");
                    }
                    needsPalette = color == 3;
                }
                case "PLTE" -> {
                    if (data || palette) {
                        throw refused(entry, "has a misplaced PLTE chunk");
                    }
                    palette = true;
                }
                case "IDAT" -> {
                    if (dataEnded) {
                        throw refused(entry, "has image data in more than one run of IDAT chunks");
                    }
                    if (needsPalette && !palette) {
                        throw refused(entry, "uses a palette but has none before its image data");
                    }
                    data = true;
                }
                case "IEND" -> {
                    if (length != 0) {
                        throw refused(entry, "has a malformed IEND chunk");
                    }
                    end = true;
                }
                default -> {
                    // Ancillary chunks such as tEXt, iTXt, eXIf, tIME and iCCP carry metadata and are passed over.
                }
            }
            position = next;
            index++;
        }
        if (!end) {
            throw refused(entry, "has no IEND chunk; the file is cut off");
        }
        if (!data) {
            throw refused(entry, "has no image data");
        }
        return new int[] {width, height};
    }

    /**
     * Tells whether a PNG bit depth is allowed for a color type.
     *
     * @param color the color type
     * @param depth the bit depth
     * @return whether the PNG specification allows the pair
     */
    private static boolean validDepth(final int color, final int depth) {
        return switch (color) {
            case 0 -> depth == 1 || depth == 2 || depth == 4 || depth == 8 || depth == 16;
            case 3 -> depth == 1 || depth == 2 || depth == 4 || depth == 8;
            case 2, 4, 6 -> depth == 8 || depth == 16;
            default -> false;
        };
    }

    /**
     * Reads the size of a WebP file and checks its chunks.
     *
     * @param entry   the file's jar entry, for messages
     * @param content the bytes, which start with a RIFF header of the WebP form
     * @return the width and the height
     * @throws IllegalArgumentException if the file breaks a rule
     */
    @NotNull
    private static int[] webp(@NotNull final String entry, @NotNull final byte[] content) {
        if (u32le(content, 4) != content.length - 8L) {
            throw refused(entry, "has a RIFF size that does not match the file");
        }
        int position = 12;
        int canvasWidth = 0;
        int canvasHeight = 0;
        boolean extended = false;
        int[] image = null;
        int index = 0;
        while (position < content.length) {
            if (content.length - position < 8) {
                throw refused(entry, "ends inside a chunk");
            }
            final String type = chunkType(entry, content, position, false);
            final long length = u32le(content, position + 4);
            final int start = position + 8;
            if (length > content.length - start) {
                throw refused(entry, "has a chunk longer than the rest of the file");
            }
            final int size = (int) length;
            if (index == 0 && !type.equals("VP8X") && !type.equals("VP8 ") && !type.equals("VP8L")) {
                throw refused(entry, "does not start with an image or an extended header");
            }
            switch (type) {
                case "VP8X" -> {
                    if (index != 0 || size < 10) {
                        throw refused(entry, "has a misplaced or malformed VP8X header");
                    }
                    if ((content[start] & WEBP_ANIMATION_FLAG) != 0) {
                        throw refused(entry, "is an animated WebP; Parison shows still screenshots only, so save "
                                + "one frame");
                    }
                    extended = true;
                    canvasWidth = 1 + u24le(content, start + 4);
                    canvasHeight = 1 + u24le(content, start + 7);
                }
                case "ANIM", "ANMF" -> throw refused(entry, "is an animated WebP; Parison shows still screenshots "
                        + "only, so save one frame");
                case "VP8 ", "VP8L" -> {
                    if (image != null) {
                        throw refused(entry, "has more than one image");
                    }
                    image = type.equals("VP8L") ? lossless(entry, content, start, size)
                            : lossy(entry, content, start, size);
                }
                default -> {
                    // ALPH and metadata such as ICCP, EXIF and XMP are passed over.
                }
            }
            position = start + size + (size & 1);
            index++;
        }
        if (position != content.length) {
            throw refused(entry, "ends inside the padding of its last chunk");
        }
        if (image == null) {
            throw refused(entry, "has no image");
        }
        if (extended && (image[0] != canvasWidth || image[1] != canvasHeight)) {
            throw refused(entry, "has an image of " + image[0] + " by " + image[1] + " pixels on a canvas of "
                    + canvasWidth + " by " + canvasHeight);
        }
        return image;
    }

    /**
     * Reads the size of a lossy WebP image from its key frame header.
     *
     * @param entry   the file's jar entry, for messages
     * @param content the bytes
     * @param start   where the chunk's data starts
     * @param size    the chunk's data length
     * @return the width and the height
     * @throws IllegalArgumentException if the header is malformed
     */
    @NotNull
    private static int[] lossy(@NotNull final String entry,
                               @NotNull final byte[] content,
                               final int start,
                               final int size) {
        if (size < 10 || (content[start] & 0x01) != 0 || (content[start + 3] & 0xFF) != 0x9D
                || (content[start + 4] & 0xFF) != 0x01 || (content[start + 5] & 0xFF) != 0x2A) {
            throw refused(entry, "has a malformed lossy image header");
        }
        return new int[] {u16le(content, start + 6) & 0x3FFF, u16le(content, start + 8) & 0x3FFF};
    }

    /**
     * Reads the size of a lossless WebP image from its header.
     *
     * @param entry   the file's jar entry, for messages
     * @param content the bytes
     * @param start   where the chunk's data starts
     * @param size    the chunk's data length
     * @return the width and the height
     * @throws IllegalArgumentException if the header is malformed
     */
    @NotNull
    private static int[] lossless(@NotNull final String entry,
                                  @NotNull final byte[] content,
                                  final int start,
                                  final int size) {
        if (size < 5 || (content[start] & 0xFF) != 0x2F) {
            throw refused(entry, "has a malformed lossless image header");
        }
        final long bits = u32le(content, start + 1);
        if ((bits >>> 29) != 0) {
            throw refused(entry, "has a lossless image of an unknown version");
        }
        return new int[] {(int) (bits & 0x3FFF) + 1, (int) ((bits >>> 14) & 0x3FFF) + 1};
    }

    /**
     * Reads a chunk type: four ASCII letters in a PNG, four printable ASCII characters in a WebP, whose types may end
     * in a space, such as {@code VP8 }.
     *
     * @param entry    the file's jar entry, for messages
     * @param content  the bytes
     * @param position where the type starts
     * @param letters  whether only letters are allowed, as in a PNG
     * @return the type
     * @throws IllegalArgumentException if the bytes are no chunk type
     */
    @NotNull
    private static String chunkType(@NotNull final String entry,
                                    @NotNull final byte[] content,
                                    final int position,
                                    final boolean letters) {
        for (int offset = 0; offset < 4; offset++) {
            final int value = content[position + offset] & 0xFF;
            final boolean letter = (value >= 'A' && value <= 'Z') || (value >= 'a' && value <= 'z');
            if (letters ? !letter : (value < 0x20 || value > 0x7E)) {
                throw refused(entry, "has a chunk without a valid type");
            }
        }
        return new String(content, position, 4, StandardCharsets.US_ASCII);
    }

    /**
     * Reads an unsigned big-endian 32-bit number.
     *
     * @param content  the bytes
     * @param position where the number starts
     * @return the number
     */
    private static long u32be(@NotNull final byte[] content, final int position) {
        return ((content[position] & 0xFFL) << 24) | ((content[position + 1] & 0xFFL) << 16)
                | ((content[position + 2] & 0xFFL) << 8) | (content[position + 3] & 0xFFL);
    }

    /**
     * Reads an unsigned little-endian 32-bit number.
     *
     * @param content  the bytes
     * @param position where the number starts
     * @return the number
     */
    private static long u32le(@NotNull final byte[] content, final int position) {
        return (content[position] & 0xFFL) | ((content[position + 1] & 0xFFL) << 8)
                | ((content[position + 2] & 0xFFL) << 16) | ((content[position + 3] & 0xFFL) << 24);
    }

    /**
     * Reads an unsigned little-endian 24-bit number.
     *
     * @param content  the bytes
     * @param position where the number starts
     * @return the number
     */
    private static int u24le(@NotNull final byte[] content, final int position) {
        return (content[position] & 0xFF) | ((content[position + 1] & 0xFF) << 8)
                | ((content[position + 2] & 0xFF) << 16);
    }

    /**
     * Reads an unsigned little-endian 16-bit number.
     *
     * @param content  the bytes
     * @param position where the number starts
     * @return the number
     */
    private static int u16le(@NotNull final byte[] content, final int position) {
        return (content[position] & 0xFF) | ((content[position + 1] & 0xFF) << 8);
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
        return new IllegalArgumentException("The screenshot " + entry + " " + reason);
    }

    /**
     * The outcome of {@link #checkFiles(Collection, Function)}: the screenshots whose files all passed, and what is
     * wrong with the others.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param checked  the checked variants by screenshot name, in declaration order of the screenshots and of
     *                 {@link ScreenshotDefinition#variants()}
     * @param problems one sentence per problem; empty if every screenshot passed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Files(@NotNull @Unmodifiable Map<String, List<Screenshot>> checked,
                        @NotNull @Unmodifiable List<String> problems) {

        /**
         * Validates the components and copies them.
         *
         * @throws NullPointerException if a component is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Files {
            final Map<String, List<Screenshot>> copy = new LinkedHashMap<>();
            Objects.requireNonNull(checked, "checked").forEach((name, variants) -> copy.put(
                    Objects.requireNonNull(name, "name"), List.copyOf(variants)));
            checked = Collections.unmodifiableMap(copy);
            problems = List.copyOf(Objects.requireNonNull(problems, "problems"));
        }
    }

    /**
     * A file format of screenshots.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Format {

        /**
         * Portable Network Graphics, {@code .png}.
         */
        PNG("png", "image/png", "PNG"),

        /**
         * WebP, {@code .webp}, lossy or lossless.
         */
        WEBP("webp", "image/webp", "WebP");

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
         * @return {@code png} or {@code webp}
         */
        @NotNull
        public String extension() {
            return this.extension;
        }

        /**
         * Returns the media type the file is served with.
         *
         * @return {@code image/png} or {@code image/webp}
         */
        @NotNull
        public String mediaType() {
            return this.mediaType;
        }

        /**
         * Returns the name of the format in messages.
         *
         * @return {@code PNG} or {@code WebP}
         */
        @NotNull
        String label() {
            return this.label;
        }

        /**
         * Tells the format of a file from its first bytes.
         *
         * @param content the file's bytes
         * @return the format, or {@code null} if the bytes start neither a PNG nor a WebP file
         * @throws NullPointerException if {@code content} is {@code null}
         */
        @Nullable
        public static Format of(@NotNull final byte[] content) {
            Objects.requireNonNull(content, "content");
            if (content.length >= PNG_SIGNATURE.length
                    && Arrays.equals(content, 0, PNG_SIGNATURE.length, PNG_SIGNATURE, 0, PNG_SIGNATURE.length)) {
                return PNG;
            }
            if (content.length >= 12 && content[0] == 'R' && content[1] == 'I' && content[2] == 'F'
                    && content[3] == 'F' && content[8] == 'W' && content[9] == 'E' && content[10] == 'B'
                    && content[11] == 'P') {
                return WEBP;
            }
            return null;
        }
    }
}
