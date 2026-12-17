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

import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.form.SourceForm;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Everything of a map but its cells and objects: its attributes, properties, tilesets, layer tree and variants, the
 * head part of a {@link TileMap}.
 *
 * <p>A client that shows a map loads the head first and then the cells and objects of the region it shows. The head
 * of Starely's largest map, 33 layers and 226 properties, is well below 100 KB.
 *
 * <h2>Attributes</h2>
 * The orientation is {@code orthogonal}, {@code isometric}, {@code staggered}, {@code hexagonal} or, from Tiled 1.12
 * on, {@code oblique}; the render order {@code right-down}, {@code right-up}, {@code left-down} or {@code left-up};
 * the stagger axis {@code x} or {@code y} and the stagger index {@code even} or {@code odd}. A value a later Tiled adds
 * is kept as it is. Width and height count tiles and mean nothing for an infinite map, whose bounds are its cells.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param version          the TMX format version the file wrote, such as {@code 1.10}, if written
 * @param tiledVersion     the Tiled version that wrote the file, if written
 * @param className        the map's class; empty for none
 * @param orientation      the orientation
 * @param renderOrder      the order tiles are drawn in, if written
 * @param compressionLevel the compression level of compressed tile data, or -1 for the default
 * @param width            the columns
 * @param height           the rows
 * @param tileWidth        the width of a grid cell in pixels
 * @param tileHeight       the height of a grid cell in pixels
 * @param hexSideLength    the side length of a hexagonal map's tiles in pixels, or 0
 * @param staggerAxis      the stagger axis of a staggered or hexagonal map, if written
 * @param staggerIndex     the stagger index of a staggered or hexagonal map, if written
 * @param parallaxOriginX  the horizontal origin of parallax scrolling in pixels
 * @param parallaxOriginY  the vertical origin of parallax scrolling in pixels
 * @param backgroundColor  the background color as Tiled writes it, if one is set
 * @param infinite         whether the map has no fixed size
 * @param nextLayerId      the Tiled id the next new layer gets
 * @param nextObjectId     the Tiled id the next new object gets
 * @param properties       the custom properties, in order
 * @param editorSettings   Tiled's editor settings, if written
 * @param tilesets         the tilesets, in the order written, each with its first gid
 * @param layers           the top layers of the layer tree, in drawing order
 * @param variants         the dimensions the map varies along
 * @param form             how the file wrote the {@code <map>} element, where that is not Tiled's way
 * @param file             how the file was laid out as a whole
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TileMap
 */
public record MapHead(@NotNull Optional<String> version,
                      @NotNull Optional<String> tiledVersion,
                      @NotNull String className,
                      @NotNull String orientation,
                      @NotNull Optional<String> renderOrder,
                      int compressionLevel,
                      int width,
                      int height,
                      int tileWidth,
                      int tileHeight,
                      int hexSideLength,
                      @NotNull Optional<String> staggerAxis,
                      @NotNull Optional<String> staggerIndex,
                      double parallaxOriginX,
                      double parallaxOriginY,
                      @NotNull Optional<String> backgroundColor,
                      boolean infinite,
                      int nextLayerId,
                      int nextObjectId,
                      @NotNull @Unmodifiable List<Property> properties,
                      @NotNull Optional<EditorSettings> editorSettings,
                      @NotNull @Unmodifiable List<TilesetUse> tilesets,
                      @NotNull @Unmodifiable List<Layer> layers,
                      @NotNull @Unmodifiable List<VariantDimension> variants,
                      @NotNull Optional<SourceForm> form,
                      @NotNull FileForm file) {

    /**
     * The most columns and rows a map has: the cells of a grid lie within this many of the origin.
     */
    public static final int MAX_SIZE = 1 << 24;

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element of one is {@code null}
     * @throws IllegalArgumentException if a size or id counter is negative, a size exceeds {@link #MAX_SIZE}, a
     *                                  parallax origin is not finite, the tilesets' first gids do not rise, or two
     *                                  layers of the tree share a stable id
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MapHead {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(tiledVersion, "tiledVersion");
        Objects.requireNonNull(className, "className");
        Objects.requireNonNull(orientation, "orientation");
        Objects.requireNonNull(renderOrder, "renderOrder");
        Objects.requireNonNull(staggerAxis, "staggerAxis");
        Objects.requireNonNull(staggerIndex, "staggerIndex");
        Objects.requireNonNull(backgroundColor, "backgroundColor");
        properties = List.copyOf(properties);
        Objects.requireNonNull(editorSettings, "editorSettings");
        tilesets = List.copyOf(tilesets);
        layers = List.copyOf(layers);
        variants = List.copyOf(variants);
        Objects.requireNonNull(form, "form");
        Objects.requireNonNull(file, "file");
        if (width < 0 || height < 0 || tileWidth < 0 || tileHeight < 0 || hexSideLength < 0 || nextLayerId < 0
                || nextObjectId < 0) {
            throw new IllegalArgumentException("A map's sizes and id counters are at least 0");
        }
        if (!Double.isFinite(parallaxOriginX) || !Double.isFinite(parallaxOriginY)) {
            throw new IllegalArgumentException("A map's parallax origin is finite");
        }
        if (width > MAX_SIZE || height > MAX_SIZE) {
            throw new IllegalArgumentException("A map has at most " + MAX_SIZE + " columns and rows, not " + width
                    + " by " + height);
        }
        for (int index = 1; index < tilesets.size(); index++) {
            if (tilesets.get(index).firstGid() <= tilesets.get(index - 1).firstGid()) {
                throw new IllegalArgumentException("The first gids of a map's tilesets rise, but "
                        + tilesets.get(index).firstGid() + " follows " + tilesets.get(index - 1).firstGid());
            }
        }
        final List<Layer> all = flatten(layers);
        if (all.stream().map(Layer::id).distinct().count() != all.size()) {
            throw new IllegalArgumentException("Two layers of the map share a stable id");
        }
    }

    /**
     * Returns the head of an empty orthogonal map with Tiled's defaults.
     *
     * @param width      the columns
     * @param height     the rows
     * @param tileWidth  the width of a grid cell in pixels
     * @param tileHeight the height of a grid cell in pixels
     * @return the head, without properties, tilesets or layers
     * @throws IllegalArgumentException if a size is negative
     */
    @NotNull
    @Contract("_, _, _, _ -> new")
    public static MapHead orthogonal(final int width, final int height, final int tileWidth, final int tileHeight) {
        return new MapHead(Optional.of("1.10"), Optional.empty(), "", "orthogonal", Optional.of("right-down"), -1,
                width, height, tileWidth, tileHeight, 0, Optional.empty(), Optional.empty(), 0.0, 0.0,
                Optional.empty(), false, 1, 1, List.of(), Optional.empty(), List.of(), List.of(), List.of(),
                Optional.empty(), FileForm.XML);
    }

    /**
     * Returns a copy whose next new object gets another Tiled id.
     *
     * @param next the Tiled id the next new object gets, at least 0
     * @return the copy
     * @throws IllegalArgumentException if {@code next} is negative
     */
    @NotNull
    @Contract("_ -> new")
    public MapHead withNextObjectId(final int next) {
        return new MapHead(this.version, this.tiledVersion, this.className, this.orientation, this.renderOrder,
                this.compressionLevel, this.width, this.height, this.tileWidth, this.tileHeight, this.hexSideLength,
                this.staggerAxis, this.staggerIndex, this.parallaxOriginX, this.parallaxOriginY, this.backgroundColor,
                this.infinite, this.nextLayerId, next, this.properties, this.editorSettings, this.tilesets, this.layers,
                this.variants, this.form, this.file);
    }

    /**
     * Returns the tileset whose range holds a gid, as Tiled finds it: the one with the largest first gid at or below
     * the gid, if the gid lies in its range (see {@link TilesetUse}).
     *
     * @param gid the gid without flip bits
     * @return the index of the tileset in {@link #tilesets()}, or -1 if no tileset's range holds the gid
     */
    @Contract(pure = true)
    public int tilesetOf(final long gid) {
        for (int index = this.tilesets.size() - 1; index >= 0; index--) {
            final TilesetUse use = this.tilesets.get(index);
            if (use.firstGid() <= gid) {
                return gid < this.rangeEnd(index) ? index : -1;
            }
        }
        return -1;
    }

    /**
     * Returns where the range of a tileset ends: the smaller of its first gid plus its tile count, where known, and
     * the next tileset's first gid.
     *
     * @param index the index of the tileset in {@link #tilesets()}
     * @return the first gid after the range
     * @throws IndexOutOfBoundsException if the index names no tileset
     */
    @Contract(pure = true)
    public long rangeEnd(final int index) {
        final TilesetUse use = this.tilesets.get(index);
        long end = (long) TilesetUse.MAX_GID + 1;
        if (use.tileCount() > 0) {
            end = Math.min(end, (long) use.firstGid() + use.tileCount());
        }
        if (index + 1 < this.tilesets.size()) {
            end = Math.min(end, this.tilesets.get(index + 1).firstGid());
        }
        return end;
    }

    /**
     * Returns every layer of the tree, each group before its layers, in drawing order.
     *
     * @return the layers
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<Layer> allLayers() {
        return flatten(this.layers);
    }

    /**
     * Returns the layer with a stable id, anywhere in the tree.
     *
     * @param id the stable id
     * @return the layer, or empty if the map has none with this id
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public Optional<Layer> layer(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        return this.allLayers().stream().filter(layer -> layer.id().equals(id)).findFirst();
    }

    /**
     * Flattens a layer tree.
     *
     * @param layers the top layers
     * @return every layer, each group before its layers
     */
    @NotNull
    @Unmodifiable
    private static List<Layer> flatten(@NotNull final List<Layer> layers) {
        final List<Layer> all = new ArrayList<>();
        for (final Layer layer : layers) {
            all.add(layer);
            all.addAll(flatten(layer.layers()));
        }
        return List.copyOf(all);
    }
}
