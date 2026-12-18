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

/**
 * Tests of the painting tools without a browser: stamps turned and flipped as Tiled does, random mode, fills, shapes,
 * lines and neighbors on every orientation, selections, and the gestures of the session with and without a drag.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { patience } from "@parison/module-sdk/testing";

import { FLIP_DIAGONAL, FLIP_HORIZONTAL, FLIP_VERTICAL } from "../render/layers/tiles.ts";
import { MapGeometry } from "../render/orientation.ts";
import type { Cell } from "../render/geometry.ts";
import type { GridShape } from "../render/orientation.ts";
import { restorePlan } from "./restore.ts";
import { EditSession } from "./session.ts";
import type { Preview, SessionHost, StrokeKind } from "./session.ts";
import type { Brush, EditLayer, PlannedCell } from "./plan.ts";
import { placeStamp, Plan, planBucket, planShape } from "./plan.ts";
import { withLayerLocked } from "./headEdits.ts";
import { CellSelection, selectionMode } from "./selection.ts";
import { bresenham, chunkOrder, circleOutline, contiguousArea, ellipseCells, lineCells, Neighbors } from "./shapes.ts";
import { flipCell, flipStamp, randomCell, ROTATE_120, sheetStamp, singleStamp, staggerOf, turnHexCell, turnSquareCell, turnStamp } from "./stamp.ts";
import type { Stamp } from "./stamp.ts";

/**
 * Makes a layer over a map of cells.
 *
 * @param shape - the grid
 * @param cells - the values by `x,y`; others are 0
 * @param unloaded - cells whose chunk is not loaded
 * @returns the layer and its cells
 */
function layerOf(shape: Partial<GridShape> = {}, cells = new Map<string, number>(), unloaded = new Set<string>()): EditLayer & { readonly cells: Map<string, number> } {
  const grid: GridShape = { width: 20, height: 20, tileWidth: 16, tileHeight: 16, ...shape };
  const geometry = new MapGeometry(grid);
  return {
    cells,
    geometry,
    neighbors: new Neighbors(geometry),
    read: (x, y) => (unloaded.has(`${String(x)},${String(y)}`) ? null : (cells.get(`${String(x)},${String(y)}`) ?? 0)),
    inside: (x, y) => grid.infinite === true || (x >= 0 && y >= 0 && x < grid.width && y < grid.height),
    forEachLoaded: (visit) => {
      for (const [key, value] of cells) {
        const [x = 0, y = 0] = key.split(",").map(Number);
        visit(x, y, value);
      }
    },
  };
}

/**
 * Makes a brush.
 *
 * @param stamp - the stamp
 * @param random - whether random mode is on
 * @returns the brush
 */
function brushOf(stamp: Stamp, random = false): Brush {
  return { stamp, random, probability: () => 1, random01: () => 0 };
}

describe("stamps", () => {
  test("a block dragged in the sheet becomes a stamp, whichever corner it started at", () => {
    const stamp = sheetStamp(1, 4, 6, 1);
    assert.equal(stamp.width, 2);
    assert.equal(stamp.height, 2);
    assert.deepEqual([...stamp.cells], [2, 3, 6, 7]);
  });

  test("four quarter turns bring every look of a square cell back, and a turn of a plain tile is Tiled's", () => {
    for (const flags of [0, FLIP_HORIZONTAL, FLIP_VERTICAL, FLIP_DIAGONAL, FLIP_HORIZONTAL | FLIP_DIAGONAL]) {
      let gid = (5 | flags) >>> 0;
      for (let turn = 0; turn < 4; turn++) {
        gid = turnSquareCell(gid, true);
      }
      assert.equal(gid, (5 | flags) >>> 0);
      assert.equal(turnSquareCell(turnSquareCell(gid, true), false), gid);
    }
    // Tiled turns a plain tile to the right as diagonal and horizontal: (x, y) maps to (-y, x).
    assert.equal(turnSquareCell(5, true), (5 | FLIP_DIAGONAL | FLIP_HORIZONTAL) >>> 0);
    assert.equal(turnSquareCell(5, false), (5 | FLIP_DIAGONAL | FLIP_VERTICAL) >>> 0);
  });

  test("a turned stamp swaps its sides and moves its cells", () => {
    const stamp: Stamp = { width: 2, height: 1, cells: Uint32Array.of(1, 2) };
    const turned = turnStamp(stamp, true, false);
    assert.equal(turned.width, 1);
    assert.equal(turned.height, 2);
    assert.equal((turned.cells[0] ?? 0) & 0xfff, 1);
    assert.equal((turned.cells[1] ?? 0) & 0xfff, 2);
  });

  test("flipping a stamp mirrors its layout and toggles the bit of every cell", () => {
    const flipped = flipStamp({ width: 2, height: 1, cells: Uint32Array.of(1, 2) }, true, false);
    assert.deepEqual([...flipped.cells], [(2 | FLIP_HORIZONTAL) >>> 0, (1 | FLIP_HORIZONTAL) >>> 0]);
    assert.equal(flipCell(flipCell(7, false, false), false, false), 7);
  });

  test("on hexagonal maps a cell turns by sixths with Tiled's 60 and 120 degree bits, and six turns are a circle", () => {
    assert.equal(turnHexCell(3, true), (3 | FLIP_DIAGONAL) >>> 0);
    assert.equal(turnHexCell(turnHexCell(3, true), true), (3 | ROTATE_120) >>> 0);
    assert.equal(turnHexCell(turnHexCell(turnHexCell(3, true), true), true), (3 | FLIP_HORIZONTAL | FLIP_VERTICAL) >>> 0);
    let gid = (3 | FLIP_HORIZONTAL) >>> 0;
    for (let turn = 0; turn < 6; turn++) {
      gid = turnHexCell(gid, true);
    }
    assert.equal(gid, (3 | FLIP_HORIZONTAL) >>> 0);
    assert.equal(flipCell(flipCell(turnHexCell(3, true), true, true), true, true), turnHexCell(3, true));
    // A mirror after a turn reverses it: mirrored, turned right equals turned left, mirrored.
    assert.equal(turnHexCell(flipCell(3, true, true), true), flipCell(turnHexCell(3, false), true, true));
  });

  test("random mode weighs the stamp's tiles by how often they are in it and their probability", () => {
    const stamp: Stamp = { width: 3, height: 1, cells: Uint32Array.of(1, 1, 2) };
    const probability = (gid: number): number => (gid === 2 ? 2 : 1);
    // Weights: 1 + 1 for tile 1, 2 for tile 2; [0, 0.5) picks 1, [0.5, 1) picks 2.
    assert.equal(randomCell(stamp, probability, 0.49), 1);
    assert.equal(randomCell(stamp, probability, 0.5), 2);
    assert.equal(randomCell(stamp, () => 0, 0.3), 0);
  });
});

describe("shapes and areas", () => {
  test("a line, an ellipse and a circle in cell coordinates", () => {
    assert.deepEqual(bresenham({ x: 0, y: 0 }, { x: 3, y: 1 }), [{ x: 0, y: 0 }, { x: 1, y: 0 }, { x: 2, y: 1 }, { x: 3, y: 1 }]);
    assert.equal(ellipseCells({ x: 0, y: 0 }, { x: 4, y: 4 }).length, 21);
    const circle = circleOutline({ x: 10, y: 10 }, { x: 13, y: 10 });
    assert.ok(circle.some((cell) => cell.x === 13 && cell.y === 10));
    assert.ok(!circle.some((cell) => cell.x === 10 && cell.y === 10));
  });

  test("neighbors are across a cell's sides: four on square and staggered grids, six on hexagons", () => {
    assert.equal(new Neighbors(new MapGeometry({ width: 9, height: 9, tileWidth: 16, tileHeight: 16 })).of(4, 4).length, 4);
    assert.equal(new Neighbors(new MapGeometry({ width: 9, height: 9, tileWidth: 32, tileHeight: 16, orientation: "isometric" })).of(4, 4).length, 4);
    const staggered = new Neighbors(new MapGeometry({ width: 9, height: 9, tileWidth: 32, tileHeight: 16, orientation: "staggered" }));
    for (const [x, y] of [[4, 4], [4, 5], [5, 4], [5, 5]] as const) {
      assert.equal(staggered.of(x, y).length, 4);
    }
    const hex = new Neighbors(new MapGeometry({ width: 9, height: 9, tileWidth: 28, tileHeight: 32, orientation: "hexagonal", hexSideLength: 16 }));
    for (const [x, y] of [[4, 4], [4, 5], [5, 4], [5, 5]] as const) {
      assert.equal(hex.of(x, y).length, 6);
    }
  });

  test("a line on a hexagonal map runs through touching cells", () => {
    const geometry = new MapGeometry({ width: 20, height: 20, tileWidth: 28, tileHeight: 32, orientation: "hexagonal", hexSideLength: 16 });
    const neighbors = new Neighbors(geometry);
    const cells = lineCells(geometry, { x: 2, y: 2 }, { x: 9, y: 7 });
    assert.deepEqual(cells[0], { x: 2, y: 2 });
    assert.deepEqual(cells.at(-1), { x: 9, y: 7 });
    for (let index = 1; index < cells.length; index++) {
      const previous = cells[index - 1] as Cell;
      const cell = cells[index] as Cell;
      assert.ok(neighbors.of(previous.x, previous.y).some(([dx, dy]) => previous.x + dx === cell.x && previous.y + dy === cell.y), `cell ${String(index)} touches the one before`);
    }
  });

  test("a fill stops at other tiles and at the map's edge, and refuses an area it cannot see whole or that is too large", () => {
    const cells = new Map<string, number>();
    for (let y = 0; y < 20; y++) {
      cells.set(`5,${String(y)}`, 9);
    }
    const layer = layerOf({}, cells);
    const area = contiguousArea({ x: 1, y: 1 }, layer.read, layer.neighbors, layer.inside);
    assert.ok("cells" in area);
    assert.equal(area.cells.length, 5 * 20);
    assert.deepEqual(contiguousArea({ x: 1, y: 1 }, layer.read, layer.neighbors, layer.inside, 50), { problem: "too-large" });
    const hidden = layerOf({}, cells, new Set(["0,19"]));
    assert.deepEqual(contiguousArea({ x: 1, y: 1 }, hidden.read, hidden.neighbors, hidden.inside), { problem: "not-loaded" });
  });

  test("a bucket fill of 50,000 cells stays quick", () => {
    const layer = layerOf({ width: 250, height: 200 });
    let fastest = Number.POSITIVE_INFINITY;
    for (let run = 0; run < 3; run++) {
      const started = performance.now();
      const outcome = planBucket({ layer, selection: CellSelection.EMPTY }, brushOf(singleStamp(3)), { x: 10, y: 10 });
      fastest = Math.min(fastest, performance.now() - started);
      assert.ok("cells" in outcome);
      assert.equal(outcome.cells.length, 50_000);
    }
    assert.ok(fastest < patience(1500), `took ${fastest.toFixed(0)} ms`);
  });

  test("a rectangle is laid with the stamp repeated from its corner, and stays inside the selection", () => {
    const layer = layerOf();
    const stamp: Stamp = { width: 2, height: 1, cells: Uint32Array.of(1, 2) };
    const outcome = planShape({ layer, selection: CellSelection.EMPTY }, brushOf(stamp), "rectangle", { x: 3, y: 0 }, { x: 0, y: 1 });
    assert.ok("cells" in outcome);
    assert.deepEqual(outcome.cells.slice(0, 4), [[0, 0, 1], [1, 0, 2], [2, 0, 1], [3, 0, 2]]);
    const selection = CellSelection.of([{ x: 0, y: 0 }]);
    const inside = planShape({ layer, selection }, brushOf(stamp), "rectangle", { x: 3, y: 0 }, { x: 0, y: 1 });
    assert.ok("cells" in inside);
    assert.deepEqual(inside.cells, [[0, 0, 1]]);
  });

  test("cells are sent chunk by chunk", () => {
    const sorted = chunkOrder<PlannedCell>([[40, 0, 1], [1, 40, 1], [2, 0, 1], [33, 0, 1]]);
    assert.deepEqual(sorted.map(([x, y]) => `${String(x)},${String(y)}`), ["2,0", "33,0", "40,0", "1,40"]);
  });
});

describe("locks in the head", () => {
  test("an unlock writes the lock as false, since the server's layer codec requires the field", () => {
    const head = { layers: [{ id: "g", layers: [{ id: "a", locked: true, name: "A" }] }] };
    assert.deepEqual(withLayerLocked(head, "a", false), { layers: [{ id: "g", layers: [{ id: "a", locked: false, name: "A" }] }] });
    assert.equal(withLayerLocked(head, "missing", false), head);
  });
});

describe("stamps on staggered and hexagonal maps", () => {
  test("a stamp taken from a staggered map lands on the parity it was taken at", () => {
    const layer = layerOf({ tileWidth: 32, tileHeight: 16, orientation: "staggered" });
    const plan = new Plan({ layer, selection: CellSelection.EMPTY });
    const stamp: Stamp = { width: 1, height: 2, cells: Uint32Array.of(1, 2), parity: 0 };
    placeStamp(plan, brushOf(stamp), { x: 5, y: 5 }, staggerOf(layer.geometry.shape));
    // Its middle under row 5 would start at row 5 (odd); taken at an even row, it starts at row 6.
    assert.deepEqual(plan.list().map(([x, y]) => `${String(x)},${String(y)}`), ["5,6", "5,7"]);
  });

  test("on a hexagonal map a turn moves the layout too: neighbors stay neighbors, and six turns are a circle", () => {
    const geometry = new MapGeometry({ width: 20, height: 20, tileWidth: 28, tileHeight: 32, orientation: "hexagonal", hexSideLength: 16 });
    const neighbors = new Neighbors(geometry);
    const stagger = staggerOf(geometry.shape);
    let stamp: Stamp = { width: 2, height: 1, cells: Uint32Array.of(1, 2), parity: 0 };
    for (let turn = 0; turn < 6; turn++) {
      stamp = turnStamp(stamp, true, true, stagger);
      const placed: [number, number][] = [];
      for (let y = 0; y < stamp.height; y++) {
        for (let x = 0; x < stamp.width; x++) {
          if ((stamp.cells[y * stamp.width + x] ?? 0) !== 0) {
            placed.push([x, y + (stamp.parity ?? 0)]);
          }
        }
      }
      const [a, b] = placed;
      assert.ok(a !== undefined && b !== undefined && neighbors.of(a[0], a[1]).some(([dx, dy]) => a[0] + dx === b[0] && a[1] + dy === b[1]), `turn ${String(turn + 1)}`);
    }
    assert.deepEqual([...stamp.cells].map((gid) => gid & 0xfff), [1, 2]);
  });

  test("a vertical flip of an even-height stamp on a staggered map swaps its parity, keeping its shape", () => {
    const stamp: Stamp = { width: 1, height: 2, cells: Uint32Array.of(1, 2), parity: 0 };
    assert.equal(flipStamp(stamp, false, false, { axis: "y", even: false }).parity, 1);
    assert.equal(flipStamp({ ...stamp, height: 3, cells: Uint32Array.of(1, 2, 3) }, false, false, { axis: "y", even: false }).parity, 0);
  });

  test("a block dragged over a sheet's short last row leaves the missing tiles as holes", () => {
    assert.deepEqual([...sheetStamp(1, 4, 4, 7, 6).cells], [5, 6, 0, 0]);
  });
});

describe("selections", () => {
  test("Shift adds, Shift and Ctrl intersect as in Tiled, and a copy keeps holes", () => {
    assert.equal(selectionMode({ shift: true, ctrl: true }), "intersect");
    const a = CellSelection.of([{ x: 0, y: 0 }, { x: 1, y: 0 }]);
    assert.equal(a.combine([{ x: 2, y: 0 }], "add").size, 3);
    assert.equal(a.combine([{ x: 1, y: 0 }], "subtract").size, 1);
    assert.equal(a.combine([{ x: 1, y: 0 }, { x: 5, y: 5 }], "intersect").size, 1);
    const stamp = CellSelection.of([{ x: 2, y: 2 }, { x: 4, y: 3 }]).copy((x) => x);
    assert.deepEqual(stamp, { width: 3, height: 2, cells: Uint32Array.of(2, 0, 0, 0, 0, 4) });
  });

  test("the keys choose the mode: none replaces, Shift adds, Alt takes away, Ctrl toggles, Shift with Alt intersects", () => {
    assert.equal(selectionMode({ shift: false, ctrl: false }), "replace");
    assert.equal(selectionMode({ shift: false, ctrl: false, alt: false }), "replace");
    assert.equal(selectionMode({ shift: true, ctrl: false }), "add");
    assert.equal(selectionMode({ shift: false, ctrl: false, alt: true }), "subtract");
    assert.equal(selectionMode({ shift: false, ctrl: true }), "toggle");
    assert.equal(selectionMode({ shift: true, ctrl: false, alt: true }), "intersect");
  });

  test("toggle flips each picked cell: selected ones leave, the others join", () => {
    const a = CellSelection.of([{ x: 0, y: 0 }, { x: 1, y: 0 }]);
    const flipped = a.combine([{ x: 1, y: 0 }, { x: 2, y: 0 }], "toggle");
    assert.deepEqual(flipped.cells().map(({ x, y }) => `${String(x)},${String(y)}`).sort(), ["0,0", "2,0"]);
    assert.equal(a.combine([{ x: 0, y: 0 }, { x: 1, y: 0 }], "toggle"), CellSelection.EMPTY);
  });
});

/** What a test session did. */
interface Record {
  /** The strokes written, each with its cells, final words and tag. */
  readonly strokes: { cells: PlannedCell[]; label: string | null; tag?: string | null }[];
  /** The refusals said. */
  readonly refusals: string[];
  /** The announcements. */
  readonly announced: string[];
  /** The last preview. */
  preview: Preview | null;
  /** The selection. */
  selection: CellSelection;
}

/**
 * Makes a session over a layer that records what it does.
 *
 * @param stamp - the brush's stamp
 * @param refusal - a refusal the layer answers with, or `null`
 * @param layer - the layer painted on
 * @returns the session and its record
 */
function sessionOf(
  stamp: Stamp = singleStamp(4),
  refusal: string | null = null,
  layer: EditLayer = layerOf(),
): { readonly session: EditSession; readonly record: Record } {
  const record: Record = { strokes: [], refusals: [], announced: [], preview: null, selection: CellSelection.EMPTY };
  const host: SessionHost = {
    layer: () => (refusal === null ? { layer, name: "Ground" } : { refusal }),
    brush: () => brushOf(stamp),
    selection: () => record.selection,
    select: (selection) => {
      record.selection = selection;
    },
    preview: (preview) => {
      record.preview = preview;
    },
    stroke: (label, tag) => {
      const stroke: { cells: PlannedCell[]; label: string | null; tag?: string | null } = { cells: [], label, tag };
      record.strokes.push(stroke);
      return {
        paint: (cells) => {
          stroke.cells.push(...cells);
        },
        end: (words) => {
          stroke.label = words;
        },
      };
    },
    words: (kind: StrokeKind, count, name) => `${kind} ${String(count)} on ${name}`,
    announce: (text) => record.announced.push(text),
    refuse: (text) => record.refusals.push(text),
    problem: (problem) => problem,
  };
  return { session: new EditSession(host), record };
}

describe("the editing session", () => {
  test("a brush stroke paints each cell it crosses, the gaps between pointer events included, as one labelled step", () => {
    const { session, record } = sessionOf();
    session.press({ x: 0, y: 0 });
    session.drag({ x: 4, y: 0 });
    session.release({ x: 4, y: 0 });
    assert.equal(record.strokes.length, 1);
    assert.deepEqual(record.strokes[0]?.cells.map(([x]) => x), [0, 1, 2, 3, 4]);
    assert.equal(record.strokes[0]?.label, "painted 5 on Ground");
    assert.deepEqual(record.announced, ["painted 5 on Ground"]);
  });

  test("a line takes two clicks without a drag, or one drag, and shows its preview between them", () => {
    const { session, record } = sessionOf();
    session.setTool("line");
    session.press({ x: 1, y: 1 });
    session.release({ x: 1, y: 1 });
    assert.equal(record.strokes.length, 0);
    assert.deepEqual(session.pending, { x: 1, y: 1 });
    session.hover({ x: 4, y: 1 });
    assert.equal(record.preview?.cells.length, 4);
    session.press({ x: 4, y: 1 });
    session.release({ x: 4, y: 1 });
    assert.equal(record.strokes[0]?.cells.length, 4);
    assert.equal(session.pending, null);

    session.press({ x: 0, y: 5 });
    session.drag({ x: 0, y: 8 });
    session.release({ x: 0, y: 8 });
    assert.equal(record.strokes[1]?.cells.length, 4);
  });

  test("Enter at the cursor does what a click does: a stamp, or the two ends of a rectangle selection", () => {
    const { session, record } = sessionOf();
    session.apply({ x: 2, y: 2 });
    assert.deepEqual(record.strokes[0]?.cells, [[2, 2, 4]]);
    session.setTool("select");
    session.apply({ x: 0, y: 0 });
    session.apply({ x: 2, y: 1 }, { shift: false, ctrl: false });
    assert.equal(record.selection.size, 6);
    session.apply({ x: 5, y: 5 });
    session.apply({ x: 5, y: 5 }, { shift: true, ctrl: false });
    assert.equal(record.selection.size, 7);
  });

  test("a layer that cannot be painted says why and writes nothing", () => {
    const { session, record } = sessionOf(singleStamp(4), "Ground is locked.");
    session.press({ x: 0, y: 0 });
    session.release({ x: 0, y: 0 });
    assert.deepEqual(record.refusals, ["Ground is locked."]);
    assert.equal(record.strokes.length, 0);
  });

  test("Escape withdraws a two-step start", () => {
    const { session } = sessionOf();
    session.setTool("shape");
    session.apply({ x: 1, y: 1 });
    assert.notEqual(session.pending, null);
    assert.equal(session.cancel(), true);
    assert.equal(session.pending, null);
  });

  test("deleting the selection erases the cells that hold something, as one tagged step", () => {
    const { session, record } = sessionOf(singleStamp(4), null, layerOf({}, new Map([["1,1", 3], ["2,1", 3]])));
    record.selection = CellSelection.of([{ x: 1, y: 1 }, { x: 2, y: 1 }, { x: 3, y: 1 }]);
    assert.equal(session.eraseSelection(), true);
    assert.equal(record.strokes[0]?.label, "deleted 2 on Ground");
    assert.equal(record.strokes[0]?.tag, "delete");
  });

  test("only cells that change are sent, so the words count what the history counts", () => {
    const { session, record } = sessionOf(singleStamp(4), null, layerOf({}, new Map([["1,0", 4]])));
    session.setTool("line");
    session.apply({ x: 0, y: 0 });
    session.apply({ x: 2, y: 0 });
    assert.deepEqual(record.strokes[0]?.cells, [[0, 0, 4], [2, 0, 4]]);
    assert.equal(record.strokes[0]?.label, "painted 2 on Ground");
  });

  test("an edit reaching cells that are not loaded, or beyond the bound, is refused whole before anything is sent", () => {
    const hidden = sessionOf(singleStamp(4), null, layerOf({}, new Map(), new Set(["3,3"])));
    hidden.session.setTool("shape");
    hidden.session.apply({ x: 0, y: 0 });
    hidden.session.apply({ x: 5, y: 5 });
    assert.equal(hidden.record.strokes.length, 0);
    assert.deepEqual(hidden.record.refusals, ["not-loaded"]);

    const big = sessionOf(singleStamp(4), null, layerOf({ width: 400, height: 400 }));
    big.session.setTool("select");
    big.session.apply({ x: 0, y: 0 });
    big.session.apply({ x: 399, y: 399 });
    assert.equal(big.record.selection.size, 0);
    assert.deepEqual(big.record.refusals, ["selection-too-large"]);
    big.session.setTool("shape");
    big.session.apply({ x: 0, y: 0 });
    big.session.apply({ x: 399, y: 399 });
    assert.equal(big.record.strokes.length, 0);
    assert.deepEqual(big.record.refusals.at(-1), "too-large");
  });

  test("switching tools forgets a waiting first click", () => {
    const { session, record } = sessionOf();
    session.setTool("line");
    session.press({ x: 1, y: 1 });
    session.release({ x: 1, y: 1 });
    session.setTool("shape");
    session.press({ x: 4, y: 4 });
    session.release({ x: 4, y: 4 });
    assert.equal(record.strokes.length, 0);
    assert.deepEqual(session.pending, { x: 4, y: 4 });
  });

  test("a fast drag on a hexagonal map paints touching cells, along the screen", () => {
    const layer = layerOf({ tileWidth: 28, tileHeight: 32, orientation: "hexagonal", hexSideLength: 16 });
    const { session, record } = sessionOf(singleStamp(4), null, layer);
    session.press({ x: 2, y: 2 });
    session.drag({ x: 8, y: 8 });
    session.release({ x: 8, y: 8 });
    const cells = record.strokes[0]?.cells ?? [];
    for (let index = 1; index < cells.length; index++) {
      const [px = 0, py = 0] = cells[index - 1] ?? [];
      const [x, y] = cells[index] ?? [];
      assert.ok(layer.neighbors.of(px, py).some(([dx, dy]) => px + dx === x && py + dy === y), `cell ${String(index)} touches the one before`);
    }
  });
});

describe("restore", () => {
  test("a cell goes back only where it still holds what the stroke left; an unloaded one is unknown, never kept", () => {
    const now = new Map([["1,1", 5], ["2,1", 9]]);
    const plan = restorePlan([1, 1, 0, 5, 2, 1, 0, 5, 3, 1, 0, 5, 4, 1, 7, 7], (x, y) => (x === 3 ? null : (now.get(`${String(x)},${String(y)}`) ?? 0)));
    assert.deepEqual(plan, { back: [[1, 1, 0]], kept: 1, unknown: 1 });
  });
});
