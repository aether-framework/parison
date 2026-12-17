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
import de.splatgames.parison.map.api.agent.CellWriting.PaintCells;
import de.splatgames.parison.map.api.agent.MapAgent;
import de.splatgames.parison.map.api.agent.MapReading.CellsRead;
import de.splatgames.parison.map.api.agent.MapReading.ObjectView;
import de.splatgames.parison.map.api.agent.MapReading.ReadCells;
import de.splatgames.parison.map.api.agent.MapReading.ReadObjects;
import de.splatgames.parison.map.api.agent.ObjectWriting.ChangeObjects;
import de.splatgames.parison.map.api.agent.ObjectWriting.ObjectsChanged;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.module.api.tool.ToolCaller;
import de.splatgames.parison.module.api.tool.edit.Edit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * An agent paints the decoration layer while a person edits objects: the agent's strokes touch only the cells it
 * read, a person's work on other layers never stops it, a cell the person painted meanwhile is never painted over
 * unseen, and the person's object is changed only from what the agent last read of it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DecorationScenarioTest {

    /**
     * The module under test.
     */
    private static final ModuleTester MAPS = ModuleTester.of(MapModule.class);

    /**
     * Who calls: Mira's agent.
     */
    private static final ToolCaller GARDENER = new ToolCaller("Mira", "Gärtner");

    @Test
    @DisplayName("the agent paints flowers along the path while Mira moves houses, and never over her strokes")
    void paintsBesideAPerson() {
        final ProjectDocument<TileMap> start = MapFixtures.village();
        final CellsRead read = MAPS.tool(MapAgent.CELLS_READ).caller(GARDENER).documents(start)
                .call(new ReadCells(MapFixtures.VILLAGE, "decoration", 0, 9, 20, 1)).requireOutput();
        final List<PaintCells.Paint> flowers = new ArrayList<>();
        for (int x = 0; x < 20; x++) {
            final long was = read.rows().getFirst().get(x);
            if (was == 0) {
                flowers.add(new PaintCells.Paint(x, 9, was, 20 + x % 3));
            }
        }

        final MapObject house = start.content().objectsOf("objects").orElseThrow().find(MapFixtures.HOUSE)
                .orElseThrow();
        final ProjectDocument<TileMap> afterMira = MapFixtures.with(start, MapFixtures.placed(start.content(),
                "objects", MapFixtures.HOUSE, moved(house, 320, 96)));
        final ToolRunResult<CellsWritten> painted = MAPS.tool(MapAgent.CELLS_PAINT).caller(GARDENER)
                .documents(afterMira).call(new PaintCells(MapFixtures.VILLAGE, "decoration", flowers));

        assertThat(painted.requireOutput()).isEqualTo(new CellsWritten(19, 0));
        assertThat(painted.edits()).allSatisfy(edit -> assertThat(edit).isInstanceOfSatisfying(Edit.CellEdit.class,
                cell -> assertThat(cell.layer()).isEqualTo("decoration")));
        final TileMap after = painted.applied().assertStored().document(MapApi.MAP,
                DocumentRef.of(MapFixtures.VILLAGE));
        assertThat(after.objectsOf("objects").orElseThrow().find(MapFixtures.HOUSE).orElseThrow().x())
                .isEqualTo(320.0);
        assertThat(after.tilesOf("decoration").orElseThrow().get(5, 9)).isEqualTo(7);
        assertThat(after.tilesOf("decoration").orElseThrow().get(6, 9)).isEqualTo(20);

        final ProjectDocument<TileMap> miraPainted = MapFixtures.with(start, MapFixtures.painted(after, "decoration",
                3, 9, 40));
        final ToolRunResult<CellsWritten> over = MAPS.tool(MapAgent.CELLS_PAINT).caller(GARDENER)
                .documents(miraPainted).call(new PaintCells(MapFixtures.VILLAGE, "decoration", List.of(
                        new PaintCells.Paint(2, 9, 22, 1), new PaintCells.Paint(3, 9, 20, 1))));
        assertThat(over.failure()).contains("3,9 holds 40, not 20");
        assertThat(over.edits()).isEmpty();
    }

    @Test
    @DisplayName("moving Mira's bush works only from what the agent last read of it")
    void movesOnlyWhatItRead() {
        final ProjectDocument<TileMap> start = MapFixtures.village();
        final ObjectView seen = MAPS.tool(MapAgent.OBJECTS_READ).caller(GARDENER).documents(start)
                .call(new ReadObjects(MapFixtures.VILLAGE, Optional.of("objects"), Optional.empty(),
                        Optional.of("Bush"), 5)).requireOutput().objects().getFirst();
        final MapObject bush = start.content().objectsOf("objects").orElseThrow().find(MapFixtures.BUSH)
                .orElseThrow();
        final ProjectDocument<TileMap> renamed = MapFixtures.with(start, MapFixtures.placed(start.content(),
                "objects", MapFixtures.BUSH, new MapObject(bush.x(), bush.y(), bush.tmxId(), bush.order(), "Old bush",
                        bush.type(), bush.shape(), bush.width(), bush.height(), bush.rotation(), bush.gid(),
                        bush.visible(), bush.opacity(), bush.template(), bush.points(), bush.text(),
                        bush.properties(), bush.form())));

        final ToolRunResult<ObjectsChanged> stale = move(renamed, seen.seen());
        final String fresh = MAPS.tool(MapAgent.OBJECTS_READ).caller(GARDENER).documents(renamed)
                .call(new ReadObjects(MapFixtures.VILLAGE, Optional.of("objects"), Optional.empty(),
                        Optional.of("bush"), 5)).requireOutput().objects().getFirst().seen();
        final ToolRunResult<ObjectsChanged> again = move(renamed, fresh);

        assertThat(stale.failure()).startsWith("Objects changed since they were read");
        assertThat(again.edits()).singleElement().isInstanceOfSatisfying(Edit.ObjectEdit.class,
                edit -> assertThat(edit.action()).isEqualTo(Edit.ObjectAction.MOVE));
        final MapObject moved = again.applied().assertStored().document(MapApi.MAP,
                DocumentRef.of(MapFixtures.VILLAGE)).objectsOf("objects").orElseThrow().find(MapFixtures.BUSH)
                .orElseThrow();
        assertThat(moved.name()).isEqualTo("Old bush");
        assertThat(moved.x()).isEqualTo(64.0);
    }

    /**
     * Moves the bush.
     *
     * @param map  the map as stored
     * @param seen the fingerprint the agent read
     * @return the result
     */
    @NotNull
    private static ToolRunResult<ObjectsChanged> move(@NotNull final ProjectDocument<TileMap> map,
                                                      @NotNull final String seen) {
        return MAPS.tool(MapAgent.OBJECTS_CHANGE).caller(GARDENER).documents(map).call(new ChangeObjects(
                MapFixtures.VILLAGE, List.of(new ChangeObjects.Change("objects", MapFixtures.BUSH, seen,
                        Optional.empty(), Optional.empty(), Optional.of(64.0), Optional.empty(), Optional.empty(),
                        Optional.empty(), Optional.empty(), Optional.empty(), List.of()))));
    }

    /**
     * Returns an object at another position.
     *
     * @param object the object
     * @param x      the horizontal position
     * @param y      the vertical position
     * @return the moved copy
     */
    @NotNull
    private static MapObject moved(@NotNull final MapObject object, final double x, final double y) {
        return new MapObject(x, y, object.tmxId(), object.order(), object.name(), object.type(), object.shape(),
                object.width(), object.height(), object.rotation(), object.gid(), object.visible(), object.opacity(),
                object.template(), object.points(), object.text(), object.properties(), object.form());
    }
}
