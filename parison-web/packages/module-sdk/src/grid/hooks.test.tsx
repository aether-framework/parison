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
 * Tests of the live grid and object set hooks against the fake host: viewport loading, edits shown at once and
 * stored, the others' edits, the notice to the person painted over, undo per person, refusals and resyncs.
 *
 * @packageDocumentation
 */

import { act, cleanup } from "@testing-library/react";
import { useState, type ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { DOCUMENT_TIMING } from "../contracts/protocol.ts";
import { documentType } from "../define/define.ts";
import { activeHistorySource } from "../document/store/historySource.ts";
import { useViewScope } from "../host/bridge-helpers.ts";
import { createDocumentStoreRegistry } from "../host/documents.ts";
import { createFakeHost, fakeHostBridge } from "../testing/fakeHost.ts";
import { renderView } from "../testing/renderView.ts";
import { decodeGridChunk, encodeGridChunk, GRID_CHUNK_CELLS } from "./chunks.ts";
import { useGrid, useLiveHistory, useObjectSet, type GridStroke, type PaintedOverNotice } from "./hooks.ts";
import { NOTICE_GATHER_MS, SLICE_MS } from "./model.ts";

/** The whole form of the test canvas. */
interface Canvas {
  readonly head: { readonly width: number };
  readonly parts: Readonly<Record<string, unknown>>;
}

/** The test document type. */
const CANVAS = documentType<Canvas>("acme.maps", "canvas");

/** A pin's id. */
const PIN = "019a0000-0000-7000-8000-0000000000a1";

/**
 * Returns the stored text of a chunk with some cells set.
 *
 * @param cells - the cells as index and value
 * @returns the chunk's content
 */
function chunk(cells: Readonly<Record<number, number>>): { readonly cells: string } {
  const values = new Uint32Array(GRID_CHUNK_CELLS);
  for (const [index, value] of Object.entries(cells)) {
    values[Number(index)] = value;
  }
  return { cells: encodeGridChunk(values) ?? "" };
}

/** The content: the ground with cell (1, 1) set to 5, and one pin. */
const CONTENT: Canvas = {
  head: { width: 64 },
  parts: {
    "tiles/ground/0,0": chunk({ 33: 5 }),
    "pins/markers/0,0": { [PIN]: { name: "Well", x: 100, y: 100 } },
  },
};

/** The last notice shown, for the test of the "Show" action. */
let shown: PaintedOverNotice | null = null;

/** Every refusal the ground layer heard, in order. */
const refusals: string[] = [];

/**
 * A view that shows a few cells and objects and offers the edits.
 *
 * @returns the view
 */
function CanvasView(): ReactElement {
  const [mounted] = useState(true);
  const ground = useGrid({ part: "tiles", layer: "ground", viewport: mounted ? { x: 0, y: 0, width: 64, height: 32 } : null, onShow: (notice) => (shown = notice), onRefused: (reason) => refusals.push(reason) });
  const pins = useObjectSet<{ readonly name: string; readonly x: number; readonly y: number }>({ part: "pins", layer: "markers", viewport: { x: 0, y: 0, width: 1024, height: 512 } });
  const history = useLiveHistory();
  const { scope } = useViewScope("CanvasView");
  const [stroke, setStroke] = useState<GridStroke | null>(null);
  const cell = (x: number, y: number): string => String(ground.get(x, y));
  return (
    <div>
      <output aria-label="status">{ground.status}</output>
      <output aria-label="refused">{ground.refused ?? ""}</output>
      <output aria-label="cells">{[cell(1, 1), cell(2, 2), cell(3, 2), cell(40, 2)].join(" ")}</output>
      <output aria-label="pins">{[...pins.objects.entries()].map(([id, pin]) => `${id.slice(-2)}:${pin.name}@${pin.x},${pin.y}`).join(" ")}</output>
      <output aria-label="source">{activeHistorySource(scope.store) === null ? "store" : "own"}</output>
      <output aria-label="history">{`${history.canUndo} ${history.canRedo}`}</output>
      <button type="button" onClick={() => ground.paint([[2, 2, 7], [3, 2, 7]])}>
        Paint
      </button>
      <button
        type="button"
        onClick={() => {
          const started = stroke ?? ground.beginStroke();
          started.paint([[40, 2, 4]]);
          setStroke(started);
        }}
      >
        Brush
      </button>
      <button type="button" onClick={() => stroke?.end()}>
        Lift
      </button>
      <button type="button" onClick={() => ground.fill({ x: 38, y: 0, width: 4, height: 4 }, 3)}>
        Fill
      </button>
      <button
        type="button"
        onClick={() => {
          // 1,500 cells in rows of 50: two slices of the same stroke.
          const stroke = ground.beginStroke("Big", "fill");
          stroke.paint(Array.from({ length: 1500 }, (_, index) => [index % 50, 2 + Math.floor(index / 50), 9] as const));
          stroke.end();
        }}
      >
        Big
      </button>
      <output aria-label="big">{[ground.get(0, 2), ground.get(49, 31)].join(" ")}</output>
      <button type="button" onClick={() => pins.update(PIN, { name: "Old well" })}>
        Rename
      </button>
      <button type="button" onClick={() => pins.move(PIN, 600, 100)}>
        Move
      </button>
      <button type="button" onClick={() => history.undo()}>
        Undo
      </button>
      <button type="button" onClick={() => history.redo()}>
        Redo
      </button>
    </div>
  );
}

/**
 * Reads a stored cell of the fake server.
 *
 * @param content - the stored content
 * @param key - the chunk's key
 * @param index - the cell's index
 * @returns the value; 0 for an absent chunk
 */
function storedCell(content: unknown, key: string, index: number): number {
  const stored = (content as Canvas).parts[key] as { readonly cells?: string } | undefined;
  return stored?.cells === undefined ? 0 : (decodeGridChunk(stored.cells)[index] ?? 0);
}

afterEach(() => {
  cleanup();
  shown = null;
});

describe("useGrid and useObjectSet", () => {
  test("load the viewport, show an edit at once, and store it when the server accepts it", async () => {
    const view = await renderView(CanvasView, { documentType: CANVAS, content: CONTENT, parted: true });
    await view.host.clock.advance(0);
    expect(view.getByLabelText("status").textContent).toBe("ready");
    expect(view.getByLabelText("cells").textContent).toBe("5 0 0 0");
    expect(view.getByLabelText("pins").textContent).toBe("a1:Well@100,100");

    await view.user.click(view.getByRole("button", { name: "Paint" }));
    expect(view.getByLabelText("cells").textContent).toBe("5 7 7 0");
    await view.host.clock.advance(0);
    const sent = view.host.live.sent(view.documentId);
    expect(sent.map((op) => op.kind)).toEqual(["grid.set"]);
    expect((sent[0]?.data as { readonly cells: readonly number[] }).cells).toEqual([2, 2, 7, 3, 2, 7]);
    const stored = view.host.server.get(view.documentId)?.content;
    expect(storedCell(stored, "tiles/ground/0,0", 2 * 32 + 2)).toBe(7);
    expect(view.getByLabelText("history").textContent).toBe("true false");
    expect(view.getByLabelText("source").textContent).toBe("own");
  });

  test("a stroke shows at once and goes out in slices under one stroke id, and is one undo step", async () => {
    const view = await renderView(CanvasView, { documentType: CANVAS, content: CONTENT, parted: true });
    await view.host.clock.advance(0);
    await view.user.click(view.getByRole("button", { name: "Brush" }));
    expect(view.getByLabelText("cells").textContent).toBe("5 0 0 4");
    expect(view.host.live.sent(view.documentId)).toHaveLength(0);
    await view.host.clock.advance(SLICE_MS);
    await view.user.click(view.getByRole("button", { name: "Brush" }));
    await view.user.click(view.getByRole("button", { name: "Lift" }));
    await view.host.clock.advance(0);
    const sent = view.host.live.sent(view.documentId).map((op) => op.data as { readonly stroke: string });
    expect(sent).toHaveLength(2);
    expect(sent[0]?.stroke).toBe(sent[1]?.stroke);

    await view.user.click(view.getByRole("button", { name: "Undo" }));
    await view.host.clock.advance(0);
    expect(view.getByLabelText("cells").textContent).toBe("5 0 0 0");
    expect(view.getByLabelText("history").textContent).toBe("false true");
  });

  test("show the others' strokes, and a notice once per stroke that painted over the person's cells", async () => {
    const view = await renderView(CanvasView, { documentType: CANVAS, content: CONTENT, parted: true });
    await view.host.clock.advance(0);
    await view.user.click(view.getByRole("button", { name: "Paint" }));
    await view.host.clock.advance(SLICE_MS);
    const ada = view.host.live.join({ displayName: "Ada" }, view.documentId);

    act(() => {
      ada.send("grid.set", { part: "tiles", layer: "ground", stroke: "a1", cells: [2, 2, 9] });
      ada.send("grid.set", { part: "tiles", layer: "ground", stroke: "a1", cells: [3, 2, 9, 1, 1, 9] });
    });
    expect(view.getByLabelText("cells").textContent).toBe("9 9 9 0");
    expect(view.host.toasts).toHaveLength(0);
    await view.host.clock.advance(NOTICE_GATHER_MS);

    expect(view.host.toasts.map((toast) => toast.message)).toEqual(["Ada painted over 2 of your cells."]);
    const action = view.host.toasts[0]?.action;
    expect(action?.label).toBe("Show");
    act(() => action?.run());
    expect(shown?.region).toEqual({ x: 2, y: 2, width: 2, height: 1 });
    expect(shown?.cells).toBe(2);
  });

  test("undo takes back only the person's own cells, and says which it left", async () => {
    const view = await renderView(CanvasView, { documentType: CANVAS, content: CONTENT, parted: true });
    await view.host.clock.advance(0);
    await view.user.click(view.getByRole("button", { name: "Paint" }));
    await view.host.clock.advance(SLICE_MS);
    const ada = view.host.live.join({ displayName: "Ada" }, view.documentId);
    act(() => {
      ada.send("grid.set", { part: "tiles", layer: "ground", cells: [3, 2, 9] });
    });

    await view.user.click(view.getByRole("button", { name: "Undo" }));
    await view.host.clock.advance(0);

    expect(view.getByLabelText("cells").textContent).toBe("5 0 9 0");
    const stored = view.host.server.get(view.documentId)?.content;
    expect(storedCell(stored, "tiles/ground/0,0", 2 * 32 + 2)).toBe(0);
    expect(storedCell(stored, "tiles/ground/0,0", 2 * 32 + 3)).toBe(9);
    expect(view.host.toasts.map((toast) => toast.message)).toEqual(["Undone, except one cell someone else painted since."]);
    expect(view.getByLabelText("history").textContent).toBe("false true");

    await view.user.click(view.getByRole("button", { name: "Redo" }));
    await view.host.clock.advance(0);
    expect(view.getByLabelText("cells").textContent).toBe("5 7 9 0");
  });

  test("a fill across a chunk line is one step, and a refused edit disappears with its reason", async () => {
    const view = await renderView(CanvasView, { documentType: CANVAS, content: CONTENT, parted: true });
    await view.host.clock.advance(0);
    await view.user.click(view.getByRole("button", { name: "Fill" }));
    await view.host.clock.advance(0);
    expect(view.getByLabelText("cells").textContent).toBe("5 0 0 3");
    expect(view.host.live.sent(view.documentId).map((op) => op.kind)).toEqual(["grid.fill"]);

    view.host.live.rejectNext("out-of-bounds");
    await view.user.click(view.getByRole("button", { name: "Paint" }));
    await view.host.clock.advance(0);
    expect(view.getByLabelText("cells").textContent).toBe("5 0 0 3");
    expect(view.getByLabelText("refused").textContent).toBe("out-of-bounds");
  });

  test("an operation answered busy goes again after a pause and stays, unrefused", async () => {
    refusals.length = 0;
    const view = await renderView(CanvasView, { documentType: CANVAS, content: CONTENT, parted: true });
    await view.host.clock.advance(0);
    view.host.live.rejectNext("busy");
    await view.user.click(view.getByRole("button", { name: "Paint" }));
    await view.host.clock.advance(0);
    expect(view.getByLabelText("cells").textContent).toBe("5 7 7 0");
    await view.host.clock.advance(300);
    await view.host.clock.advance(0);
    expect(view.getByLabelText("cells").textContent).toBe("5 7 7 0");
    expect(refusals).toEqual([]);
    expect(view.host.live.sent(view.documentId).filter((op) => op.kind === "grid.set")).toHaveLength(2);
  });

  test("a stroke with a refused slice is taken back whole, its undo step goes, and its tag starts its id", async () => {
    const view = await renderView(CanvasView, { documentType: CANVAS, content: CONTENT, parted: true });
    await view.host.clock.advance(0);
    view.host.live.rejectNext("unknown-tile");
    await view.user.click(view.getByRole("button", { name: "Big" }));
    await view.host.clock.advance(0);
    await view.host.clock.advance(0);
    expect(view.getByLabelText("big").textContent).toBe("0 0");
    expect(view.getByLabelText("history").textContent).toBe("false false");
    expect(view.host.toasts.at(-1)?.message).toMatch(/taken back too/);
    const strokes = view.host.live.sent(view.documentId).map((op) => (op.data as { stroke: string }).stroke);
    expect(strokes[0]).toMatch(/^fill-/);
    expect(strokes.at(-1)).toMatch(/^undo-/);
  });

  test("every refusal is told to the layer's listener, the same reason twice included", async () => {
    refusals.length = 0;
    const view = await renderView(CanvasView, { documentType: CANVAS, content: CONTENT, parted: true });
    await view.host.clock.advance(0);
    for (let round = 0; round < 2; round++) {
      view.host.live.rejectNext("unknown-tile");
      await view.user.click(view.getByRole("button", { name: "Paint" }));
      await view.host.clock.advance(0);
    }
    expect(refusals).toEqual(["unknown-tile", "unknown-tile"]);
    expect(view.getByLabelText("cells").textContent).toBe("5 0 0 0");
  });

  test("objects are renamed, moved across a bucket line, and the rename undone", async () => {
    const view = await renderView(CanvasView, { documentType: CANVAS, content: CONTENT, parted: true });
    await view.host.clock.advance(0);
    await view.user.click(view.getByRole("button", { name: "Rename" }));
    expect(view.getByLabelText("pins").textContent).toBe("a1:Old well@100,100");
    await view.user.click(view.getByRole("button", { name: "Move" }));
    await view.host.clock.advance(0);
    const stored = view.host.server.get(view.documentId)?.content as Canvas;
    expect(Object.keys(stored.parts).filter((key) => key.startsWith("pins/"))).toEqual(["pins/markers/1,0"]);
    expect(view.getByLabelText("pins").textContent).toBe("a1:Old well@600,100");

    await view.user.click(view.getByRole("button", { name: "Undo" }));
    await view.host.clock.advance(0);
    expect(view.getByLabelText("pins").textContent).toBe("a1:Old well@100,100");
    await view.user.click(view.getByRole("button", { name: "Undo" }));
    await view.host.clock.advance(0);
    expect(view.getByLabelText("pins").textContent).toBe("a1:Well@100,100");
  });

  test("a save outside the live channel shows at once, and an undo then leaves the saved cell alone", async () => {
    const view = await renderView(CanvasView, { documentType: CANVAS, content: CONTENT, parted: true });
    await view.host.clock.advance(0);
    await view.user.click(view.getByRole("button", { name: "Paint" }));
    await view.host.clock.advance(0);
    expect(view.getByLabelText("cells").textContent).toBe("5 7 7 0");

    act(() => view.host.server.editPart(view.documentId, "tiles/ground/0,0", () => chunk({ 33: 5, 66: 1, 67: 7 })));
    await view.host.clock.advance(0);
    expect(view.getByLabelText("cells").textContent).toBe("5 1 7 0");

    await view.user.click(view.getByRole("button", { name: "Undo" }));
    await view.host.clock.advance(0);
    expect(view.getByLabelText("cells").textContent).toBe("5 1 0 0");
    const stored = view.host.server.get(view.documentId)?.content;
    expect(storedCell(stored, "tiles/ground/0,0", 66)).toBe(1);
    expect(view.host.toasts.map((toast) => toast.message)).toEqual(["Undone, except one cell someone else painted since."]);
  });

  test("a resync reads the loaded chunks again", async () => {
    const view = await renderView(CanvasView, { documentType: CANVAS, content: CONTENT, parted: true });
    await view.host.clock.advance(0);
    view.host.server.editPart(view.documentId, "tiles/ground/0,0", () => chunk({ 33: 6 }));
    expect(view.getByLabelText("cells").textContent).toBe("5 0 0 0");

    act(() => view.host.live.resync(view.documentId));
    await view.host.clock.advance(0);

    expect(view.getByLabelText("cells").textContent).toBe("6 0 0 0");
  });
});

describe("a second tab of the person", () => {
  test("only reads: a stroke and an object edit are refused as read-only and nothing is sent until it writes", async () => {
    refusals.length = 0;
    const first = createFakeHost();
    const seed = first.server.add({ module: CANVAS.module, type: CANVAS.name, content: CONTENT, parted: true });
    const registry = createDocumentStoreRegistry(fakeHostBridge(first));
    registry.open("project-1", first.server.opened(seed.summary.id), CANVAS as never);
    await first.clock.advance(DOCUMENT_TIMING.heartbeatMs);
    const view = await renderView(CanvasView, { documentType: CANVAS, content: CONTENT, host: createFakeHost({ peer: first }), reopen: seed.summary.id });
    await view.host.clock.advance(0);
    expect(view.getByLabelText("cells").textContent, "the reading tab shows the map").toBe("5 0 0 0");
    await view.user.click(view.getByRole("button", { name: "Paint" }));
    await view.user.click(view.getByRole("button", { name: "Rename" }));
    await view.host.clock.advance(0);
    expect(view.getByLabelText("cells").textContent).toBe("5 0 0 0");
    expect(view.getByLabelText("refused").textContent).toBe("read-only");
    expect(refusals).toContain("read-only");
    expect(view.host.live.sent(view.documentId), "no operation goes out").toEqual([]);
    // The writing tab closes; this one writes now.
    await registry.close(seed.summary.id);
    await view.host.clock.advance(DOCUMENT_TIMING.heartbeatMs);
    await view.user.click(view.getByRole("button", { name: "Paint" }));
    await view.host.clock.advance(0);
    expect(view.getByLabelText("cells").textContent).toBe("5 7 7 0");
    expect(view.host.live.sent(view.documentId).map((op) => op.kind)).toEqual(["grid.set"]);
  });
});
