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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.form.JsonValue;
import de.splatgames.parison.map.api.form.KeptElement;
import de.splatgames.parison.map.api.form.KeptSpace;
import de.splatgames.parison.map.api.form.KeptText;
import de.splatgames.parison.map.api.form.SourceForm;
import de.splatgames.parison.map.api.layer.ChunkRect;
import de.splatgames.parison.map.api.layer.DataLayerSpec;
import de.splatgames.parison.map.api.layer.KeptData;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.layer.LegendEntry;
import de.splatgames.parison.map.api.layer.TileData;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.OrderKeys;
import de.splatgames.parison.map.api.tileset.Tile;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartedContent;
import de.splatgames.parison.module.api.parts.grid.Grid;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests of {@link TileMap}, {@link MapHead} and the records they hold.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TileMapTest {

    /**
     * The stable id of the tile layer.
     */
    @NotNull
    private static final String GROUND = "019a0000-0000-7000-8000-000000000001";

    /**
     * The stable id of the object layer.
     */
    @NotNull
    private static final String SPOTS = "019a0000-0000-7000-8000-000000000002";

    /**
     * The stable id of the data layer.
     */
    @NotNull
    private static final String WALLS = "019a0000-0000-7000-8000-000000000003";

    @Test
    @DisplayName("a map gets an empty grid or object set for every layer that holds cells or objects")
    void addsEmptyContents() {
        final TileMap map = TileMap.of(head());

        assertThat(map.tiles()).containsOnlyKeys(GROUND);
        assertThat(map.objects()).containsOnlyKeys(SPOTS);
        assertThat(map.data()).containsOnlyKeys(WALLS);
        assertThat(map.tilesOf(GROUND).orElseThrow().isEmpty()).isTrue();
        assertThat(map.objectsOf("nothing")).isEmpty();
        assertThat(map.dataOf(WALLS)).isPresent();
    }

    @Test
    @DisplayName("a grid under an id that is no tile layer is refused")
    void refusesStrayGrids() {
        assertThatThrownBy(() -> new TileMap(head(), new TreeMap<>(Map.of(SPOTS, new Grid())), new TreeMap<>(),
                new TreeMap<>())).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(SPOTS);
    }

    @Test
    @DisplayName("a map splits into its head, chunks and buckets, and assembles back the same")
    void splitsAndAssembles() {
        final TileMap map = TileMap.of(head());
        map.tilesOf(GROUND).orElseThrow().set(40, 3, 7);
        map.dataOf(WALLS).orElseThrow().set(0, 0, 1);
        map.objectsOf(SPOTS).orElseThrow().put(StableIds.next(), MapObject.rectangle(1, OrderKeys.at(0), 600.0,
                20.0, 16.0, 16.0));

        final PartedContent<MapHead> parts = map.toParts();

        assertThat(parts.keys()).extracting(PartKey::value).containsExactly("data/" + WALLS + "/0,0",
                "objects/" + SPOTS + "/1,0", "tiles/" + GROUND + "/1,0");
        assertThat(TileMap.fromParts(parts)).isEqualTo(map);
    }

    @Test
    @DisplayName("a head finds its layers anywhere in the tree and refuses two layers with one id")
    void findsLayers() {
        final Layer group = new Layer("group", 4, LayerKind.GROUP, "Group", "", 0, 0, true, false, 1.0,
                Optional.empty(), 0.0, 0.0, 1.0, 1.0, Optional.empty(), List.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, false, List.of(Layer.of("inner", 5, LayerKind.IMAGE,
                "Sky")), Optional.empty(), Optional.empty(), Optional.empty());
        final MapHead head = withLayers(List.of(group));

        assertThat(head.allLayers()).extracting(Layer::id).containsExactly("group", "inner");
        assertThat(head.layer("inner")).isPresent();
        assertThat(head.layer("missing")).isEmpty();
        assertThatThrownBy(() -> withLayers(List.of(Layer.of("same", 1, LayerKind.TILES, "A"),
                Layer.of("same", 2, LayerKind.TILES, "B")))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("records refuse values Tiled cannot hold")
    void refusesInvalidValues() {
        assertThatThrownBy(() -> Layer.of("not a layer id", 1, LayerKind.TILES, "A"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TileData("zstd", Optional.empty(), List.of(), List.of(), Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TileData("csv", Optional.of("zlib"), List.of(), List.of(), Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new KeptData("1,2", "", "short")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChunkRect(0, 0, 0, 16, Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TilesetUse(0, "a.tsx", Optional.empty(), Optional.empty(), 0, Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DataLayerSpec(3, 1, List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DataLayerSpec(1, 1, List.of(new LegendEntry(2, "too big", Optional.empty()))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VariantDimension("season", "Season", List.of("summer"), "winter"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new KeptElement(0, "text")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new KeptSpace(0, "x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FileForm("\r", Optional.empty(), false, true, 1, Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JsonValue("string", "", List.of(), List.of(JsonValue.bool(true))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Tile(0, "", -1.0, Optional.empty(), List.of(), Optional.empty(),
                Optional.empty(), List.of(), Optional.empty(), Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a kept text stands for its value only while the value keeps its canonical text")
    void keptTexts() {
        final KeptText kept = new KeptText("x", "94.0", "94");
        final SourceForm form = new SourceForm(List.of(), List.of(kept), List.of(), List.of(), List.of(),
                Optional.empty());

        assertThat(kept.textFor("94")).isEqualTo("94.0");
        assertThat(kept.textFor("95")).isEqualTo("95");
        assertThat(form.text("x")).contains(kept);
        assertThat(form.text("y")).isEmpty();
        assertThat(SourceForm.of(List.of(), List.of(), List.of(), List.of(), List.of(), Optional.empty())).isEmpty();
        assertThat(SourceForm.of(List.of(), List.of(), List.of(), List.of(), List.of(), Optional.of(2))).isPresent();
    }

    /**
     * Returns the head of a map with a tile layer, an object layer and a data layer.
     *
     * @return the head
     */
    @NotNull
    private static MapHead head() {
        final Layer data = new Layer(WALLS, 0, LayerKind.DATA, "Walls", "", 0, 0, true, false, 1.0, Optional.empty(),
                0.0, 0.0, 1.0, 1.0, Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), false, false, List.of(), Optional.of(new DataLayerSpec(1, 16, List.of(
                new LegendEntry(1, "solid", Optional.of("#ff0000"))))), Optional.empty(), Optional.empty());
        return withLayers(List.of(Layer.of(GROUND, 1, LayerKind.TILES, "Ground"),
                Layer.of(SPOTS, 2, LayerKind.OBJECTS, "Spots"), data));
    }

    /**
     * Returns the head of a 64 by 64 map with layers.
     *
     * @param layers the layers
     * @return the head
     */
    @NotNull
    private static MapHead withLayers(@NotNull final List<Layer> layers) {
        final MapHead empty = MapHead.orthogonal(64, 64, 16, 16);
        return new MapHead(empty.version(), empty.tiledVersion(), "", "orthogonal", empty.renderOrder(), -1, 64, 64,
                16, 16, 0, Optional.empty(), Optional.empty(), 0.0, 0.0, Optional.empty(), false, 4, 1, List.of(),
                Optional.empty(), List.of(), layers, List.of(), Optional.empty(), FileForm.XML);
    }
}
