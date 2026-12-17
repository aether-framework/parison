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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.layer.DataLayerSpec;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.parts.Stamped;
import de.splatgames.parison.module.api.parts.grid.GridEdit;
import de.splatgames.parison.module.api.parts.object.ObjectEdit;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests of {@link MapRules}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MapRulesTest {

    @Test
    @DisplayName("a tile edit names a tile layer and stays inside a finite map")
    void tiles() {
        final MapHead head = head(false);

        assertThat(MapRules.tiles(head, edit("ground", 0, 0, 15, 9, 1L))).isEmpty();
        assertThat(MapRules.tiles(head, edit("ground", 0, 0, 16, 9, 1L))).contains("out-of-bounds");
        assertThat(MapRules.tiles(head, edit("spots", 0, 0, 1, 1, 1L))).contains("unknown-layer");
        assertThat(MapRules.tiles(head(true), edit("ground", -50, -50, 100, 100, 1L))).isEmpty();
    }

    @Test
    @DisplayName("a locked layer, or one in a locked group, takes no live edit from anyone")
    void locked() {
        final Layer rock = tileLayer("rock", true, List.of());
        final Layer inner = tileLayer("inner", false, List.of());
        final Layer group = new Layer("group", 4, LayerKind.GROUP, "Group", "", 0, 0, true, true, 1.0,
                Optional.empty(), 0, 0, 1, 1, Optional.empty(), List.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, false, List.of(inner), Optional.empty(), Optional.empty(),
                Optional.empty());
        final MapHead head = head(false, List.of(rock, group));

        assertThat(MapRules.tiles(head, edit("rock", 0, 0, 1, 1, 1L))).contains("locked");
        assertThat(MapRules.tiles(head, edit("inner", 0, 0, 1, 1, 1L))).contains("locked");
        assertThat(MapRules.tiles(head, edit("ground", 0, 0, 1, 1, 1L))).isEmpty();
    }

    @Test
    @DisplayName("a tile edit writes only tiles of the map's tilesets, with flip bits, and the hexagonal rotation only "
            + "on a hexagonal map")
    void tilesOfTheTilesets() {
        final MapHead head = head(false);

        assertThat(MapRules.tiles(head, edit("ground", 0, 0, 0, 0, 1L))).isEmpty();
        assertThat(MapRules.tiles(head, edit("ground", 0, 0, 0, 0, 10L))).isEmpty();
        assertThat(MapRules.tiles(head, edit("ground", 0, 0, 0, 0, 11L))).contains("unknown-tile");
        assertThat(MapRules.tiles(head, edit("ground", 0, 0, 0, 0, 19L))).contains("unknown-tile");
        assertThat(MapRules.tiles(head, edit("ground", 0, 0, 0, 0, 20L))).isEmpty();
        assertThat(MapRules.tiles(head, edit("ground", 0, 0, 0, 0, 1_000_000L))).isEmpty();
        assertThat(MapRules.tiles(head, edit("ground", 0, 0, 0, 0, 0xE000_0001L))).isEmpty();
        assertThat(MapRules.tiles(head, edit("ground", 0, 0, 0, 0, 0x1000_0001L))).contains("unknown-tile");
        assertThat(MapRules.tiles(head, edit("ground", 0, 0, 0, 0, 0x8000_0000L))).contains("unknown-tile");
        assertThat(MapRules.tiles(head, edit("ground", 0, 0, 0, 0, 0L))).isEmpty();
    }

    @Test
    @DisplayName("a data layer's bounds hold for maps as wide as a grid, without overflow")
    void wideDataLayers() {
        final MapHead head = head(false);
        final MapHead wide = new MapHead(head.version(), head.tiledVersion(), "", "orthogonal", Optional.empty(), -1,
                MapHead.MAX_SIZE, 1, 16, 16, 0, Optional.empty(), Optional.empty(), 0, 0, Optional.empty(), false, 3,
                1, List.of(), Optional.empty(), List.of(), head.layers(), List.of(), Optional.empty(), FileForm.XML);
        final int last = MapHead.MAX_SIZE - 1;

        assertThat(MapRules.data(wide, edit("walls", last, 0, last, 3, 1L))).isEmpty();
    }

    @Test
    @DisplayName("a data edit names a data layer, stays inside the map's cells and fits the layer's bits")
    void data() {
        final MapHead head = head(false);

        assertThat(MapRules.data(head, edit("walls", 0, 0, 63, 39, 1L))).isEmpty();
        assertThat(MapRules.data(head, edit("walls", 0, 0, 64, 0, 1L))).contains("out-of-bounds");
        assertThat(MapRules.data(head, edit("walls", 0, 0, 1, 1, 2L))).contains("value-too-large");
        assertThat(MapRules.data(head, edit("ground", 0, 0, 1, 1, 1L))).contains("unknown-layer");
    }

    @Test
    @DisplayName("an object edit names an object layer")
    void objects() {
        final MapObject object = MapObject.rectangle(1, "00000", 0, 0, 16, 16);

        assertThat(MapRules.objects(head(false), new ObjectEdit<>("spots", "o1", null, object))).isEmpty();
        assertThat(MapRules.objects(head(false), new ObjectEdit<>("ground", "o1", null, object)))
                .contains("unknown-layer");
    }

    @Test
    @DisplayName("an update keeps the Tiled id the server gave the object; changing it is refused")
    void keepsTiledIds() {
        final MapObject stored = MapObject.rectangle(7, "00000", 0, 0, 16, 16);
        final MapObject moved = new MapObject(32, 0, 7, "00000", "", "", stored.shape(), 16, 16, 0, 0, true, 1.0,
                Optional.empty(), List.of(), Optional.empty(), List.of(), Optional.empty());

        assertThat(MapRules.objects(head(false), new ObjectEdit<>("spots", "o1", stored, moved))).isEmpty();
        assertThat(MapRules.objects(head(false), new ObjectEdit<>("spots", "o1", stored, moved.withTmxId(3))))
                .contains("invalid");
        assertThat(MapRules.objects(head(false), new ObjectEdit<>("spots", "o1", stored, moved.withTmxId(0))))
                .contains("invalid");
        assertThat(MapRules.objects(head(false), new ObjectEdit<>("spots", "o1", stored, null))).isEmpty();
    }

    @Test
    @DisplayName("a map stored whole counts its next Tiled id past every id in use, so a live create never repeats one")
    void storesNextIdsPastUsedOnes() {
        final TileMap missing = TileMap.of(head(false).withNextObjectId(0));
        missing.objectsOf("spots").orElseThrow().put(StableIds.next(), MapObject.rectangle(3, "00000", 0, 0, 8, 8));
        missing.objectsOf("spots").orElseThrow().put(StableIds.next(), MapObject.rectangle(7, "00001", 0, 0, 8, 8));
        final TileMap ahead = TileMap.of(head(false).withNextObjectId(20));
        ahead.objectsOf("spots").orElseThrow().put(StableIds.next(), MapObject.rectangle(7, "00000", 0, 0, 8, 8));
        final TileMap full = TileMap.of(head(false).withNextObjectId(5));
        full.objectsOf("spots").orElseThrow().put(StableIds.next(), MapObject.rectangle(Integer.MAX_VALUE, "00000",
                0, 0, 8, 8));

        assertThat(MapRules.parts(missing).head().nextObjectId()).isEqualTo(8);
        assertThat(MapRules.parts(ahead).head().nextObjectId()).isEqualTo(20);
        assertThat(MapRules.parts(full).head().nextObjectId()).isEqualTo(Integer.MAX_VALUE);
        assertThat(MapRules.parts(missing).keys()).isEqualTo(missing.toParts().keys());
    }

    @Test
    @DisplayName("a created object gets the map's next Tiled id, whatever it was sent with, and the map counts on")
    void stamps() {
        final MapObject sent = MapObject.rectangle(77, "00000", 4, 8, 16, 16);

        final Stamped<MapHead, MapObject> first = MapRules.stamp(head(false).withNextObjectId(41), "spots", sent);
        final Stamped<MapHead, MapObject> second = MapRules.stamp(first.head(), "spots", sent);

        assertThat(first.object().tmxId()).isEqualTo(41);
        assertThat(first.head().nextObjectId()).isEqualTo(42);
        assertThat(second.object().tmxId()).isEqualTo(42);
        assertThat(second.head().nextObjectId()).isEqualTo(43);
        assertThat(first.object().withTmxId(77)).as("nothing but the id changes").isEqualTo(sent);
        assertThat(first.head().withNextObjectId(41)).isEqualTo(head(false).withNextObjectId(41));
    }

    @Test
    @DisplayName("a map without a next id starts at 1, and one whose ids are used up numbers no more")
    void stampEdges() {
        final MapObject sent = MapObject.rectangle(0, "00000", 4, 8, 16, 16);

        final Stamped<MapHead, MapObject> fresh = MapRules.stamp(head(false).withNextObjectId(0), "spots", sent);
        final Stamped<MapHead, MapObject> full = MapRules.stamp(head(false).withNextObjectId(Integer.MAX_VALUE),
                "spots", sent);

        assertThat(fresh.object().tmxId()).isEqualTo(1);
        assertThat(fresh.head().nextObjectId()).isEqualTo(2);
        assertThat(full.object().tmxId()).isZero();
        assertThat(full.head().nextObjectId()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    @DisplayName("a locked object layer, or one in a locked group, takes no object edit")
    void lockedObjects() {
        final MapObject object = MapObject.rectangle(1, "00000", 0, 0, 16, 16);
        final Layer pins = new Layer("pins", 5, LayerKind.OBJECTS, "Pins", "", 0, 0, true, true, 1.0,
                Optional.empty(), 0, 0, 1, 1, Optional.empty(), List.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, false, List.of(), Optional.empty(), Optional.empty(),
                Optional.empty());
        final Layer marks = Layer.of("marks", 6, LayerKind.OBJECTS, "Marks");
        final Layer group = new Layer("group", 7, LayerKind.GROUP, "Group", "", 0, 0, true, true, 1.0,
                Optional.empty(), 0, 0, 1, 1, Optional.empty(), List.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, false, List.of(marks), Optional.empty(), Optional.empty(),
                Optional.empty());
        final MapHead head = head(false, List.of(pins, group));

        assertThat(MapRules.objects(head, new ObjectEdit<>("pins", "o1", null, object))).contains("locked");
        assertThat(MapRules.objects(head, new ObjectEdit<>("marks", "o1", null, object))).contains("locked");
        assertThat(MapRules.objects(head, new ObjectEdit<>("spots", "o1", null, object))).isEmpty();
    }

    /**
     * Returns an edit.
     *
     * @param layer the layer
     * @param minX  the leftmost column
     * @param minY  the top row
     * @param maxX  the rightmost column
     * @param maxY  the bottom row
     * @param value the value written
     * @return the edit
     */
    @NotNull
    private static GridEdit edit(@NotNull final String layer,
                                 final int minX,
                                 final int minY,
                                 final int maxX,
                                 final int maxY,
                                 final long value) {
        return new GridEdit(layer, minX, minY, maxX, maxY, 1, List.of(value));
    }

    /**
     * Returns a tile layer of 16 by 10 cells.
     *
     * @param id     the layer's id
     * @param locked whether it is locked
     * @param layers its children, none for a tile layer
     * @return the layer
     */
    @NotNull
    private static Layer tileLayer(@NotNull final String id, final boolean locked, @NotNull final List<Layer> layers) {
        return new Layer(id, 3, LayerKind.TILES, id, "", 16, 10, true, locked, 1.0, Optional.empty(), 0, 0, 1, 1,
                Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                false, false, layers, Optional.empty(), Optional.empty(), Optional.empty());
    }

    /**
     * Returns the head of a 16 by 10 map with a tile, an object and a 1-bit data layer of 4 cells per tile.
     *
     * @param infinite whether the map is infinite
     * @return the head
     */
    @NotNull
    private static MapHead head(final boolean infinite) {
        return head(infinite, List.of());
    }

    /**
     * Returns the head of {@link #head(boolean)} with more layers after its own.
     *
     * @param infinite whether the map is infinite
     * @param more     the layers to add
     * @return the head
     */
    @NotNull
    private static MapHead head(final boolean infinite, @NotNull final List<Layer> more) {
        final Layer ground = new Layer("ground", 1, LayerKind.TILES, "Ground", "", 16, 10, true, false, 1.0,
                Optional.empty(), 0, 0, 1, 1, Optional.empty(), List.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, false, List.of(), Optional.empty(), Optional.empty(),
                Optional.empty());
        final Layer walls = new Layer("walls", 0, LayerKind.DATA, "Walls", "", 0, 0, true, false, 1.0,
                Optional.empty(), 0, 0, 1, 1, Optional.empty(), List.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, false, List.of(),
                Optional.of(new DataLayerSpec(1, 4, List.of())), Optional.empty(), Optional.empty());
        return new MapHead(Optional.of("1.10"), Optional.empty(), "", "orthogonal", Optional.empty(), -1, 16, 10, 16,
                16, 0, Optional.empty(), Optional.empty(), 0, 0, Optional.empty(), infinite, 3, 1, List.of(),
                Optional.empty(), List.of(new TilesetUse(1, "a.tsx", Optional.empty(), Optional.empty(), 10,
                Optional.empty()), new TilesetUse(20, "b.tsx", Optional.empty(), Optional.empty(), 0,
                Optional.empty())), Stream.concat(Stream.of(ground, Layer.of("spots", 2,
                LayerKind.OBJECTS, "Spots"), walls), more.stream()).toList(),
                List.of(), Optional.empty(), FileForm.XML);
    }
}
