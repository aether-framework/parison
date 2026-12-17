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

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartedContent;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.UnmodifiableView;

/**
 * A tile map, the content of a document of the type {@link MapApi#MAP}: its head, and the cells and objects of its
 * layers.
 *
 * <p>A map is stored in parts: the {@link MapHead} as the head, the cells of every tile layer as chunks of 32 by 32
 * cells of the kind {@link MapApi#TILES}, the objects of every object layer in buckets of 512 by 512 pixels of the
 * kind {@link MapApi#OBJECTS}, and the cells of every data layer as chunks of the kind {@link MapApi#DATA}. Each grid
 * and object set is filed under the stable id of its layer. A save writes only the parts that changed, and a client
 * that shows a region loads only the parts around it; whatever handles the map whole, such as an export, gets this
 * value.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Every tile layer of the head has a grid in {@link #tiles()}, every object layer an object set in
 *       {@link #objects()}, every data layer a grid in {@link #data()}, all of them possibly empty; the constructor
 *       adds empty ones for layers that have none.</li>
 *   <li>A grid or object set filed under an id that is no layer of the right kind is refused.</li>
 *   <li>A cell holds a Tiled gid with its flip bits; 0 is empty. A tile layer of a finite map has cells only inside
 *       its width and height.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * The record is unmodifiable, but the grids and object sets it holds are mutable and not thread-safe; a caller that
 * changes them owns the map, and one that shares it copies them first.
 *
 * @param head    the head
 * @param tiles   the cells of the tile layers, by layer id
 * @param objects the objects of the object layers, by layer id
 * @param data    the cells of the data layers, by layer id
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MapHead
 */
public record TileMap(@NotNull MapHead head,
                      @NotNull @UnmodifiableView SortedMap<String, Grid> tiles,
                      @NotNull @UnmodifiableView SortedMap<String, ObjectSet<MapObject>> objects,
                      @NotNull @UnmodifiableView SortedMap<String, Grid> data) {

    /**
     * Validates the components, adds empty grids and object sets for layers without them, and copies the maps.
     *
     * @throws NullPointerException if a component or an entry of one is {@code null}
     * @throws IllegalArgumentException if a grid or object set is filed under an id that is no layer of its kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TileMap {
        Objects.requireNonNull(head, "head");
        final SortedMap<String, Grid> tileCopy = new TreeMap<>(Objects.requireNonNull(tiles, "tiles"));
        final SortedMap<String, ObjectSet<MapObject>> objectCopy = new TreeMap<>(Objects.requireNonNull(objects,
                "objects"));
        final SortedMap<String, Grid> dataCopy = new TreeMap<>(Objects.requireNonNull(data, "data"));
        final Map<String, LayerKind> kinds = new TreeMap<>();
        for (final Layer layer : head.allLayers()) {
            kinds.put(layer.id(), layer.kind());
            switch (layer.kind()) {
                case TILES -> tileCopy.putIfAbsent(layer.id(), new Grid());
                case OBJECTS -> objectCopy.putIfAbsent(layer.id(), new ObjectSet<>());
                case DATA -> dataCopy.putIfAbsent(layer.id(), new Grid());
                default -> {
                    // Image layers and groups hold no cells or objects.
                }
            }
        }
        requireKind(tileCopy, kinds, LayerKind.TILES);
        requireKind(objectCopy, kinds, LayerKind.OBJECTS);
        requireKind(dataCopy, kinds, LayerKind.DATA);
        tiles = Collections.unmodifiableSortedMap(tileCopy);
        objects = Collections.unmodifiableSortedMap(objectCopy);
        data = Collections.unmodifiableSortedMap(dataCopy);
    }

    /**
     * Returns a map of a head whose layers are all empty.
     *
     * @param head the head
     * @return the map, with an empty grid or object set for each layer that has cells or objects
     * @throws NullPointerException if {@code head} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static TileMap of(@NotNull final MapHead head) {
        return new TileMap(head, new TreeMap<>(), new TreeMap<>(), new TreeMap<>());
    }

    /**
     * Returns the content of a new map: 64 by 64 orthogonal tiles of 16 pixels, without layers.
     *
     * @return the map
     */
    @NotNull
    @Contract("-> new")
    public static TileMap empty() {
        return of(MapHead.orthogonal(64, 64, 16, 16));
    }

    /**
     * Returns the cells of a tile layer.
     *
     * @param layer the layer's stable id
     * @return the grid, or empty if the map has no tile layer with this id
     * @throws NullPointerException if {@code layer} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public Optional<Grid> tilesOf(@NotNull final String layer) {
        return Optional.ofNullable(this.tiles.get(Objects.requireNonNull(layer, "layer")));
    }

    /**
     * Returns the objects of an object layer.
     *
     * @param layer the layer's stable id
     * @return the object set, or empty if the map has no object layer with this id
     * @throws NullPointerException if {@code layer} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public Optional<ObjectSet<MapObject>> objectsOf(@NotNull final String layer) {
        return Optional.ofNullable(this.objects.get(Objects.requireNonNull(layer, "layer")));
    }

    /**
     * Returns the cells of a data layer.
     *
     * @param layer the layer's stable id
     * @return the grid, or empty if the map has no data layer with this id
     * @throws NullPointerException if {@code layer} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public Optional<Grid> dataOf(@NotNull final String layer) {
        return Optional.ofNullable(this.data.get(Objects.requireNonNull(layer, "layer")));
    }

    /**
     * Returns the map with one tileset at another first gid, every cell and tile object that shows a tile of it
     * renumbered to show the same tile.
     *
     * <p>A cell is a gid, so moving a tileset's first gid without renumbering would show other tiles; this keeps every
     * tile where it is, with its flip bits. The tileset's range moves along whole: it must start at or after the end
     * of the previous tileset's range and end at or before the next tileset's first gid. A range whose end is not
     * known, because its tileset's tile count is not, reaches to the next tileset, so a tileset after one of unknown
     * count can only move up. The moved tileset takes the size of its range as its tile count.
     *
     * @param index       the index of the tileset in {@link MapHead#tilesets()}
     * @param newFirstGid the new first gid
     * @return a new map; this one is unchanged
     * @throws IndexOutOfBoundsException if the index names no tileset
     * @throws IllegalArgumentException  if the moved range would leave the gids a cell can hold, reach into the
     *                                   previous tileset's range, or pass the next tileset's first gid
     */
    @NotNull
    @Contract("_, _ -> new")
    public TileMap withFirstGid(final int index, final int newFirstGid) {
        final List<TilesetUse> uses = new ArrayList<>(this.head.tilesets());
        final TilesetUse use = uses.get(index);
        final long oldFirst = use.firstGid();
        final long oldEnd = this.head.rangeEnd(index);
        final long newEnd = newFirstGid + (oldEnd - oldFirst);
        if (newFirstGid < 1 || newEnd > (long) TilesetUse.MAX_GID + 1
                || (index > 0 && newFirstGid < this.head.rangeEnd(index - 1))
                || (index + 1 < uses.size() && newEnd > uses.get(index + 1).firstGid())) {
            throw new IllegalArgumentException("The tileset cannot move to the first gid " + newFirstGid
                    + ": its " + (oldEnd - oldFirst) + " gids would leave the room between its neighbors");
        }
        uses.set(index, use.withFirstGid(newFirstGid).withTileCount(use.tileCount() == 0 ? (int) (oldEnd - oldFirst)
                : use.tileCount()));
        final MapHead moved = new MapHead(this.head.version(), this.head.tiledVersion(), this.head.className(),
                this.head.orientation(), this.head.renderOrder(), this.head.compressionLevel(), this.head.width(),
                this.head.height(), this.head.tileWidth(), this.head.tileHeight(), this.head.hexSideLength(),
                this.head.staggerAxis(), this.head.staggerIndex(), this.head.parallaxOriginX(),
                this.head.parallaxOriginY(), this.head.backgroundColor(), this.head.infinite(), this.head.nextLayerId(),
                this.head.nextObjectId(), this.head.properties(), this.head.editorSettings(), uses,
                this.head.layers(), this.head.variants(), this.head.form(), this.head.file());
        final long shift = newFirstGid - oldFirst;
        final SortedMap<String, Grid> tiles = new TreeMap<>();
        this.tiles.forEach((layer, grid) -> tiles.put(layer, renumber(grid, oldFirst, oldEnd, shift)));
        final SortedMap<String, ObjectSet<MapObject>> objects = new TreeMap<>();
        this.objects.forEach((layer, set) -> {
            final ObjectSet<MapObject> copy = new ObjectSet<>();
            set.objects().forEach((id, object) -> copy.put(id, renumber(object, oldFirst, oldEnd, shift)));
            objects.put(layer, copy);
        });
        final SortedMap<String, Grid> data = new TreeMap<>();
        this.data.forEach((layer, grid) -> data.put(layer, grid.copy()));
        return new TileMap(moved, tiles, objects, data);
    }

    /**
     * Returns a copy of a grid whose cells in a range of gids are shifted.
     *
     * @param grid     the grid
     * @param first    the first gid of the range
     * @param end      the first gid after the range
     * @param shift    what to add to a gid in the range
     * @return the copy
     */
    @NotNull
    private static Grid renumber(@NotNull final Grid grid, final long first, final long end, final long shift) {
        final Grid copy = grid.copy();
        final PartedContent.Builder<String> parts = PartedContent.builder("");
        grid.toParts(parts, MapApi.TILES, "grid");
        for (final PartKey key : parts.build().keys()) {
            final int[] at = Grid.chunkOf(key, MapApi.TILES, "grid");
            if (at == null) {
                continue;
            }
            for (int row = 0; row < GridChunk.SIZE; row++) {
                for (int column = 0; column < GridChunk.SIZE; column++) {
                    final int x = at[0] * GridChunk.SIZE + column;
                    final int y = at[1] * GridChunk.SIZE + row;
                    final long cell = Integer.toUnsignedLong(grid.get(x, y));
                    final long gid = cell & TilesetUse.MAX_GID;
                    if (gid >= first && gid < end) {
                        copy.set(x, y, (int) ((cell & ~(long) TilesetUse.MAX_GID) | (gid + shift)));
                    }
                }
            }
        }
        return copy;
    }

    /**
     * Returns an object whose tile, if it shows one in a range of gids, is shifted.
     *
     * @param object the object
     * @param first  the first gid of the range
     * @param end    the first gid after the range
     * @param shift  what to add to a gid in the range
     * @return the object, or a copy with the shifted gid
     */
    @NotNull
    private static MapObject renumber(@NotNull final MapObject object,
                                      final long first,
                                      final long end,
                                      final long shift) {
        final long gid = object.gid() & TilesetUse.MAX_GID;
        if (gid < first || gid >= end) {
            return object;
        }
        return new MapObject(object.x(), object.y(), object.tmxId(), object.order(), object.name(), object.type(),
                object.shape(), object.width(), object.height(), object.rotation(),
                (object.gid() & ~(long) TilesetUse.MAX_GID) | (gid + shift), object.visible(), object.opacity(),
                object.template(), object.points(), object.text(), object.properties(), object.form(),
                object.payloads());
    }

    /**
     * Splits the map into its head and parts, as its document type's declaration does when the map is stored.
     *
     * @return the head and one part per chunk and bucket that holds something
     */
    @NotNull
    @Contract("-> new")
    public PartedContent<MapHead> toParts() {
        final PartedContent.Builder<MapHead> content = PartedContent.builder(this.head);
        this.tiles.forEach((layer, grid) -> grid.toParts(content, MapApi.TILES, layer));
        this.objects.forEach((layer, set) -> set.toParts(content, MapApi.OBJECTS, layer));
        this.data.forEach((layer, grid) -> grid.toParts(content, MapApi.DATA, layer));
        return content.build();
    }

    /**
     * Assembles a map from its head and parts, as its document type's declaration does when the map is needed whole.
     *
     * <p>Parts of layers the head does not have are left out.
     *
     * @param content the head and parts
     * @return the map
     * @throws NullPointerException if {@code content} is {@code null}
     * @throws IllegalArgumentException if two buckets of one layer hold the same object
     */
    @NotNull
    @Contract("_ -> new")
    public static TileMap fromParts(@NotNull final PartedContent<MapHead> content) {
        Objects.requireNonNull(content, "content");
        final SortedMap<String, Grid> tiles = new TreeMap<>();
        final SortedMap<String, ObjectSet<MapObject>> objects = new TreeMap<>();
        final SortedMap<String, Grid> data = new TreeMap<>();
        for (final Layer layer : content.head().allLayers()) {
            switch (layer.kind()) {
                case TILES -> tiles.put(layer.id(), Grid.fromParts(content, MapApi.TILES, layer.id()));
                case OBJECTS -> objects.put(layer.id(), ObjectSet.fromParts(content, MapApi.OBJECTS, layer.id()));
                case DATA -> data.put(layer.id(), Grid.fromParts(content, MapApi.DATA, layer.id()));
                default -> {
                    // Image layers and groups hold no cells or objects.
                }
            }
        }
        return new TileMap(content.head(), tiles, objects, data);
    }

    /**
     * Checks that every key of a map names a layer of a kind.
     *
     * @param values the grids or object sets by layer id
     * @param kinds  the kinds of the head's layers by id
     * @param kind   the kind the keys must name
     * @throws IllegalArgumentException if a key names no layer of the kind
     */
    private static void requireKind(@NotNull final Map<String, ?> values,
                                    @NotNull final Map<String, LayerKind> kinds,
                                    @NotNull final LayerKind kind) {
        for (final Map.Entry<String, ?> entry : values.entrySet()) {
            Objects.requireNonNull(entry.getValue(), "a grid or object set");
            if (kinds.get(entry.getKey()) != kind) {
                throw new IllegalArgumentException("The map has no layer of kind " + kind + " with the id "
                        + entry.getKey());
            }
        }
    }
}
