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

package de.splatgames.parison.map.agent;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.map.api.agent.MapAgent;
import de.splatgames.parison.map.api.agent.MapReading.Area;
import de.splatgames.parison.map.api.agent.MapReading.CellsRead;
import de.splatgames.parison.map.api.agent.MapReading.LayerInfo;
import de.splatgames.parison.map.api.agent.MapReading.ListMaps;
import de.splatgames.parison.map.api.agent.MapReading.MapInfo;
import de.splatgames.parison.map.api.agent.MapReading.MapList;
import de.splatgames.parison.map.api.agent.MapReading.ObjectView;
import de.splatgames.parison.map.api.agent.MapReading.ObjectsRead;
import de.splatgames.parison.map.api.agent.MapReading.PropertyView;
import de.splatgames.parison.map.api.agent.MapReading.ReadCells;
import de.splatgames.parison.map.api.agent.MapReading.ReadMap;
import de.splatgames.parison.map.api.agent.MapReading.ReadObjects;
import de.splatgames.parison.map.api.agent.MapReading.TilesetInfo;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.module.api.tool.ToolIntent;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the Map module's declaration for agents and its reading tools, run as Parison runs them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReadToolsTest {

    /**
     * The module under test.
     */
    private static final ModuleTester MAPS = ModuleTester.of(MapModule.class);

    @Test
    @DisplayName("declares eleven tools with their intents, the TMX resource and the check prompt")
    void declaresWhatAgentsUse() {
        final ModuleDefinition definition = MAPS.definition();

        assertThat(definition.tools()).extracting(tool -> tool.ref().name()).containsExactly("maps_list", "map_read",
                "cells_read", "objects_read", "cells_paint", "cells_erase", "objects_add", "objects_change",
                "objects_remove", "layer_add", "layers_change", "layer_remove", "problems_list", "route_find");
        assertThat(definition.tool(MapAgent.LAYER_ADD).orElseThrow().intent()).isEqualTo(ToolIntent.CHANGE);
        assertThat(definition.tool(MapAgent.LAYERS_CHANGE).orElseThrow().intent()).isEqualTo(ToolIntent.CHANGE);
        assertThat(definition.tool(MapAgent.LAYER_REMOVE).orElseThrow().intent()).isEqualTo(ToolIntent.DELETE);
        assertThat(definition.tool(MapAgent.CELLS_PAINT).orElseThrow().intent()).isEqualTo(ToolIntent.CHANGE);
        assertThat(definition.tool(MapAgent.CELLS_ERASE).orElseThrow().intent()).isEqualTo(ToolIntent.DELETE);
        assertThat(definition.tool(MapAgent.OBJECTS_ADD).orElseThrow().intent()).isEqualTo(ToolIntent.ADD);
        assertThat(definition.tool(MapAgent.CELLS_READ).orElseThrow().intent()).isEqualTo(ToolIntent.READ);
        assertThat(definition.resources()).extracting(resource -> resource.ref().id()).containsExactly(
                "core.map.map_tmx");
        assertThat(definition.prompts()).extracting(prompt -> prompt.ref().id()).containsExactly("core.map.check_map");
    }

    @Test
    @DisplayName("lists maps by name, filtered by a text ignoring case, within the limit")
    void listsMaps() {
        final ToolRunResult<MapList> all = MAPS.tool(MapAgent.MAPS_LIST)
                .documents(MapFixtures.wilds(), MapFixtures.village()).call(new ListMaps("", 10));
        final ToolRunResult<MapList> some = MAPS.tool(MapAgent.MAPS_LIST)
                .documents(MapFixtures.wilds(), MapFixtures.village()).call(new ListMaps("LL", 10));
        final ToolRunResult<MapList> limited = MAPS.tool(MapAgent.MAPS_LIST)
                .documents(MapFixtures.wilds(), MapFixtures.village()).call(new ListMaps("", 1));

        assertThat(all.requireOutput().maps()).extracting(MapList.Listed::name).containsExactly("Village", "Wilds");
        assertThat(all.requireOutput().more()).isFalse();
        assertThat(some.requireOutput().maps()).extracting(MapList.Listed::map).containsExactly(MapFixtures.VILLAGE);
        assertThat(limited.requireOutput().maps()).hasSize(1);
        assertThat(limited.requireOutput().more()).isTrue();
        assertThat(all.edits()).isEmpty();
    }

    @Test
    @DisplayName("reads a map's layers with their groups and locks, its tilesets' gids and its size")
    void readsTheHead() {
        final MapInfo info = MAPS.tool(MapAgent.MAP_READ).documents(MapFixtures.village())
                .call(new ReadMap(MapFixtures.VILLAGE)).requireOutput();

        assertThat(info.name()).isEqualTo("Village");
        assertThat(info.width()).isEqualTo(MapFixtures.WIDTH);
        assertThat(info.infinite()).isFalse();
        assertThat(info.layers()).extracting(LayerInfo::id)
                .containsExactly("terrain", "ground", "decoration", "objects", "locked", "walk");
        assertThat(info.layers().get(1).group()).contains("terrain");
        assertThat(info.layers().get(0).group()).isEmpty();
        assertThat(info.layers()).filteredOn(LayerInfo::locked).extracting(LayerInfo::id).containsExactly("locked");
        assertThat(info.layers().get(5)).isEqualTo(new LayerInfo("walk", "Walk", LayerKind.DATA, Optional.empty(),
                true, false, 2, 2));
        assertThat(info.tilesets()).containsExactly(new TilesetInfo("terrain.tsx", 1, MapFixtures.TILES));
    }

    @Test
    @DisplayName("a map the caller may not read fails like one that does not exist, and changes nothing")
    void hidesMissingMaps() {
        final ToolRunResult<MapInfo> result = MAPS.tool(MapAgent.MAP_READ).documents(MapFixtures.village())
                .call(new ReadMap(MapFixtures.WILDS));

        assertThat(result.failure()).isEqualTo("There is no map " + MapFixtures.WILDS
                + " you may read; maps_list lists the maps");
        assertThat(result.edits()).isEmpty();
    }

    @Test
    @DisplayName("reads the cells of a region row by row, across chunk borders")
    void readsCells() {
        final CellsRead read = MAPS.tool(MapAgent.CELLS_READ).documents(MapFixtures.village())
                .call(new ReadCells(MapFixtures.VILLAGE, "ground", 30, 2, 4, 3)).requireOutput();

        assertThat(read.rows()).containsExactly(List.of(1L, 1L, 1L, 1L), List.of(1L, 1L, 1L, 1L),
                List.of(0L, 0L, 0L, 0L));
        assertThat(read.filled()).isEqualTo(8);
        assertThat(read.x()).isEqualTo(30);
    }

    @Test
    @DisplayName("an infinite map reads at negative coordinates and far from the origin")
    void readsAnywhere() {
        final CellsRead near = MAPS.tool(MapAgent.CELLS_READ).documents(MapFixtures.wilds())
                .call(new ReadCells(MapFixtures.WILDS, "decoration", -1, -1, 2, 2)).requireOutput();
        final CellsRead far = MAPS.tool(MapAgent.CELLS_READ).documents(MapFixtures.wilds())
                .call(new ReadCells(MapFixtures.WILDS, "decoration", 100_000, -100_000, 1, 1)).requireOutput();

        assertThat(near.rows()).containsExactly(List.of(3L, 0L), List.of(0L, 4L));
        assertThat(far.rows()).containsExactly(List.of(5L));
    }

    @Test
    @DisplayName("a region over 4096 cells, an object layer and a missing layer are refused with what to do instead")
    void refusesUnreadableRegions() {
        assertThat(MAPS.tool(MapAgent.CELLS_READ).documents(MapFixtures.village())
                .call(new ReadCells(MapFixtures.VILLAGE, "ground", 0, 0, 65, 64)).failure())
                .startsWith("A region holds at most 4096 cells; 65 by 64 is 4160");
        assertThat(MAPS.tool(MapAgent.CELLS_READ).documents(MapFixtures.village())
                .call(new ReadCells(MapFixtures.VILLAGE, "objects", 0, 0, 1, 1)).failure())
                .isEqualTo("The layer objects (\"Objects\") is an object layer; this tool works on tile or data "
                        + "layers");
        assertThat(MAPS.tool(MapAgent.CELLS_READ).documents(MapFixtures.village())
                .call(new ReadCells(MapFixtures.VILLAGE, "roof", 0, 0, 1, 1)).failure())
                .isEqualTo("The map has no layer roof; map_read lists its layers");
        assertThat(MAPS.tool(MapAgent.CELLS_READ).documents(MapFixtures.village())
                .call(new ReadCells(MapFixtures.VILLAGE, "ground", 0, 0, 257, 1)).failure())
                .startsWith("The input does not fit the tool's schema");
    }

    @Test
    @DisplayName("reads objects in their order with a fingerprint, by region and by name or class")
    void readsObjects() {
        final ObjectsRead all = MAPS.tool(MapAgent.OBJECTS_READ).documents(MapFixtures.village())
                .call(new ReadObjects(MapFixtures.VILLAGE, Optional.empty(), Optional.empty(), Optional.empty(), 10))
                .requireOutput();
        final ObjectsRead inArea = MAPS.tool(MapAgent.OBJECTS_READ).documents(MapFixtures.village())
                .call(new ReadObjects(MapFixtures.VILLAGE, Optional.of("objects"), Optional.of(new Area(8, 4, 4, 4)),
                        Optional.empty(), 10)).requireOutput();
        final ObjectsRead byClass = MAPS.tool(MapAgent.OBJECTS_READ).documents(MapFixtures.village())
                .call(new ReadObjects(MapFixtures.VILLAGE, Optional.empty(), Optional.empty(), Optional.of("PLANT"),
                        10)).requireOutput();
        final ObjectsRead limited = MAPS.tool(MapAgent.OBJECTS_READ).documents(MapFixtures.village())
                .call(new ReadObjects(MapFixtures.VILLAGE, Optional.empty(), Optional.empty(), Optional.empty(), 1))
                .requireOutput();

        assertThat(all.objects()).extracting(ObjectView::name).containsExactly("Bush", "House");
        final ObjectView bush = all.objects().getFirst();
        assertThat(bush.id()).isEqualTo(MapFixtures.BUSH);
        assertThat(bush.column()).isEqualTo(2);
        assertThat(bush.gid()).isEqualTo(5);
        assertThat(bush.seen()).hasSize(16).isEqualTo(ObjectViews.fingerprint(MapFixtures.village().content()
                .objectsOf("objects").orElseThrow().find(MapFixtures.BUSH).orElseThrow()));
        assertThat(bush.properties()).containsExactly(new PropertyView("height", "int", "2"));
        assertThat(inArea.objects()).extracting(ObjectView::name).containsExactly("House");
        assertThat(byClass.objects()).extracting(ObjectView::name).containsExactly("Bush");
        assertThat(limited.objects()).hasSize(1);
        assertThat(limited.more()).isTrue();
    }
}
