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

package de.splatgames.parison.module.api.parts.grid;

import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.PartedContent;
import de.splatgames.parison.module.api.parts.internal.LayerIds;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A grid of 32-bit cells without fixed bounds, such as a tile layer or a data layer of a map, stored as parts of a
 * document in chunks of {@value GridChunk#SIZE} by {@value GridChunk#SIZE} cells.
 *
 * <p>In the document value a grid is a typed field with this read and write API; in storage each chunk that holds a
 * cell other than zero is one part, of a kind whose value type is {@link GridChunk}, under the key
 * {@code <kind>/<layer>/<chunk x>,<chunk y>}. The layer names the grid within the document, so one kind can hold
 * every grid layer of a map. A chunk whose cells are all zero is absent, so an empty grid stores nothing.
 *
 * <h2>Usage</h2>
 * Declare the kind with {@link #kind(String)}, write the grid into the parts when the document value is split, and
 * read it back when it is assembled:
 * {@snippet lang=java id=gridSplit :
 * final Grid ground = new Grid();
 * ground.set(3, 4, 17);
 * ground.fill(0, 40, 64, 8, 2);
 * final PartedContent.Builder<SceneHead> content = PartedContent.builder(new SceneHead("Harbor", 64, 48));
 * ground.toParts(content, SceneParts.TILES, "ground");
 * final Grid read = Grid.fromParts(content.build(), SceneParts.TILES, "ground");
 * }
 * People edit grids while others watch through live operations, which change single cells of the stored chunks; see
 * {@link DocumentParts#withGrid(PartKind, GridRule)} for how a module checks them.
 *
 * <h2>Cells and coordinates</h2>
 * A cell is an {@code int} read as an unsigned 32-bit number, as a Tiled gid with its flip bits is; zero means empty.
 * Coordinates may be negative and lie in {@code [-}{@value #MAX_COORDINATE}{@code , }{@value #MAX_COORDINATE}{@code )}
 * on both axes; the chunk of a cell is its coordinate divided by {@value GridChunk#SIZE}, rounded toward negative
 * infinity.
 *
 * <h2>Data versions</h2>
 * Each chunk is a part and carries the data version it was written in. A module that changes what its cells mean,
 * such as renumbering tiles, registers a fix in its bootstrap under the kind's
 * {@linkplain PartKind#typeReference(de.splatgames.parison.module.api.document.DocumentType) type reference}; the fix
 * receives one chunk as {@code {"cells": "..."}}.
 *
 * <p>A grid is mutable and not thread-safe; keep it confined to one thread or copy it with {@link #copy()}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GridChunk
 * @see ObjectSet
 */
public final class Grid {

    /**
     * The bound of a coordinate: cells lie in {@code [-MAX_COORDINATE, MAX_COORDINATE)} on both axes.
     */
    public static final int MAX_COORDINATE = 1 << 24;

    /**
     * The most characters a layer id has.
     */
    public static final int MAX_LAYER_LENGTH = 64;

    /**
     * What a layer id looks like: letters, digits, dots, underscores, colons and hyphens.
     */
    @NotNull
    private static final Pattern LAYER = Pattern.compile("[A-Za-z0-9._:-]{1," + MAX_LAYER_LENGTH + "}");

    /**
     * What the last segment of a chunk's key looks like.
     */
    @NotNull
    private static final Pattern CHUNK = Pattern.compile("(-?[0-9]{1,7}),(-?[0-9]{1,7})");

    /**
     * The chunks that hold a cell other than zero, by packed chunk coordinates; a chunk whose cells all became zero is
     * removed.
     */
    @NotNull
    private final Map<Long, int[]> chunks = new TreeMap<>();

    /**
     * Creates an empty grid.
     */
    public Grid() {
    }

    /**
     * Returns a part kind whose parts are the chunks of grids.
     *
     * @param name the kind's name, the first segment of every chunk's key
     * @return the kind, with {@link GridChunk} as its value type and {@link GridChunk#CODEC} as its codec
     * @throws NullPointerException     if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name is not a valid kind name
     */
    @NotNull
    @Contract("_ -> new")
    public static PartKind<GridChunk> kind(@NotNull final String name) {
        return PartKind.of(name, GridChunk.class, GridChunk.CODEC);
    }

    /**
     * Tells whether a part kind holds grid chunks.
     *
     * @param kind the kind
     * @return {@code true} if its value type is {@link GridChunk}
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isGridKind(@NotNull final PartKind<?> kind) {
        return Objects.requireNonNull(kind, "kind").valueType() == GridChunk.class;
    }

    /**
     * Tells whether a text is a valid layer id.
     *
     * @param layer the text
     * @return {@code true} for 1 to {@value #MAX_LAYER_LENGTH} letters, digits, dots, underscores, colons and hyphens;
     *         {@code false} otherwise, including for {@code null}
     */
    @Contract(value = "null -> false", pure = true)
    public static boolean isLayerId(@Nullable final String layer) {
        return layer != null && LAYER.matcher(layer).matches();
    }

    /**
     * Returns the key of one chunk.
     *
     * @param kind   the grid kind
     * @param layer  the layer
     * @param chunkX the chunk's column
     * @param chunkY the chunk's row
     * @return the key {@code <kind>/<layer>/<chunkX>,<chunkY>}
     * @throws NullPointerException     if {@code kind} or {@code layer} is {@code null}
     * @throws IllegalArgumentException if the layer id is invalid or a chunk coordinate is out of bounds
     */
    @NotNull
    @Contract("_, _, _, _ -> new")
    public static PartKey key(@NotNull final PartKind<GridChunk> kind,
                              @NotNull final String layer,
                              final int chunkX,
                              final int chunkY) {
        Objects.requireNonNull(kind, "kind");
        LayerIds.require(layer);
        final int bound = MAX_COORDINATE / GridChunk.SIZE;
        if (chunkX < -bound || chunkX >= bound || chunkY < -bound || chunkY >= bound) {
            throw new IllegalArgumentException("The chunk " + chunkX + "," + chunkY + " lies outside the grid, whose "
                    + "chunk coordinates lie in [" + -bound + ", " + bound + ")");
        }
        return kind.key(layer, chunkX + "," + chunkY);
    }

    /**
     * Returns the chunk coordinates a key names.
     *
     * @param key   the key of a part
     * @param kind  the grid kind
     * @param layer the layer
     * @return the column and row of the chunk, or {@code null} if the key is not one of the layer's chunks
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static int[] chunkOf(@NotNull final PartKey key,
                                @NotNull final PartKind<GridChunk> kind,
                                @NotNull final String layer) {
        final String prefix = Objects.requireNonNull(kind, "kind").name() + "/" + Objects.requireNonNull(layer,
                "layer") + "/";
        final String value = Objects.requireNonNull(key, "key").value();
        if (!value.startsWith(prefix)) {
            return null;
        }
        final Matcher matcher = CHUNK.matcher(value.substring(prefix.length()));
        if (!matcher.matches()) {
            return null;
        }
        final int chunkX = Integer.parseInt(matcher.group(1));
        final int chunkY = Integer.parseInt(matcher.group(2));
        final int bound = MAX_COORDINATE / GridChunk.SIZE;
        return chunkX < -bound || chunkX >= bound || chunkY < -bound || chunkY >= bound ? null
                : new int[] {chunkX, chunkY};
    }

    /**
     * Reads one layer of a grid kind from parted content.
     *
     * @param content the head and parts
     * @param kind    the grid kind
     * @param layer   the layer
     * @return a new grid with the layer's cells; parts of other layers are ignored
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the layer id is invalid
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static Grid fromParts(@NotNull final PartedContent<?> content,
                                 @NotNull final PartKind<GridChunk> kind,
                                 @NotNull final String layer) {
        Objects.requireNonNull(content, "content");
        LayerIds.require(layer);
        final Grid grid = new Grid();
        for (final Map.Entry<PartKey, GridChunk> entry : content.parts(kind).entrySet()) {
            final int[] at = chunkOf(entry.getKey(), kind, layer);
            if (at != null) {
                grid.chunks.put(pack(at[0], at[1]), entry.getValue().values());
            }
        }
        return grid;
    }

    /**
     * Writes the grid into parted content as one layer of a grid kind, one part per chunk that holds a cell.
     *
     * @param content the builder of the head and parts
     * @param kind    the grid kind, which the document's declaration must add
     * @param layer   the layer
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the layer id is invalid, or a part of one of the chunks was added already
     */
    public void toParts(@NotNull final PartedContent.Builder<?> content,
                        @NotNull final PartKind<GridChunk> kind,
                        @NotNull final String layer) {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(kind, "kind");
        LayerIds.require(layer);
        for (final Map.Entry<Long, int[]> entry : this.chunks.entrySet()) {
            content.part(kind, key(kind, layer, chunkX(entry.getKey()), chunkY(entry.getKey())),
                    GridChunk.of(entry.getValue()));
        }
    }

    /**
     * Returns one cell.
     *
     * @param x the column
     * @param y the row
     * @return the cell; zero where nothing is set
     * @throws IllegalArgumentException if a coordinate is out of bounds
     */
    @Contract(pure = true)
    public int get(final int x, final int y) {
        requireCell(x, y);
        final int[] chunk = this.chunks.get(pack(Math.floorDiv(x, GridChunk.SIZE), Math.floorDiv(y, GridChunk.SIZE)));
        return chunk == null ? 0 : chunk[index(x, y)];
    }

    /**
     * Sets one cell.
     *
     * @param x     the column
     * @param y     the row
     * @param value the value; zero clears the cell
     * @return the value the cell held before
     * @throws IllegalArgumentException if a coordinate is out of bounds
     */
    public int set(final int x, final int y, final int value) {
        requireCell(x, y);
        final long at = pack(Math.floorDiv(x, GridChunk.SIZE), Math.floorDiv(y, GridChunk.SIZE));
        int[] chunk = this.chunks.get(at);
        if (chunk == null) {
            if (value == 0) {
                return 0;
            }
            chunk = new int[GridChunk.CELLS];
            this.chunks.put(at, chunk);
        }
        final int index = index(x, y);
        final int before = chunk[index];
        chunk[index] = value;
        if (value == 0 && !GridChunk.hasCells(chunk)) {
            this.chunks.remove(at);
        }
        return before;
    }

    /**
     * Sets every cell of a rectangle to one value.
     *
     * @param x      the leftmost column
     * @param y      the top row
     * @param width  the number of columns, at least 1
     * @param height the number of rows, at least 1
     * @param value  the value; zero clears the cells
     * @throws IllegalArgumentException if the rectangle is empty or reaches out of bounds
     */
    public void fill(final int x, final int y, final int width, final int height, final int value) {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("A filled rectangle has at least one column and one row, not " + width
                    + " by " + height);
        }
        requireCell(x, y);
        requireCell((int) Math.min((long) x + width - 1, Integer.MAX_VALUE),
                (int) Math.min((long) y + height - 1, Integer.MAX_VALUE));
        for (int row = y; row < y + height; row++) {
            for (int column = x; column < x + width; column++) {
                this.set(column, row, value);
            }
        }
    }

    /**
     * Returns the stored form of one chunk.
     *
     * @param chunkX the chunk's column
     * @param chunkY the chunk's row
     * @return the chunk, or empty if all its cells are zero
     */
    @NotNull
    public Optional<GridChunk> chunk(final int chunkX, final int chunkY) {
        final int[] chunk = this.chunks.get(pack(chunkX, chunkY));
        return chunk == null ? Optional.empty() : Optional.of(GridChunk.of(chunk));
    }

    /**
     * Returns the number of chunks that hold a cell other than zero, which is the number of parts the grid stores.
     *
     * @return the number of chunks
     */
    @Contract(pure = true)
    public int chunkCount() {
        return this.chunks.size();
    }

    /**
     * Tells whether every cell is zero.
     *
     * @return {@code true} if the grid stores no chunk
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.chunks.isEmpty();
    }

    /**
     * Returns an independent copy.
     *
     * @return a new grid with the same cells
     */
    @NotNull
    @Contract("-> new")
    public Grid copy() {
        final Grid copy = new Grid();
        for (final Map.Entry<Long, int[]> entry : this.chunks.entrySet()) {
            copy.chunks.put(entry.getKey(), entry.getValue().clone());
        }
        return copy;
    }

    /**
     * Compares the cells of two grids.
     *
     * @param other the other object
     * @return {@code true} if it is a grid with the same cells
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (!(other instanceof Grid grid) || !this.chunks.keySet().equals(grid.chunks.keySet())) {
            return false;
        }
        for (final Map.Entry<Long, int[]> entry : this.chunks.entrySet()) {
            if (!Arrays.equals(entry.getValue(), grid.chunks.get(entry.getKey()))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns a hash code of the cells.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        int hash = 1;
        for (final Map.Entry<Long, int[]> entry : this.chunks.entrySet()) {
            hash = 31 * hash + (Long.hashCode(entry.getKey()) ^ Arrays.hashCode(entry.getValue()));
        }
        return hash;
    }

    /**
     * Returns a bounded description.
     *
     * @return the number of chunks
     */
    @NotNull
    @Override
    public String toString() {
        return "Grid[" + this.chunks.size() + " chunks]";
    }

    /**
     * Checks a cell's coordinates.
     *
     * @param x the column
     * @param y the row
     * @throws IllegalArgumentException if a coordinate is out of bounds
     */
    private static void requireCell(final int x, final int y) {
        if (x < -MAX_COORDINATE || x >= MAX_COORDINATE || y < -MAX_COORDINATE || y >= MAX_COORDINATE) {
            throw new IllegalArgumentException("The cell " + x + "," + y + " lies outside the grid, whose coordinates "
                    + "lie in [" + -MAX_COORDINATE + ", " + MAX_COORDINATE + ")");
        }
    }

    /**
     * Returns the index of a cell within its chunk.
     *
     * @param x the column
     * @param y the row
     * @return the index, row by row
     */
    private static int index(final int x, final int y) {
        return Math.floorMod(y, GridChunk.SIZE) * GridChunk.SIZE + Math.floorMod(x, GridChunk.SIZE);
    }

    /**
     * Packs chunk coordinates into one map key, ordered by row, then column.
     *
     * @param chunkX the chunk's column
     * @param chunkY the chunk's row
     * @return the key
     */
    private static long pack(final int chunkX, final int chunkY) {
        return ((long) chunkY << 32) | (chunkX & 0xFFFF_FFFFL);
    }

    /**
     * Returns the column of a packed key.
     *
     * @param packed the key
     * @return the chunk's column
     */
    private static int chunkX(final long packed) {
        return (int) packed;
    }

    /**
     * Returns the row of a packed key.
     *
     * @param packed the key
     * @return the chunk's row
     */
    private static int chunkY(final long packed) {
        return (int) (packed >> 32);
    }
}
