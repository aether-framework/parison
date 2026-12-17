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

package de.splatgames.parison.module.api.format;

import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * What a format may know about a file of the project without reading its bytes: its name, its media type, its size,
 * the dimensions and frames of an image and the length of a sound.
 *
 * <p>{@link FormatAssets#info(de.splatgames.parison.module.api.reference.AssetRef)} answers with it for the revision
 * a reference names: the file's current revision, or the revision it pins. A tileset writer takes the image's width and
 * height from it, as Tiled writes them beside the image's path.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name      the file's name in the tree, such as {@code forest.png}
 * @param mediaType the media type the server found in the bytes, such as {@code image/png} or {@code audio/ogg};
 *                  images and sounds Parison does not recognize, and every other file, are
 *                  {@code application/octet-stream}
 * @param size      the number of bytes
 * @param width     an image's width in pixels, or {@code null} for anything that is not a recognized image
 * @param height    an image's height in pixels, or {@code null} for anything that is not a recognized image
 * @param frames    an image's number of frames, 1 for a still image, or {@code null} for anything that is not a
 *                  recognized image
 * @param durationMs a sound's length in milliseconds, or {@code null} for anything that is not a recognized sound
 * @param revision  the revision these facts describe, from 1 on
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FormatAssets
 */
public record AssetInfo(@NotNull String name,
                        @NotNull String mediaType,
                        long size,
                        @Nullable Integer width,
                        @Nullable Integer height,
                        @Nullable Integer frames,
                        @Nullable Integer durationMs,
                        int revision) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code name} or {@code mediaType} is {@code null}
     * @throws IllegalArgumentException if {@code size} is negative, {@code revision} is below 1, or a dimension, the
     *                                  frame count or the length is below 1
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AssetInfo {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(mediaType, "mediaType");
        if (size < 0) {
            throw new IllegalArgumentException("A file has at least 0 bytes, not " + size);
        }
        if (revision < 1) {
            throw new IllegalArgumentException("A revision is at least 1, not " + revision);
        }
        if ((width != null && width < 1) || (height != null && height < 1) || (frames != null && frames < 1)) {
            throw new IllegalArgumentException("An image's width, height and frames are at least 1");
        }
        if (durationMs != null && durationMs < 1) {
            throw new IllegalArgumentException("A sound lasts at least 1 millisecond, not " + durationMs);
        }
    }

    /**
     * Describes a file that is neither a recognized image nor a recognized sound.
     *
     * @param name      the file's name
     * @param mediaType its media type
     * @param size      its number of bytes
     * @return the description, with revision 1, no dimensions and no length
     * @throws NullPointerException if {@code name} or {@code mediaType} is {@code null}
     * @throws IllegalArgumentException if {@code size} is negative
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static AssetInfo file(@NotNull final String name, @NotNull final String mediaType, final long size) {
        return new AssetInfo(name, mediaType, size, null, null, null, null, 1);
    }

    /**
     * Describes a still image.
     *
     * @param name      the file's name
     * @param mediaType its media type, such as {@code image/png}
     * @param size      its number of bytes
     * @param width     its width in pixels
     * @param height    its height in pixels
     * @return the description, with revision 1 and one frame
     * @throws NullPointerException if {@code name} or {@code mediaType} is {@code null}
     * @throws IllegalArgumentException if {@code size} is negative or a dimension is below 1
     */
    @NotNull
    @Contract("_, _, _, _, _ -> new")
    public static AssetInfo image(@NotNull final String name,
                                  @NotNull final String mediaType,
                                  final long size,
                                  final int width,
                                  final int height) {
        return new AssetInfo(name, mediaType, size, width, height, 1, null, 1);
    }

    /**
     * Describes a sound.
     *
     * @param name       the file's name
     * @param mediaType  its media type, such as {@code audio/ogg}
     * @param size       its number of bytes
     * @param durationMs its length in milliseconds
     * @return the description, with revision 1 and no dimensions
     * @throws NullPointerException if {@code name} or {@code mediaType} is {@code null}
     * @throws IllegalArgumentException if {@code size} is negative or {@code durationMs} is below 1
     */
    @NotNull
    @Contract("_, _, _, _ -> new")
    public static AssetInfo sound(@NotNull final String name,
                                  @NotNull final String mediaType,
                                  final long size,
                                  final int durationMs) {
        return new AssetInfo(name, mediaType, size, null, null, null, durationMs, 1);
    }

    /**
     * Tells whether the file is a recognized image.
     *
     * @return {@code true} if it has a width and a height
     */
    @Contract(pure = true)
    public boolean isImage() {
        return this.width != null && this.height != null;
    }

    /**
     * Tells whether the file is a recognized sound.
     *
     * @return {@code true} if it has a length
     */
    @Contract(pure = true)
    public boolean isSound() {
        return this.durationMs != null;
    }
}
