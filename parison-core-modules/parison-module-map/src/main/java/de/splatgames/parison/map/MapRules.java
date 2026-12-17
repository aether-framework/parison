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

package de.splatgames.parison.map;

import de.splatgames.parison.map.api.layer.DataLayerSpec;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import de.splatgames.parison.module.api.parts.PartedContent;
import de.splatgames.parison.module.api.parts.Stamped;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridEdit;
import de.splatgames.parison.module.api.parts.object.ObjectEdit;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The rules the server checks every live edit of a map against, before it applies it: an edit names a layer of the
 * right kind, stays inside a finite map, and writes values its layer can hold.
 *
 * <p>The server checks the coordinates' bounds, the payload and access itself; these rules add what only the map
 * knows. The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MapRules {

    /**
     * Prevents instantiation; the class only holds rules.
     */
    private MapRules() {
    }

    /**
     * The greatest value of a cell: an unsigned 32-bit number.
     */
    private static final long MAX_CELL = 0xFFFF_FFFFL;

    /**
     * The bit of a cell that rotates a hexagonal tile by 120 degrees, which Tiled clears on other orientations.
     */
    private static final long HEXAGONAL_ROTATION = 0x1000_0000L;

    /**
     * Checks an edit of a tile layer's cells.
     *
     * @param head the map's head
     * @param edit the edit
     * @return empty to accept; {@code unknown-layer} if the map has no tile layer with the edit's id,
     *         {@code out-of-bounds} if a finite map's layer does not hold the edited cells, {@code unknown-tile} if a
     *         value names no tile of the map's tilesets or carries the hexagonal rotation on another orientation
     */
    @NotNull
    static Optional<String> tiles(@NotNull final MapHead head, @NotNull final GridEdit edit) {
        final Optional<Layer> layer = head.layer(edit.layer()).filter(found -> found.kind() == LayerKind.TILES);
        if (layer.isEmpty()) {
            return Optional.of("unknown-layer");
        }
        if (locked(head.layers(), edit.layer())) {
            return Optional.of("locked");
        }
        if (!head.infinite() && !edit.within(0, 0, layer.get().width(), layer.get().height())) {
            return Optional.of("out-of-bounds");
        }
        final boolean hexagonal = "hexagonal".equals(head.orientation());
        for (final long value : edit.values()) {
            if (value != 0 && !isTile(head, value, hexagonal)) {
                return Optional.of("unknown-tile");
            }
        }
        return Optional.empty();
    }

    /**
     * Tells whether a cell value shows a tile of the map: its gid, without flip bits, lies in a tileset's range, and
     * it carries the hexagonal rotation only on a hexagonal map.
     *
     * @param head      the map's head
     * @param value     the cell, an unsigned 32-bit number other than 0
     * @param hexagonal whether the map is hexagonal
     * @return {@code true} if Tiled shows a tile for it
     */
    private static boolean isTile(@NotNull final MapHead head, final long value, final boolean hexagonal) {
        if (value < 0 || value > MAX_CELL || (!hexagonal && (value & HEXAGONAL_ROTATION) != 0)) {
            return false;
        }
        final long gid = value & TilesetUse.MAX_GID;
        return gid != 0 && head.tilesetOf(gid) >= 0;
    }

    /**
     * Checks an edit of a data layer's cells.
     *
     * @param head the map's head
     * @param edit the edit
     * @return empty to accept; {@code unknown-layer} if the map has no data layer with the edit's id,
     *         {@code out-of-bounds} if a finite map's layer does not hold the edited cells, {@code value-too-large} if
     *         a value does not fit the layer's bits
     */
    @NotNull
    static Optional<String> data(@NotNull final MapHead head, @NotNull final GridEdit edit) {
        final Optional<Layer> layer = head.layer(edit.layer()).filter(found -> found.kind() == LayerKind.DATA);
        if (layer.isEmpty()) {
            return Optional.of("unknown-layer");
        }
        if (locked(head.layers(), edit.layer())) {
            return Optional.of("locked");
        }
        final DataLayerSpec spec = layer.get().spec().orElse(new DataLayerSpec(1, 1, List.of()));
        if (!head.infinite() && !edit.within(0, 0, cellsAcross(head.width(), spec), cellsAcross(head.height(), spec))) {
            return Optional.of("out-of-bounds");
        }
        final long limit = 1L << spec.bits();
        for (final long value : edit.values()) {
            if (value < 0 || value >= limit) {
                return Optional.of("value-too-large");
            }
        }
        return Optional.empty();
    }

    /**
     * Tells whether a layer is locked in the map, itself or by a group around it: a locked layer takes no live edit,
     * from anyone, by any path (a stroke, an undo, a restore), until someone unlocks it in the head.
     *
     * @param layers the layers to look in
     * @param id     the layer's stable id
     * @return {@code true} when the layer or a group around it is locked
     */
    private static boolean locked(@NotNull final List<Layer> layers, @NotNull final String id) {
        for (final Layer layer : layers) {
            if (layer.id().equals(id)) {
                return layer.locked();
            }
            if (!layer.layers().isEmpty() && contains(layer.layers(), id)) {
                return layer.locked() || locked(layer.layers(), id);
            }
        }
        return false;
    }

    /**
     * Tells whether a layer is in a list of layers at any depth.
     *
     * @param layers the layers
     * @param id     the layer's stable id
     * @return {@code true} when it is
     */
    private static boolean contains(@NotNull final List<Layer> layers, @NotNull final String id) {
        for (final Layer layer : layers) {
            if (layer.id().equals(id) || contains(layer.layers(), id)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the cells a data layer has across a number of tiles, at most the coordinates a grid holds.
     *
     * @param tiles the tiles
     * @param spec  the data layer's spec
     * @return the cells
     */
    private static int cellsAcross(final int tiles, @NotNull final DataLayerSpec spec) {
        return (int) Math.min((long) tiles * spec.subdivision(), Grid.MAX_COORDINATE);
    }

    /**
     * Returns every layer of a map with its kind, those inside groups and the groups included: the layers whose cells
     * and objects leave with them when they leave the head or turn into another kind.
     *
     * @param head the map's head
     * @return the kinds by layer id
     */
    @NotNull
    @Unmodifiable
    static Map<String, LayerKind> layers(@NotNull final MapHead head) {
        return head.allLayers().stream().collect(Collectors.toUnmodifiableMap(Layer::id, Layer::kind));
    }

    /**
     * Returns the object layers of a map.
     *
     * @param head the map's head
     * @return the stable ids of the layers that hold objects, those inside groups included
     */
    @NotNull
    @Unmodifiable
    static Set<String> objectLayers(@NotNull final MapHead head) {
        return head.allLayers().stream().filter(layer -> layer.kind() == LayerKind.OBJECTS).map(Layer::id)
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Checks an edit of an object layer's objects.
     *
     * <p>The Tiled id is the server's: {@link #stamp(MapHead, String, MapObject)} gives it at creation, and an update
     * that changes it, from a stale copy or on purpose, is refused, so ids stay unique and references written by
     * Tiled id keep naming the object they named.
     *
     * @param head the map's head
     * @param edit the edit
     * @return empty to accept; {@code unknown-layer} if the map has no object layer with the edit's id,
     *         {@code locked} if the layer or a group around it is locked in the map, {@code invalid} if an update
     *         changes the object's Tiled id
     */
    @NotNull
    static Optional<String> objects(@NotNull final MapHead head, @NotNull final ObjectEdit<MapObject> edit) {
        if (head.layer(edit.layer()).filter(found -> found.kind() == LayerKind.OBJECTS).isEmpty()) {
            return Optional.of("unknown-layer");
        }
        if (locked(head.layers(), edit.layer())) {
            return Optional.of("locked");
        }
        final MapObject before = edit.before();
        final MapObject after = edit.after();
        return before != null && after != null && before.tmxId() != after.tmxId() ? Optional.of("invalid")
                : Optional.empty();
    }

    /**
     * Splits a map into its head and parts for storage, counting the map's next Tiled id past every id in use.
     *
     * <p>A file that did not write its next id, or wrote one lower than an id in use, would otherwise make the next
     * live creation repeat an id. The next id is raised to one past the largest in use, never lowered; when the largest
     * id in use is the largest integer, it is raised to that, so live creations are numbered 0 and Tiled numbers them.
     *
     * @param map the map
     * @return the head and parts, as {@link TileMap#toParts()} with the raised next id
     */
    @NotNull
    static PartedContent<MapHead> parts(@NotNull final TileMap map) {
        int largest = 0;
        for (final ObjectSet<MapObject> set : map.objects().values()) {
            for (final MapObject object : set.objects().values()) {
                largest = Math.max(largest, object.tmxId());
            }
        }
        final MapHead head = map.head();
        final int next = largest == Integer.MAX_VALUE ? largest : largest + 1;
        if (head.nextObjectId() >= next) {
            return map.toParts();
        }
        return new TileMap(head.withNextObjectId(next), map.tiles(), map.objects(), map.data()).toParts();
    }

    /**
     * Gives an object created live the map's next Tiled id and counts the map's next id on, as Tiled does for every
     * new object, a pasted or duplicated one included.
     *
     * <p>The server runs this under the map's lock, so two objects created at once never share an id. A map whose
     * next id is 0 (a file that did not write it) starts at 1. A map whose ids are used up to the largest integer gives
     * the object 0, which Tiled reads as "not numbered" and numbers when it opens the file, and leaves the head as it
     * is.
     *
     * @param head    the map's head
     * @param layer   the object layer
     * @param created the object as the client sent it
     * @return the head with the next id raised by one, and the object with its Tiled id
     */
    @NotNull
    static Stamped<MapHead, MapObject> stamp(@NotNull final MapHead head,
                                             @NotNull final String layer,
                                             @NotNull final MapObject created) {
        final int id = Math.max(1, head.nextObjectId());
        if (id == Integer.MAX_VALUE) {
            return new Stamped<>(head, created.withTmxId(0));
        }
        return new Stamped<>(head.withNextObjectId(id + 1), created.withTmxId(id));
    }
}
