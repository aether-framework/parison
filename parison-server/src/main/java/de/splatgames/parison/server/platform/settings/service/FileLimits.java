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

package de.splatgames.parison.server.platform.settings.service;

import org.jetbrains.annotations.NotNull;

/**
 * The limits every stored file and image is held to, which an administrator changes in the server settings.
 *
 * <p>{@link #DEFAULTS} applies while nothing is set: 64 MiB per file, 64 Mpx per image ({@code 8192 x 8192}), 16,384
 * pixels per side, the canvas limit most browsers share, and 1,000 frames per animated image. Image limits are
 * checked on the header of an image before any of it is decoded. One file of an archive or of an upload of files may
 * be as large as one file.
 *
 * <p>Each limit has a range ({@code MIN_*} to {@code MAX_*}); the constructor refuses a value outside it.
 *
 * @param fileBytes   the most bytes of one file
 * @param imagePixels the most pixels of one image, width times height
 * @param imageSide   the most pixels of an image's width or height
 * @param imageFrames the most frames of one animated image
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ServerSettings#fileLimits()
 */
public record FileLimits(long fileBytes, long imagePixels, int imageSide, int imageFrames) {

    /**
     * The fewest bytes a file limit may allow: 1 MiB.
     */
    public static final long MIN_FILE_BYTES = 1L << 20;

    /**
     * The most bytes a file limit may allow: 1 GiB, the largest upload the server accepts.
     */
    public static final long MAX_FILE_BYTES = 1L << 30;

    /**
     * The fewest pixels an image limit may allow: 1 Mpx.
     */
    public static final long MIN_IMAGE_PIXELS = 1L << 20;

    /**
     * The most pixels an image limit may allow: 256 Mpx, {@code 16384 x 16384}.
     */
    public static final long MAX_IMAGE_PIXELS = 1L << 28;

    /**
     * The fewest pixels a side limit may allow.
     */
    public static final int MIN_IMAGE_SIDE = 256;

    /**
     * The most pixels a side limit may allow, the largest side GIF and JPEG can describe.
     */
    public static final int MAX_IMAGE_SIDE = 65_535;

    /**
     * The fewest frames a frame limit may allow.
     */
    public static final int MIN_IMAGE_FRAMES = 1;

    /**
     * The most frames a frame limit may allow.
     */
    public static final int MAX_IMAGE_FRAMES = 100_000;

    /**
     * The limits while nothing is set.
     */
    @NotNull
    public static final FileLimits DEFAULTS = new FileLimits(64L << 20, 64L << 20, 16_384, 1_000);

    /**
     * Validates the limits.
     *
     * @throws IllegalArgumentException if a limit is outside its range
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FileLimits {
        check("file size", fileBytes, MIN_FILE_BYTES, MAX_FILE_BYTES);
        check("image pixels", imagePixels, MIN_IMAGE_PIXELS, MAX_IMAGE_PIXELS);
        check("image side", imageSide, MIN_IMAGE_SIDE, MAX_IMAGE_SIDE);
        check("image frames", imageFrames, MIN_IMAGE_FRAMES, MAX_IMAGE_FRAMES);
    }

    /**
     * Checks one limit against its range.
     *
     * @param what  the limit's name, for the message
     * @param value the value
     * @param least the smallest value allowed
     * @param most  the largest value allowed
     * @throws IllegalArgumentException if the value is outside the range
     */
    static void check(@NotNull final String what, final long value, final long least, final long most) {
        if (value < least || value > most) {
            throw new IllegalArgumentException("The limit of the " + what + " must be " + least + " to " + most
                    + "; it is " + value);
        }
    }
}
