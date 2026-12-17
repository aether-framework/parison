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
 * Tests of the map editor's keys as a person presses them: the tool keys wherever the focus is in the editor (a panel,
 * the rail, the page after a dialog closed) but never while typing in a field, and Escape one step at a time, from
 * the gesture under way over the selection to the tool, which gives way to the one that selects.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, render, waitFor, within } from "@testing-library/react";
import { useState } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { MAP } from "../documents.ts";
import definition from "../index.ts";
import { StageEnvironmentContext } from "./context.ts";
import { fakeStage, MAP_CONTENT, SHEET } from "./fixture.test-support.ts";
import { useEscapeLayer } from "./keyRouting.ts";
import { MapView } from "./MapView.tsx";

/** The rendered map view. */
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
 * The fixture with its object layer unlocked.
 *
 * @returns the content
 */
function unlocked(): typeof MAP_CONTENT {
  const head = MAP_CONTENT.head as { readonly layers: readonly Record<string, unknown>[] };
  return { ...MAP_CONTENT, head: { ...head, layers: head.layers.map((layer) => (layer.id === "places" ? { ...layer, locked: false } : layer)) } } as typeof MAP_CONTENT;
}

/**
 * Renders the map view over the fixture, for an editor.
 *
 * @param language - the interface language
 * @returns the rendered view
 */
async function renderMap(language: "en" | "de" | "ja" = "en"): Promise<View> {
  const view = await renderView(TestedMap, {
    documentType: MAP,
    content: unlocked(),
    parted: true,
    module: definition,
    host: createFakeHost({ language, assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }], references: { "core.map/location": {} } }),
  });
  await view.host.clock.advance(0);
  await view.findByRole("application");
  return view;
}

/**
 * Returns the tool the rail shows pressed.
 *
 * @param view - the rendered view
 * @returns the pressed tool's label
 */
function pressed(view: View): string | null {
  const rail = view.getByRole("toolbar", { name: "Tools" });
  return within(rail).getAllByRole("button").find((button) => button.getAttribute("aria-pressed") === "true")?.getAttribute("aria-label") ?? null;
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
 * Selects two cells with the rectangle selection, by the keyboard on the map.
 *
 * @param view - the rendered view
 */
async function selectTwoCells(view: View): Promise<void> {
  const map = view.getByRole("application");
  map.focus();
  await view.user.keyboard("r");
  walkTo(map, 2, 2);
  fireEvent.keyDown(map, { key: "Enter" });
  fireEvent.keyDown(map, { key: "ArrowRight" });
  fireEvent.keyDown(map, { key: "Enter" });
  await waitFor(() => expect(within(view.getByRole("toolbar", { name: "Painting options" })).getByText("2 cells selected")).toBeTruthy());
}

/**
 * A card that stays open beside the map until Escape or its button closes it, as the map's first hint does.
 *
 * @returns the card while open
 */
function Card(): ReactElement | null {
  const [open, setOpen] = useState(true);
  useEscapeLayer(open, () => setOpen(false));
  return open ? <section aria-label="Card">A card</section> : null;
}

/**
 * Returns where the overview's frame of the view stands, which follows the camera, after zooming in so the frame sits
 * inside the overview and can move each way.
 *
 * @param view - the rendered view
 * @returns the frame's place and size
 */
function frameOf(view: View): string {
  const frame = view.container.ownerDocument.querySelector<HTMLElement>("[data-minimap] div[aria-hidden]");
  return `${frame?.style.transform ?? ""} ${frame?.style.width ?? ""}`;
}

/**
 * Zooms the map in four steps by the keyboard, so the view's frame sits well inside the overview.
 *
 * @param map - the map's region
 */
function zoomIn(map: HTMLElement): void {
  for (let step = 0; step < 4; step++) {
    fireEvent.keyDown(map, { key: "+" });
  }
}

describe("the map editor's keys", () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
  });

  test("a tool key works after a tab of the dock was clicked", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    expect(view.container.ownerDocument.activeElement?.getAttribute("role")).toBe("tab");
    await view.user.keyboard("e");
    expect(pressed(view)).toBe("Eraser (E)");
    await view.user.keyboard("h");
    expect(pressed(view)).toBe("Move the map (H)");
  });

  test("a tool key works after the focus fell to the page, as when a dialog closed", async () => {
    const view = await renderMap();
    view.getByRole("application").focus();
    (view.container.ownerDocument.activeElement as HTMLElement).blur();
    expect(view.container.ownerDocument.activeElement).toBe(view.container.ownerDocument.body);
    await view.user.keyboard("b");
    expect(pressed(view)).toBe("Stamp brush (B)");
    await view.user.keyboard("{Escape}");
    expect(pressed(view)).toBe("Inspect (V)");
  });

  test("letters typed into a field of the dock are typing, never tools", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("tab", { name: "Places" }));
    const search = await view.findByRole("textbox", { name: "Find a place or an object" });
    await view.user.click(search);
    await view.user.keyboard("bel");
    expect((search as HTMLInputElement).value).toBe("bel");
    expect(pressed(view)).toBe("Inspect (V)");
  });

  test("Escape clears the selection first, then leaves the tool, also from a panel", async () => {
    const view = await renderMap();
    await selectTwoCells(view);
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    await view.user.keyboard("{Escape}");
    await waitFor(() => expect(within(view.getByRole("toolbar", { name: "Painting options" })).queryByText("2 cells selected")).toBeNull());
    // The step was taken from the panel, and the person is back on the map for the next key.
    expect(view.container.ownerDocument.activeElement).toBe(view.getByRole("application"));
    expect(pressed(view)).toBe("Rectangle select (R)");
    await view.user.keyboard("{Escape}");
    expect(pressed(view)).toBe("Inspect (V)");
    await view.user.keyboard("{Escape}");
    expect(pressed(view)).toBe("Inspect (V)");
  });

  test("Escape withdraws a line under way before it leaves the tool", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    map.focus();
    await view.user.keyboard("l");
    walkTo(map, 1, 1);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.user.keyboard("{Escape}");
    expect(pressed(view)).toBe("Line (L)");
    // The line was withdrawn: the next Enter starts a line again rather than ending the old one.
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    expect(view.host.live.sent(view.documentId)).toEqual([]);
    await view.user.keyboard("{Escape}");
    expect(pressed(view)).toBe("Line (L)");
    await view.user.keyboard("{Escape}");
    expect(pressed(view)).toBe("Inspect (V)");
  });

  test("Escape in the tile sheet of the dock brings the keyboard back to the map, with the tile taken", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("tab", { name: "Tilesets" }));
    const palette = await view.findByRole("group", { name: "Tiles of Meadow" });
    palette.focus();
    fireEvent.keyDown(palette, { key: "Home" });
    fireEvent.keyDown(palette, { key: "Enter" });
    expect(pressed(view)).toBe("Stamp brush (B)");
    await view.user.keyboard("{Escape}");
    const map = view.getByRole("application");
    expect(view.container.ownerDocument.activeElement).toBe(map);
    expect(pressed(view)).toBe("Stamp brush (B)");
    walkTo(map, 4, 4);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    expect(view.host.live.sent(view.documentId).length).toBeGreaterThan(0);
  });

  test("V chooses Inspect from any tool, and its button says so", async () => {
    const view = await renderMap();
    view.getByRole("application").focus();
    await view.user.keyboard("w");
    expect(pressed(view)).toBe("Magic wand (W)");
    await view.user.keyboard("v");
    expect(pressed(view)).toBe("Inspect (V)");
  });

  test("Escape from a tool button of the rail leaves the tool", async () => {
    const view = await renderMap();
    const rail = view.getByRole("toolbar", { name: "Tools" });
    const eraser = within(rail).getByRole("button", { name: "Eraser (E)" });
    eraser.focus();
    await view.user.keyboard("{Enter}");
    expect(pressed(view)).toBe("Eraser (E)");
    await view.user.keyboard("{Escape}");
    expect(pressed(view)).toBe("Inspect (V)");
  });

  test("on an object layer Escape cancels the shape, clears the objects, then gives way to Select objects", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("treeitem", { name: /^Places/ }));
    await view.host.clock.advance(0);
    await view.user.keyboard("p");
    expect(pressed(view)).toBe("Polygon (P)");
    const map = view.getByRole("application");
    map.focus();
    walkTo(map, 3, 3);
    fireEvent.keyDown(map, { key: "Enter" });
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "Enter" });
    await view.user.keyboard("{Escape}");
    expect(pressed(view)).toBe("Polygon (P)");
    await view.host.clock.advance(100);
    expect(view.host.live.sent(view.documentId).filter((op) => op.kind.startsWith("objects."))).toEqual([]);
    await view.user.keyboard("{Escape}");
    expect(pressed(view)).toBe("Select objects (S)");
  });

  test("a field reverts its draft on Escape, the next Escape goes back to the map, then the selection and the tool go", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("treeitem", { name: /^Places/ }));
    await view.host.clock.advance(0);
    const map = view.getByRole("application");
    map.focus();
    await view.user.keyboard("s");
    walkTo(map, 2, 2);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(0);
    await view.user.keyboard("r");
    expect(pressed(view)).toBe("Rectangle (R)");
    const form = await view.findByRole("form", { name: "Object fields" });
    const name = within(form).getByRole("textbox", { name: "Name" }) as HTMLInputElement;
    await view.user.click(name);
    await view.user.keyboard("{End}x");
    expect(name.value).toBe("Bakery doorx");
    expect(pressed(view)).toBe("Rectangle (R)");
    await view.user.keyboard("{Escape}");
    expect(name.value).toBe("Bakery door");
    expect(pressed(view)).toBe("Rectangle (R)");
    expect(view.container.ownerDocument.activeElement).toBe(name);
    // With nothing left to take back, Escape hands the keys back to the map and the object stays selected.
    await view.user.keyboard("{Escape}");
    expect(view.container.ownerDocument.activeElement).toBe(map);
    expect(view.queryByRole("form", { name: "Object fields" })).not.toBeNull();
    await view.user.keyboard("{Escape}");
    await waitFor(() => expect(view.queryByRole("form", { name: "Object fields" })).toBeNull());
    expect(pressed(view)).toBe("Rectangle (R)");
    await view.user.keyboard("{Escape}");
    expect(pressed(view)).toBe("Select objects (S)");
    await view.host.clock.advance(100);
    expect(view.host.live.sent(view.documentId).filter((op) => op.kind === "objects.update")).toEqual([]);
  });
  test("a tool's letter that has no tool here says why on screen instead of nothing", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    const refusal = (): string | null => view.container.ownerDocument.querySelector("[data-refusal]")?.textContent ?? null;
    map.focus();
    await view.user.keyboard("c");
    expect(refusal()).toBe("C chooses Ellipse, which draws objects. Choose an object layer under Layers first.");
    expect(pressed(view)).toBe("Inspect (V)");
    await view.user.click(view.getByRole("treeitem", { name: /^Places/ }));
    await view.host.clock.advance(0);
    map.focus();
    await view.user.keyboard("b");
    expect(refusal()).toBe("B chooses Stamp brush, which paints tiles. Choose a tile layer under Layers first.");
    await view.user.click(view.getByRole("button", { name: "Simple view" }));
    map.focus();
    await view.user.keyboard("r");
    expect(refusal()).toBe("R chooses a tool, but Simple view hides the tools. Turn Simple view off in the bar above the map.");
  });
  test("the key sheet names the keys as German and Japanese keyboards print them", async () => {
    const de = await renderMap("de");
    const keysOf = (view: View): string[] => (view.host.shortcutsOf(view.documentId) ?? []).flatMap((group) => group.shortcuts.map((shortcut) => shortcut.keys));
    const german = keysOf(de);
    for (const expected of ["Strg+←↑→↓", "Leertaste", "Entf", "Umschalt+←↑→↓", "I / Alt+Klick", "Bild auf / Bild ab / Pos1 / Ende", "Strg+Ziehen"]) {
      expect(german, expected).toContain(expected);
    }
    expect(german.filter((keys) => /\b(Ctrl|Shift|Delete|Space|Click|Drag)\b/u.test(keys))).toEqual([]);
    cleanup();
    const ja = await renderMap("ja");
    expect(keysOf(ja)).toContain("スペース");
    expect(ja.container.ownerDocument.getElementById(ja.getByRole("application").getAttribute("aria-describedby") ?? "")?.textContent).not.toMatch(/\. /u);
  });
  test("Ctrl+A selects the whole tile layer, never the page's text; Ctrl+Shift+A selects nothing; a selection by keys works after", async () => {
    const view = await renderMap();
    const doc = view.container.ownerDocument;
    const bar = (): HTMLElement => view.getByRole("toolbar", { name: "Painting options" });
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    await view.user.keyboard("{Control>}a{/Control}");
    await waitFor(() => expect(within(bar()).getByText(/^1,?600 cells selected$/u)).toBeTruthy());
    expect(doc.getSelection()?.toString() ?? "").toBe("");
    const map = view.getByRole("application");
    map.focus();
    await view.user.keyboard("{Control>}{Shift>}a{/Shift}{/Control}");
    await waitFor(() => expect(within(bar()).queryByText(/cells selected/u)).toBeNull());
    await selectTwoCells(view);
  });

  test("Ctrl+A on an object layer selects every object of the layer", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("treeitem", { name: /^Places/ }));
    await view.host.clock.advance(0);
    view.getByRole("application").focus();
    await view.user.keyboard("{Control>}a{/Control}");
    await waitFor(() => expect(view.container.ownerDocument.body.textContent).toMatch(/\d+ objects? selected/u));
  });

  test("Ctrl+0, Ctrl+1, Ctrl+= and Ctrl+- zoom the map and are kept from the browser; Shift+1 fits, Shift+0 is 100 %", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    map.focus();
    // The status bar's zoom, by its name: the Layers panel shows the active layer's opacity in percent too.
    const zoom = (): string => view.container.ownerDocument.querySelector("span.figures[aria-label^='Zoom ']")?.textContent ?? "";
    const press = (init: KeyboardEventInit): boolean => fireEvent.keyDown(map, init);
    expect(press({ key: "1", code: "Digit1", ctrlKey: true }), "Ctrl+1 is kept from the browser").toBe(false);
    const actual = zoom();
    expect(press({ key: "=", code: "Equal", ctrlKey: true })).toBe(false);
    const bigger = zoom();
    expect(bigger).not.toBe(actual);
    expect(press({ key: "-", code: "Minus", ctrlKey: true })).toBe(false);
    expect(zoom()).toBe(actual);
    expect(press({ key: "0", code: "Digit0", ctrlKey: true })).toBe(false);
    const fitted = zoom();
    expect(press({ key: "!", code: "Digit1", shiftKey: true })).toBe(false);
    expect(zoom()).toBe(fitted);
    expect(press({ key: "=", code: "Digit0", shiftKey: true })).toBe(false);
    expect(zoom()).toBe(actual);
  });

  test("a drag with the middle button moves the map as the right button does, and paints nothing", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    map.focus();
    await view.user.keyboard("b");
    zoomIn(map);
    for (const button of [1, 2]) {
      const before = frameOf(view);
      fireEvent.pointerDown(map, { clientX: 160, clientY: 120, button, buttons: button === 1 ? 4 : 2, pointerId: 9 });
      fireEvent.pointerMove(map, { clientX: 200, clientY: 120, button: -1, buttons: button === 1 ? 4 : 2, pointerId: 9 });
      fireEvent.pointerUp(map, { clientX: 200, clientY: 120, button, buttons: 0, pointerId: 9 });
      expect(frameOf(view), `button ${String(button)} moved the map`).not.toBe(before);
      expect(frameOf(view).split(" ")[2], "and kept the zoom").toBe(before.split(" ")[2]);
    }
    await view.host.clock.advance(100);
    expect(view.host.live.sent(view.documentId)).toEqual([]);
  });

  test("a sideways wheel and Shift with the wheel move the map sideways without zooming", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    map.focus();
    zoomIn(map);
    for (const init of [{ deltaX: 40, deltaY: 0 }, { deltaX: 0, deltaY: 40, shiftKey: true }]) {
      const before = frameOf(view);
      // The test DOM's WheelEvent drops the mouse fields, so the wheel is built with every field a browser sends.
      map.dispatchEvent(Object.assign(new Event("wheel", { bubbles: true, cancelable: true }), { clientX: 160, clientY: 120, deltaMode: 0, ctrlKey: false, shiftKey: false, ...init }));
      const after = frameOf(view);
      expect(after, JSON.stringify(init)).not.toBe(before);
      expect(after.split(" ")[2], `${JSON.stringify(init)} keeps the zoom`).toBe(before.split(" ")[2]);
      expect(/, (.*)\)/u.exec(after)?.[1], `${JSON.stringify(init)} keeps the height`).toBe(/, (.*)\)/u.exec(before)?.[1]);
    }
  });

  test("Escape closes a card open beside the map before it takes anything back", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    map.focus();
    await view.user.keyboard("b");
    const card = render(<Card />);
    expect(card.getByRole("region", { name: "Card" })).toBeTruthy();
    await view.user.keyboard("{Escape}");
    await waitFor(() => expect(card.queryByRole("region", { name: "Card" })).toBeNull());
    expect(pressed(view)).toBe("Stamp brush (B)");
    await act(async () => view.user.keyboard("{Escape}"));
    expect(pressed(view)).toBe("Inspect (V)");
  });

});
