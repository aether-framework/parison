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

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.form.SourceForm;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tileset.terrain.WangSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A tileset, the content of a document of the type {@link MapApi#TILESET}, or a tileset a map embeds.
 *
 * <p>A tileset is either image-based, one {@link #image()} cut into tiles of the tile size with spacing and margin,
 * or an image collection, whose {@link #tiles()} each have an image of their own and whose tile size is the largest
 * tile's. Tiles are listed only where they carry something: properties, an image, collision shapes or an animation;
 * they are kept in the order the file wrote them, which Tiled uses as their display order.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param version         the TSX format version the file wrote, if written; empty for an embedded tileset
 * @param tiledVersion    the Tiled version that wrote the file, if written
 * @param name            the name
 * @param className       the class; empty for none
 * @param tileWidth       the width of a tile in pixels, the largest one in a collection
 * @param tileHeight      the height of a tile in pixels, the largest one in a collection
 * @param spacing         the pixels between tiles of the image
 * @param margin          the pixels around the tiles of the image
 * @param tileCount       the number of tiles
 * @param columns         the columns of tiles in the image; 0 for a collection
 * @param objectAlignment where a tile object is anchored, such as {@code bottomleft}, if written
 * @param tileRenderSize  whether tiles are drawn at their own size or the grid's, as Tiled writes it, if written
 * @param fillMode        {@code stretch} or {@code preserve-aspect-fit}, if written
 * @param backgroundColor the background color as Tiled writes it, if one is set
 * @param image           the image of an image-based tileset
 * @param tileOffset      the offset tiles are drawn at, if written
 * @param grid            the grid of an isometric tileset's overlay, if written
 * @param properties      the custom properties, in order
 * @param wangSets        the wang sets, Tiled's terrains, in order
 * @param transformations the transformations Tiled may apply to tiles, if written
 * @param tiles           the tiles that carry something, in the order written
 * @param form            how the file wrote the {@code <tileset>} element, where that is not Tiled's way
 * @param file            how the file was laid out as a whole; Tiled's layout for an embedded tileset
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Tile
 */
public record Tileset(@NotNull Optional<String> version,
                      @NotNull Optional<String> tiledVersion,
                      @NotNull String name,
                      @NotNull String className,
                      int tileWidth,
                      int tileHeight,
                      int spacing,
                      int margin,
                      int tileCount,
                      int columns,
                      @NotNull Optional<String> objectAlignment,
                      @NotNull Optional<String> tileRenderSize,
                      @NotNull Optional<String> fillMode,
                      @NotNull Optional<String> backgroundColor,
                      @NotNull Optional<Image> image,
                      @NotNull Optional<TileOffset> tileOffset,
                      @NotNull Optional<TileGrid> grid,
                      @NotNull @Unmodifiable List<Property> properties,
                      @NotNull @Unmodifiable List<WangSet> wangSets,
                      @NotNull Optional<Transformations> transformations,
                      @NotNull @Unmodifiable List<Tile> tiles,
                      @NotNull Optional<SourceForm> form,
                      @NotNull FileForm file) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element of one is {@code null}
     * @throws IllegalArgumentException if a size or count is negative, or two tiles share an id
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Tileset {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(tiledVersion, "tiledVersion");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(className, "className");
        Objects.requireNonNull(objectAlignment, "objectAlignment");
        Objects.requireNonNull(tileRenderSize, "tileRenderSize");
        Objects.requireNonNull(fillMode, "fillMode");
        Objects.requireNonNull(backgroundColor, "backgroundColor");
        Objects.requireNonNull(image, "image");
        Objects.requireNonNull(tileOffset, "tileOffset");
        Objects.requireNonNull(grid, "grid");
        properties = List.copyOf(properties);
        wangSets = List.copyOf(wangSets);
        Objects.requireNonNull(transformations, "transformations");
        tiles = List.copyOf(tiles);
        Objects.requireNonNull(form, "form");
        Objects.requireNonNull(file, "file");
        if (tileWidth < 0 || tileHeight < 0 || spacing < 0 || margin < 0 || tileCount < 0 || columns < 0) {
            throw new IllegalArgumentException("A tileset's sizes and counts are at least 0");
        }
        if (tiles.stream().map(Tile::id).distinct().count() != tiles.size()) {
            throw new IllegalArgumentException("Two tiles of the tileset share an id");
        }
    }

    /**
     * Returns the content of a new tileset: an empty collection of 16 by 16 pixel tiles.
     *
     * @return the tileset
     */
    @NotNull
    @Contract(pure = true)
    public static Tileset empty() {
        return new Tileset(Optional.of("1.10"), Optional.empty(), "", "", 16, 16, 0, 0, 0, 0, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), List.of(), List.of(), Optional.empty(), List.of(), Optional.empty(), FileForm.XML);
    }

    /**
     * Returns the tile with an id, if the tileset lists it.
     *
     * @param id the tile's local id
     * @return the tile, or empty if the tileset lists none with this id
     */
    @NotNull
    @Contract(pure = true)
    public Optional<Tile> tile(final int id) {
        return this.tiles.stream().filter(tile -> tile.id() == id).findFirst();
    }
}
