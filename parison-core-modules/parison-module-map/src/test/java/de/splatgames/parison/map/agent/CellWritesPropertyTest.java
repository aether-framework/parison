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
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.module.api.tool.edit.Edit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Seeded model test of the cell tools: an agent reads the decoration, a person may paint some cells before the agent
 * writes, and the agent paints or erases cells it read.
 *
 * <p>Invariants, for every call: a call with a cell that changed since it was read fails and proposes nothing; any
 * other call proposes exactly one edit per cell that changes, each naming the stored value as its base, all of one
 * layer; the host stores it whole, and afterwards the decoration is the model (what was stored, with the call's
 * cells), while every other layer and the objects are untouched.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CellWritesPropertyTest {

    /**
     * The module under test.
     */
    private static final ModuleTester MAPS = ModuleTester.of(MapModule.class);

    /**
     * The side of the square of cells the test works in.
     */
    private static final int SIDE = 20;

    /**
     * The calls per seed.
     */
    private static final int CALLS = 60;

    /**
     * Returns the seeds to run: three in the gate, every one with {@code -Dparison.seeds=all}.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        final long[] all = {11, 23, 47, 101, 211, 307, 401, 503, 601, 701, 809, 907};
        final String run = System.getProperty("parison.seeds", "");
        return switch (run) {
            case "", "gate" -> LongStream.of(all).limit(3);
            case "all" -> LongStream.of(all);
            default -> throw new IllegalStateException("parison.seeds is \"" + run + "\"; it must be gate or all");
        };
    }

    @ParameterizedTest(name = "seed {0}")
    @DisplayName("every paint and erase keeps the invariants against a model of the layer")
    @MethodSource("seeds")
    void callsKeepTheInvariants(final long seed) {
        final Random random = new Random(seed);
        for (int call = 0; call < CALLS; call++) {
            final ProjectDocument<TileMap> read = state(random);
            TileMap stored = read.content();
            final int strokes = random.nextInt(4) == 0 ? 1 + random.nextInt(3) : 0;
            for (int stroke = 0; stroke < strokes; stroke++) {
                stored = MapFixtures.painted(stored, "decoration", random.nextInt(SIDE), random.nextInt(SIDE),
                        random.nextInt(MapFixtures.TILES + 1));
            }
            final Map<Long, long[]> cells = new LinkedHashMap<>();
            final boolean erase = random.nextBoolean();
            final int count = 1 + random.nextInt(30);
            for (int index = 0; index < count; index++) {
                final int x = random.nextInt(SIDE);
                final int y = random.nextInt(SIDE);
                final long was = Integer.toUnsignedLong(grid(read.content()).get(x, y));
                cells.putIfAbsent(key(x, y), new long[] {x, y, was, erase ? 0 : 1 + random.nextInt(MapFixtures.TILES)});
            }
            check(seed + "/" + call, MapFixtures.with(read, stored), cells, erase);
        }
    }

    /**
     * Runs one call and checks the invariants.
     *
     * @param label  names the call in a failure
     * @param stored the map as stored when the call runs
     * @param cells  the cells: x, y, the value read, the value to write
     * @param erase  whether the call erases
     */
    private static void check(@NotNull final String label,
                              @NotNull final ProjectDocument<TileMap> stored,
                              @NotNull final Map<Long, long[]> cells,
                              final boolean erase) {
        final ToolRunResult<CellsWritten> result;
        if (erase) {
            final List<EraseCells.Erase> erases = new ArrayList<>();
            cells.values().forEach(cell -> erases.add(new EraseCells.Erase((int) cell[0], (int) cell[1], cell[2])));
            result = MAPS.tool(MapAgent.CELLS_ERASE).documents(stored)
                    .call(new EraseCells(MapFixtures.VILLAGE, "decoration", erases));
        } else {
            final List<PaintCells.Paint> paints = new ArrayList<>();
            cells.values().forEach(cell -> paints.add(new PaintCells.Paint((int) cell[0], (int) cell[1], cell[2],
                    cell[3])));
            result = MAPS.tool(MapAgent.CELLS_PAINT).documents(stored)
                    .call(new PaintCells(MapFixtures.VILLAGE, "decoration", paints));
        }
        final Grid before = grid(stored.content());
        final boolean stale = cells.values().stream()
                .anyMatch(cell -> Integer.toUnsignedLong(before.get((int) cell[0], (int) cell[1])) != cell[2]);
        if (stale) {
            assertThat(result.failure()).as(label).startsWith("Cells changed since they were read");
            assertThat(result.edits()).as(label).isEmpty();
            return;
        }
        final Map<Long, Long> model = new HashMap<>();
        int changes = 0;
        for (final long[] cell : cells.values()) {
            if (cell[2] != cell[3]) {
                changes++;
            }
            model.put(key((int) cell[0], (int) cell[1]), cell[3]);
        }
        assertThat(result.requireOutput()).as(label).isEqualTo(new CellsWritten(changes, cells.size() - changes));
        assertThat(result.edits()).as(label).hasSize(changes).allSatisfy(edit -> {
            final Edit.CellEdit cell = (Edit.CellEdit) edit;
            assertThat(cell.layer()).isEqualTo("decoration");
            assertThat(cell.part()).isEqualTo("tiles");
            assertThat(cell.base()).isEqualTo(Integer.toUnsignedLong(before.get(cell.x(), cell.y())));
        });
        final TileMap after = result.applied().assertStored().document(MapApi.MAP,
                DocumentRef.of(MapFixtures.VILLAGE));
        final Grid painted = grid(after);
        for (int y = 0; y < SIDE; y++) {
            for (int x = 0; x < SIDE; x++) {
                final long expected = model.getOrDefault(key(x, y), Integer.toUnsignedLong(before.get(x, y)));
                assertThat(Integer.toUnsignedLong(painted.get(x, y))).as(label + " at " + x + "," + y)
                        .isEqualTo(expected);
            }
        }
        assertThat(after.tilesOf("ground")).as(label).isEqualTo(stored.content().tilesOf("ground"));
        assertThat(after.objects()).as(label).isEqualTo(stored.content().objects());
        assertThat(after.data()).as(label).isEqualTo(stored.content().data());
    }

    /**
     * Returns a village with random decoration in the test's square.
     *
     * @param random the random source
     * @return the village
     */
    @NotNull
    private static ProjectDocument<TileMap> state(@NotNull final Random random) {
        TileMap map = MapFixtures.village().content();
        final int cells = random.nextInt(40);
        for (int index = 0; index < cells; index++) {
            map = MapFixtures.painted(map, "decoration", random.nextInt(SIDE), random.nextInt(SIDE),
                    1 + random.nextInt(MapFixtures.TILES));
        }
        return MapFixtures.with(MapFixtures.village(), map);
    }

    /**
     * Returns the decoration of a map.
     *
     * @param map the map
     * @return its decoration grid
     */
    @NotNull
    private static Grid grid(@NotNull final TileMap map) {
        return map.tilesOf("decoration").orElseThrow();
    }

    /**
     * Packs a cell's coordinates.
     *
     * @param x the column
     * @param y the row
     * @return the key
     */
    private static long key(final int x, final int y) {
        return ((long) x << 32) | (y & 0xFFFF_FFFFL);
    }
}
