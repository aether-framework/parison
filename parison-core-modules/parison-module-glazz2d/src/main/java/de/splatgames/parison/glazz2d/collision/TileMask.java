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
package de.splatgames.parison.glazz2d.collision;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.glazz2d.Glazz2dModule;
import de.splatgames.parison.map.api.tileset.Tile;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import java.lang.invoke.MethodHandles;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The collision mask of one tile: which of its pixels are solid, and what kind of ground they are.
 *
 * <p>The mask is stored on the tile as the payload {@code core.glazz2d:mask}, version 1, in the form
 * {@code {"kind": "water", "rows": ["....##..", ...]}}: one row per pixel row of the tile from the top, one character
 * per pixel from the left, {@code #} for solid and {@code .} for free. The kind tells the engine how the pixels
 * combine: {@code water} is cancelled by a {@code deck} mask on the same cell (bridges and docks over water), every
 * other kind is plain solid ground. Kinds are free words such as {@code face}, {@code fall} or {@code stair}.
 *
 * <p>An editor changes a mask by writing a new payload with other rows; the rows always have the tile's size.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param kind the kind of ground, 1 to 64 lower-case letters, digits, {@code _} and {@code -}
 * @param rows the pixel rows from the top, each of {@code #} and {@code .}, all of one length from 1 to 256, at most
 *             256 rows
 * @author Erik Pförtner
 * @since 0.1.0
 */
record TileMask(@NotNull String kind, @NotNull @Unmodifiable List<String> rows) {

    /**
     * The character of a solid pixel.
     */
    static final char SOLID = '#';

    /**
     * The character of a free pixel.
     */
    static final char FREE = '.';

    /**
     * The most rows, and the most pixels per row, a mask has.
     */
    static final int MAX_SIZE = 256;

    /**
     * The kind of water, which a deck cancels.
     */
    @NotNull
    static final String WATER = "water";

    /**
     * The kind of a deck over water.
     */
    @NotNull
    static final String DECK = "deck";

    /**
     * The codec of the payload's data.
     */
    @NotNull
    static final Codec<TileMask> CODEC = RecordCodecs.derive(MethodHandles.lookup(), TileMask.class);

    /**
     * What a kind may be.
     */
    @NotNull
    private static final Pattern KIND = Pattern.compile("[a-z0-9_-]{1,64}");

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or a row is {@code null}
     * @throws IllegalArgumentException if the kind is not a word, there are no rows or more than {@value #MAX_SIZE},
     *                                  the rows differ in length or hold another character than {@code #} and
     *                                  {@code .}
     */
    @SuppressWarnings("RequireJavadocComplete")
    TileMask {
        Objects.requireNonNull(kind, "kind");
        rows = List.copyOf(rows);
        if (!KIND.matcher(kind).matches()) {
            throw new IllegalArgumentException("A mask's kind is 1 to 64 lower-case letters, digits, _ and -, not \""
                    + kind + "\"");
        }
        if (rows.isEmpty() || rows.size() > MAX_SIZE) {
            throw new IllegalArgumentException("A mask has 1 to " + MAX_SIZE + " rows, not " + rows.size());
        }
        final int width = rows.getFirst().length();
        for (final String row : rows) {
            if (row.length() != width || width < 1 || width > MAX_SIZE) {
                throw new IllegalArgumentException("A mask's rows have one length from 1 to " + MAX_SIZE);
            }
            for (int index = 0; index < row.length(); index++) {
                if (row.charAt(index) != SOLID && row.charAt(index) != FREE) {
                    throw new IllegalArgumentException("A mask's row holds only # and ., not \"" + row + "\"");
                }
            }
        }
    }

    /**
     * Reads the mask a tile keeps, if it keeps one this module can read.
     *
     * @param tile the tile
     * @return the mask, or empty if the tile has none or its payload is not readable in this version
     */
    @NotNull
    static Optional<TileMask> of(@NotNull final Tile tile) {
        return Objects.requireNonNull(tile, "tile").payload(Glazz2dModule.MASK)
                .filter(payload -> payload.version().equals(Glazz2dModule.MaskData.CURRENT))
                .flatMap(payload -> payload.read(CODEC).result());
    }

    /**
     * Returns the mask as a payload of the current version.
     *
     * @return the payload
     */
    @NotNull
    ContributedPayload payload() {
        return ContributedPayload.of(Glazz2dModule.MASK, Glazz2dModule.MaskData.CURRENT, CODEC, this);
    }

    /**
     * Returns the mask's width.
     *
     * @return the pixels per row
     */
    @Contract(pure = true)
    int width() {
        return this.rows.getFirst().length();
    }

    /**
     * Returns the mask's height.
     *
     * @return the rows
     */
    @Contract(pure = true)
    int height() {
        return this.rows.size();
    }

    /**
     * Tells whether a pixel is solid.
     *
     * @param x the column from the left
     * @param y the row from the top
     * @return {@code true} if the pixel lies in the mask and is solid
     */
    @Contract(pure = true)
    boolean solid(final int x, final int y) {
        return y >= 0 && y < this.rows.size() && x >= 0 && x < this.width() && this.rows.get(y).charAt(x) == SOLID;
    }

    /**
     * Counts the solid pixels.
     *
     * @return the count
     */
    @Contract(pure = true)
    int solidCount() {
        int count = 0;
        for (final String row : this.rows) {
            for (int index = 0; index < row.length(); index++) {
                if (row.charAt(index) == SOLID) {
                    count++;
                }
            }
        }
        return count;
    }
}
