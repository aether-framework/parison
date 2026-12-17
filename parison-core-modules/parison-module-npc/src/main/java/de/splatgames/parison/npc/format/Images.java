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

package de.splatgames.parison.npc.format;

import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.npc.api.appearance.Bake;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Base64;
import java.util.Iterator;
import java.util.Optional;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.jetbrains.annotations.NotNull;

/**
 * Reads the project's image files for the character export: decoded for baking a sheet, or as an inline
 * {@code data:} address for the readable sheet.
 *
 * <p>Both read defensively, since a project's files are whatever people uploaded: a file that is missing, unreadable,
 * not an image, larger than {@link #MAX_BYTES} or, decoded, larger than {@link Bake#MAX_PIXELS} pixels or the export's
 * decode budget is answered as absent, and nothing here throws for a bad file. Absent is never silent, though: a bake
 * lists every part file it could not read in {@link de.splatgames.parison.npc.api.appearance.Baked#missing()}, which
 * the formats report to the person, and a file that fails to read or decode is logged with its cause.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Images {

    /**
     * The most bytes an image file inlined into a sheet may have.
     */
    static final int MAX_BYTES = 8 * 1024 * 1024;

    /**
     * Bytes per decoded pixel, which the decode budget is charged with.
     */
    private static final long BYTES_PER_PIXEL = 4;

    /**
     * Logs files that fail to read or decode.
     */
    @NotNull
    private static final System.Logger LOG = System.getLogger(Images.class.getName());

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private Images() {
    }

    /**
     * Decodes an image file.
     *
     * @param context the export's context, whose files and decode budget are used
     * @param file    the file
     * @return the image, or empty if it cannot be decoded within the limits of the class comment
     */
    @NotNull
    static Optional<BufferedImage> image(@NotNull final FormatContext context, @NotNull final AssetRef file) {
        return bytes(context, file).flatMap(bytes -> decode(context, bytes));
    }

    /**
     * Returns an image file as an inline {@code data:} address, if it is a PNG, JPEG, GIF or WebP image.
     *
     * @param context the export's context
     * @param file    the file
     * @return the address, or empty if the file is missing, too large or of another kind
     */
    @NotNull
    static Optional<String> inline(@NotNull final FormatContext context, @NotNull final AssetRef file) {
        return bytes(context, file).flatMap(bytes -> mediaType(bytes)
                .map(type -> address(type, bytes)));
    }

    /**
     * Returns bytes as a {@code data:} address.
     *
     * @param mediaType the media type
     * @param bytes     the bytes
     * @return the address
     */
    @NotNull
    static String address(@NotNull final String mediaType, @NotNull final byte[] bytes) {
        return "data:" + mediaType + ";base64," + Base64.getEncoder().encodeToString(bytes);
    }

    /**
     * Reads a file's bytes, at most {@link #MAX_BYTES}.
     *
     * @param context the export's context
     * @param file    the file
     * @return the bytes, or empty if the file is missing, unreadable or larger
     */
    @NotNull
    private static Optional<byte[]> bytes(@NotNull final FormatContext context, @NotNull final AssetRef file) {
        try {
            final Optional<InputStream> opened = context.assets().open(file);
            if (opened.isEmpty()) {
                return Optional.empty();
            }
            try (InputStream in = opened.get()) {
                final byte[] bytes = in.readNBytes(MAX_BYTES + 1);
                return bytes.length > MAX_BYTES || bytes.length == 0 ? Optional.empty() : Optional.of(bytes);
            }
        } catch (final IOException | RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "The file " + file.asset() + " cannot be read for the export",
                    failure);
            return Optional.empty();
        }
    }

    /**
     * Decodes image bytes, after checking the image's size against the limits.
     *
     * @param context the export's context, whose decode budget is charged
     * @param bytes   the bytes
     * @return the image, or empty
     */
    @NotNull
    private static Optional<BufferedImage> decode(@NotNull final FormatContext context, @NotNull final byte[] bytes) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            if (in == null) {
                return Optional.empty();
            }
            final Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                return Optional.empty();
            }
            final ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                final long width = reader.getWidth(0);
                final long height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || width * height > Bake.MAX_PIXELS
                        || !context.decoding().claim(width * height * BYTES_PER_PIXEL)) {
                    return Optional.empty();
                }
                return Optional.ofNullable(reader.read(0));
            } finally {
                reader.dispose();
            }
        } catch (final IOException | RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "An image file cannot be decoded for the export", failure);
            return Optional.empty();
        }
    }

    /**
     * Tells the media type of image bytes from their first bytes.
     *
     * @param bytes the bytes
     * @return {@code image/png}, {@code image/jpeg}, {@code image/gif} or {@code image/webp}; empty for anything else
     */
    @NotNull
    static Optional<String> mediaType(@NotNull final byte[] bytes) {
        if (starts(bytes, 0, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) {
            return Optional.of("image/png");
        }
        if (starts(bytes, 0, 0xFF, 0xD8, 0xFF)) {
            return Optional.of("image/jpeg");
        }
        if (starts(bytes, 0, 'G', 'I', 'F', '8')) {
            return Optional.of("image/gif");
        }
        if (starts(bytes, 0, 'R', 'I', 'F', 'F') && starts(bytes, 8, 'W', 'E', 'B', 'P')) {
            return Optional.of("image/webp");
        }
        return Optional.empty();
    }

    /**
     * Tells whether bytes hold the given values at an offset.
     *
     * @param bytes  the bytes
     * @param offset where the values start
     * @param values the values, each an unsigned byte
     * @return {@code true} if they match
     */
    private static boolean starts(@NotNull final byte[] bytes, final int offset, @NotNull final int... values) {
        if (bytes.length < offset + values.length) {
            return false;
        }
        for (int index = 0; index < values.length; index++) {
            if ((bytes[offset + index] & 0xFF) != values[index]) {
                return false;
            }
        }
        return true;
    }
}
