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
 * Tests of comments on maps without a browser: the marks a person draws by drag, by clicks and by keys, their limits,
 * and the regions, bounds and pins made of them.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { MapGeometry } from "../render/orientation.ts";
import { MapPainter } from "../render/painter.ts";
import { CommentDraft } from "./draft.ts";
import type { DraftPoint } from "./draft.ts";
import { liveMarksOverlay, threadsOverlay } from "./overlay.ts";
import { cellBounds, MAX_MARKS, nearPath, pinPoint, readRegion, sizeOf, worldBounds } from "./region.ts";

/** A Starely-sized orthogonal map of 16-pixel cells. */
const GEOMETRY = new MapGeometry({ width: 720, height: 480, tileWidth: 16, tileHeight: 16 });

/**
 * Returns the point of a gesture in the middle of a cell.
 *
 * @param x - the column
 * @param y - the row
 * @returns the point
 */
function cell(x: number, y: number): DraftPoint {
  return { cell: { x, y }, world: { x: x * 16 + 8, y: y * 16 + 8 } };
}

describe("drawing marks", () => {
  test("a drag draws a box of exactly the cells it covers, in any direction", () => {
    const draft = new CommentDraft();
    draft.press(cell(8, 204), false);
    draft.drag(cell(4, 200));
    assert.equal(draft.release(cell(0, 180)), "added");
    assert.deepEqual(draft.marks, [{ kind: "rect", x: 0, y: 180, width: 9, height: 25 }]);
    assert.equal(draft.pending, null);
  });

  test("a click marks one cell and Shift and a click stretch the last box, as a drag with Shift does", () => {
    const draft = new CommentDraft();
    assert.equal(draft.tap(cell(2, 180), false), "added");
    assert.equal(draft.tap(cell(5, 183), true), "extended");
    assert.deepEqual(draft.marks, [{ kind: "rect", x: 2, y: 180, width: 4, height: 4 }]);
    draft.press(cell(9, 190), true);
    draft.release(cell(9, 190));
    assert.deepEqual(draft.marks, [{ kind: "rect", x: 2, y: 180, width: 8, height: 11 }]);
  });

  test("cells are marked by drag and by clicks, and a click on a marked cell takes it out", () => {
    const draft = new CommentDraft();
    draft.setKind("cells");
    draft.press(cell(1, 1), false);
    draft.drag(cell(2, 1));
    draft.drag(cell(2, 1));
    draft.release(cell(3, 1));
    assert.equal(draft.tap(cell(7, 7), false), "extended");
    assert.deepEqual(draft.marks, [{ kind: "cells", cells: [[1, 1], [2, 1], [3, 1], [7, 7]] }]);
    assert.equal(draft.tap(cell(2, 1), false), "removed");
    assert.deepEqual(draft.marks, [{ kind: "cells", cells: [[1, 1], [3, 1], [7, 7]] }]);
  });

  test("a lasso is drawn freehand or tapped corner by corner and closed; fewer than three corners draw nothing", () => {
    const draft = new CommentDraft();
    draft.setKind("lasso");
    assert.equal(draft.tap(cell(0, 0), false), "started");
    assert.equal(draft.tap(cell(4, 0), false), "point");
    assert.equal(draft.finish(), "none");
    assert.deepEqual(draft.marks, []);
    draft.tap(cell(0, 0), false);
    draft.tap(cell(4, 0), false);
    draft.tap(cell(2, 3), false);
    assert.equal(draft.finish(), "added");
    assert.deepEqual(draft.marks, [{ kind: "lasso", points: [[8, 8], [72, 8], [40, 56]] }]);
  });

  test("an arrow goes from one tap to the next, a drag draws one, and a drag that stays put draws none", () => {
    const draft = new CommentDraft();
    draft.setKind("arrow");
    assert.equal(draft.tap(cell(50, 180), false), "started");
    draft.hover(cell(51, 178));
    assert.equal(draft.pending?.kind, "arrow");
    assert.equal(draft.tap(cell(51, 178), false), "added");
    assert.deepEqual(draft.marks, [{ kind: "arrow", from: [808, 2888], to: [824, 2856] }]);
    draft.press(cell(1, 1), false);
    assert.equal(draft.release(cell(1, 1)), "none");
    assert.equal(draft.marks.length, 1);
  });

  test("a sketch keeps its color and width, and switching the kind ends a gesture as it is", () => {
    const draft = new CommentDraft();
    draft.setKind("sketch");
    draft.setColor("#ff4d4d");
    draft.press(cell(0, 0), false);
    draft.drag(cell(1, 0));
    draft.drag(cell(2, 1));
    assert.equal(draft.release(cell(3, 1)), "added");
    draft.tap(cell(9, 9), false);
    draft.setKind("rect");
    assert.deepEqual(
      draft.marks.map((mark) => (mark.kind === "sketch" ? [mark.color, mark.width, mark.points.length] : mark.kind)),
      [
        ["#ff4d4d", 3, 4],
        ["#ff4d4d", 3, 1],
      ],
    );
  });

  test("undo cancels a gesture first, then takes marks back; clear starts again; listeners hear every change", () => {
    const draft = new CommentDraft();
    let heard = 0;
    const stop = draft.subscribe(() => {
      heard += 1;
    });
    draft.tap(cell(1, 1), false);
    draft.press(cell(2, 2), false);
    assert.equal(draft.undo(), "removed");
    assert.equal(draft.marks.length, 1);
    assert.equal(draft.undo(), "removed");
    assert.equal(draft.undo(), "none");
    draft.tap(cell(1, 1), false);
    draft.clear();
    stop();
    draft.tap(cell(1, 1), false);
    assert.equal(heard, 6);
    assert.ok(draft.version > heard);
  });

  test("holds the limit of marks: at the limit and one over", () => {
    const draft = new CommentDraft();
    for (let index = 0; index < MAX_MARKS; index++) {
      assert.equal(draft.tap(cell(index, 0), false), "added");
    }
    assert.equal(draft.tap(cell(0, 1), false), "full");
    assert.equal(draft.marks.length, MAX_MARKS);
  });
});

describe("regions", () => {
  test("bounds and pins cover every mark, in cells and in world pixels", () => {
    const marks = [
      { kind: "rect", x: 0, y: 180, width: 9, height: 24 },
      { kind: "arrow", from: [810, 2887], to: [823, 2858] },
      { kind: "cells", cells: [[56, 114]] },
    ] as const;
    assert.deepEqual(cellBounds(marks, GEOMETRY), { x: 0, y: 114, width: 57, height: 90 });
    assert.deepEqual(worldBounds(marks, GEOMETRY), { x: 0, y: 1824, width: 912, height: 1440 });
    assert.deepEqual(pinPoint({ marks }, GEOMETRY), { x: 0, y: 1824 });
    assert.deepEqual(pinPoint({ marks: [{ kind: "pin", at: [5, 6] }] }, GEOMETRY), { x: 5, y: 6 });
    assert.equal(cellBounds([], GEOMETRY), undefined);
    assert.deepEqual(sizeOf(marks), { cells: 1, points: 2 });
  });

  test("a region from the server keeps the marks the browser draws and leaves out the rest", () => {
    const region = readRegion({
      marks: [{ kind: "rect", x: 1, y: 2, width: 3, height: 4 }, { kind: "spiral" }],
      layer: "ground",
      view: { x: 1, y: 2, zoom: 2, variants: { season: "winter" }, layers: ["ground"] },
    });
    assert.deepEqual(region, {
      marks: [{ kind: "rect", x: 1, y: 2, width: 3, height: 4 }],
      layer: "ground",
      view: { x: 1, y: 2, zoom: 2, variants: { season: "winter" }, layers: ["ground"] },
    });
    assert.equal(readRegion({ marks: [{ kind: "spiral" }] }), null);
    assert.equal(readRegion("rect"), null);
    assert.equal(readRegion({ marks: "rect" }), null);
  });
});

describe("regions as stored", () => {
  test("a mark with missing or broken fields is left out instead of breaking the map", () => {
    const region = readRegion({
      marks: [
        { kind: "cells" },
        { kind: "cells", cells: [[1, 2], ["x", 3], [4]] },
        { kind: "rect", x: "1", y: 2, width: 3, height: 4 },
        { kind: "rect", x: 1, y: 2, width: Number.NaN, height: 4 },
        { kind: "pin" },
        { kind: "arrow", from: [1, 2] },
        { kind: "lasso", points: [[0, 0], [1]] },
        { kind: "sketch", points: [[0, 0]], color: 5, width: 3 },
        { kind: "rect", x: 1, y: 2, width: 3, height: 4 },
      ],
    });
    assert.deepEqual(region?.marks, [
      { kind: "cells", cells: [[1, 2]] },
      { kind: "lasso", points: [[0, 0]] },
      { kind: "rect", x: 1, y: 2, width: 3, height: 4 },
    ]);
    assert.doesNotThrow(() => worldBounds(region?.marks ?? [], GEOMETRY));
  });
});

describe("the threads overlay", () => {
  test("records a mark in every image tile its stroke and halo reach, not only those its shape meets", () => {
    const overlay = threadsOverlay(GEOMETRY, [{ id: "t", region: { marks: [{ kind: "pin", at: [510, 100] }] }, resolved: false, description: "Comment by Rita: here" }]);
    const painter = new MapPainter(GEOMETRY);
    overlay.drawChunk?.(painter, { x: 512, y: 0, width: 512, height: 512, chunkX: 1, chunkY: 0 });
    assert.ok(painter.items.some((item) => item.kind === "circle"), "the pin's circle reaches into the next tile");
  });

  test("draws arrowheads at the screen size of an icon, so they keep their shape at every zoom", () => {
    const overlay = threadsOverlay(GEOMETRY, [{ id: "t", region: { marks: [{ kind: "arrow", from: [100, 100], to: [140, 100] }] }, resolved: false, description: "Comment by Rita: move" }]);
    const painter = new MapPainter(GEOMETRY);
    overlay.drawChunk?.(painter, { x: 0, y: 0, width: 512, height: 512, chunkX: 0, chunkY: 0 });
    const heads = painter.items.filter((item) => item.kind === "icon" && item.at.x === 140 && item.at.y === 100);
    assert.ok(heads.length >= 1, "the head is an icon at the arrow's end");
  });

  test("draws the same baked threads whatever is looked at, and steps the rest back with a live veil", () => {
    const threads = [
      { id: "a", region: { marks: [{ kind: "rect", x: 1, y: 1, width: 2, height: 2 }] }, resolved: false, description: "Comment by Rita: a" },
      { id: "b", region: { marks: [{ kind: "rect", x: 4, y: 4, width: 2, height: 2 }] }, resolved: false, description: "Comment by Rita: b" },
    ] as const;
    const baked = new MapPainter(GEOMETRY);
    threadsOverlay(GEOMETRY, threads).drawChunk?.(baked, { x: 0, y: 0, width: 512, height: 512, chunkX: 0, chunkY: 0 });
    assert.ok(baked.items.some((item) => "style" in item && item.style.description === "Comment by Rita: a"));
    const focused = threads[0];
    const live = new MapPainter(GEOMETRY);
    liveMarksOverlay(GEOMETRY, () => ({ marks: [], pending: null, color: "#ffffff", focused }), { draft: "draft" }).drawLive?.(live, { x: 0, y: 0, width: 320, height: 240 }, 0);
    const veil = live.items[0];
    assert.equal(veil?.kind, "rect");
    assert.ok(veil?.kind === "rect" && veil.style.fill === "paper" && (veil.style.opacity ?? 1) < 1);
  });
});

describe("posting", () => {
  test("takes away the posted marks and keeps those drawn while the post was on its way", () => {
    const draft = new CommentDraft();
    draft.tap(cell(1, 1), false);
    const posted = draft.marks;
    draft.tap(cell(5, 5), false);
    draft.discard(posted);
    assert.deepEqual(draft.marks, [{ kind: "rect", x: 5, y: 5, width: 1, height: 1 }]);
  });
});

describe("hitting outlines", () => {
  test("a point near an edge of a closed outline hits it, a point well inside does not", () => {
    const box = [{ x: 0, y: 0 }, { x: 100, y: 0 }, { x: 100, y: 100 }, { x: 0, y: 100 }];
    assert.equal(nearPath(box, { x: 50, y: 2 }, 4, true), true);
    assert.equal(nearPath(box, { x: 2, y: 50 }, 4, true), true, "the closing edge counts");
    assert.equal(nearPath(box, { x: 2, y: 50 }, 4, false), false, "an open path has no closing edge");
    assert.equal(nearPath(box, { x: 50, y: 50 }, 4, true), false);
  });
});
