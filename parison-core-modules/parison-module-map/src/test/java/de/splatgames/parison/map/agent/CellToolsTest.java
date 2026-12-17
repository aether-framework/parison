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
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.agent.CellWriting.CellsWritten;
import de.splatgames.parison.map.api.agent.CellWriting.EraseCells;
import de.splatgames.parison.map.api.agent.CellWriting.PaintCells;
import de.splatgames.parison.map.api.agent.MapAgent;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.module.api.tool.edit.Edit;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the cell tools case by case: what they write, and every way a call is refused whole.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CellToolsTest {

    /**
     * The module under test.
     */
    private static final ModuleTester MAPS = ModuleTester.of(MapModule.class);

    /**
     * The village's reference.
     */
    private static final DocumentRef VILLAGE = DocumentRef.of(MapFixtures.VILLAGE);

    @Test
    @DisplayName("paints empty cells, each edit naming what the cell held, and the host stores exactly them")
    void paints() {
        final ToolRunResult<CellsWritten> result = paint("decoration", List.of(
                new PaintCells.Paint(1, 9, 0, 11), new PaintCells.Paint(2, 9, 0, 12),
                new PaintCells.Paint(5, 9, 7, 7)));

        assertThat(result.requireOutput()).isEqualTo(new CellsWritten(2, 1));
        assertThat(result.edits()).containsExactly(
                new Edit.CellEdit(VILLAGE, "tiles", "decoration", 1, 9, 0, 11),
                new Edit.CellEdit(VILLAGE, "tiles", "decoration", 2, 9, 0, 12));
        final TileMap after = result.applied().assertStored().document(MapApi.MAP, VILLAGE);
        assertThat(after.tilesOf("decoration").orElseThrow().get(1, 9)).isEqualTo(11);
        assertThat(after.tilesOf("decoration").orElseThrow().get(2, 9)).isEqualTo(12);
        assertThat(after.tilesOf("decoration").orElseThrow().get(5, 9)).isEqualTo(7);
        assertThat(after.tilesOf("ground")).isEqualTo(MapFixtures.village().content().tilesOf("ground"));
    }

    @Test
    @DisplayName("a cell changed since it was read refuses the whole call, naming the cell, and nothing is stored")
    void refusesStaleCells() {
        final ToolRunResult<CellsWritten> result = paint("decoration", List.of(
                new PaintCells.Paint(1, 9, 0, 11), new PaintCells.Paint(5, 9, 0, 12)));

        assertThat(result.failure()).isEqualTo("Cells changed since they were read, so nothing was written: 5,9 holds "
                + "7, not 0. Read them again with cells_read and decide anew");
        assertThat(result.edits()).isEmpty();
    }

    @Test
    @DisplayName("a refusal names at most ten changed cells")
    void namesTenCells() {
        final List<PaintCells.Paint> cells = new ArrayList<>();
        for (int x = 0; x < 12; x++) {
            cells.add(new PaintCells.Paint(x, 0, 0, 3));
        }

        assertThat(paint("ground", cells).failure()).contains("9,0 holds 1, not 0; more. Read them again");
    }

    @Test
    @DisplayName("refuses values that show no tile, cells outside a finite map, locked layers and repeated cells")
    void refusesWhatTheRulesRefuse() {
        assertThat(paint("decoration", List.of(new PaintCells.Paint(0, 0, 0, MapFixtures.TILES + 1))).failure())
                .startsWith("The value 65 shows no tile of the map's tilesets");
        assertThat(paint("decoration", List.of(new PaintCells.Paint(0, 0, 0, 0x1000_0001L))).failure())
                .startsWith("The value 268435457 shows no tile");
        assertThat(paint("decoration", List.of(new PaintCells.Paint(0, 0, 0, 0x8000_0001L))).failure()).isNull();
        assertThat(paint("decoration", List.of(new PaintCells.Paint(MapFixtures.WIDTH, 0, 0, 1))).failure())
                .isEqualTo("The cell 64,0 lies outside the layer, whose cells run from 0,0 to 63,47");
        assertThat(paint("locked", List.of(new PaintCells.Paint(0, 0, 0, 1))).failure())
                .isEqualTo("The layer locked (\"Sketch\") is locked; a person unlocks it in the map before anyone "
                        + "may change it");
        assertThat(paint("decoration", List.of(new PaintCells.Paint(0, 0, 0, 1), new PaintCells.Paint(0, 0, 0, 2)))
                .failure()).isEqualTo("The cell 0,0 is named twice; name each cell once");
        assertThat(paint("decoration", List.of()).failure()).isEqualTo("The call names no cells");
        assertThat(paint("objects", List.of(new PaintCells.Paint(0, 0, 0, 1))).failure())
                .startsWith("The layer objects (\"Objects\") is an object layer");
    }

    @Test
    @DisplayName("a data layer takes values of its bits on its finer cells")
    void paintsData() {
        assertThat(paint("walk", List.of(new PaintCells.Paint(127, 95, 0, 3))).requireOutput())
                .isEqualTo(new CellsWritten(1, 0));
        assertThat(paint("walk", List.of(new PaintCells.Paint(0, 0, 0, 4))).failure())
                .isEqualTo("The data layer walk holds values of 2 bits, up to 3; 4 does not fit");
        assertThat(paint("walk", List.of(new PaintCells.Paint(128, 0, 0, 1))).failure())
                .isEqualTo("The cell 128,0 lies outside the layer, whose cells run from 0,0 to 127,95");
    }

    @Test
    @DisplayName("erases cells it read, and refuses a stale one")
    void erases() {
        final ToolRunResult<CellsWritten> erased = MAPS.tool(MapAgent.CELLS_ERASE).documents(MapFixtures.village())
                .call(new EraseCells(MapFixtures.VILLAGE, "decoration", List.of(new EraseCells.Erase(5, 9, 7),
                        new EraseCells.Erase(6, 9, 0))));
        final ToolRunResult<CellsWritten> stale = MAPS.tool(MapAgent.CELLS_ERASE).documents(MapFixtures.village())
                .call(new EraseCells(MapFixtures.VILLAGE, "decoration", List.of(new EraseCells.Erase(5, 9, 8))));

        assertThat(erased.requireOutput()).isEqualTo(new CellsWritten(1, 1));
        assertThat(erased.edits()).containsExactly(new Edit.CellEdit(VILLAGE, "tiles", "decoration", 5, 9, 7, 0));
        assertThat(erased.applied().assertStored().document(MapApi.MAP, VILLAGE).tilesOf("decoration")
                .orElseThrow().isEmpty()).isTrue();
        assertThat(stale.failure()).contains("5,9 holds 7, not 8");
    }

    @Test
    @DisplayName("4096 cells go as edits of one layer, which travel as one live operation; 4097 are refused")
    void staysWithinOneOperation() {
        final List<PaintCells.Paint> cells = new ArrayList<>();
        for (int y = 0; y < 64; y++) {
            for (int x = 1000; x < 1064; x++) {
                cells.add(new PaintCells.Paint(x, y, 0, 9));
            }
        }
        final ToolRunResult<CellsWritten> result = MAPS.tool(MapAgent.CELLS_PAINT).documents(MapFixtures.wilds())
                .call(new PaintCells(MapFixtures.WILDS, "decoration", cells));
        final List<PaintCells.Paint> tooMany = new ArrayList<>(cells);
        tooMany.add(new PaintCells.Paint(-50, -50, 0, 9));

        assertThat(result.requireOutput().written()).isEqualTo(4096);
        assertThat(result.edits()).hasSize(4096).allSatisfy(edit -> assertThat(edit)
                .isInstanceOfSatisfying(Edit.CellEdit.class, cell -> assertThat(cell.layer() + "/" + cell.part())
                        .isEqualTo("decoration/tiles")));
        result.applied().assertStored();
        assertThat(MAPS.tool(MapAgent.CELLS_PAINT).documents(MapFixtures.wilds())
                .call(new PaintCells(MapFixtures.WILDS, "decoration", tooMany)).failure())
                .startsWith("The input does not fit the tool's schema");
    }

    /**
     * Paints cells of the village.
     *
     * @param layer the layer
     * @param cells the cells
     * @return the result
     */
    @NotNull
    private static ToolRunResult<CellsWritten> paint(@NotNull final String layer,
                                                     @NotNull final List<PaintCells.Paint> cells) {
        return MAPS.tool(MapAgent.CELLS_PAINT).documents(MapFixtures.village())
                .call(new PaintCells(MapFixtures.VILLAGE, layer, cells));
    }
}
