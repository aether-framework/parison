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
 * Tests of painting in the map view against the SDK's fake host: the tools by role, a stamp taken in the dock and
 * painted at the keyboard cursor through the live channel with its words, fills, selections, locked layers, the
 * server's refusals, and the history of strokes.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor, within } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { MAP } from "../documents.ts";
import definition from "../index.ts";
import { StageEnvironmentContext } from "../view/context.ts";
import { fakeStage, MAP_CONTENT, SHEET } from "../view/fixture.test-support.ts";
import { MapView } from "../view/MapView.tsx";

/**
 * The map view with fake canvases.
 *
 * @returns the view
 */
function TestedMap(): ReactElement {
  return (
    <StageEnvironmentContext value={fakeStage()}>
      <MapView />
    </StageEnvironmentContext>
  );
}

/**
 * Renders the map view over the fixture.
 *
 * @param host - the host, an editor's by default
 * @returns the rendered view
 */
async function renderMap(host?: FakeHost): Promise<Awaited<ReturnType<typeof renderView>>> {
  const view = await renderView(TestedMap, {
    documentType: MAP,
    content: MAP_CONTENT,
    parted: true,
    module: definition,
    host: host ?? createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] }),
  });
  await view.host.clock.advance(0);
  await view.findByRole("application");
  return view;
}

/**
 * Takes a tile of the Meadow tileset as the stamp through the dock, by the keyboard.
 *
 * @param view - the rendered view
 * @param steps - how many tiles to the right of the first
 */
async function takeTile(view: Awaited<ReturnType<typeof renderView>>, steps: number): Promise<void> {
  await view.user.click(view.getByRole("tab", { name: "Tilesets" }));
  const palette = await view.findByRole("group", { name: "Tiles of Meadow" });
  palette.focus();
  fireEvent.keyDown(palette, { key: "Home" });
  for (let step = 0; step < steps; step++) {
    fireEvent.keyDown(palette, { key: "ArrowRight" });
  }
  fireEvent.keyDown(palette, { key: "Enter" });
}

/**
 * Moves the keyboard cursor to a cell from the middle of the view.
 *
 * @param map - the map's region
 * @param x - the column
 * @param y - the row
 */
function walkTo(map: HTMLElement, x: number, y: number): void {
  fireEvent.keyDown(map, { key: "ArrowRight" });
  fireEvent.keyDown(map, { key: "Home" });
  for (let row = 20; row > y; row--) {
    fireEvent.keyDown(map, { key: "ArrowUp" });
  }
  for (let column = 0; column < x; column++) {
    fireEvent.keyDown(map, { key: "ArrowRight" });
  }
}

/**
 * Returns the cells the live operations of the test sent, as `x,y=value`.
 *
 * @param view - the rendered view
 * @returns the cells, in order
 */
function sentCells(view: Awaited<ReturnType<typeof renderView>>): string[] {
  return view.host.live.sent(view.documentId).flatMap((op) => {
    const data = op.data as { readonly cells?: readonly number[] };
    const cells = data.cells ?? [];
    const out: string[] = [];
    for (let index = 0; index + 2 < cells.length; index += 3) {
      out.push(`${String(cells[index])},${String(cells[index + 1])}=${String(cells[index + 2])}`);
    }
    return out;
  });
}

/**
 * Makes a layer the active one in the layers panel, unless it is already.
 *
 * @param view - the rendered view
 * @param name - the layer's name
 */
async function activate(view: Awaited<ReturnType<typeof renderView>>, name: string): Promise<void> {
  const row = view.getByRole("treeitem", { name: new RegExp(`^${name}`) });
  if (row.getAttribute("aria-selected") !== "true") {
    await view.user.click(row);
  }
}

/**
 * Returns what the editing live region says.
 *
 * @param view - the rendered view
 * @returns the text
 */
function said(view: Awaited<ReturnType<typeof renderView>>): string {
  return view.container.ownerDocument.querySelector("[data-edit-announcement]")?.textContent ?? "";
}

describe("painting on the map", () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
  });

  test("editors get the painting tools in the rail; viewers get none", async () => {
    const view = await renderMap();
    const rail = view.getByRole("toolbar", { name: "Tools" });
    for (const name of ["Stamp brush (B)", "Eraser (E)", "Bucket fill (F)", "Shape fill (P)", "Line (L)", "Circle (O)", "Rectangle select (R)", "Magic wand (W)", "Select same tile (S)"]) {
      expect(within(rail).getByRole("button", { name })).toBeTruthy();
    }
    cleanup();
    const viewer = await renderMap(createFakeHost({ role: "VIEWER", assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] }));
    expect(within(viewer.getByRole("toolbar", { name: "Tools" })).queryByRole("button", { name: "Stamp brush (B)" })).toBeNull();
  });

  test("a tile taken in the dock is painted at the keyboard cursor, live and with its words", async () => {
    const view = await renderMap();
    await takeTile(view, 2);
    expect(view.getByRole("button", { name: "Stamp brush (B)" }).getAttribute("aria-pressed")).toBe("true");
    const bar = view.getByRole("toolbar", { name: "Painting options" });
    expect(within(bar).getByText("Painting on Ground")).toBeTruthy();
    const map = view.getByRole("application");
    walkTo(map, 5, 6);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    expect(sentCells(view)).toEqual(["5,6=3"]);
    await waitFor(() => expect(said(view)).toBe("Painted 1 tile on Ground"));
  });

  test("Shift and the arrows paint along the cursor's way as one stroke", async () => {
    const view = await renderMap();
    await takeTile(view, 0);
    const map = view.getByRole("application");
    walkTo(map, 3, 3);
    for (let step = 0; step < 3; step++) {
      fireEvent.keyDown(map, { key: "ArrowRight", shiftKey: true });
    }
    fireEvent.keyUp(map, { key: "Shift" });
    await view.host.clock.advance(100);
    expect(sentCells(view)).toEqual(["3,3=1", "4,3=1", "5,3=1", "6,3=1"]);
    expect(new Set(view.host.live.sent(view.documentId).map((op) => (op.data as { stroke: string }).stroke)).size).toBe(1);
    await waitFor(() => expect(said(view)).toBe("Painted 4 tiles on Ground"));
  });

  test("a line takes two presses of Enter, the single-pointer way of drawing one", async () => {
    const view = await renderMap();
    await takeTile(view, 0);
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "l" });
    walkTo(map, 1, 1);
    fireEvent.keyDown(map, { key: "Enter" });
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    expect(sentCells(view)).toEqual(["1,1=1", "2,1=1", "3,1=1"]);
  });

  test("a rectangle selection by the keyboard is deleted as one step", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "r" });
    walkTo(map, 2, 2);
    fireEvent.keyDown(map, { key: "Enter" });
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "Enter" });
    await waitFor(() => expect(within(view.getByRole("toolbar", { name: "Painting options" })).getByText("2 cells selected")).toBeTruthy());
    fireEvent.keyDown(map, { key: "Delete" });
    await view.host.clock.advance(100);
    expect(sentCells(view)).toEqual(["2,2=0", "3,2=0"]);
  });

  test("a locked layer refuses with a sentence and an unlock, and the server's refusal is told", async () => {
    const view = await renderMap();
    await takeTile(view, 0);
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    await view.user.click(view.getByRole("button", { name: "Lock Ground in the map" }));
    await view.host.clock.advance(2000);
    const bar = view.getByRole("toolbar", { name: "Painting options" });
    await waitFor(() => expect(within(bar).getByText("Ground is locked")).toBeTruthy());
    const map = view.getByRole("application");
    walkTo(map, 4, 4);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    expect(sentCells(view)).toEqual([]);
    await view.user.click(within(bar).getByRole("button", { name: "Unlock for everyone" }));
    for (let step = 0; step < 4; step++) {
      await view.host.clock.advance(1000);
    }
    expect(view.host.confirmations.at(-1)?.title).toBe("Unlock Ground for everyone?");
    await waitFor(() => expect(within(bar).getByText("Painting on Ground")).toBeTruthy());

    view.host.live.rejectNext("unknown-tile");
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    await waitFor(() => expect(view.host.toasts.at(-1)?.message).toBe("Ground doesn't take that tile: it is in none of the map's tilesets. The cells are back as they were."));
    // The server's refusal is told once, in the notice; the map shows no second copy of it at the pointer.
    expect(view.host.toasts.filter((toast) => toast.message.startsWith("Ground doesn't take that tile"))).toHaveLength(1);
    expect(view.queryAllByText(/Ground doesn't take that tile/u)).toHaveLength(0);
  });

  test("locking a layer reaches the server, and only then counts as saved", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    await activate(view, "Ground");
    await view.user.click(view.getByRole("button", { name: "Lock Ground in the map" }));
    for (let step = 0; step < 10; step++) {
      await view.host.clock.advance(1000);
    }
    const stored = view.host.server.get(view.documentId)?.content as { readonly head: { readonly layers: readonly { readonly layers?: readonly { readonly id: string; readonly locked?: boolean }[] }[] } };
    expect(stored.head.layers[0]?.layers?.[0]?.locked).toBe(true);
    expect(view.document.handle.saveState.status).toBe("saved");
  });

  test("the header says saving until the server took the lock, and a refused lock goes back with a sentence", async () => {
    const view = await renderMap();
    view.host.server.refusePart("@head");
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    await activate(view, "Ground");
    await view.user.click(view.getByRole("button", { name: "Lock Ground in the map" }));
    expect(view.document.handle.saveState.status).not.toBe("saved");
    for (let step = 0; step < 10; step++) {
      await view.host.clock.advance(1000);
    }
    await waitFor(() => expect(view.host.toasts.at(-1)?.message).toMatch(/^The lock of Ground couldn't be saved, so it is back as it was/));
    expect(view.getByRole("button", { name: "Lock Ground in the map" })).toBeTruthy();
  });

  test("a lock someone else saves reaches this view live", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    view.host.server.editPart(view.documentId, "@head", (head) => {
      const value = head as { layers: { layers?: { locked?: boolean }[] }[] };
      const ground = value.layers[0]?.layers?.[0];
      if (ground !== undefined) {
        ground.locked = true;
      }
      return value;
    });
    for (let step = 0; step < 5; step++) {
      await view.host.clock.advance(500);
    }
    await waitFor(() => expect(view.getByRole("treeitem", { name: /^Ground.*Locked in the map/ })).toBeTruthy());
  });

  test("unlocking asks once, since it changes the map for everyone, and writes the lock as false", async () => {
    const host = createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
    const view = await renderMap(host);
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    await activate(view, "Ground");
    await view.user.click(view.getByRole("button", { name: "Lock Ground in the map" }));
    for (let step = 0; step < 6; step++) {
      await view.host.clock.advance(1000);
    }
    await view.user.click(view.getByRole("button", { name: "Unlock Ground in the map" }));
    for (let step = 0; step < 6; step++) {
      await view.host.clock.advance(1000);
    }
    expect(view.host.confirmations.at(-1)?.title).toBe("Unlock Ground for everyone?");
    const stored = view.host.server.get(view.documentId)?.content as { readonly head: { readonly layers: readonly { readonly layers?: readonly { readonly locked?: boolean }[] }[] } };
    expect(stored.head.layers[0]?.layers?.[0]?.locked).toBe(false);
  });

  test("the history lists the strokes painted, with Show and Restore", async () => {
    const view = await renderMap();
    await takeTile(view, 1);
    const map = view.getByRole("application");
    walkTo(map, 6, 6);
    fireEvent.keyDown(map, { key: "f" });
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    expect(sentCells(view).length).toBeGreaterThan(1000);
    await view.user.click(view.getByRole("tab", { name: "History" }));
    await view.host.clock.advance(0);
    await view.host.clock.advance(0);
    const panel = view.getByRole("tabpanel", { name: "History" });
    // A bucket fill is sent as painted cells, one stroke in slices of a thousand: one entry, told as a fill.
    expect(await within(panel).findByText("Mira filled 1598 cells on Ground")).toBeTruthy();
    expect(within(panel).getAllByRole("listitem")).toHaveLength(1);
    expect(within(panel).getByRole("button", { name: /^Show where/ })).toBeTruthy();
    expect(within(panel).getByRole("button", { name: /^Restore the area/ })).toBeTruthy();
  });

  test("Restore puts back only the stroke's cells that still hold what it left, so later work by others stays", async () => {
    const view = await renderMap();
    await takeTile(view, 1);
    const map = view.getByRole("application");
    walkTo(map, 6, 6);
    fireEvent.keyDown(map, { key: "f" });
    fireEvent.keyDown(map, { key: "Enter" });
    for (let step = 0; step < 4; step++) {
      await view.host.clock.advance(500);
    }
    const first = view.host.live.sent(view.documentId)[0]?.data as { readonly part: string; readonly layer: string };

    // What the fill wrote over, from the server's journal of the stroke: every cell went from 0 to 2.
    expect(new Set(sentCells(view).map((cell) => cell.split("=")[1]))).toEqual(new Set(["2"]));
    const ada = view.host.live.join({ displayName: "Ada" }, view.documentId);
    act(() => {
      ada.send("grid.set", { part: first.part, layer: first.layer, stroke: "ada-1", cells: [6, 6, 9] });
    });
    await view.host.clock.advance(100);
    const sentBefore = view.host.live.sent(view.documentId).length;
    await view.user.click(view.getByRole("tab", { name: "History" }));
    await view.host.clock.advance(0);
    await view.host.clock.advance(0);
    const panel = view.getByRole("tabpanel", { name: "History" });
    await within(panel).findByText("Mira filled 1598 cells on Ground");
    await view.user.click(within(panel).getByRole("button", { name: "Restore the area as it was before: Mira filled 1598 cells on Ground" }));
    for (let step = 0; step < 6; step++) {
      await view.host.clock.advance(500);
    }
    expect(view.host.confirmations.at(-1)?.title).toBe("Put this area back as it was before the stroke?");
    expect(view.host.confirmations.at(-1)?.consequence).toBe(
      "1597 cells, marked on the map, go back to what they held just before this stroke. Undo takes the restore back. 1 cell someone painted since stays as it is.",
    );
    const restore = view.host.live.sent(view.documentId).slice(sentBefore);
    expect(restore.length).toBeGreaterThan(0);
    expect(new Set(restore.map((op) => (op.data as { readonly stroke: string }).stroke.split("-")[0]))).toEqual(new Set(["restore"]));
    const written: string[] = restore.flatMap((op) => {
      const cells = (op.data as { readonly cells: readonly number[] }).cells;
      const out: string[] = [];
      for (let index = 0; index + 2 < cells.length; index += 3) {
        out.push(`${String(cells[index])},${String(cells[index + 1])}=${String(cells[index + 2])}`);
      }
      return out;
    });
    expect(written).toHaveLength(1597);
    expect(written.some((cell) => cell.startsWith("6,6="))).toBe(false);
    expect(new Set(written.map((cell) => cell.split("=")[1]))).toEqual(new Set(["0"]));

    await waitFor(() => expect(view.host.toasts.map((toast) => toast.message)).toContain("Restored 1597 tiles on Ground"));
  });

  test("Restore checks the cells again when it writes, so cells painted while its dialog was open stay", async () => {
    let paintMeanwhile: () => void = () => undefined;
    const host = createFakeHost({
      assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }],
      confirm: (request) => {
        if (request.title.startsWith("Put this area back")) {
          paintMeanwhile();
        }
        return true;
      },
    });
    const view = await renderMap(host);
    await takeTile(view, 1);
    const map = view.getByRole("application");
    walkTo(map, 6, 6);
    fireEvent.keyDown(map, { key: "f" });
    fireEvent.keyDown(map, { key: "Enter" });
    for (let step = 0; step < 4; step++) {
      await view.host.clock.advance(500);
    }
    const first = view.host.live.sent(view.documentId)[0]?.data as { readonly part: string; readonly layer: string };
    const ada = view.host.live.join({ displayName: "Ada" }, view.documentId);
    paintMeanwhile = () => {
      ada.send("grid.set", { part: first.part, layer: first.layer, stroke: "ada-2", cells: [7, 6, 9, 8, 6, 9] });
    };
    const sentBefore = view.host.live.sent(view.documentId).length;
    await view.user.click(view.getByRole("tab", { name: "History" }));
    await view.host.clock.advance(0);
    await view.host.clock.advance(0);
    const panel = view.getByRole("tabpanel", { name: "History" });
    await within(panel).findByText("Mira filled 1598 cells on Ground");
    await view.user.click(within(panel).getByRole("button", { name: "Restore the area as it was before: Mira filled 1598 cells on Ground" }));
    for (let step = 0; step < 6; step++) {
      await view.host.clock.advance(500);
    }
    const written = view.host.live.sent(view.documentId).slice(sentBefore).flatMap((op) => {
      const cells = (op.data as { readonly cells: readonly number[] }).cells;
      const out: string[] = [];
      for (let index = 0; index + 2 < cells.length; index += 3) {
        out.push(`${String(cells[index])},${String(cells[index + 1])}`);
      }
      return out;
    });
    expect(written).toHaveLength(1596);
    expect(written).not.toContain("7,6");
    expect(written).not.toContain("8,6");
  });

  test("the bar's Undo and Redo buttons take a step back and forth, for touch and the pointer", async () => {
    const view = await renderMap();
    await takeTile(view, 2);
    const map = view.getByRole("application");
    walkTo(map, 5, 6);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    const bar = view.getByRole("toolbar", { name: "Painting options" });
    expect((within(bar).getByRole("button", { name: "Nothing to redo" }) as HTMLButtonElement).disabled).toBe(true);
    await view.user.click(within(bar).getByRole("button", { name: "Undo: Painted 1 tile on Ground" }));
    await view.host.clock.advance(100);
    expect(sentCells(view)).toEqual(["5,6=3", "5,6=0"]);
    await waitFor(() => expect(said(view)).toBe("Undone: Painted 1 tile on Ground"));
    await view.user.click(within(bar).getByRole("button", { name: "Redo: Painted 1 tile on Ground" }));
    await view.host.clock.advance(100);
    expect(sentCells(view)).toEqual(["5,6=3", "5,6=0", "5,6=3"]);
  });

  test("the tool keys work while the rail has the focus", async () => {
    const view = await renderMap();
    const rail = view.getByRole("toolbar", { name: "Tools" });
    const stamp = within(rail).getByRole("button", { name: "Stamp brush (B)" });
    stamp.focus();
    fireEvent.keyDown(stamp, { key: "e" });
    expect(within(rail).getByRole("button", { name: "Eraser (E)" }).getAttribute("aria-pressed")).toBe("true");
  });

  test("the picker takes the tile under the next click by the keyboard too, and its layer", async () => {
    const view = await renderMap();
    await takeTile(view, 2);
    const map = view.getByRole("application");
    walkTo(map, 5, 6);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    await takeTile(view, 0);
    // The cursor is still on the cell just painted.
    fireEvent.keyDown(map, { key: "i" });
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "ArrowDown" });
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    expect(sentCells(view)).toEqual(["5,6=3", "7,7=3"]);
  });

  test("speaks German and Japanese", async () => {
    const host = createFakeHost({ language: "de", assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
    const view = await renderMap(host);
    expect(view.getByRole("button", { name: "Stempelpinsel (B)" })).toBeTruthy();
    cleanup();
    const ja = await renderMap(createFakeHost({ language: "ja", assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] }));
    expect(ja.getByRole("button", { name: "スタンプブラシ (B)" })).toBeTruthy();
  });
});

describe("the way into the tileset editor", () => {
  afterEach(cleanup);

  test("the dock opens a tileset of its own in the editor, on the tile it points at", async () => {
    const host = createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
    const head = MAP_CONTENT.head as { readonly tilesets: readonly Readonly<Record<string, unknown>>[] };
    const embedded = head.tilesets[0]?.embedded;
    const tileset = host.server.add({ module: "core.map", type: "tileset", name: "Meadow", content: embedded });
    const content = { ...MAP_CONTENT, head: { ...head, tilesets: [{ firstGid: 1, source: "meadow.tsx", tileset: { document: tileset.summary.id }, tileCount: 16 }] } };
    const view = await renderView(TestedMap, { documentType: MAP, content: content as unknown as typeof MAP_CONTENT, parted: true, module: definition, host });
    await view.host.clock.advance(0);
    await view.findByRole("application");
    await view.user.click(view.getByRole("tab", { name: "Tilesets" }));
    await view.host.clock.advance(100);
    await view.host.clock.advance(100);
    const palette = await view.findByRole("group", { name: /^Tiles of/ });
    fireEvent.keyDown(palette, { key: "ArrowRight" });
    fireEvent.keyDown(palette, { key: "ArrowRight" });
    await view.user.click(view.getByRole("button", { name: "Edit tile 1 in the tileset editor" }));
    expect(view.host.openedDocuments.at(-1)).toEqual({ documentId: tileset.summary.id, intent: { tile: "1" } });
    await view.user.click(view.getByRole("button", { name: /^Edit the tileset/ }));
    expect(view.host.openedDocuments.at(-1)?.documentId).toBe(tileset.summary.id);
  });
});
