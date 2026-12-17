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

import de.splatgames.parison.map.api.tilemap.VariantDimension;
import de.splatgames.parison.module.api.reference.AssetRef;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Another file that stands in for an {@link Image} under one value of a variant dimension, such as the winter sheet of
 * a summer tileset.
 *
 * <p>Tiled has no variants, so a TMX or TSX file never carries them; they live in Parison's own data and in formats
 * that know them. A map shown under a variant value draws each image's variant for that value, or the image itself
 * when it has none.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param dimension the id of the dimension, see {@link VariantDimension}
 * @param value     the value of the dimension, such as {@code winter}
 * @param source    the path of the variant's file as last written, relative to the file of the image
 * @param file      the file, if the path names one
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ImageVariant(@NotNull String dimension,
                           @NotNull String value,
                           @NotNull String source,
                           @NotNull Optional<AssetRef> file) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if the dimension or the value is empty
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ImageVariant {
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(file, "file");
        if (dimension.isEmpty() || value.isEmpty()) {
            throw new IllegalArgumentException("An image variant names a dimension and a value");
        }
    }
}
