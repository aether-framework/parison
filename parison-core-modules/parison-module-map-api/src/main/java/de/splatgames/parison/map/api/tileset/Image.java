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

package de.splatgames.parison.map.api.tileset;

import de.splatgames.parison.map.api.form.SourceForm;
import de.splatgames.parison.module.api.reference.AssetRef;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * An image of a tileset, of one tile of an image collection, or of an image layer: a file of the project.
 *
 * <p>{@link #file()} names the file the path resolved to when the image was read. A path that names no file of the
 * project, such as one that leaves the folder that was brought in, leaves it empty; {@link #source()} keeps the path
 * as written either way, and a writer writes it back unchanged until the image names a file. A path inside the
 * project where no file lies yet names a pending file, which becomes the file uploaded to that place later.
 *
 * <p>The size is the one the file wrote, which Tiled uses to keep tile indexes when an image grows; 0 means the file
 * wrote none.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param source   the path as written, relative to the file that names it; empty for an embedded image
 * @param file     the file the path names, if it names one
 * @param format   the format of an embedded image, such as {@code png}, if written
 * @param trans    the color shown transparent, as {@code RRGGBB}, if written
 * @param width    the width the file wrote, or 0
 * @param height   the height the file wrote, or 0
 * @param variants the image's variants, such as the same sheet in winter
 * @param form     how the file wrote the image, where that is not Tiled's way; an embedded image's data is kept here
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ImageVariant
 */
public record Image(@NotNull String source,
                    @NotNull Optional<AssetRef> file,
                    @NotNull Optional<String> format,
                    @NotNull Optional<String> trans,
                    int width,
                    int height,
                    @NotNull @Unmodifiable List<ImageVariant> variants,
                    @NotNull Optional<SourceForm> form) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element of one is {@code null}
     * @throws IllegalArgumentException if a size is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Image {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(trans, "trans");
        variants = List.copyOf(variants);
        Objects.requireNonNull(form, "form");
        if (width < 0 || height < 0) {
            throw new IllegalArgumentException("An image's size is at least 0, not " + width + " by " + height);
        }
    }

    /**
     * Returns an image of a file at a path, with a size.
     *
     * @param source the path as written
     * @param file   the file, if the path names one
     * @param width  the width, or 0
     * @param height the height, or 0
     * @return the image, without format, transparent color, variants or form
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a size is negative
     */
    @NotNull
    public static Image of(@NotNull final String source,
                           @NotNull final Optional<AssetRef> file,
                           final int width,
                           final int height) {
        return new Image(source, file, Optional.empty(), Optional.empty(), width, height, List.of(), Optional.empty());
    }
}
