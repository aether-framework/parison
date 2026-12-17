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
 * Tests that play the gestures of the map's tools as a person does and check what the person is told: the gesture
 * line of the status bar and how held keys change it, the note at the pointer, the rich tooltips of the rail, the
 * refusal of a painting tool without a tile, how Shift, Alt and Ctrl combine rectangle selections, and the first hint.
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
import { StageEnvironmentContext } from "./context.ts";
import { fakeStage, MAP_CONTENT, SHEET } from "./fixture.test-support.ts";
import { MapView } from "./MapView.tsx";

/** A rendered map view. */
type View = Awaited<ReturnType<typeof renderView>>;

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
 * @param reopen - the document to open again, as after a reload
 * @returns the rendered view
 */
async function renderMap(host?: FakeHost, reopen?: string): Promise<View> {
  const view = await renderView(TestedMap, {
    documentType: MAP,
    content: MAP_CONTENT,
    parted: true,
    module: definition,
    host: host ?? createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] }),
    ...(reopen === undefined ? {} : { reopen }),
  });
  await view.host.clock.advance(0);
  await view.findByRole("application");
  return view;
}

/**
 * Returns the gesture line of the status bar.
 *
 * @param view - the rendered view
 * @returns the line
 */
function line(view: View): HTMLElement {
  const found = view.container.ownerDocument.querySelector<HTMLElement>("[data-hint]");
  if (found === null) {
    throw new Error("the status bar shows no hint");
  }
  return found;
}

/**
 * Holds or lets go of modifier keys, as the page sees them.
 *
 * @param keys - the keys held after the event
 * @param key - the key that went down or up
 * @param down - whether it went down
 */
function hold(keys: { readonly shiftKey?: boolean; readonly altKey?: boolean; readonly ctrlKey?: boolean }, key: string, down = true): void {
  act(() => {
    (down ? fireEvent.keyDown : fireEvent.keyUp)(globalThis.window, { key, shiftKey: false, altKey: false, ctrlKey: false, ...keys });
  });
}

/**
 * Drags the left button over the map between two client points.
 *
 * @param map - the map's region
 * @param from - where the press is
 * @param to - where the release is
 * @param keys - the modifier keys held
 */
function drag(map: HTMLElement, from: readonly [number, number], to: readonly [number, number], keys: { readonly shiftKey?: boolean; readonly altKey?: boolean; readonly ctrlKey?: boolean } = {}): void {
  fireEvent.pointerDown(map, { clientX: from[0], clientY: from[1], button: 0, buttons: 1, pointerId: 1, ...keys });
  fireEvent.pointerMove(map, { clientX: (from[0] + to[0]) / 2, clientY: (from[1] + to[1]) / 2, buttons: 1, pointerId: 1, ...keys });
  fireEvent.pointerMove(map, { clientX: to[0], clientY: to[1], buttons: 1, pointerId: 1, ...keys });
  fireEvent.pointerUp(map, { clientX: to[0], clientY: to[1], button: 0, buttons: 0, pointerId: 1, ...keys });
}

/**
 * Returns the words of the painting bar's selection count.
 *
 * @param view - the rendered view
 * @returns the words, such as "6 cells selected", or `null`
 */
function selected(view: View): string | null {
  const bar = view.queryByRole("toolbar", { name: "Painting options" });
  return bar === null ? null : (/(\d+) cells? selected/.exec(bar.textContent ?? "")?.[0] ?? null);
}

describe("the tools explain themselves", () => {
  afterEach(cleanup);

  test("the rectangle select's line names drag, Shift, Alt, Ctrl and the right button, and lights up the held key", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "r" });
    // The person takes the mouse after the key: the line speaks of the pointer.
    fireEvent.pointerMove(map, { clientX: 150, clientY: 110, pointerType: "mouse" });
    const words = line(view).textContent ?? "";
    for (const part of ["Drag", "select a rectangle", "Shift", "add", "Alt", "take away", "Ctrl", "toggle", "Right-drag", "move the map"]) {
      expect(words, part).toContain(part);
    }
    expect(line(view).dataset.mode).toBeUndefined();

    hold({ shiftKey: true }, "Shift");
    expect(line(view).dataset.mode).toBe("add");
    expect(line(view).textContent).toContain("Adds to the selection");
    hold({}, "Shift", false);
    expect(line(view).dataset.mode).toBeUndefined();

    hold({ altKey: true }, "Alt");
    expect(line(view).dataset.mode).toBe("subtract");
    expect(line(view).textContent).toContain("Takes away from the selection");
    hold({ altKey: true, shiftKey: true }, "Shift");
    expect(line(view).dataset.mode).toBe("intersect");
    hold({}, "Alt", false);

    hold({ ctrlKey: true }, "Control");
    expect(line(view).dataset.mode).toBe("toggle");
    hold({}, "Control", false);
    // Leaving the window lets go of every key, so a key released elsewhere never stays lit.
    hold({ shiftKey: true }, "Shift");
    act(() => {
      fireEvent.blur(globalThis.window);
    });
    expect(line(view).dataset.mode).toBeUndefined();
  });

  test("every tool of the rail says what its click or drag does, and the right button moves the map with all but the hand", async () => {
    const view = await renderMap();
    await takeTile(view, 1);
    const map = view.getByRole("application");
    const expected: Readonly<Record<string, string>> = {
      b: "paint the stamp",
      e: "erase",
      f: "fill the area of the same tile",
      p: "fill a rectangle or an ellipse",
      l: "paint a line",
      o: "paint a circle",
      r: "select a rectangle",
      w: "select the area of the same tile",
      s: "select every cell with that tile",
    };
    for (const [key, does] of Object.entries(expected)) {
      fireEvent.keyDown(map, { key });
      fireEvent.pointerMove(map, { clientX: 150, clientY: 110, pointerType: "mouse" });
      expect(line(view).textContent, key).toContain(does);
      expect(line(view).textContent, key).toContain("Right-drag");
    }
    fireEvent.keyDown(map, { key: "h" });
    fireEvent.pointerMove(map, { clientX: 150, clientY: 110, pointerType: "mouse" });
    expect(line(view).textContent).toContain("move the map");
  });

  test("a held Alt with the rectangle select shows its way at the pointer, and nothing shows without a key", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "r" });
    fireEvent.pointerEnter(map, { clientX: 60, clientY: 60, pointerType: "mouse" });
    fireEvent.pointerMove(map, { clientX: 60, clientY: 60, pointerType: "mouse" });
    const note = view.container.ownerDocument.querySelector<HTMLElement>("[data-pointer-note]") ?? view.container.ownerDocument.querySelector<HTMLElement>(".pointer-events-none.absolute.start-0");
    expect(view.container.ownerDocument.querySelector("[data-pointer-note]")).toBeNull();
    hold({ altKey: true }, "Alt");
    const shown = view.container.ownerDocument.querySelector<HTMLElement>("[data-pointer-note='subtract']");
    expect(shown?.textContent).toBe("take away");
    expect(shown?.className).not.toContain("invisible");
    hold({}, "Alt", false);
    expect(note === null || note.className.includes("invisible") || note.dataset.pointerNote === undefined).toBe(true);
  });

  test("the stamp brush without a tile says to pick one, in the status bar and at the pointer, and paints nothing", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "b" });
    fireEvent.pointerEnter(map, { clientX: 150, clientY: 110, pointerType: "mouse" });
    drag(map, [150, 110], [170, 110]);
    await view.host.clock.advance(50);
    const told = "Pick a tile first: click one in Tilesets, or Alt+click a tile on the map.";
    await waitFor(() => expect(view.container.ownerDocument.querySelector("[data-refusal]")?.textContent).toContain(told));
    expect(view.container.ownerDocument.querySelector("[data-pointer-note='refusal']")?.textContent).toContain(told);
    expect(view.host.live.sent(view.documentId)).toEqual([]);
  });

  test("Shift adds a second rectangle, Alt takes cells away, Ctrl toggles, and a plain drag replaces", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "r" });
    drag(map, [120, 100], [130, 110]);
    const first = selected(view);
    expect(first, "a drag selects").not.toBeNull();
    const count = (): number => Number(/\d+/.exec(selected(view) ?? "0")?.[0] ?? 0);
    const one = count();
    drag(map, [200, 140], [210, 150], { shiftKey: true });
    expect(count(), "Shift adds an area of the same size elsewhere").toBe(2 * one);
    drag(map, [200, 140], [210, 150], { altKey: true });
    expect(count(), "Alt takes the second area away again").toBe(one);
    drag(map, [200, 140], [210, 150], { ctrlKey: true });
    expect(count(), "Ctrl toggles it back in").toBe(2 * one);
    drag(map, [200, 140], [210, 150], { ctrlKey: true });
    expect(count(), "and out again").toBe(one);
    drag(map, [200, 140], [210, 150]);
    expect(count(), "a plain drag replaces").toBe(one);
  });

  test("a rail button's tooltip names the tool, its key and what it does", async () => {
    const view = await renderMap();
    const button = view.getByRole("button", { name: "Rectangle select (R)" });
    act(() => {
      button.focus();
    });
    const tip = await view.findByRole("tooltip");
    expect(tip.textContent).toContain("Rectangle select");
    expect(tip.textContent).toContain("R");
    expect(tip.textContent).toContain("Selects a rectangle of cells to copy, move, fill or delete.");
  });
});

/**
 * Takes a tile of the Meadow tileset as the stamp through the dock, by the keyboard.
 *
 * @param view - the rendered view
 * @param steps - how many tiles to the right of the first
 */
async function takeTile(view: View, steps: number): Promise<void> {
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

describe("what a newcomer ran into", () => {
  afterEach(cleanup);

  test("the inspector's x takes the inspected cell's box off the map, not only out of the inspector", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    walkTo(map, 2, 2);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(0);
    const doc = view.container.ownerDocument;
    expect(doc.querySelector("[data-cell]")?.textContent).toBe("2, 2");
    await view.user.click(view.getByRole("button", { name: "Clear the selection" }));
    expect(doc.querySelector("[data-cell]"), "no cell is marked any more").toBeNull();
  });

  test("a painting tool without a tile says so in the line before the first click", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "b" });
    fireEvent.pointerMove(map, { clientX: 150, clientY: 110, pointerType: "mouse" });
    expect(line(view).textContent).toBe("Pick a tile first: click one in Tilesets, or Alt+click a tile on the map.");
    await takeTile(view, 1);
    fireEvent.pointerMove(map, { clientX: 150, clientY: 110, pointerType: "mouse" });
    expect(line(view).textContent).toContain("paint the stamp");
  });

  test("the second step of a keyboard selection is explained in keys, not in clicks", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "r" });
    walkTo(map, 2, 2);
    fireEvent.keyDown(map, { key: "Enter" });
    fireEvent.keyDown(map, { key: "ArrowDown", shiftKey: true });
    expect(line(view).textContent).toBe("Now move to where it ends and press Enter, or press Escape.");
  });

  test("the bucket on an empty place of an endless map says how to fill there instead of 'not loaded'", async () => {
    const view = await renderView(TestedMap, {
      documentType: MAP,
      content: { ...MAP_CONTENT, head: { ...MAP_CONTENT.head, infinite: true } },
      parted: true,
      module: definition,
      host: createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] }),
    });
    await view.host.clock.advance(0);
    await takeTile(view, 1);
    const map = await view.findByRole("application");
    map.focus();
    fireEvent.keyDown(map, { key: "f" });
    walkTo(map, 10, 10);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    await waitFor(() => expect(view.container.ownerDocument.querySelector("[data-refusal]")?.textContent).toContain("This map has no edge"));
    expect(view.host.live.sent(view.documentId)).toEqual([]);
  });

  test("Delete over cells the active layer holds nothing in says where the tiles are", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "r" });
    walkTo(map, 10, 10);
    fireEvent.keyDown(map, { key: "Enter" });
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "Enter" });
    fireEvent.keyDown(map, { key: "Delete" });
    await view.host.clock.advance(100);
    await waitFor(() => expect(view.container.ownerDocument.querySelector("[data-refusal]")?.textContent).toContain("holds nothing in the selection"));
    expect(view.host.live.sent(view.documentId)).toEqual([]);
  });

  test("taking a tile from another layer keeps the layer the person paints on", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("combobox", { name: "Season" }));
    await view.user.click(await view.findByRole("option", { name: "winter" }));
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "b" });
    const ground = view.getByRole("treeitem", { name: /^Ground/ });
    if (ground.getAttribute("aria-selected") !== "true") {
      await view.user.click(ground);
    }
    const options = view.getByRole("toolbar", { name: "Painting options" });
    expect(options.textContent).toContain("Painting on Ground");
    // Snow lies on top at 2,2 in winter; the picker takes its tile.
    map.focus();
    fireEvent.keyDown(map, { key: "i" });
    walkTo(map, 2, 2);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(0);
    expect(view.getByRole("toolbar", { name: "Painting options" }).textContent).toContain("Painting on Ground");
  });

  test("going back from the inspector to the layers keeps the layers in front on the next pick", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    walkTo(map, 2, 2);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(0);
    expect(view.getByRole("tab", { name: "Inspector" }).getAttribute("aria-selected"), "the first pick shows the inspector").toBe("true");
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    map.focus();
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(0);
    expect(view.getByRole("tab", { name: "Layers" }).getAttribute("aria-selected"), "the person works in the layers").toBe("true");
    await view.user.click(view.getByRole("tab", { name: "Inspector" }));
    await view.user.click(view.getByRole("tab", { name: "Places" }));
    map.focus();
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(0);
    expect(view.getByRole("tab", { name: "Inspector" }).getAttribute("aria-selected"), "after opening the inspector again, picks show there").toBe("true");
  });

  test("an object placing tool's line says how to get to moving what was placed", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("treeitem", { name: /^Places/ }));
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "r" });
    fireEvent.pointerMove(map, { clientX: 150, clientY: 110, pointerType: "mouse" });
    expect(line(view).textContent).toContain("place a rectangle; every drag places a new one");
    expect(line(view).textContent).toContain("select and move what you placed");
  });
});

describe("the layers say what they can do", () => {
  afterEach(cleanup);

  // The layers are managed in the map editor now, as in Tiled: the gestures that used to explain that they come from
  // the map's file do what they do in Tiled (see layers.test.tsx for each of them).
  test("a right click opens the layer's actions, Ctrl+Shift+Up raises it, and a drag shows where it lands", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    expect(view.container.ownerDocument.querySelector("[data-layer-structure]")).toBeNull();
    await view.user.pointer({ keys: "[MouseRight]", target: view.getByRole("treeitem", { name: /^Snow/ }) });
    expect(await view.findByRole("menu", { name: "Actions for Snow" })).toBeTruthy();
    fireEvent.keyDown(view.container.ownerDocument.body, { key: "Escape" });
    const ground = view.getByRole("treeitem", { name: /^Ground/ });
    fireEvent.keyDown(ground, { key: "ArrowUp", ctrlKey: true, shiftKey: true });
    expect(view.getAllByRole("treeitem").map((row) => row.getAttribute("data-layer"))).toEqual(["places", "walk", "snow", "ground", "terrain"]);
  });

  test("the selection tools say which layer they select on, and Japanese rows list with its own comma", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "r" });
    expect(view.getByRole("toolbar", { name: "Painting options" }).textContent).toContain("Selecting on Ground");
    cleanup();
    const ja = await renderMap(createFakeHost({ language: "ja", assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] }));
    const rows = ja.getAllByRole("treeitem").map((row) => row.textContent ?? "");
    expect(rows.some((row) => row.includes("、")), rows.join(" | ")).toBe(true);
    expect(rows.some((row) => row.includes(", ")), rows.join(" | ")).toBe(false);
  });
});

describe("a map opens as the person left it", () => {
  afterEach(cleanup);

  test("a map opened for the first time shows the layer painting goes to as the active one", async () => {
    const view = await renderMap();
    await view.host.clock.advance(0);
    expect(view.getByRole("treeitem", { name: /^Ground/ }).getAttribute("aria-selected")).toBe("true");
  });

  test("after a reload the zoom, the tool, the tile and the active layer are back", async () => {
    const view = await renderMap();
    const zoom = (v: View): string | null => v.container.ownerDocument.querySelector("[aria-label^='Zoom ']:not(button)")?.getAttribute("aria-label") ?? null;
    await view.user.click(view.getByRole("button", { name: "Zoom in" }));
    await view.user.click(view.getByRole("button", { name: "Zoom in" }));
    const zoomed = zoom(view);
    await takeTile(view, 2);
    const map = view.getByRole("application");
    map.focus();
    fireEvent.keyDown(map, { key: "l" });
    await view.host.clock.advance(1500);
    const host = view.host;
    const id = view.documentId;
    cleanup();
    const again = await renderMap(host, id);
    await again.host.clock.advance(100);
    // The test's earlier view may still count as the tab that writes; taking over brings the tools here.
    const takeOver = again.queryByRole("button", { name: /^Edit here/ });
    if (takeOver !== null) {
      await again.user.click(takeOver);
      await again.host.clock.advance(1000);
    }
    await waitFor(() => expect(again.queryByRole("button", { name: "Line (L)" })).not.toBeNull());
    expect(zoom(again)).toBe(zoomed);
    expect(again.getByRole("button", { name: "Line (L)" }).getAttribute("aria-pressed")).toBe("true");
    await again.user.click(again.getByRole("tab", { name: "Layers" }));
    expect(again.getByRole("treeitem", { name: /^Ground/ }).getAttribute("aria-selected")).toBe("true");
    // The tile is back: painting needs no new pick.
    const againMap = again.getByRole("application");
    fireEvent.pointerMove(againMap, { clientX: 150, clientY: 110, pointerType: "mouse" });
    expect(line(again).textContent).toContain("paint a line");
  });

  test("a zoom the moment before the page goes away or the map closes is kept, though the pause before keeping never ended", async () => {
    const view = await renderMap();
    const zoom = (v: View): string | null => v.container.ownerDocument.querySelector("[aria-label^='Zoom ']:not(button)")?.getAttribute("aria-label") ?? null;
    const kept = (): unknown => view.host.preferences("document", "core.map", view.documentId)["place"];
    await view.user.click(view.getByRole("button", { name: "Zoom in" }));
    expect(kept(), "the place waits for the pause").toBeUndefined();
    // A reload: the page goes away before the pause ends.
    act(() => {
      globalThis.dispatchEvent(new Event("pagehide"));
    });
    const once = kept() as { readonly zoom: number } | undefined;
    expect(once, "the page went away with the zoom unkept").toBeDefined();

    // Closing the map at once keeps the next zoom as well, and it comes back.
    await view.user.click(view.getByRole("button", { name: "Zoom in" }));
    const zoomed = zoom(view);
    expect((kept() as { readonly zoom: number }).zoom, "the second zoom waits for the pause").toBe(once?.zoom);
    const host = view.host;
    const id = view.documentId;
    cleanup();
    expect((host.preferences("document", "core.map", id)["place"] as { readonly zoom: number }).zoom).toBeGreaterThan(once?.zoom ?? Infinity);
    const again = await renderMap(host, id);
    await again.host.clock.advance(100);
    expect(zoom(again)).toBe(zoomed);
  });
});

describe("the first hint on a map", () => {
  afterEach(cleanup);

  test("Escape puts the hint away first, and leaves the tool and the selection alone", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    map.focus();
    fireEvent.keyDown(map, { key: "r" });
    await view.host.clock.advance(800);
    await view.findByRole("region", { name: "How the map works" });
    fireEvent.keyDown(map, { key: "Escape" });
    await waitFor(() => expect(view.queryByRole("region", { name: "How the map works" })).toBeNull());
    expect(view.getByRole("button", { name: "Rectangle select (R)" }).getAttribute("aria-pressed"), "the tool stays").toBe("true");
    expect(view.host.preferences("person", "core.map").firstHintDone).toBe(true);
  });

  test("counts as seen once shown and put away by a press on the map, and does not return", async () => {
    const view = await renderMap();
    await view.host.clock.advance(800);
    await view.findByRole("region", { name: "How the map works" });
    fireEvent.pointerDown(view.getByRole("application"), { clientX: 150, clientY: 110, button: 0, pointerId: 3 });
    await waitFor(() => expect(view.queryByRole("region", { name: "How the map works" })).toBeNull());
    const host = view.host;
    cleanup();
    const again = await renderMap(host);
    await again.host.clock.advance(800);
    expect(again.queryByRole("region", { name: "How the map works" })).toBeNull();
  });

  test("shows once beside the rail, opens the key sheet, and never again after the person puts it away", async () => {
    const view = await renderMap();
    await view.host.clock.advance(800);
    const hint = await view.findByRole("region", { name: "How the map works" });
    expect(hint.textContent).toContain("the bar at the bottom always says what click, drag and the keys do");
    let asked = 0;
    const listener = (): void => {
      asked += 1;
    };
    globalThis.addEventListener("parison:open-shortcut-sheet", listener);
    fireEvent.click(within(hint).getByRole("button", { name: /All keys/ }));
    globalThis.removeEventListener("parison:open-shortcut-sheet", listener);
    expect(asked).toBe(1);
    expect(view.getByRole("application"), "the map stays usable beside it").toBeTruthy();
    fireEvent.click(within(hint).getByRole("button", { name: "Got it" }));
    await waitFor(() => expect(view.queryByRole("region", { name: "How the map works" })).toBeNull());
    const host = view.host;
    cleanup();
    const again = await renderMap(host);
    await again.host.clock.advance(800);
    expect(again.queryByRole("region", { name: "How the map works" })).toBeNull();
  });
});
