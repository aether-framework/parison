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
 * Tests of managing layers in the map view as a Tiled user does it, against the SDK's fake host: adding with the menu
 * and Ctrl+Shift+N, renaming in place, deleting with Delete and taking it back, raising and lowering into and out of
 * groups, dragging with a drop line, duplicating with the content, the properties in the inspector, two people
 * changing the same layer, and edits on a layer someone else deleted.
 *
 * @packageDocumentation
 */

import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor, within } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, onTestFinished, test, vi } from "vitest";

import { MAP } from "../../documents.ts";
import definition from "../../index.ts";
import { StageEnvironmentContext } from "../context.ts";
import { fakeStage, MAP_CONTENT, SHEET } from "../fixture.test-support.ts";
import { MapView } from "../MapView.tsx";

/** The rendered view. */
type View = Awaited<ReturnType<typeof renderView>>;

/** A layer of the stored head, as far as the tests read it. */
interface StoredLayer {
  readonly id: string;
  readonly name: string;
  readonly kind: string;
  readonly tmxId?: number;
  readonly locked?: boolean;
  readonly visible?: boolean;
  readonly opacity?: number;
  readonly offsetX?: number;
  readonly layers?: readonly StoredLayer[];
}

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
 * Renders the map and opens the layers panel.
 *
 * @param host - the host, an editor's by default
 * @returns the view
 */
async function renderMap(host?: FakeHost): Promise<View> {
  const view = await renderView(TestedMap, {
    documentType: MAP,
    content: MAP_CONTENT,
    parted: true,
    module: definition,
    host: host ?? createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] }),
  });
  await view.host.clock.advance(0);
  await view.findByRole("application");
  await view.user.click(view.getByRole("tab", { name: "Layers" }));
  return view;
}

/**
 * Lets the parts store save and the view read again.
 *
 * @param view - the view
 * @param seconds - how many seconds pass
 */
async function settle(view: View, seconds = 6): Promise<void> {
  for (let step = 0; step < seconds; step++) {
    await view.host.clock.advance(1000);
  }
}

/**
 * Returns the stored head.
 *
 * @param view - the view
 * @returns the head
 */
function storedHead(view: View): { readonly layers: readonly StoredLayer[]; readonly nextLayerId?: number; readonly nextObjectId?: number } {
  return (view.host.server.get(view.documentId)?.content as { readonly head: { readonly layers: readonly StoredLayer[] } }).head;
}

/**
 * Lists the stored layers as the panel shows them: the topmost first, groups before what they hold, each name indented
 * by its depth.
 *
 * @param view - the view
 * @returns the names
 */
function storedTree(view: View): string[] {
  const out: string[] = [];
  const walk = (layers: readonly StoredLayer[], depth: number): void => {
    for (const layer of [...layers].reverse()) {
      out.push(`${"  ".repeat(depth)}${layer.name}`);
      walk(layer.layers ?? [], depth + 1);
    }
  };
  walk(storedHead(view).layers, 0);
  return out;
}

/**
 * Finds a stored layer by name.
 *
 * @param view - the view
 * @param name - the name
 * @returns the layer, or `undefined`
 */
function stored(view: View, name: string): StoredLayer | undefined {
  const walk = (layers: readonly StoredLayer[]): StoredLayer | undefined => {
    for (const layer of layers) {
      const found = layer.name === name ? layer : walk(layer.layers ?? []);
      if (found !== undefined) {
        return found;
      }
    }
    return undefined;
  };
  return walk(storedHead(view).layers);
}

/**
 * Returns the panel's rows as the person reads them.
 *
 * @param view - the view
 * @returns the names of the rows, the topmost first
 */
function rowNames(view: View): string[] {
  return view.getAllByRole("treeitem").map((row) => row.querySelector(".truncate")?.textContent ?? "");
}

/**
 * Returns the row of a layer.
 *
 * @param view - the view
 * @param name - the layer's name
 * @returns the row
 */
function row(view: View, name: string): HTMLElement {
  return view.getByRole("treeitem", { name: new RegExp(`^${name}`, "u") });
}

/**
 * Takes the latest step back with the painting bar's Undo button, the same history as Ctrl+Z.
 *
 * @param view - the view
 * @param label - the step's words
 */
async function undo(view: View, label: string): Promise<void> {
  fireEvent.keyDown(view.getByRole("application"), { key: "b" });
  if (view.queryByRole("button", { name: `Undo: ${label}` }) === null) {
    // On an object layer the object tools carry the same Undo.
    fireEvent.keyDown(view.getByRole("application"), { key: "s" });
  }
  await view.user.click(view.getByRole("button", { name: `Undo: ${label}` }));
  await view.host.clock.advance(100);
}

describe("layers are managed as in Tiled", () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
    vi.restoreAllMocks();
  });

  // Alone this takes 1.3 s: 0.4 s for the first render of the file, which loads what every later test reuses, 0.4 s for
  // two menus and 0.2 s for the undo. Beside the other suites on a busy machine it has needed more than the usual 10 s.
  test("three new layers from the menu and Ctrl+Shift+N land above the active one, named and numbered as Tiled does", async () => {
    const view = await renderMap();
    expect(row(view, "Ground").getAttribute("aria-selected"), "Ground is active").toBe("true");
    const bar = view.getByRole("toolbar", { name: "Layer actions" });
    await view.user.click(within(bar).getByRole("button", { name: "New layer" }));
    await view.user.click(await view.findByRole("menuitem", { name: /^Tile layer/ }));
    expect(rowNames(view)).toEqual(["Places", "Walkable", "Snow", "Terrain", "Tile Layer 3", "Ground"]);
    expect(row(view, "Tile Layer 3").getAttribute("aria-selected"), "the new layer is the active one").toBe("true");
    fireEvent.keyDown(view.getByRole("application"), { key: "N", ctrlKey: true, shiftKey: true });
    // Chrome keeps Ctrl+Shift+N for itself; Alt+Shift+N does the same.
    fireEvent.keyDown(view.getByRole("application"), { key: "N", code: "KeyN", altKey: true, shiftKey: true });
    await view.user.click(within(bar).getByRole("button", { name: "New layer" }));
    await view.user.click(await view.findByRole("menuitem", { name: /^Object layer/ }));
    expect(rowNames(view)).toEqual(["Places", "Walkable", "Snow", "Terrain", "Object Layer 2", "Tile Layer 5", "Tile Layer 4", "Tile Layer 3", "Ground"]);
    await settle(view);
    expect(storedTree(view)).toEqual(["Places", "Walkable", "Snow", "Terrain", "  Object Layer 2", "  Tile Layer 5", "  Tile Layer 4", "  Tile Layer 3", "  Ground"]);
    const tmxIds = ["Tile Layer 3", "Tile Layer 4", "Tile Layer 5", "Object Layer 2"].map((name) => stored(view, name)?.tmxId);
    expect(tmxIds).toEqual([1, 2, 3, 4]);
    expect(storedHead(view).nextLayerId).toBe(5);
    expect(stored(view, "Tile Layer 3")).toMatchObject({ kind: "TILES", width: 40, height: 40, visible: true, locked: false, opacity: 1, data: { encoding: "csv" } });
    // Each one is a step of the person's undo, the latest first.
    await undo(view, "Added Object Layer 2");
    await settle(view);
    expect(stored(view, "Object Layer 2")).toBeUndefined();
    expect(stored(view, "Tile Layer 5")).toBeDefined();
  }, patience(30_000));

  test("a double click renames in place: Enter keeps the name, Escape the old one, and F2 opens the field from the keyboard", async () => {
    const view = await renderMap();
    await view.user.dblClick(row(view, "Snow"));
    const field = view.getByRole("textbox", { name: "New name of Snow" });
    await view.user.clear(field);
    await view.user.type(field, "Winter{Enter}");
    expect(rowNames(view)).toContain("Winter");
    row(view, "Winter").focus();
    fireEvent.keyDown(row(view, "Winter"), { key: "F2" });
    const again = view.getByRole("textbox", { name: "New name of Winter" });
    await view.user.type(again, "x{Escape}");
    expect(view.queryByRole("textbox")).toBeNull();
    expect(rowNames(view)).toContain("Winter");
    expect(view.container.ownerDocument.activeElement, "the focus is back on the row").toBe(row(view, "Winter"));
    await settle(view);
    expect(stored(view, "Winter")?.id).toBe("snow");
  });

  test("Delete in the panel deletes without asking, offers Undo, keeps the content stored, and the neighbor becomes active", async () => {
    const view = await renderMap();
    row(view, "Ground").focus();
    fireEvent.keyDown(row(view, "Ground"), { key: "Delete" });
    expect(view.queryByRole("dialog")).toBeNull();
    expect(rowNames(view)).not.toContain("Ground");
    await settle(view);
    expect(stored(view, "Ground")).toBeUndefined();
    const parts = (view.host.server.get(view.documentId)?.content as { readonly parts: Readonly<Record<string, unknown>> }).parts;
    expect(Object.keys(parts), "the deleted layer's cells stay stored for an undo").toContain("tiles/ground/0,0");
    const toast = view.host.toasts.find((each) => each.message === "Deleted Ground");
    expect(toast?.action?.label).toBe("Undo");
    // The group that held it is what remains around it: it becomes the active layer.
    expect(row(view, "Terrain").getAttribute("aria-selected")).toBe("true");
    await undo(view, "Deleted Ground");
    await settle(view);
    expect(storedTree(view)).toEqual(["Places", "Walkable", "Snow", "Terrain", "  Ground"]);
  });

  test("an object layer with places in use stays, and a dialog names the documents and opens them", async () => {
    const quest = { id: "quest-1", module: "acme.quest", type: "quest", name: "Bakery", location: "Village" };
    const view = await renderMap(
      createFakeHost({
        assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }],
        layerUses: { places: { inUse: true, documents: [quest], inTrash: false } },
      }),
    );
    row(view, "Places").focus();
    fireEvent.keyDown(row(view, "Places"), { key: "Delete" });
    const dialog = await view.findByRole("dialog", { name: "Places is still in use" });
    expect(within(dialog).getByRole("button", { name: "Open Bakery" })).toBeTruthy();
    await settle(view);
    expect(stored(view, "Places"), "nothing is deleted").toBeDefined();
    await view.user.click(within(dialog).getAllByRole("button", { name: "Close" })[0] as HTMLElement);
    expect(view.queryByRole("dialog")).toBeNull();
    expect(view.container.ownerDocument.activeElement, "the focus is back on the row").toBe(row(view, "Places"));
  });

  test("an object layer no document uses goes as any other layer", async () => {
    const view = await renderMap();
    row(view, "Places").focus();
    fireEvent.keyDown(row(view, "Places"), { key: "Delete" });
    await waitFor(() => expect(rowNames(view)).not.toContain("Places"));
    expect(view.queryByRole("dialog")).toBeNull();
    await settle(view);
    expect(stored(view, "Places")).toBeUndefined();
  });

  test("Ctrl+Shift+Up and Down raise and lower a layer, out of its group and into the next one", async () => {
    const view = await renderMap();
    row(view, "Ground").focus();
    fireEvent.keyDown(row(view, "Ground"), { key: "ArrowUp", ctrlKey: true, shiftKey: true });
    expect(rowNames(view)).toEqual(["Places", "Walkable", "Snow", "Ground", "Terrain"]);
    fireEvent.keyDown(row(view, "Ground"), { key: "ArrowDown", ctrlKey: true, shiftKey: true });
    expect(rowNames(view)).toEqual(["Places", "Walkable", "Snow", "Terrain", "Ground"]);
    fireEvent.keyDown(row(view, "Snow"), { key: "ArrowDown", ctrlKey: true, shiftKey: true });
    expect(rowNames(view), "into the group below, at its top").toEqual(["Places", "Walkable", "Terrain", "Snow", "Ground"]);
    await settle(view);
    expect(storedTree(view)).toEqual(["Places", "Walkable", "Terrain", "  Snow", "  Ground"]);
    expect(view.container.ownerDocument.activeElement).toBe(row(view, "Snow"));
  });

  test("dragging a row shows a line where it lands and frames a group that takes it in", async () => {
    const view = await renderMap();
    // The rows are 28 pixels high, one under the other, the topmost at 0.
    vi.spyOn(HTMLElement.prototype, "getBoundingClientRect").mockImplementation(function (this: HTMLElement) {
      const rows = [...this.ownerDocument.querySelectorAll("[role='treeitem']")];
      const index = rows.indexOf(this);
      const top = index < 0 ? 0 : index * 28;
      return { top, bottom: top + (index < 0 ? 0 : 28), left: 0, right: 300, width: 300, height: index < 0 ? 0 : 28, x: 0, y: top, toJSON: () => ({}) } as DOMRect;
    });
    const tree = view.getByRole("tree");
    // A mouse drag: a press of another pointer that stays on a row is a touch's long press, which opens the row's
    // actions after 700 ms of real time, and would on a slow machine.
    // Places (row 0) dragged into the middle of Terrain (row 3): the group is framed.
    fireEvent.pointerDown(row(view, "Places"), { clientY: 10, button: 0, buttons: 1, pointerId: 3, pointerType: "mouse" });
    fireEvent.pointerMove(tree, { clientY: 3 * 28 + 14, buttons: 1, pointerId: 3 });
    expect(row(view, "Terrain").getAttribute("data-drop")).toBe("into");
    // Right above Walkable, where it is already, nothing shows; on its lower half, a line below it.
    fireEvent.pointerMove(tree, { clientY: 28 + 4, buttons: 1, pointerId: 3 });
    expect(row(view, "Walkable").getAttribute("data-drop")).toBeNull();
    fireEvent.pointerMove(tree, { clientY: 28 + 20, buttons: 1, pointerId: 3 });
    expect(row(view, "Walkable").getAttribute("data-drop")).toBe("below");
    expect(row(view, "Walkable").querySelector("[data-drop-line]")).not.toBeNull();
    // Escape lets go of the drag: nothing moves.
    fireEvent.keyDown(globalThis.document.body, { key: "Escape" });
    fireEvent.pointerUp(tree, { clientY: 28 + 20, pointerId: 3 });
    expect(rowNames(view)).toEqual(["Places", "Walkable", "Snow", "Terrain", "Ground"]);
    // A real drop into the group.
    fireEvent.pointerDown(row(view, "Places"), { clientY: 10, button: 0, buttons: 1, pointerId: 4, pointerType: "mouse" });
    fireEvent.pointerMove(tree, { clientY: 3 * 28 + 14, buttons: 1, pointerId: 4 });
    fireEvent.pointerUp(tree, { clientY: 3 * 28 + 14, pointerId: 4 });
    expect(rowNames(view)).toEqual(["Walkable", "Snow", "Terrain", "Places", "Ground"]);
    await settle(view);
    expect(storedTree(view)).toEqual(["Walkable", "Snow", "Terrain", "  Places", "  Ground"]);
    await undo(view, "Moved Places");
    await settle(view);
    expect(storedTree(view)).toEqual(["Places", "Walkable", "Snow", "Terrain", "  Ground"]);
  });

  test("Ctrl+Shift+D duplicates a layer above itself with its cells, as Tiled names the copy", async () => {
    const view = await renderMap();
    fireEvent.keyDown(view.getByRole("application"), { key: "D", ctrlKey: true, shiftKey: true });
    await waitFor(() => expect(rowNames(view)).toContain("Ground copy"));
    expect(rowNames(view)).toEqual(["Places", "Walkable", "Snow", "Terrain", "Ground copy", "Ground"]);
    await settle(view);
    const copy = stored(view, "Ground copy");
    expect(copy?.id).not.toBe("ground");
    expect(copy?.tmxId).toBe(1);
    const parts = (view.host.server.get(view.documentId)?.content as { readonly parts: Readonly<Record<string, unknown>> }).parts;
    expect(parts[`tiles/${String(copy?.id)}/0,0`], "the cells are copied").toEqual(parts["tiles/ground/0,0"]);
  });

  test("duplicating an object layer gives its objects new ids and the map's next Tiled ids", async () => {
    const view = await renderMap();
    await view.user.pointer({ keys: "[MouseRight]", target: row(view, "Places") });
    await view.user.click(await view.findByRole("menuitem", { name: /^Duplicate/ }));
    await waitFor(() => expect(rowNames(view)).toContain("Places copy"));
    await settle(view);
    const copy = stored(view, "Places copy");
    const parts = (view.host.server.get(view.documentId)?.content as { readonly parts: Readonly<Record<string, Readonly<Record<string, { readonly tmxId: number; readonly name?: string }>>>> }).parts;
    const objects = Object.entries(parts)
      .filter(([key]) => key.startsWith(`objects/${String(copy?.id)}/`))
      .flatMap(([, bucket]) => Object.entries(bucket));
    expect(objects.map(([, object]) => object.name ?? "").sort()).toEqual(["", "Bakery door", "Far tower"]);
    // The copies' ids are new: none is an original's id, whatever random digits it ends with, and no two are the same.
    const originals = new Set(Object.entries(parts).filter(([key]) => key.startsWith("objects/places/")).flatMap(([, bucket]) => Object.keys(bucket)));
    expect(originals.size, "the originals are still stored").toBe(3);
    expect(objects.filter(([id]) => originals.has(id)), "new stable ids").toEqual([]);
    expect(new Set(objects.map(([id]) => id)).size, "one id each").toBe(3);
    expect(objects.map(([, object]) => object.tmxId).sort()).toEqual([4, 5, 6]);
    expect(storedHead(view).nextObjectId).toBe(7);
  });

  test("the context menu holds Tiled's actions, and Properties shows the layer's settings in the inspector, saved for everyone", async () => {
    const view = await renderMap();
    await view.user.pointer({ keys: "[MouseRight]", target: row(view, "Snow") });
    const menu = await view.findByRole("menu", { name: "Actions for Snow" });
    expect(within(menu).getAllByRole("menuitem").map((item) => item.textContent?.replace(/(F2|Ctrl.*|Delete)$/u, "") ?? "")).toEqual([
      "New layer",
      "Rename",
      "Duplicate",
      "Raise",
      "Lower",
      "Group",
      "Lock Snow in the map",
      "Delete",
      "Layer properties",
    ]);
    await view.user.click(within(menu).getByRole("menuitem", { name: "Layer properties" }));
    expect(view.getByRole("tab", { name: "Inspector" }).getAttribute("aria-selected")).toBe("true");
    const opacity = view.getByRole("slider", { name: "Opacity" });
    fireEvent.change(opacity, { target: { value: "40" } });
    fireEvent.pointerUp(opacity);
    const offset = view.getByRole("spinbutton", { name: "Offset X" });
    await view.user.clear(offset);
    await view.user.type(offset, "16{Enter}");
    await view.user.click(view.getByRole("checkbox", { name: "Shown in the map" }));
    await settle(view);
    expect(stored(view, "Snow")).toMatchObject({ opacity: 0.4, offsetX: 16, visible: false });
    await undo(view, "Changed Snow");
    await settle(view);
    expect(stored(view, "Snow")?.visible).toBe(true);
  });

  test("Shift+F10 and the context menu key open a row's actions from the keyboard", async () => {
    const view = await renderMap();
    row(view, "Snow").focus();
    fireEvent.keyDown(row(view, "Snow"), { key: "F10", shiftKey: true });
    expect(await view.findByRole("menu", { name: "Actions for Snow" })).toBeTruthy();
    fireEvent.keyDown(view.container.ownerDocument.activeElement ?? view.container, { key: "Escape" });
    await waitFor(() => expect(view.queryByRole("menu")).toBeNull());
    fireEvent.keyDown(row(view, "Ground"), { key: "ContextMenu" });
    expect(await view.findByRole("menu", { name: "Actions for Ground" })).toBeTruthy();
  });

  test("a reader gets no actions, and a gesture says why", async () => {
    const view = await renderMap(createFakeHost({ role: "VIEWER", assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] }));
    expect(view.queryByRole("toolbar", { name: "Layer actions" })).toBeNull();
    fireEvent.keyDown(row(view, "Snow"), { key: "Delete" });
    expect(rowNames(view)).toContain("Snow");
    expect(view.container.ownerDocument.querySelector("[data-layer-structure]")?.textContent).toBe("Only people who may edit the map change these here.");
  });
});

describe("typing that is not stored yet", () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
    vi.restoreAllMocks();
  });

  /**
   * Opens the inspector of the layer Snow through its context menu.
   *
   * @param view - the view
   */
  async function inspectSnow(view: View): Promise<void> {
    await view.user.pointer({ keys: "[MouseRight]", target: row(view, "Snow") });
    const menu = await view.findByRole("menu", { name: "Actions for Snow" });
    await view.user.click(within(menu).getByRole("menuitem", { name: "Layer properties" }));
  }

  test("a rename typed and not left is not shown as saved and is kept when the page goes away", async () => {
    const view = await renderMap();
    await view.user.dblClick(row(view, "Snow"));
    const field = view.getByRole("textbox", { name: "New name of Snow" });
    await view.user.clear(field);
    await view.user.type(field, "Winter");
    expect(view.document.handle.saveState.status).toBe("pending");
    act(() => view.host.emitActivity("hidden"));
    await settle(view);
    expect(stored(view, "Winter")?.id).toBe("snow");
  });

  test("a layer name, an offset and an opacity not left or let go yet are stored when the page goes away", async () => {
    const view = await renderMap();
    await inspectSnow(view);
    const name = view.getByRole("textbox", { name: "Name" });
    await view.user.clear(name);
    await view.user.type(name, "Winter");
    fireEvent.change(view.getByRole("spinbutton", { name: "Offset X" }), { target: { value: "16" } });
    fireEvent.change(view.getByRole("slider", { name: "Opacity" }), { target: { value: "40" } });
    expect(view.document.handle.saveState.status).toBe("pending");
    act(() => view.host.emitActivity("hidden"));
    await settle(view);
    expect(stored(view, "Winter")).toMatchObject({ id: "snow", offsetX: 16, opacity: 0.4 });
  });

  test("a layer name typed and left by closing the inspector is stored", async () => {
    const view = await renderMap();
    await inspectSnow(view);
    const name = view.getByRole("textbox", { name: "Name" });
    await view.user.clear(name);
    await view.user.type(name, "Winter");
    // The inspector closes without the field being left: the browser sends no blur to a field it removes.
    fireEvent.click(view.getByRole("button", { name: "Close the layer's properties" }));
    expect(view.queryByRole("textbox", { name: "Name" })).toBeNull();
    await settle(view);
    expect(stored(view, "Winter")?.id).toBe("snow");
  });

  /**
   * Deletes the layer Snow as someone else.
   *
   * @param view - the view
   */
  async function deleteSnow(view: View): Promise<void> {
    view.host.server.editPart(
      view.documentId,
      "@head",
      (head) => {
        const before = head as { readonly layers: readonly { readonly id?: unknown }[] };
        return { ...before, layers: before.layers.filter((layer) => layer.id !== "snow") };
      },
      { username: "jona", displayName: "Jona" },
    );
    await settle(view);
  }

  test("a layer name typed in the inspector stays readable when someone else deletes the layer", async () => {
    const view = await renderMap();
    await inspectSnow(view);
    const name = view.getByRole("textbox", { name: "Name" });
    await view.user.clear(name);
    await view.user.type(name, "Winter");
    await deleteSnow(view);
    expect(view.queryByRole("textbox", { name: "Name" })).toBeNull();
    expect(await view.findByText(/Your “Winter” was not stored/)).toBeTruthy();
  });

  test("a layer name typed in the inspector and left after someone else deleted the map stays readable, and is saved once the map is back", async () => {
    const view = await renderMap();
    await inspectSnow(view);
    const field = view.getByRole("textbox", { name: "Name" });
    await view.user.clear(field);
    await view.user.type(field, "Meadow floor");
    const server = view.host.server;
    const kept = server.get(view.documentId);
    server.remove(view.documentId);
    await view.user.tab();
    await settle(view, 10);
    expect(view.document.handle.saveState.status).toBe("failed");
    expect((view.getByRole("textbox", { name: "Name" }) as HTMLInputElement).value).toBe("Meadow floor");
    server.add({ id: view.documentId, module: kept?.summary.module ?? "", type: kept?.summary.type ?? "", content: kept?.content, parted: true, version: kept?.summary.version });
    await settle(view, 70);
    expect(storedTree(view).map((name) => name.trim())).toContain("Meadow floor");
  });

  test("a new name typed in the row is said, with a way to copy it, when someone else deletes the layer", async () => {
    const view = await renderMap();
    await view.user.dblClick(row(view, "Snow"));
    const field = view.getByRole("textbox", { name: "New name of Snow" });
    await view.user.clear(field);
    await view.user.type(field, "Winter");
    await deleteSnow(view);
    await waitFor(() => expect(view.host.toasts.at(-1)?.message).toContain("Your “Winter” was not stored"));
    expect(view.host.toasts.at(-1)?.action?.label).toBe("Copy");
  });
});

describe("two people on the layers", () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
  });

  test("a rename against someone else's rename of the same layer is held, theirs stands, and Keep mine decides", async () => {
    const view = await renderMap();
    await view.user.dblClick(row(view, "Snow"));
    const field = view.getByRole("textbox", { name: "New name of Snow" });
    await view.user.clear(field);
    await view.user.type(field, "Winter{Enter}");
    // Ada's rename reaches the server before this person's save.
    view.host.server.editPart(view.documentId, "@head", (head) => {
      const record = head as { readonly layers: readonly StoredLayer[] };
      return { ...record, layers: record.layers.map((layer) => (layer.id === "snow" ? { ...layer, name: "Frost" } : layer)) };
    }, { username: "ada", displayName: "Ada" });
    await settle(view, 10);
    expect(stored(view, "Frost")?.id, "nothing is overwritten unseen").toBe("snow");
    const list = await view.findByRole("region", { name: "Map changes waiting for your decision" });
    expect(within(list).getByText("You changed the name of Frost, but someone changed it first, so theirs stands for now.")).toBeTruthy();
    await view.user.click(within(list).getByRole("button", { name: "Keep mine" }));
    await settle(view, 10);
    expect(stored(view, "Winter")?.id).toBe("snow");
  });

  test("deleting a layer someone else changed meanwhile is held: the layer stays with their change until the person decides", async () => {
    const view = await renderMap();
    row(view, "Snow").focus();
    fireEvent.keyDown(row(view, "Snow"), { key: "Delete" });
    view.host.server.editPart(view.documentId, "@head", (head) => {
      const record = head as { readonly layers: readonly StoredLayer[] };
      return { ...record, layers: record.layers.map((layer) => (layer.id === "snow" ? { ...layer, opacity: 0.5 } : layer)) };
    }, { username: "ada", displayName: "Ada" });
    await settle(view, 10);
    expect(stored(view, "Snow")?.opacity, "the deletion never takes Ada's change along unseen").toBe(0.5);
    const list = await view.findByRole("region", { name: "Map changes waiting for your decision" });
    expect(within(list).getByText("You deleted Snow, but someone changed it meanwhile, so it stays for now.")).toBeTruthy();
    await view.user.click(within(list).getByRole("button", { name: "Keep mine" }));
    await settle(view, 10);
    expect(storedHead(view).layers.map((layer) => layer.id), "no hole where Snow was").toEqual(["terrain", "walk", "places"]);
    expect(stored(view, "Snow")).toBeUndefined();
  });

  test("a rename another person's decision replaced is said, with an Undo that puts it back", async () => {
    const view = await renderMap();
    await view.user.dblClick(row(view, "Snow"));
    const field = view.getByRole("textbox", { name: "New name of Snow" });
    await view.user.clear(field);
    await view.user.type(field, "Winter{Enter}");
    await settle(view);
    expect(stored(view, "Winter")?.id).toBe("snow");
    // Ada kept her held name over this person's: a decision, saved with the decision's id.
    view.host.server.editPart(view.documentId, "@head", (head) => {
      const record = head as { readonly layers: readonly StoredLayer[] };
      return { ...record, layers: record.layers.map((layer) => (layer.id === "snow" ? { ...layer, name: "Frost" } : layer)) };
    }, { username: "ada", displayName: "Ada" }, "keep_ada-1");
    await settle(view, 4);
    const toast = await waitFor(() => {
      const found = view.host.toasts.find((each) => each.message === "Ada renamed your Winter to Frost.");
      expect(found).toBeDefined();
      return found;
    });
    toast?.action?.run();
    await settle(view);
    expect(stored(view, "Winter")?.id).toBe("snow");
  });

  test("held cells whose replay the server refuses again, before the layer's return is saved, are held again and sent once it is", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("tab", { name: "Tilesets" }));
    const palette = await view.findByRole("group", { name: "Tiles of Meadow" });
    palette.focus();
    fireEvent.keyDown(palette, { key: "Home" });
    fireEvent.keyDown(palette, { key: "Enter" });
    const map = view.getByRole("application");
    map.focus();
    fireEvent.keyDown(map, { key: "b" });
    fireEvent.keyDown(map, { key: "ArrowRight" });
    view.host.live.rejectNext("unknown-layer");
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    view.host.server.editPart(view.documentId, "@head", (head) => {
      const record = head as { readonly layers: readonly StoredLayer[] };
      return { ...record, layers: record.layers.map((layer) => ({ ...layer, ...(layer.layers === undefined ? {} : { layers: layer.layers.filter((inner) => inner.id !== "ground") }) })) };
    }, { username: "ada", displayName: "Ada" });
    view.host.live.resync(view.documentId, ["@head"]);
    await settle(view);
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    const held = await view.findByRole("region", { name: "Painted on a deleted layer" });
    const sentBefore = view.host.live.sent(view.documentId).length;
    // The replay meets the server before the layer's return does once more.
    view.host.live.rejectNext("unknown-layer");
    await view.user.click(within(held).getByRole("button", { name: "Bring Ground back" }));
    await settle(view, 8);
    const replays = view.host.live.sent(view.documentId).slice(sentBefore).filter((op) => op.kind.startsWith("grid."));
    expect(replays.length, "sent again after the refusal").toBeGreaterThanOrEqual(1);
    expect(replays.at(-1)?.rejected ?? null, "the last replay was taken").toBeNull();
    expect(view.queryByRole("region", { name: "Painted on a deleted layer" })).toBeNull();
    expect(stored(view, "Ground")?.id).toBe("ground");
  });

  test("the person who deleted a layer is told when someone else brings it back, and not after their own undo", async () => {
    const view = await renderMap();
    row(view, "Snow").focus();
    fireEvent.keyDown(row(view, "Snow"), { key: "Delete" });
    await settle(view);
    await undo(view, "Deleted Snow");
    await settle(view);
    expect(view.host.toasts.some((each) => each.message.includes("brought back"))).toBe(false);
    row(view, "Snow").focus();
    fireEvent.keyDown(row(view, "Snow"), { key: "Delete" });
    await settle(view);
    const snow = { id: "snow", kind: "TILES", name: "Snow", width: 40, height: 40, variant: { dimension: "season", value: "winter" } };
    view.host.server.editPart(view.documentId, "@head", (head) => {
      const record = head as { readonly layers: readonly StoredLayer[] };
      return { ...record, layers: [...record.layers, snow] };
    }, { username: "ada", displayName: "Ada" });
    view.host.live.resync(view.documentId, ["@head"]);
    await settle(view, 4);
    expect(view.host.toasts.map((each) => each.message)).toContain("Someone brought back Snow, which you had deleted.");
  });

  test("an undo of a rename someone changed since leaves their name and says so", async () => {
    const view = await renderMap();
    await view.user.dblClick(row(view, "Snow"));
    const field = view.getByRole("textbox", { name: "New name of Snow" });
    await view.user.clear(field);
    await view.user.type(field, "Winter{Enter}");
    await settle(view);
    view.host.server.editPart(view.documentId, "@head", (head) => {
      const record = head as { readonly layers: readonly StoredLayer[] };
      return { ...record, layers: record.layers.map((layer) => (layer.id === "snow" ? { ...layer, name: "Frost" } : layer)) };
    }, { username: "ada", displayName: "Ada" });
    view.host.live.resync(view.documentId, ["@head"]);
    await settle(view);
    await waitFor(() => expect(rowNames(view)).toContain("Frost"));
    await undo(view, "Renamed Snow to Winter");
    await settle(view);
    expect(stored(view, "Frost")?.id).toBe("snow");
    expect(view.host.toasts.some((each) => each.message === "Frost was left as it is: someone else changed it since.")).toBe(true);
  });

  for (const headFirst of [true, false]) {
    test(`cells painted offline on a layer someone deleted meanwhile are held with their count after the reconnect${headFirst ? ", the head read before the refusal" : ""}, and survive a reload`, async () => {
      const view = await renderMap();
      await view.user.click(view.getByRole("tab", { name: "Tilesets" }));
      const palette = await view.findByRole("group", { name: "Tiles of Meadow" });
      palette.focus();
      fireEvent.keyDown(palette, { key: "Home" });
      fireEvent.keyDown(palette, { key: "Enter" });
      const map = view.getByRole("application");
      map.focus();
      fireEvent.keyDown(map, { key: "b" });
      view.host.live.setStatus("offline");
      fireEvent.keyDown(map, { key: "ArrowRight" });
      fireEvent.keyDown(map, { key: "Enter" });
      fireEvent.keyDown(map, { key: "ArrowRight" });
      fireEvent.keyDown(map, { key: "Enter" });
      await view.host.clock.advance(200);
      // Ada deletes Ground while this person is offline.
      view.host.server.editPart(view.documentId, "@head", (head) => {
        const record = head as { readonly layers: readonly StoredLayer[] };
        return { ...record, layers: record.layers.map((layer) => ({ ...layer, ...(layer.layers === undefined ? {} : { layers: layer.layers.filter((inner) => inner.id !== "ground") }) })) };
      }, { username: "ada", displayName: "Ada" });
      if (headFirst) {
        view.host.live.resync(view.documentId, ["@head"]);
        await settle(view, 3);
      }
      view.host.live.rejectNext("unknown-layer");
      view.host.live.setStatus("online");
      await settle(view, 4);
      view.host.live.resync(view.documentId, ["@head"]);
      await settle(view, 3);
      await view.user.click(view.getByRole("tab", { name: "Layers" }));
      const held = await view.findByRole("region", { name: "Painted on a deleted layer" });
      expect(within(held).getByText(/^Your last edits there, \d+ cells, are kept here until you decide\.$|^Your last edit there, one cell, is kept here until you decide\.$/u)).toBeTruthy();
      const kept = JSON.parse(view.host.storage?.getItem(`parison.personal.${view.host.person.username}/waiting/core.map/layerHolds/${view.documentId}`) ?? "[]") as { readonly cells: readonly unknown[] }[];
      expect(kept[0]?.cells.length, "the cells are in the browser's storage, so a reload keeps them").toBeGreaterThan(0);
      expect(view.host.person.waiting(), "signing out asks about them").toBe(1);
    });
  }

  test("what an earlier version held for the person is offered again, and another person's or map's is left alone", async () => {
    const first = await renderMap();
    const { documentId } = first;
    first.unmount();
    const host = createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
    const gone = { layerId: "gone", layer: { id: "gone", name: "Cellar", type: "tilelayer" }, place: { parent: null, index: 0 }, below: null, part: "tiles", cells: [[1, 1, 1]], objects: [] };
    const old = `parison.map.layerHolds.v1:${host.person.username}:${documentId}`;
    const others = [`${old}0`, `parison.map.layerHolds.v1:${host.person.username}x:${documentId}`];
    onTestFinished(() => [old, ...others].forEach((key) => localStorage.removeItem(key)));
    [old, ...others].forEach((key) => localStorage.setItem(key, JSON.stringify([gone])));
    const view = await renderMap(host);
    const held = await view.findByRole("region", { name: "Painted on a deleted layer" });
    expect(within(held).getByText("Cellar was deleted while you painted on it.")).toBeTruthy();
    expect(host.person.waiting(), "signing out asks about them from now on").toBe(1);
    expect([old, ...others].map((key) => localStorage.getItem(key) !== null)).toEqual([false, true, true]);
  });

  test("cells painted on a layer someone deleted are held, and bringing it back paints them again", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("tab", { name: "Tilesets" }));
    const palette = await view.findByRole("group", { name: "Tiles of Meadow" });
    palette.focus();
    fireEvent.keyDown(palette, { key: "Home" });
    fireEvent.keyDown(palette, { key: "Enter" });
    const map = view.getByRole("application");
    map.focus();
    fireEvent.keyDown(map, { key: "b" });
    fireEvent.keyDown(map, { key: "ArrowRight" });
    // Ada deleted Ground on the server; this person's view has not heard yet and paints on it.
    view.host.live.rejectNext("unknown-layer");
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    view.host.server.editPart(view.documentId, "@head", (head) => {
      const record = head as { readonly layers: readonly StoredLayer[] };
      return { ...record, layers: record.layers.map((layer) => ({ ...layer, ...(layer.layers === undefined ? {} : { layers: layer.layers.filter((inner) => inner.id !== "ground") }) })) };
    }, { username: "ada", displayName: "Ada" });
    view.host.live.resync(view.documentId, ["@head"]);
    await settle(view);
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    const held = await view.findByRole("region", { name: "Painted on a deleted layer" });
    expect(within(held).getByText("Ground was deleted while you painted on it.")).toBeTruthy();
    expect(within(held).getByText("Your last edit there, one cell, is kept here until you decide.")).toBeTruthy();
    const before = view.host.live.sent(view.documentId).length;
    await view.user.click(within(held).getByRole("button", { name: "Bring Ground back" }));
    await settle(view);
    expect(stored(view, "Ground")?.id).toBe("ground");
    await waitFor(() => expect(view.host.live.sent(view.documentId).length).toBeGreaterThan(before));
    expect(view.queryByRole("region", { name: "Painted on a deleted layer" })).toBeNull();
  });
});

describe("a layer whose places are in use stays", () => {
  /** The document that uses the places. */
  const quest = { id: "quest-1", module: "acme.quest", type: "quest", name: "Bakery", location: "Village" };
  const used = { inUse: true, documents: [quest], inTrash: false };

  afterEach(() => {
    cleanup();
    localStorage.clear();
    vi.restoreAllMocks();
  });

  /**
   * Deletes a layer from its row and lets the question about its uses be answered.
   *
   * @param view - the view
   * @param name - the layer's name
   */
  async function deleteLayer(view: View, name: string): Promise<void> {
    row(view, name).focus();
    fireEvent.keyDown(row(view, name), { key: "Delete" });
    await waitFor(() => expect(rowNames(view)).not.toContain(name));
  }

  /**
   * Adds a layer as another person does.
   *
   * @param view - the view
   * @param id - the layer's id
   * @param name - the layer's name
   */
  function adaAdds(view: View, id: string, name: string): void {
    view.host.server.editPart(view.documentId, "@head", (head) => {
      const record = head as { readonly layers: readonly StoredLayer[] };
      return { ...record, layers: [...record.layers, { id, name, kind: "OBJECTS" }] };
    }, { username: "ada", displayName: "Ada" });
  }

  test("only the used layer comes back: later changes of the person and a colleague's new layer stay, and the message says why", async () => {
    const view = await renderMap();
    await deleteLayer(view, "Places");
    // The quest gets its place on the layer before the deletion is saved.
    view.host.setLayerUses({ places: used });
    await view.user.dblClick(row(view, "Snow"));
    const field = view.getByRole("textbox", { name: "New name of Snow" });
    await view.user.clear(field);
    await view.user.type(field, "Winter{Enter}");
    adaAdds(view, "paths", "Paths");
    await settle(view, 12);
    expect(storedTree(view)).toEqual(["Paths", "Places", "Walkable", "Winter", "Terrain", "  Ground"]);
    expect(rowNames(view)).toEqual(["Paths", "Places", "Walkable", "Winter", "Terrain", "Ground"]);
    expect(view.host.toasts.map((toast) => toast.message)).toContain("Places is back: places on it are still used by Bakery. Your other changes stay.");
    expect(view.host.toasts.some((toast) => /Someone brought back|back as they were/u.test(toast.message))).toBe(false);
  });

  test("taking the deletion back once the layer is there says so, and doing the deletion again brings it back again", async () => {
    const view = await renderMap();
    await deleteLayer(view, "Places");
    view.host.setLayerUses({ places: used });
    await settle(view, 12);
    expect(stored(view, "Places")).toBeDefined();
    await undo(view, "Deleted Places");
    expect(view.host.toasts.at(-1)?.message).toBe("Places is already back.");
    view.host.setLayerUses({});
    await deleteLayer(view, "Places");
    await settle(view);
    expect(stored(view, "Places")).toBeUndefined();
    await undo(view, "Deleted Places");
    await settle(view);
    expect(stored(view, "Places")).toBeDefined();
    view.host.setLayerUses({ places: used });
    await view.user.click(view.getByRole("button", { name: "Redo: Deleted Places" }));
    await settle(view, 12);
    expect(storedTree(view)).toEqual(["Places", "Walkable", "Snow", "Terrain", "  Ground"]);
  });

  test("taking back the new layer a document uses by now brings it back alone", async () => {
    const view = await renderMap();
    const bar = view.getByRole("toolbar", { name: "Layer actions" });
    await view.user.click(within(bar).getByRole("button", { name: "New layer" }));
    await view.user.click(await view.findByRole("menuitem", { name: /^Object layer/ }));
    await settle(view);
    const id = stored(view, "Object Layer 2")?.id ?? "";
    expect(id).not.toBe("");
    view.host.setLayerUses({ [id]: used });
    adaAdds(view, "paths", "Paths");
    await undo(view, "Added Object Layer 2");
    await settle(view, 12);
    expect(stored(view, "Object Layer 2")?.id).toBe(id);
    expect(stored(view, "Paths")).toBeDefined();
  });

  test("a deletion the server refuses for another reason changes nothing else, and is said as it is", async () => {
    const view = await renderMap();
    view.host.server.refusePart("@head");
    await deleteLayer(view, "Snow");
    await settle(view, 3);
    adaAdds(view, "paths", "Paths");
    view.host.live.resync(view.documentId, ["@head"]);
    await settle(view, 12);
    expect(rowNames(view), "the deletion waits here").toEqual(["Places", "Walkable", "Terrain", "Ground"]);
    expect(storedTree(view)).toEqual(["Paths", "Places", "Walkable", "Snow", "Terrain", "  Ground"]);
    expect(view.host.toasts.some((toast) => toast.kind === "error" && toast.message.startsWith("Your last changes to the map aren't saved: "))).toBe(true);
    await undo(view, "Deleted Snow");
    view.host.live.resync(view.documentId, ["@head"]);
    await settle(view, 12);
    expect(storedTree(view)).toEqual(["Paths", "Places", "Walkable", "Snow", "Terrain", "  Ground"]);
    expect(rowNames(view)).toEqual(["Paths", "Places", "Walkable", "Snow", "Terrain", "Ground"]);
  });

  test("a group is back with what it held, where it was", async () => {
    const view = await renderMap();
    row(view, "Places").focus();
    fireEvent.keyDown(row(view, "Places"), { key: "F10", shiftKey: true });
    await view.user.click(await view.findByRole("menuitem", { name: /^Group/ }));
    await settle(view);
    const before = storedTree(view);
    expect(before.slice(0, 2)).toEqual(["Group 2", "  Places"]);
    await deleteLayer(view, "Group 2");
    view.host.setLayerUses({ places: used });
    await settle(view, 12);
    expect(storedTree(view)).toEqual(before);
  });

  test("while the uses are read the row says so, and another layer can be deleted meanwhile", async () => {
    const host = createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
    const view = await renderMap(host);
    const bar = view.getByRole("toolbar", { name: "Layer actions" });
    await view.user.click(within(bar).getByRole("button", { name: "New layer" }));
    await view.user.click(await view.findByRole("menuitem", { name: /^Object layer/ }));
    await settle(view);
    const answers = new Map<string, (answer: typeof used) => void>();
    let asked = 0;
    // The fake host answers at once; a server takes its time.
    const bridge = (host as unknown as { readonly bridge: { readLayerUses: (project: string, document: string, kind: string, layers: readonly string[]) => Promise<typeof used> } }).bridge;
    vi.spyOn(bridge, "readLayerUses").mockImplementation((_project, _document, _kind, layers) => {
      asked++;
      return new Promise((resolve) => answers.set(layers[0] ?? "", resolve));
    });
    const other = stored(view, "Object Layer 2")?.id ?? "";
    for (const name of ["Places", "Places", "Object Layer 2"]) {
      row(view, name).focus();
      fireEvent.keyDown(row(view, name), { key: "Delete" });
    }
    expect(asked, "a second press on the same layer asks nothing again").toBe(2);
    for (const name of ["Places", "Object Layer 2"]) {
      expect(row(view, name).getAttribute("aria-busy")).toBe("true");
      expect(within(row(view, name)).getByText(/Checking what uses it/u)).toBeTruthy();
    }
    await act(async () => {
      answers.get("places")?.(used);
      answers.get(other)?.(used);
      await Promise.resolve();
    });
    // Both stay, and each one is said: one after the other.
    const first = await view.findByRole("dialog", { name: "Places is still in use" });
    await view.user.click(within(first).getAllByRole("button", { name: "Close" })[0] as HTMLElement);
    const second = await view.findByRole("dialog", { name: "Object Layer 2 is still in use" });
    await view.user.click(within(second).getAllByRole("button", { name: "Close" })[0] as HTMLElement);
    await waitFor(() => expect(view.queryByRole("dialog")).toBeNull());
    expect(row(view, "Places").getAttribute("aria-busy")).toBeNull();
  });
});
