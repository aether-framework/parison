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

package de.splatgames.parison.map.api.tilemap;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Binds a layer to one value of a variant dimension, so it shows only under that value, such as a layer of winter
 * ground.
 *
 * <p>Tiled has no variants: a TMX file writes the layer as any other, and the binding lives in Parison's own data.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param dimension the id of the dimension
 * @param value     the value the layer shows under
 * @author Erik Pförtner
 * @since 0.1.0
 * @see VariantDimension
 */
public record VariantBinding(@NotNull String dimension, @NotNull String value) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if a component is empty
     */
    @SuppressWarnings("RequireJavadocComplete")
    public VariantBinding {
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(value, "value");
        if (dimension.isEmpty() || value.isEmpty()) {
            throw new IllegalArgumentException("A variant binding names a dimension and a value");
        }
    }
}
