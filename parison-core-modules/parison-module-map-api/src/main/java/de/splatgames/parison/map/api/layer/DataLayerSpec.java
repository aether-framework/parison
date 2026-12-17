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

package de.splatgames.parison.map.api.layer;

import de.splatgames.parison.map.api.MapApi;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What the cells of a data layer mean: a grid of small values beside the tile layers, such as collision, regions or
 * walk costs.
 *
 * <p>A data layer's cells live in a {@link de.splatgames.parison.module.api.parts.grid.Grid} of the kind
 * {@link MapApi#DATA}, at tile resolution or at a subdivision of a tile: with a subdivision of 16 and tiles of 16
 * pixels, one cell is one pixel. Each cell holds a value of {@link #bits()} bits; the legend names the values. Tiled
 * has no data layers, so a TMX file does not carry them.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param bits        the bits per cell: 1, 2, 4, 8 or 16
 * @param subdivision the cells per tile along each axis, from 1 to 64
 * @param legend      the meaning of values, in the order people see them
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LegendEntry
 */
public record DataLayerSpec(int bits, int subdivision, @NotNull @Unmodifiable List<LegendEntry> legend) {

    /**
     * The bits a cell may have.
     */
    @NotNull
    private static final Set<Integer> BITS = Set.of(1, 2, 4, 8, 16);

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if {@code legend} or one of its entries is {@code null}
     * @throws IllegalArgumentException if the bits or the subdivision are not allowed, or a legend value does not fit
     *                                  the bits or is named twice
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DataLayerSpec {
        legend = List.copyOf(legend);
        if (!BITS.contains(bits)) {
            throw new IllegalArgumentException("A data layer has 1, 2, 4, 8 or 16 bits per cell, not " + bits);
        }
        if (subdivision < 1 || subdivision > 64) {
            throw new IllegalArgumentException("A data layer has 1 to 64 cells per tile, not " + subdivision);
        }
        for (final LegendEntry entry : legend) {
            if (entry.value() >= 1 << bits) {
                throw new IllegalArgumentException("The legend value " + entry.value() + " does not fit " + bits
                        + " bits");
            }
        }
        if (legend.stream().map(LegendEntry::value).distinct().count() != legend.size()) {
            throw new IllegalArgumentException("A legend names each value once");
        }
        Objects.requireNonNull(legend, "legend");
    }
}
