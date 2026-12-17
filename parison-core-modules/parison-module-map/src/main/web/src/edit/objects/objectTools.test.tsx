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
 * Tests of the object tools in the map view against the SDK's fake host: the rail on an object layer, placing by the
 * keyboard, moving, duplicating and deleting the selection as labeled steps, the bar's fields, and a locked layer.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { ReferenceUsesAnswer } from "@parison/module-sdk";
import { act, cleanup, fireEvent, waitFor, within } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { MAP } from "../../documents.ts";
import definition from "../../index.ts";
import { StageEnvironmentContext } from "../../view/context.ts";
import { fakeStage, MAP_CONTENT, SHEET } from "../../view/fixture.test-support.ts";
import { MapView } from "../../view/MapView.tsx";

/** The door of the fixture, at 32, 32 on the layer Places. */
const DOOR = "019a0000-0000-7000-8000-0000000000d1";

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
 * Returns the fixture with the layer Places unlocked, or as it is.
 *
 * @param unlocked - whether to unlock Places
 * @returns the content
 */
function content(unlocked: boolean): typeof MAP_CONTENT {
  if (!unlocked) {
    return MAP_CONTENT;
  }
  const head = MAP_CONTENT.head as { readonly layers: readonly Record<string, unknown>[] };
  return { ...MAP_CONTENT, head: { ...head, layers: head.layers.map((layer) => (layer.id === "places" ? { ...layer, locked: false } : layer)) } } as typeof MAP_CONTENT;
}

/**
 * Renders the map view over the fixture, with Places as the active layer.
 *
 * @param unlocked - whether Places is unlocked
 * @returns the rendered view
 */
async function renderMap(unlocked = true): Promise<Awaited<ReturnType<typeof renderView>>> {
  const view = await renderView(TestedMap, {
    documentType: MAP,
    content: content(unlocked),
    parted: true,
    module: definition,
    host: createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }], references: { "core.map/location": {} } }),
  });
  await view.host.clock.advance(0);
  await view.findByRole("application");
  await view.user.click(view.getByRole("treeitem", { name: /^Places/ }));
  await view.host.clock.advance(0);
  return view;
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
 * Returns the object operations the test sent.
 *
 * @param view - the rendered view
 * @returns the kinds and payloads, in order
 */
function sentObjects(view: Awaited<ReturnType<typeof renderView>>): { readonly kind: string; readonly data: Record<string, unknown> }[] {
  return view.host.live
    .sent(view.documentId)
    .filter((op) => op.kind.startsWith("objects."))
    .map((op) => ({ kind: op.kind, data: op.data as Record<string, unknown> }));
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

describe("object tools on the map", () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
  });

  test("an object layer brings Tiled's object tools to the rail, with their keys", async () => {
    const view = await renderMap();
    const rail = view.getByRole("toolbar", { name: "Tools" });
    for (const name of ["Select objects (S)", "Rectangle (R)", "Point (I)", "Ellipse (C)", "Polygon (P)", "Polyline (L)", "Tile object (T)", "Text (E)"]) {
      expect(within(rail).getByRole("button", { name })).toBeTruthy();
    }
    expect(within(rail).queryByRole("button", { name: "Stamp brush (B)" })).toBeNull();
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "r" });
    expect(within(rail).getByRole("button", { name: "Rectangle (R)" }).getAttribute("aria-pressed")).toBe("true");
    const bar = view.getByRole("toolbar", { name: "Object options" });
    expect(within(bar).getByText("Placing on Places")).toBeTruthy();
    expect(within(bar).getByRole("radio", { name: "Cells" }).getAttribute("aria-checked")).toBe("true");
  });

  test("I reads the cell while a look tool is active, and picks the point tool only from an object tool", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    const rail = view.getByRole("toolbar", { name: "Tools" });
    walkTo(map, 2, 2);
    fireEvent.keyDown(map, { key: "i" });
    await view.host.clock.advance(100);
    expect(within(rail).getByRole("button", { name: "Point (I)" }).getAttribute("aria-pressed")).toBe("false");
    const spoken = (): string => view.container.ownerDocument.querySelector("[aria-live='polite'][aria-atomic='true']:not([data-edit-announcement])")?.textContent ?? "";
    await waitFor(() => expect(spoken()).toMatch(/^Cell 2, 2\./));
    fireEvent.keyDown(map, { key: "s" });
    fireEvent.keyDown(map, { key: "i" });
    expect(within(rail).getByRole("button", { name: "Point (I)" }).getAttribute("aria-pressed")).toBe("true");
  });

  test("a rectangle is placed by two presses of Enter, live, with its words, and selected", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "r" });
    walkTo(map, 5, 6);
    fireEvent.keyDown(map, { key: "Enter" });
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    const created = sentObjects(view);
    expect(created.map((op) => op.kind)).toEqual(["objects.create"]);
    expect(created[0]?.data.layer).toBe("places");
    const object = created[0]?.data.object as Record<string, unknown>;
    // The box covers the cells from 5, 6 to 7, 6, both included.
    expect({ x: object.x, y: object.y, width: object.width, height: object.height }).toEqual({ x: 80, y: 96, width: 48, height: 16 });
    expect(typeof object.order).toBe("string");
    await waitFor(() => expect(said(view)).toContain("Placed a rectangle on Places"));
    expect(within(view.getByRole("toolbar", { name: "Object options" })).getByText("1 object selected")).toBeTruthy();
  });

  test("the selection moves by the arrow keys as one labeled step, and Ctrl+D duplicates it a cell further", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "s" });
    walkTo(map, 2, 2);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(0);
    const bar = view.getByRole("toolbar", { name: "Object options" });
    expect(within(bar).getByText("1 object selected")).toBeTruthy();
    fireEvent.keyDown(map, { key: "ArrowRight" });
    await view.host.clock.advance(100);
    const moved = sentObjects(view);
    expect(moved.map((op) => op.kind)).toEqual(["objects.update"]);
    expect(moved[0]?.data.id).toBe(DOOR);
    expect(moved[0]?.data.changes).toEqual({ x: 48, y: 32 });
    await waitFor(() => expect(view.getByRole("button", { name: "Undo: Moved 1 object" })).toBeTruthy());

    fireEvent.keyDown(map, { key: "d", ctrlKey: true });
    await view.host.clock.advance(100);
    const copy = sentObjects(view).at(-1);
    expect(copy?.kind).toBe("objects.create");
    expect((copy?.data.object as Record<string, unknown>).name).toBe("Bakery door");
    expect((copy?.data.object as Record<string, unknown>).x).toBe(64);
    expect((copy?.data.object as Record<string, unknown>).tmxId).toBeUndefined();
    expect(String(copy?.data.stroke)).toMatch(/^paste-/);
  });

  test("the bar's fields move the selected object, and Delete deletes it as one step", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "s" });
    walkTo(map, 2, 2);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(0);
    const field = view.getByRole("textbox", { name: "Position of the selected object: Y" });
    await act(async () => {
      fireEvent.change(field, { target: { value: "80" } });
      fireEvent.keyDown(field, { key: "Enter" });
    });
    await view.host.clock.advance(100);
    expect(sentObjects(view).at(-1)?.data.changes).toEqual({ y: 80 });
    fireEvent.keyDown(map, { key: "Delete" });
    await view.host.clock.advance(100);
    expect(sentObjects(view).at(-1)?.kind).toBe("objects.delete");
    await waitFor(() => expect(said(view)).toContain("Deleted 1 object"));
  });

  test("a bar field typed and not left is not shown as saved and moves the object when the page goes away; text that is no number stays", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "s" });
    walkTo(map, 2, 2);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(0);
    const field = view.getByRole("textbox", { name: "Position of the selected object: Y" });
    fireEvent.change(field, { target: { value: "8a" } });
    expect(view.document.handle.saveState.status).toBe("pending");
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(100);
    expect(sentObjects(view)).toEqual([]);
    expect((field as HTMLInputElement).value).toBe("8a");
    expect(view.document.handle.saveState.status).toBe("pending");
    fireEvent.change(field, { target: { value: "80" } });
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(100);
    expect(sentObjects(view).at(-1)?.data.changes).toEqual({ y: 80 });
  });

  test("a delete the server refuses because other documents use the object is said, and the object stays", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "s" });
    walkTo(map, 2, 2);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(0);
    view.host.live.rejectNext("in-use");
    fireEvent.keyDown(map, { key: "Delete" });
    await view.host.clock.advance(100);
    expect(sentObjects(view).at(-1)?.kind).toBe("objects.delete");
    await waitFor(() => expect(view.host.toasts.map((toast) => toast.message).some((message) => /Not deleted: something still uses this object as a place, on this map or in another document/.test(message))).toBe(true));
    // The refused delete is taken back: the door is there to select again.
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(0);
    expect(within(view.getByRole("toolbar", { name: "Object options" })).getByText("1 object selected")).toBeTruthy();
  });

  test("the inspector says where a place is used, its map included, and the refused delete points there", async () => {
    const view = await renderMap();
    const answer: ReferenceUsesAnswer = { inUse: true, documents: [{ id: "other-map", module: "core.map", type: "map", name: "Sonnenbach 0 1", location: "" }], inTrash: false };
    view.host.setReferences("core.map/location", { [`${view.documentId}#${DOOR}`]: answer });
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "s" });
    walkTo(map, 2, 2);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(0);
    const form = await view.findByRole("form", { name: "Object fields" });
    const used = await within(form).findByRole("group", { name: "Used in" });
    expect(used.textContent).toContain("Used in 1 document");
    expect(within(used).getByRole("button", { name: "Open Sonnenbach 0 1" })).toBeTruthy();
    view.host.live.rejectNext("in-use");
    fireEvent.keyDown(map, { key: "Delete" });
    await view.host.clock.advance(100);
    await waitFor(() => expect(view.host.toasts.map((toast) => toast.message)).toContain("Not deleted: something still uses this object as a place, on this map or in another document. Its “Used in” list shows where."));
  });

  test("the right button moves the map with an object tool: it selects, places and sends nothing, and opens no menu", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    for (const key of ["s", "r", "i"]) {
      fireEvent.keyDown(map, { key });
      fireEvent.pointerDown(map, { clientX: 40, clientY: 40, button: 2, buttons: 2, pointerId: 7 });
      fireEvent.pointerMove(map, { clientX: 90, clientY: 70, button: 2, buttons: 2, pointerId: 7 });
      fireEvent.pointerUp(map, { clientX: 90, clientY: 70, button: 2, buttons: 0, pointerId: 7 });
      expect(fireEvent.contextMenu(map, { clientX: 90, clientY: 70 })).toBe(false);
    }
    await view.host.clock.advance(100);
    expect(sentObjects(view)).toEqual([]);
    expect(within(view.getByRole("toolbar", { name: "Object options" })).queryByText("1 object selected")).toBeNull();
  });

  test("on an isometric map, objects are placed in Tiled's projected space, a cell height along both axes", async () => {
    const base = content(true);
    const view = await renderView(TestedMap, {
      documentType: MAP,
      content: { ...base, head: { ...(base.head as object), orientation: "isometric", tileWidth: 32, tileHeight: 16 } } as typeof MAP_CONTENT,
      parted: true,
      module: definition,
      host: createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] }),
    });
    await view.host.clock.advance(0);
    await view.findByRole("application");
    await view.user.click(view.getByRole("treeitem", { name: /^Places/ }));
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "r" });
    walkTo(map, 5, 6);
    fireEvent.keyDown(map, { key: "Enter" });
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    const object = sentObjects(view).at(-1)?.data.object as Record<string, unknown>;
    // The cells 5 to 7 of row 6 are 16 units each along the grid's diagonals, not the 32 pixels of a tile's width.
    expect({ x: object.x, y: object.y, width: object.width, height: object.height }).toEqual({ x: 80, y: 96, width: 48, height: 16 });
  });

  test("a bar too narrow for its buttons folds order, clipboard and snap into a menu, and keeps Delete and Clear selection", async () => {
    // The browser lays the bar out; here its row reports a fixed room and needs more while anything is unfolded.
    const scroll = Object.getOwnPropertyDescriptor(HTMLElement.prototype, "scrollWidth");
    const client = Object.getOwnPropertyDescriptor(HTMLElement.prototype, "clientWidth");
    Object.defineProperty(HTMLElement.prototype, "clientWidth", { configurable: true, get(this: HTMLElement) { return this.hasAttribute("data-object-bar-row") ? 600 : 0; } });
    Object.defineProperty(HTMLElement.prototype, "scrollWidth", {
      configurable: true,
      get(this: HTMLElement) {
        return this.hasAttribute("data-object-bar-row") ? (this.querySelector("[data-fold]") === null ? 600 : 1200) : 0;
      },
    });
    try {
      const view = await renderMap();
      const map = view.getByRole("application");
      fireEvent.keyDown(map, { key: "s" });
      walkTo(map, 2, 2);
      fireEvent.keyDown(map, { key: "Enter" });
      await view.host.clock.advance(0);
      const bar = view.getByRole("toolbar", { name: "Object options" });
      expect(within(bar).getByRole("button", { name: "Delete (Delete)" })).toBeTruthy();
      expect(within(bar).getByRole("button", { name: "Clear selection (Escape)" })).toBeTruthy();
      expect(within(bar).queryByRole("button", { name: "Raise (Page Up)" })).toBeNull();
      expect(within(bar).queryByRole("radiogroup", { name: "Snap" })).toBeNull();
      await view.user.click(within(bar).getByRole("button", { name: "More object actions" }));
      expect(await view.findByRole("menuitem", { name: "Raise (Page Up)" })).toBeTruthy();
      expect(view.getByRole("menuitem", { name: "Copy (Ctrl+C)" })).toBeTruthy();
      expect(view.getByRole("menuitemradio", { name: "Cells" }).getAttribute("aria-checked")).toBe("true");
      await view.user.click(view.getByRole("menuitem", { name: "Duplicate (Ctrl+D)" }));
      await view.host.clock.advance(100);
      expect(sentObjects(view).at(-1)?.kind).toBe("objects.create");
    } finally {
      Object.defineProperty(HTMLElement.prototype, "scrollWidth", scroll ?? { configurable: true, value: 0 });
      Object.defineProperty(HTMLElement.prototype, "clientWidth", client ?? { configurable: true, value: 0 });
    }
  });

  test("copy and cut chosen from the folded bar's menu leave the focus on the menu's button", async () => {
    const scroll = Object.getOwnPropertyDescriptor(HTMLElement.prototype, "scrollWidth");
    const client = Object.getOwnPropertyDescriptor(HTMLElement.prototype, "clientWidth");
    Object.defineProperty(HTMLElement.prototype, "clientWidth", { configurable: true, get(this: HTMLElement) { return this.hasAttribute("data-object-bar-row") ? 600 : 0; } });
    Object.defineProperty(HTMLElement.prototype, "scrollWidth", {
      configurable: true,
      get(this: HTMLElement) {
        return this.hasAttribute("data-object-bar-row") ? (this.querySelector("[data-fold]") === null ? 600 : 1200) : 0;
      },
    });
    try {
      const view = await renderMap();
      const map = view.getByRole("application");
      fireEvent.keyDown(map, { key: "s" });
      walkTo(map, 2, 2);
      fireEvent.keyDown(map, { key: "Enter" });
      await view.host.clock.advance(0);
      const bar = view.getByRole("toolbar", { name: "Object options" });
      const more = within(bar).getByRole("button", { name: "More object actions" });
      await view.user.click(more);
      await view.user.click(await view.findByRole("menuitem", { name: "Copy (Ctrl+C)" }));
      await view.host.clock.advance(0);
      expect(document.activeElement).toBe(within(bar).getByRole("button", { name: "More object actions" }));
      await view.user.click(within(bar).getByRole("button", { name: "More object actions" }));
      await view.user.click(await view.findByRole("menuitem", { name: "Cut (Ctrl+X)" }));
      await view.host.clock.advance(100);
      const after = within(bar).getByRole("button", { name: "More object actions" });
      expect(document.activeElement).toBe(after);
    } finally {
      Object.defineProperty(HTMLElement.prototype, "scrollWidth", scroll ?? { configurable: true, value: 0 });
      Object.defineProperty(HTMLElement.prototype, "clientWidth", client ?? { configurable: true, value: 0 });
    }
  });

  test("the bar says the select tool selects on the layer, the class reads as in Places, and the keys are the layer's", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "s" });
    const bar = view.getByRole("toolbar", { name: "Object options" });
    expect(within(bar).getByText("Selecting on Places")).toBeTruthy();
    const keys = document.getElementById(map.getAttribute("aria-describedby") ?? "")?.textContent ?? "";
    expect(keys).toContain("Objects:");
    expect(keys).not.toContain("Painting:");
    walkTo(map, 2, 2);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(0);
    const form = await view.findByRole("form", { name: "Object fields" });
    expect((within(form).getByRole("combobox", { name: "Class" }) as HTMLInputElement).value).toBe("Door");
  });

  test("a place chosen in Places is selected for editing on its layer", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("treeitem", { name: /^Places/ }));
    await view.user.click(view.getByRole("tab", { name: "Places" }));
    await view.user.click(await view.findByRole("button", { name: /Bakery door/ }));
    await view.host.clock.advance(0);
    const bar = view.getByRole("toolbar", { name: "Object options" });
    expect(within(bar).getByText("1 object selected")).toBeTruthy();
    fireEvent.keyDown(view.getByRole("application"), { key: "Delete" });
    await view.host.clock.advance(100);
    expect(sentObjects(view).at(-1)?.kind).toBe("objects.delete");
  });

  test("a locked object layer says so in the bar and changes nothing", async () => {
    const view = await renderMap(false);
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "s" });
    const bar = view.getByRole("toolbar", { name: "Object options" });
    expect(within(bar).getByText("Places is locked")).toBeTruthy();
    walkTo(map, 2, 2);
    fireEvent.keyDown(map, { key: "Enter" });
    fireEvent.keyDown(map, { key: "r" });
    fireEvent.keyDown(map, { key: "Enter" });
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    expect(sentObjects(view)).toEqual([]);
    await waitFor(() => expect(said(view)).toContain("Places is locked in the map"));
  });
});
