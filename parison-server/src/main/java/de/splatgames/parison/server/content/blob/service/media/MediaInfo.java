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

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * What stored content is, as {@link MediaSniffer} reads it from the bytes: its media type, the size and the number of
 * frames of an image, and the length of a sound.
 *
 * <p>Content that is neither an image nor a sound Parison knows is {@link #OCTET_STREAM} without any of them. An image
 * always has a width, a height and at least one frame, a sound always has a length. Instances are immutable and
 * thread-safe.
 *
 * @param mediaType  the media type: {@code image/png}, {@code image/webp}, {@code image/jpeg}, {@code image/gif},
 *                   {@code audio/wav}, {@code audio/ogg}, {@code audio/mpeg} or {@value #OCTET_STREAM}
 * @param width      the image's width in pixels, or {@code null} for content that is no image
 * @param height     the image's height in pixels, or {@code null} for content that is no image
 * @param frames     the image's frames, 1 for a still image, or {@code null} for content that is no image
 * @param durationMs the sound's length in milliseconds, or {@code null} for content that is no sound
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MediaSniffer
 */
public record MediaInfo(@NotNull String mediaType,
                        @Nullable Integer width,
                        @Nullable Integer height,
                        @Nullable Integer frames,
                        @Nullable Integer durationMs) {

    /**
     * The media type of content that is neither an image nor a sound Parison knows.
     */
    public static final String OCTET_STREAM = "application/octet-stream";

    /**
     * The description of such content.
     */
    @NotNull
    public static final MediaInfo UNKNOWN = new MediaInfo(OCTET_STREAM, null, null, null, null);

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if {@code mediaType} is {@code null}
     * @throws IllegalArgumentException if an image lacks a size or frames, a sound lacks a length, one of these
     *                                  numbers is not positive, or content has one it must not have
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MediaInfo {
        Objects.requireNonNull(mediaType, "mediaType");
        final boolean sound = mediaType.startsWith("audio/");
        final boolean image = !sound && !OCTET_STREAM.equals(mediaType);
        if (image != (width != null) || image != (height != null) || image != (frames != null)) {
            throw new IllegalArgumentException("An image has a width, a height and frames, other content none");
        }
        if (image && (width < 1 || height < 1 || frames < 1)) {
            throw new IllegalArgumentException("The size and frames of an image must be positive");
        }
        if (sound != (durationMs != null) || (sound && durationMs < 1)) {
            throw new IllegalArgumentException("A sound has a positive length, other content none");
        }
    }

    /**
     * Returns the description of an image.
     *
     * @param mediaType the image's media type
     * @param width     the width in pixels
     * @param height    the height in pixels
     * @param frames    the number of frames
     * @return the description
     * @throws IllegalArgumentException if a number is not positive or {@code mediaType} is {@value #OCTET_STREAM}
     */
    @NotNull
    public static MediaInfo image(@NotNull final String mediaType,
                                  final int width,
                                  final int height,
                                  final int frames) {
        return new MediaInfo(mediaType, width, height, frames, null);
    }

    /**
     * Returns the description of a sound.
     *
     * @param mediaType  the sound's media type
     * @param durationMs the length in milliseconds
     * @return the description
     * @throws IllegalArgumentException if the length is not positive or {@code mediaType} is no sound's
     */
    @NotNull
    public static MediaInfo sound(@NotNull final String mediaType, final int durationMs) {
        return new MediaInfo(mediaType, null, null, null, durationMs);
    }

    /**
     * Tells whether the content is an image.
     *
     * @return {@code true} for an image Parison knows
     */
    public boolean isImage() {
        return this.width != null;
    }

    /**
     * Tells whether the content is a sound.
     *
     * @return {@code true} for a sound Parison knows
     */
    public boolean isSound() {
        return this.durationMs != null;
    }
}
