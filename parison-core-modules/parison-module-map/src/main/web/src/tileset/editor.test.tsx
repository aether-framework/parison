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
 * Tests of the tileset editor against the SDK's fake host: tiles, animations, collision shapes, terrain sets and the
 * panels other modules add.
 *
 * @packageDocumentation
 */

import { contribute, defineMessages, defineModule } from "@parison/module-sdk";
import { createFakeHost, DOCUMENT_TIMING, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor, within } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { TilesetPanelProps } from "../api.ts";
import { TILESET } from "../documents.ts";
import definition from "../index.ts";
import { SHEET } from "../view/fixture.test-support.ts";
import { NOTE_READ_MS } from "../view/inspector/fieldConflicts.ts";
import { addWangColor, addWangSet, removeWangColor, setAnimation, setCollision, setWangId, storedTile } from "./edits.ts";
import type { Raw } from "./edits.ts";
import { TilesetView } from "./TilesetView.tsx";

/** A tileset document: a sheet of 16 tiles, one with a class, one animated. */
const CONTENT = {
  name: "Meadow",
  tileWidth: 16,
  tileHeight: 16,
  tileCount: 16,
  columns: 4,
  className: "",
  image: { source: "meadow.png", file: { asset: SHEET }, width: 64, height: 64, variants: [] },
  properties: [],
  wangSets: [],
  tiles: [{ id: 1, type: "Grass", probability: 1, properties: [{ name: "speed", type: "float", value: "1.5" }], animation: [] }],
};

/** The tiles of the content, as stored. */
type Tiles = readonly Readonly<Record<string, unknown>>[];

/**
 * Renders the editor for an editor, with the sheet's image.
 *
 * @param modules - further modules installed
 * @returns the rendered view
 */
async function renderEditor(modules: readonly ReturnType<typeof defineModule>[] = []): Promise<Awaited<ReturnType<typeof renderView>>> {
  const host = createFakeHost({ modules: [...modules], assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
  const view = await renderView(TilesetView, { documentType: TILESET, content: CONTENT, module: definition, host });
  await view.host.clock.advance(0);
  return view;
}

/**
 * Chooses a tile with the keys, from the first.
 *
 * @param view - the view
 * @param steps - how many tiles to the right of the first
 */
function choose(view: Awaited<ReturnType<typeof renderView>>, steps: number): void {
  const palette = view.getByRole("group", { name: "Tiles of Meadow" });
  fireEvent.keyDown(palette, { key: "Home" });
  for (let step = 0; step < steps; step++) {
    fireEvent.keyDown(palette, { key: "ArrowRight" });
  }
}

/**
 * Presses on the sheet, moves through points and lets go there, as a mouse does in a browser: the pointer and mouse
 * events, the focus moving to the sheet (so a field being typed in is left first), and the click after the release.
 *
 * @param view - the view
 * @param points - where the press starts, the points it passes, and where it ends
 * @param keys - modifier keys held, as user-event names them, such as `Shift`
 */
async function drag(view: Awaited<ReturnType<typeof renderView>>, points: readonly (readonly [number, number])[], keys: readonly string[] = []): Promise<void> {
  const palette = view.getByRole("group", { name: "Tiles of Meadow" });
  const [first, ...rest] = points;
  if (first === undefined) {
    return;
  }
  const last = rest.at(-1) ?? first;
  if (keys.length > 0) {
    await view.user.keyboard(keys.map((key) => `{${key}>}`).join(""));
  }
  await view.user.pointer([
    { keys: "[MouseLeft>]", target: palette, coords: { clientX: first[0], clientY: first[1] } },
    ...rest.map(([clientX, clientY]) => ({ target: palette, coords: { clientX, clientY } })),
    { keys: "[/MouseLeft]", target: palette, coords: { clientX: last[0], clientY: last[1] } },
  ]);
  if (keys.length > 0) {
    await view.user.keyboard(keys.map((key) => `{/${key}}`).join(""));
  }
}

/**
 * Types into a field and takes the value with Enter.
 *
 * @param field - the field
 * @param text - the text
 */
function commit(field: HTMLElement, text: string): void {
  fireEvent.change(field, { target: { value: text } });
  fireEvent.keyDown(field, { key: "Enter" });
}

describe("the tileset editor", () => {
  afterEach(cleanup);

  test("changes a tile's class, probability and properties, each a step the person's undo names", async () => {
    const view = await renderEditor();
    choose(view, 1);
    const details = view.getByRole("complementary", { name: "Tile details" });
    expect(within(details).getByRole("heading", { name: "Tile 1" })).toBeTruthy();
    commit(within(details).getByLabelText("Probability"), "0.25");
    expect(view.document.handle.history.undoLabel).toBe("Changed the probability of tile 1");
    commit(within(details).getByLabelText("speed"), "2");
    expect(view.document.handle.history.undoLabel).toBe("Changed speed of tile 1");
    const tile = (view.content() as { tiles: Tiles }).tiles.find((entry) => entry.id === 1);
    expect(tile?.probability).toBe(0.25);
    expect(tile?.properties).toEqual([{ name: "speed", type: "float", value: "2" }]);

    await view.user.click(within(details).getByRole("button", { name: "Remove the class" }));
    expect(view.document.handle.history.undoLabel).toBe("Changed the class of tile 1");
    view.document.handle.history.undo();
    expect((view.content() as { tiles: Tiles }).tiles.find((entry) => entry.id === 1)?.type).toBe("Grass");
  });

  test("animates a tile with frames added after the last and from the sheet", async () => {
    const view = await renderEditor();
    choose(view, 3);
    const details = view.getByRole("complementary", { name: "Tile details" });
    await view.user.click(within(details).getByRole("button", { name: "Add a frame" }));
    await view.user.click(within(details).getByRole("button", { name: "Add frames from the sheet" }));
    const palette = view.getByRole("group", { name: "Tiles of Meadow" });
    fireEvent.keyDown(palette, { key: "End" });
    fireEvent.keyDown(palette, { key: "Enter" });
    fireEvent.click(palette, { clientX: 70, clientY: 4 });
    const tile = (view.content() as { tiles: Tiles }).tiles.find((entry) => entry.id === 3);
    expect(tile?.animation).toEqual([
      { tileId: 3, duration: 100 },
      { tileId: 15, duration: 100 },
      { tileId: 1, duration: 100 },
    ]);
    expect(within(details).getByRole("heading", { name: "Tile 3" }), "the cursor stays on the animated tile").toBeTruthy();
    commit(within(details).getByLabelText("Duration of frame 2"), "250");
    await view.user.click(within(details).getByRole("button", { name: "Done adding" }));
    expect(((view.content() as { tiles: Tiles }).tiles.find((entry) => entry.id === 3)?.animation as unknown[])[1]).toEqual({ tileId: 15, duration: 250 });
    expect(within(details).getByLabelText("Tile of frame 1")).toBeTruthy();
    commit(within(details).getByLabelText("Tile of frame 1"), "99");
    expect(within(details).getByText("A tile from 0 to 15.")).toBeTruthy();
  });

  test("never shows or saves a frame's value in another frame's row after a move, and keeps the focus on the frame", async () => {
    const view = await renderEditor();
    choose(view, 0);
    const details = view.getByRole("complementary", { name: "Tile details" });
    act(() => view.document.handle.change((content) => ({ ...(content as object), tiles: [...(content as { tiles: Tiles }).tiles, { id: 0, type: "", probability: 1, properties: [], animation: [3, 6, 9, 12].map((tileId) => ({ tileId, duration: 100 })) }] })));
    const duration2 = within(details).getByLabelText("Duration of frame 2");
    fireEvent.focus(duration2);
    fireEvent.change(duration2, { target: { value: "250" } });
    fireEvent.blur(duration2);
    await view.user.click(within(details).getByRole("button", { name: "Move frame 3 earlier" }));
    expect(globalThis.document.activeElement?.getAttribute("aria-label"), "the focus follows the moved frame").toBe("Move frame 2 earlier");
    await view.user.click(within(details).getByRole("button", { name: "Remove frame 4" }));
    expect(globalThis.document.activeElement?.getAttribute("aria-label"), "the focus stays in the list").toBe("Remove frame 3");
    const field = within(details).getByLabelText("Duration of frame 2") as HTMLInputElement;
    expect(field.value).toBe("100");
    fireEvent.focus(field);
    fireEvent.blur(field);
    const stored = (view.content() as { tiles: Tiles }).tiles.find((entry) => entry.id === 0)?.animation;
    expect(stored).toEqual([
      { tileId: 3, duration: 100 },
      { tileId: 9, duration: 100 },
      { tileId: 6, duration: 250 },
    ]);
  });

  test("tabbing out of a changed duration keeps the focus on the next control of the frame", async () => {
    const view = await renderEditor();
    choose(view, 0);
    const details = view.getByRole("complementary", { name: "Tile details" });
    act(() => view.document.handle.change((content) => ({ ...(content as object), tiles: [...(content as { tiles: Tiles }).tiles, { id: 0, type: "", probability: 1, properties: [], animation: [3, 6].map((tileId) => ({ tileId, duration: 100 })) }] })));
    await view.user.click(within(details).getByLabelText("Duration of frame 2"));
    await view.user.keyboard("{Control>}a{/Control}250");
    await view.user.tab();
    expect(((view.content() as { tiles: Tiles }).tiles.find((entry) => entry.id === 0)?.animation as readonly unknown[] | undefined)?.[1]).toEqual({ tileId: 6, duration: 250 });
    expect(globalThis.document.activeElement?.getAttribute("aria-label"), "the stored change does not rebuild the row").toBe("Move frame 2 earlier");
  });

  test("a draft that met a newer value is not stored by leaving the field; one taken back stores nothing", async () => {
    const view = await renderEditor();
    choose(view, 1);
    const details = view.getByRole("complementary", { name: "Tile details" });
    const field = within(details).getByLabelText("Probability") as HTMLInputElement;
    const probability = (): unknown => (view.content() as { tiles: Tiles }).tiles.find((entry) => entry.id === 1)?.probability;
    const other = (value: number): void =>
      act(() => {
        view.document.handle.change((content) => ({ ...(content as object), tiles: (content as { tiles: Tiles }).tiles.map((tile) => (tile.id === 1 ? { ...tile, probability: value } : tile)) }));
      });
    fireEvent.focus(field);
    fireEvent.change(field, { target: { value: "19" } });
    fireEvent.change(field, { target: { value: "1" } });
    other(0.7);
    expect(field.value, "a draft of the old value gives way to the new one").toBe("0.7");
    fireEvent.blur(field);
    expect(probability()).toBe(0.7);
    fireEvent.focus(field);
    fireEvent.change(field, { target: { value: "5" } });
    other(0.9);
    fireEvent.blur(field);
    expect(probability(), "leaving the field does not write over the newer value").toBe(0.9);
    expect(within(details).getByText("Changed to “0.9” meanwhile. Enter keeps yours, Escape takes it.")).toBeTruthy();
    // The person reads the note before deciding.
    await view.host.clock.advance(NOTE_READ_MS);
    fireEvent.keyDown(field, { key: "Enter" });
    expect(probability()).toBe(5);
  });

  test("a draft that met a newer value is not dropped without a word when another tile is chosen", async () => {
    const view = await renderEditor();
    const details = view.getByRole("complementary", { name: "Tile details" });
    await drag(view, [[70, 4]]);
    const probability = (): unknown => (view.content() as { tiles: Tiles }).tiles.find((entry) => entry.id === 1)?.probability;
    await view.user.click(within(details).getByLabelText("Probability"));
    await view.user.keyboard("{Control>}a{/Control}0.9");
    act(() => view.document.handle.change((content) => ({ ...(content as object), tiles: (content as { tiles: Tiles }).tiles.map((tile) => (tile.id === 1 ? { ...tile, probability: 0.2 } : tile)) })));
    await drag(view, [[200, 4]]);
    expect(probability(), "the newer value stays").toBe(0.2);
    // The text is kept in the panel, where it stays until the person has dealt with it; a toast would go away.
    const kept = within(details).getByRole("list", { name: "Text that was not stored" });
    expect(within(kept).getByRole("status").textContent).toContain("Your “0.9” for Probability was not stored: it was changed to “0.2” meanwhile, which stays.");
    await view.host.clock.advance(60_000);
    expect(within(kept).getByRole("button", { name: "Copy" }), "the line is still there a minute later").toBeTruthy();
    await view.user.click(within(kept).getByRole("button", { name: "Keep mine" }));
    expect(probability(), "Keep mine stores the typed value").toBe(0.9);
    expect(within(details).queryByRole("list", { name: "Text that was not stored" }), "a text that was stored leaves the list").toBeNull();
  });

  test("a draft the person may no longer store is said with the typed text to copy", async () => {
    const view = await renderEditor();
    const details = view.getByRole("complementary", { name: "Tile details" });
    await drag(view, [[70, 4]]);
    await view.user.click(within(details).getByLabelText("Probability"));
    await view.user.keyboard("{Control>}a{/Control}0.3");
    act(() => view.host.setRole("VIEWER"));
    await view.host.clock.advance(0);
    const kept = within(details).getByRole("list", { name: "Text that was not stored" });
    expect(within(kept).getByRole("status").textContent).toContain("Your “0.3” for Probability was not stored: you can no longer change this document.");
    expect(within(kept).getByRole("button", { name: "Copy" })).toBeTruthy();
    await view.user.click(within(kept).getByRole("button", { name: "Dismiss" }));
    expect(within(details).queryByRole("list", { name: "Text that was not stored" }), "a dismissed line is gone").toBeNull();
  });

  /**
   * Stores content as if it had been saved earlier: the server and the editor both start from it.
   *
   * @param view - the view
   * @param update - the change
   */
  async function seed(view: Awaited<ReturnType<typeof renderView>>, update: (content: Raw) => Raw): Promise<void> {
    act(() => view.document.handle.change((content) => update(content as Raw)));
    await act(() => view.document.handle.flush());
  }

  /**
   * Reads the stored tileset from the server.
   *
   * @param view - the view
   * @returns the content
   */
  function stored(view: Awaited<ReturnType<typeof renderView>>): Raw {
    return view.host.server.get(view.documentId)?.content as Raw;
  }

  test("a terrain drag that meets another person's change of the terrain list is a notice at the terrains, and both choices store a sound tileset", async () => {
    for (const choice of ["Keep mine", "Take Ada’s"] as const) {
      const view = await renderEditor();
      await seed(view, (content) => {
        let next = addWangSet(content, "Ground", "corner");
        for (const [name, color] of [["Grass", "#00aa00"], ["Sand", "#ddcc88"], ["Water", "#2266cc"]] as const) {
          next = addWangColor(next, 0, name, color);
        }
        return next;
      });
      await view.user.click(view.getByRole("radio", { name: "Terrains" }));
      // Erik marks tile 7 as Water, number 3 in his set; before his save goes out, Ada removes Sand and adds Lava.
      act(() => view.document.handle.change((content) => setWangId(content, 0, 7, [0, 3, 0, 3, 0, 3, 0, 3])));
      view.host.server.edit(view.documentId, (content) => addWangColor(removeWangColor(content, 0, 2), 0, "Lava", "#cc3300"));
      await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
      const terrainsOf = (): unknown => ((stored(view).wangSets as readonly Raw[])[0]?.colors as readonly Raw[]).map((color) => color.name);
      const marksOf = (): unknown => ((stored(view).wangSets as readonly Raw[])[0]?.tiles as readonly Raw[] | undefined ?? []).map((tile) => [tile.tileId, tile.wangId]);
      expect(terrainsOf(), "nothing Ada saved is written over unseen").toEqual(["Grass", "Water", "Lava"]);
      expect(marksOf(), "no mark lands on Lava").toEqual([]);
      expect(view.host.toasts).toEqual([]);
      const details = view.getByRole("complementary", { name: "Tile details" });
      expect(within(details).getByText("Ada changed the terrain sets too. You see your unsaved version; theirs stays saved until you choose.")).toBeTruthy();
      // Erik's own terrains and marks stay in sight while he decides, and the sheet says that they are unsaved.
      const terrainNames = (): string[] => within(details).getAllByRole("textbox").map((box) => (box as HTMLInputElement).value);
      expect(terrainNames()).toContain("Sand");
      expect(terrainNames()).not.toContain("Lava");
      expect(view.container.querySelector("[data-palette-scroll][data-conflict]")).not.toBeNull();
      expect(within(details).getByText("Keep mine brings in Sand and 1 mark, and removes Lava.")).toBeTruthy();
      if (choice === "Keep mine") {
        // The terrain sets are locked until Erik decides: marking on is refused, with why.
        act(() => view.document.handle.change((content) => setWangId(content, 0, 9, [0, 1, 0, 1, 0, 1, 0, 1])));
        expect(view.host.toasts.at(-1)?.message).toBe("Nothing changed: the terrain sets has an open conflict. Keep your version or take the other one first.");
        expect(within(details).getByText("Keep mine brings in Sand and 1 mark, and removes Lava.")).toBeTruthy();
      }
      await view.user.click(within(details).getByRole("button", { name: choice }));
      await act(() => view.document.handle.flush());
      expect(view.document.handle.conflicts).toEqual([]);
      expect(view.container.querySelector("[data-palette-scroll][data-conflict]")).toBeNull();
      expect(terrainNames()).toContain(choice === "Keep mine" ? "Sand" : "Lava");
      if (choice === "Keep mine") {
        expect(terrainsOf()).toEqual(["Grass", "Sand", "Water"]);
        expect(marksOf()).toEqual([[7, "0,3,0,3,0,3,0,3"]]);
      } else {
        expect(terrainsOf()).toEqual(["Grass", "Water", "Lava"]);
        expect(marksOf()).toEqual([]);
      }
      cleanup();
    }
  });

  test("an animation both people changed waits for the person: an edit meant for a removed frame never lands on another", async () => {
    const view = await renderEditor();
    await seed(view, (content) => setAnimation(content, 0, [{ tileId: 1, duration: 100 }, { tileId: 2, duration: 100 }, { tileId: 1, duration: 100 }]));
    act(() => view.document.handle.change((content) => setAnimation(content, 0, [{ tileId: 2, duration: 100 }, { tileId: 1, duration: 100 }])));
    view.host.server.edit(view.documentId, (content) => setAnimation(content, 0, [{ tileId: 1, duration: 300 }, { tileId: 2, duration: 100 }, { tileId: 1, duration: 100 }]));
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    expect(storedTile(stored(view), 0)?.animation).toEqual([{ tileId: 1, duration: 300 }, { tileId: 2, duration: 100 }, { tileId: 1, duration: 100 }]);
    expect(view.document.handle.conflicts.map((conflict) => conflict.place)).toEqual(["animation of tile 0"]);
    expect(view.host.toasts).toEqual([]);
  });

  test("a conflict locks its collision shape: a list that carries the held value is refused, another shape changed in the content is stored", async () => {
    const view = await renderEditor();
    const group = () => "00000000-0000-4000-8000-000000000003";
    const rectangle = (tmxId: number, x: number, y: number): Raw => ({ tmxId, x, y, width: 8, height: 8, order: "a" });
    await seed(view, (content) => setCollision(content, 3, [rectangle(1, 0, 0), rectangle(2, 8, 8)], group));
    const shapesOf = (content: unknown): Raw[] => [...(((storedTile(content as Raw, 3)?.collision as Raw).objects as readonly Raw[]))];
    act(() => view.document.handle.change((content) => setCollision(content, 3, shapesOf(content).map((shape) => (shape.tmxId === 1 ? { ...shape, x: 25 } : shape)), group)));
    view.host.server.edit(view.documentId, (content) => setCollision(content, 3, shapesOf(content).map((shape) => (shape.tmxId === 1 ? { ...shape, x: 15 } : shape)), group));
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    expect(view.document.handle.conflicts).toHaveLength(1);
    // As the collision editor does: the whole list of shapes, read from what the person sees, with one shape changed.
    const next = shapesOf(view.document.handle.held).map((shape) => (shape.tmxId === 2 ? { ...shape, y: 60 } : shape));
    act(() => view.document.handle.change((content) => setCollision(content, 3, next, group)));
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    expect(view.document.handle.conflicts, "only a decision ends the conflict").toHaveLength(1);
    expect(shapesOf(stored(view)).map((shape) => [shape.tmxId, shape.x, shape.y])).toEqual([[1, 15, 0], [2, 8, 8]]);
    expect(view.host.toasts.at(-1)?.message).toBe("Nothing changed: collision shapes of tile 3 has an open conflict. Keep your version or take the other one first.");
    // The other shape, changed in the content as the change is handed it, is not locked.
    let outcome = "";
    act(() => {
      outcome = view.document.handle.change((content) => setCollision(content, 3, shapesOf(content).map((shape) => (shape.tmxId === 2 ? { ...shape, y: 60 } : shape)), group));
    });
    expect(outcome).toBe("applied");
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    expect(shapesOf(stored(view)).map((shape) => [shape.tmxId, shape.x, shape.y])).toEqual([[1, 15, 0], [2, 8, 60]]);
    expect(view.document.handle.conflicts).toHaveLength(1);
    // Another tile is not locked.
    act(() => view.document.handle.change((content) => setCollision(content, 4, [rectangle(1, 0, 0)], () => "00000000-0000-4000-8000-000000000004")));
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    expect(storedTile(stored(view), 4)?.collision).toBeDefined();
  });

  test("arrows in a conflicted field change the person's draft only; Enter then keeps it", async () => {
    const view = await renderEditor();
    choose(view, 1);
    const details = view.getByRole("complementary", { name: "Tile details" });
    commit(within(details).getByLabelText("Probability"), "0.4");
    view.host.server.edit(view.documentId, (content) => ({ ...(content as object), tiles: (content as { tiles: Tiles }).tiles.map((tile) => (tile.id === 1 ? { ...tile, probability: 0.9 } : tile)) }));
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    const field = within(details).getByLabelText("Probability") as HTMLInputElement;
    const probability = (): unknown => (view.host.server.get(view.documentId)?.content as { tiles: Tiles }).tiles.find((tile) => tile.id === 1)?.probability;
    fireEvent.keyDown(field, { key: "ArrowUp" });
    expect(field.value).toBe("0.5");
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    expect(probability(), "nothing is written over theirs by a nudge").toBe(0.9);
    expect(view.document.handle.conflicts).toHaveLength(1);
    fireEvent.keyDown(field, { key: "Enter" });
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    expect(probability()).toBe(0.5);
    expect(view.document.handle.conflicts).toEqual([]);
  });

  test("a collision field at a conflict says so in place; Enter there keeps mine and Escape takes theirs", async () => {
    for (const key of ["Enter", "Escape"] as const) {
      const view = await renderEditor();
      const group = () => "00000000-0000-4000-8000-000000000003";
      const rectangle = (tmxId: number, x: number): Raw => ({ tmxId, x, y: 0, width: 8, height: 8, order: "a" });
      await seed(view, (content) => setCollision(content, 3, [rectangle(1, 0), rectangle(2, 8)], group));
      const shapesOf = (content: unknown): Raw[] => [...(((storedTile(content as Raw, 3)?.collision as Raw).objects as readonly Raw[]))];
      act(() => view.document.handle.change((content) => setCollision(content, 3, shapesOf(content).map((shape) => (shape.tmxId === 1 ? { ...shape, x: 25 } : shape)), group)));
      view.host.server.edit(view.documentId, (content) => setCollision(content, 3, shapesOf(content).map((shape) => (shape.tmxId === 1 ? { ...shape, x: 15 } : shape)), group));
      await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
      choose(view, 3);
      const details = view.getByRole("complementary", { name: "Tile details" });
      const field = within(details).getByLabelText("Rectangle 1: X") as HTMLInputElement;
      expect(field.value).toBe("25");
      const note = within(details).getByText("Ada changed it to “15” meanwhile; you see yours. Enter keeps yours, Escape takes theirs.");
      expect(field.getAttribute("aria-describedby")).toContain(note.id);
      expect(within(details).getByLabelText("Rectangle 2: X").getAttribute("aria-describedby") ?? "").not.toContain("meanwhile");
      // The person reads the note before deciding.
      await view.host.clock.advance(NOTE_READ_MS);
      fireEvent.keyDown(field, { key });
      await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
      expect(view.document.handle.conflicts).toEqual([]);
      expect(shapesOf(stored(view))[0]?.x).toBe(key === "Enter" ? 25 : 15);
      cleanup();
    }
  });

  test("a frame field inside an animation both people changed says it is part of that conflict", async () => {
    const view = await renderEditor();
    await seed(view, (content) => setAnimation(content, 1, [{ tileId: 1, duration: 100 }, { tileId: 2, duration: 100 }]));
    act(() => view.document.handle.change((content) => setAnimation(content, 1, [{ tileId: 1, duration: 200 }, { tileId: 2, duration: 100 }])));
    view.host.server.edit(view.documentId, (content) => setAnimation(content, 1, [{ tileId: 1, duration: 300 }, { tileId: 2, duration: 100 }]));
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    choose(view, 1);
    const details = view.getByRole("complementary", { name: "Tile details" });
    expect((within(details).getByLabelText("Duration of frame 1") as HTMLInputElement).value).toBe("200");
    expect(within(details).getAllByText("Part of animation of tile 1, which Ada changed meanwhile; you see yours. Decide it in the notice above.").length).toBeGreaterThan(0);
  });

  test("taking back a mark while the terrain sets are locked is refused, and the notice names terrains and places", async () => {
    const view = await renderEditor();
    await seed(view, (content) => {
      let next = addWangSet(content, "Ground", "corner");
      for (const [name, color] of [["Grass", "#00aa00"], ["Sand", "#ddcc88"], ["Water", "#2266cc"]] as const) {
        next = addWangColor(next, 0, name, color);
      }
      return setWangId(next, 0, 0, [0, 0, 0, 0, 0, 0, 0, 1]);
    });
    await view.user.click(view.getByRole("radio", { name: "Terrains" }));
    act(() => view.document.handle.change((content) => setWangId(content, 0, 0, [0, 2, 0, 0, 0, 0, 0, 2])));
    view.host.server.edit(view.documentId, (content) => setWangId(content, 0, 0, [0, 0, 0, 0, 0, 0, 0, 3]));
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    const details = view.getByRole("complementary", { name: "Tile details" });
    expect(within(details).getByText("Keep mine sets top right to Sand and top left to Sand.")).toBeTruthy();
    expect(within(details).queryByText(/0,0,0/)).toBeNull();
    // Alt over the top right: refused while the conflict locks the terrain sets; Erik's held marks stay as they were.
    act(() => view.document.handle.change((content) => setWangId(content, 0, 0, [0, 0, 0, 0, 0, 0, 0, 2])));
    expect(view.host.toasts.at(-1)?.message).toBe("Nothing changed: the terrain sets has an open conflict. Keep your version or take the other one first.");
    expect(within(details).getByText("Keep mine sets top right to Sand and top left to Sand.")).toBeTruthy();
    expect(view.document.handle.conflicts).toHaveLength(1);
  });

  test("two people adding a collision shape to the same tile under one number: the other's shape stays, mine waits for the decision, and keeping mine keeps both, numbered apart", async () => {
    const view = await renderEditor();
    const rectangle = { x: 0, y: 0, width: 8, height: 8, order: "a" };
    const ellipse = { x: 2, y: 2, width: 4, height: 4, shape: "ellipse", order: "a" };
    act(() => {
      view.document.handle.change((content) => setCollision(content, 3, [rectangle], () => "00000000-0000-4000-8000-000000000003"));
    });
    view.host.server.edit(view.documentId, (content) => setCollision(content, 3, [ellipse], () => "00000000-0000-4000-8000-000000000003"));
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    const shapes = (): unknown => ((storedTile(stored(view), 3)?.collision as Raw).objects as readonly Raw[]).map((shape) => [shape.tmxId, shape.shape ?? "rectangle"]);
    expect(shapes(), "the other person's shape is not written over, and no second shape appears unasked").toEqual([[1, "ellipse"]]);
    const conflicts = view.document.handle.conflicts;
    expect(conflicts, "my shape is not dropped: it waits in a conflict").toHaveLength(1);
    expect(conflicts[0]?.adds, "keeping mine adds my shape beside theirs").toBe(true);
    act(() => conflicts[0]?.keepMine());
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    expect(shapes()).toEqual([
      [1, "ellipse"],
      [2, "rectangle"],
    ]);
    expect(view.document.handle.conflicts).toHaveLength(0);
  });

  test("two people changing different tiles at once keep both changes, and nobody is told of a conflict", async () => {
    const view = await renderEditor();
    choose(view, 1);
    const details = view.getByRole("complementary", { name: "Tile details" });
    commit(within(details).getByLabelText("Probability"), "0.4");
    // Mira's save of tile 2 lands before Erik's save of tile 1 went out.
    view.host.server.edit(view.documentId, (content) => ({ ...(content as object), tiles: [...(content as { tiles: Tiles }).tiles, { id: 2, type: "", probability: 0.6, properties: [], animation: [] }] }));
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    const stored = view.host.server.get(view.documentId)?.content as { tiles: Tiles };
    expect(stored.tiles.map((tile) => [tile.id, tile.probability])).toEqual([
      [1, 0.4],
      [2, 0.6],
    ]);
    expect(view.host.toasts, "a merge without a conflict says nothing").toEqual([]);
  });

  test("the same probability: the field shows mine with theirs beside it; Enter keeps mine, saved as a change of mine", async () => {
    const view = await renderEditor();
    choose(view, 1);
    const details = view.getByRole("complementary", { name: "Tile details" });
    commit(within(details).getByLabelText("Probability"), "0.4");
    view.host.server.edit(view.documentId, (content) => ({ ...(content as object), tiles: (content as { tiles: Tiles }).tiles.map((tile) => (tile.id === 1 ? { ...tile, probability: 0.9 } : tile)) }));
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    const probability = (): unknown => (view.host.server.get(view.documentId)?.content as { tiles: Tiles }).tiles.find((tile) => tile.id === 1)?.probability;
    expect(probability(), "Ada's value is not written over unseen").toBe(0.9);
    const field = within(details).getByLabelText("Probability") as HTMLInputElement;
    expect(field.value).toBe("0.4");
    expect(within(details).getByText("Ada changed it to “0.9” meanwhile; you see yours. Enter keeps yours, Escape takes theirs.")).toBeTruthy();
    expect(view.host.toasts).toEqual([]);
    fireEvent.blur(field);
    expect(view.document.handle.conflicts, "leaving the field decides nothing").toHaveLength(1);
    fireEvent.keyDown(field, { key: "Enter" });
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    expect(probability()).toBe(0.4);
    expect(view.document.handle.conflicts).toEqual([]);
    expect(within(details).queryByText(/meanwhile/)).toBeNull();
  });

  test("the same probability: Escape takes theirs, and nothing of mine is saved", async () => {
    const view = await renderEditor();
    choose(view, 1);
    const details = view.getByRole("complementary", { name: "Tile details" });
    commit(within(details).getByLabelText("Probability"), "0.4");
    view.host.server.edit(view.documentId, (content) => ({ ...(content as object), tiles: (content as { tiles: Tiles }).tiles.map((tile) => (tile.id === 1 ? { ...tile, probability: 0.9 } : tile)) }));
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    const field = within(details).getByLabelText("Probability") as HTMLInputElement;
    fireEvent.keyDown(field, { key: "Escape" });
    expect(field.value).toBe("0.9");
    expect(view.document.handle.conflicts).toEqual([]);
    const saves = view.host.server.saves.length;
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    expect(view.host.server.saves.length).toBe(saves);
  });

  test("a key pressed before the note could be read decides nothing and stores nothing; once it was read, the key decides", async () => {
    for (const key of ["Enter", "ArrowUp", "Escape"] as const) {
      const view = await renderEditor();
      choose(view, 1);
      const details = view.getByRole("complementary", { name: "Tile details" });
      const field = within(details).getByLabelText("Probability") as HTMLInputElement;
      const probability = (): unknown => (view.content() as { tiles: Tiles }).tiles.find((entry) => entry.id === 1)?.probability;
      fireEvent.change(field, { target: { value: "3" } });
      act(() => view.document.handle.change((content) => ({ ...(content as object), tiles: (content as { tiles: Tiles }).tiles.map((tile) => (tile.id === 1 ? { ...tile, probability: 4 } : tile)) })));
      const note = within(details).getByText("Changed to “4” meanwhile. Enter keeps yours, Escape takes it.");
      const undoBefore = view.document.handle.history.undoLabel;
      await view.host.clock.advance(NOTE_READ_MS - 1);
      fireEvent.keyDown(field, { key });
      expect(probability(), `${key} a moment after the note appeared stores nothing`).toBe(4);
      expect(field.value, `${key} a moment after the note appeared keeps the typing`).toBe("3");
      expect(view.document.handle.history.undoLabel).toBe(undoBefore);
      expect(note.isConnected && note.hasAttribute("data-note-reminded"), "the note is still there, and stressed").toBe(true);
      expect(details.textContent).toContain("Not decided yet: read the note first.");
      await view.host.clock.advance(1);
      fireEvent.keyDown(field, { key });
      expect(probability(), `${key} once the note was read decides`).toBe(key === "Enter" ? 3 : key === "ArrowUp" ? 3.1 : 4);
      expect(field.value).toBe(key === "Escape" ? "4" : key === "Enter" ? "3" : "3.1");
      cleanup();
    }
  });

  test("a value stored with Enter over one another person saved meanwhile is saved as a decision, so that person is told", async () => {
    const view = await renderEditor();
    choose(view, 1);
    const details = view.getByRole("complementary", { name: "Tile details" });
    const field = within(details).getByLabelText("Probability") as HTMLInputElement;
    fireEvent.change(field, { target: { value: "3" } });
    view.host.server.edit(view.documentId, (content) => ({ ...(content as object), tiles: [...((content as { tiles?: Tiles }).tiles ?? []).filter((tile) => tile.id !== 1), { id: 1, probability: 4 }] }));
    await view.host.clock.advance(DOCUMENT_TIMING.refreshMs);
    await waitFor(() => expect(within(details).getByText(/meanwhile/)).toBeTruthy());
    await view.host.clock.advance(NOTE_READ_MS);
    fireEvent.keyDown(field, { key: "Enter" });
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    expect((view.content() as { tiles: Tiles }).tiles.find((entry) => entry.id === 1)?.probability).toBe(3);
    expect(view.host.server.get(view.documentId)?.summary.saveId?.startsWith("keep_"), "the save carries the decision").toBe(true);
  });

  test("an ordinary edit is not saved as a decision", async () => {
    const view = await renderEditor();
    choose(view, 1);
    const details = view.getByRole("complementary", { name: "Tile details" });
    commit(within(details).getByLabelText("Probability"), "2");
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    expect(view.host.server.get(view.documentId)?.summary.saveId?.startsWith("keep_")).toBe(false);
  });

  test("keeps what the person types when someone else changes the field, and says so", async () => {
    const view = await renderEditor();
    choose(view, 1);
    const details = view.getByRole("complementary", { name: "Tile details" });
    const field = within(details).getByLabelText("Probability") as HTMLInputElement;
    fireEvent.change(field, { target: { value: "3" } });
    act(() => view.document.handle.change((content) => ({ ...(content as object), tiles: (content as { tiles: Tiles }).tiles.map((tile) => (tile.id === 1 ? { ...tile, probability: 4 } : tile)) })));
    expect(field.value).toBe("3");
    expect(within(details).getByText("Changed to “4” meanwhile. Enter keeps yours, Escape takes it.")).toBeTruthy();
    // The person reads the note before deciding.
    await view.host.clock.advance(NOTE_READ_MS);
    fireEvent.keyDown(field, { key: "Enter" });
    expect((view.content() as { tiles: Tiles }).tiles.find((entry) => entry.id === 1)?.probability).toBe(3);
  });

  test("covers a tile with a collision rectangle, sizes it and removes it", async () => {
    const view = await renderEditor();
    choose(view, 2);
    const details = view.getByRole("complementary", { name: "Tile details" });
    await view.user.click(within(details).getByRole("button", { name: "Cover the whole tile" }));
    const collision = (view.content() as { tiles: Tiles }).tiles.find((entry) => entry.id === 2)?.collision as { objects: unknown[]; layer: { drawOrder: string } };
    expect(collision.objects).toEqual([{ x: 0, y: 0, width: 16, height: 16, order: "00000", tmxId: 1 }]);
    expect(collision.layer.drawOrder).toBe("index");
    commit(within(details).getByLabelText("Rectangle 1: Width"), "8");
    expect(view.document.handle.history.undoLabel).toBe("Changed the collision shapes of tile 2");
    await view.user.click(within(details).getByRole("button", { name: "Remove Rectangle 1" }));
    expect((view.content() as { tiles: Tiles }).tiles.find((entry) => entry.id === 2), "a tile that carries nothing is left out").toBeUndefined();
  });

  test("adds a terrain set and marks a whole tile from the keyboard and corners by dragging over the sheet", async () => {
    const view = await renderEditor();
    await view.user.click(view.getByRole("radio", { name: "Terrains" }));
    const details = view.getByRole("complementary", { name: "Tile details" });
    await view.user.click(within(details).getByRole("button", { name: "Add a terrain set" }));
    await view.user.click(within(details).getByRole("button", { name: "Add a terrain" }));
    const palette = view.getByRole("group", { name: "Tiles of Meadow" });
    fireEvent.keyDown(palette, { key: "Home" });
    fireEvent.keyDown(palette, { key: "Enter" });
    expect(view.document.handle.history.undoLabel).toBe("Marked terrains on 1 tile");
    // At zoom 4 a tile is 64 px; the top left quarter of tile 1 and of tile 2.
    fireEvent.pointerDown(palette, { clientX: 70, clientY: 4, button: 0, pointerId: 1 });
    fireEvent.pointerMove(palette, { clientX: 134, clientY: 4, buttons: 1, pointerId: 1 });
    fireEvent.pointerUp(palette, { clientX: 134, clientY: 4, pointerId: 1 });
    const sets = (view.content() as { wangSets: readonly { readonly type: string; readonly tiles: unknown[] }[] }).wangSets;
    expect(sets[0]?.type).toBe("corner");
    expect(sets[0]?.tiles).toEqual([
      { tileId: 0, wangId: "0,1,0,1,0,1,0,1" },
      { tileId: 1, wangId: "0,0,0,0,0,0,0,1" },
      { tileId: 2, wangId: "0,0,0,0,0,0,0,1" },
    ]);
    expect(view.document.handle.history.undoLabel).toBe("Marked terrains on 2 tiles");
    expect(within(details).getByText("Every combination has a tile.")).toBeTruthy();
  });

  test("follows Escape and Alt as elsewhere, and says why a click in the sheet marks nothing", async () => {
    const view = await renderEditor();
    const palette = view.getByRole("group", { name: "Tiles of Meadow" });
    const details = view.getByRole("complementary", { name: "Tile details" });
    choose(view, 1);
    fireEvent.keyDown(palette, { key: "Escape" });
    expect(within(details).getByText("Choose a tile in the sheet to edit it."), "Escape lets go of the chosen tile").toBeTruthy();

    await view.user.click(view.getByRole("radio", { name: "Terrains" }));
    fireEvent.click(palette, { clientX: 4, clientY: 4 });
    expect(view.getByText("Add a terrain set first, then a terrain to mark tiles with.")).toBeTruthy();
    await view.user.click(within(details).getByRole("button", { name: "Add a terrain set" }));
    await view.user.click(within(details).getByRole("button", { name: "Add a terrain" }));
    fireEvent.keyDown(palette, { key: "Home" });
    fireEvent.keyDown(palette, { key: "Enter" });

    // A drag withdrawn with Escape changes nothing, even when the pointer goes on moving.
    const before = view.document.handle.history.undoLabel;
    fireEvent.pointerDown(palette, { clientX: 70, clientY: 4, button: 0, pointerId: 1 });
    fireEvent.keyDown(palette, { key: "Escape" });
    fireEvent.pointerMove(palette, { clientX: 134, clientY: 4, buttons: 1, pointerId: 1 });
    fireEvent.pointerUp(palette, { clientX: 134, clientY: 4, pointerId: 1 });
    // The browser follows the release with a click; the notice stays for the person to read.
    fireEvent.click(palette, { clientX: 134, clientY: 4 });
    expect(view.document.handle.history.undoLabel).toBe(before);
    expect(view.getByText("Marking withdrawn; nothing was changed.")).toBeTruthy();

    // Alt and a drag take marks away.
    fireEvent.pointerDown(palette, { clientX: 4, clientY: 4, button: 0, pointerId: 1, altKey: true });
    fireEvent.pointerUp(palette, { clientX: 4, clientY: 4, pointerId: 1, altKey: true });
    const sets = (view.content() as { wangSets: readonly { readonly tiles: unknown[] }[] }).wangSets;
    expect(sets[0]?.tiles).toEqual([{ tileId: 0, wangId: "0,1,0,1,0,1,0,0" }]);
  });

  test("a new tileset without tiles asks for its image and tile size, says how many tiles that makes, and cuts them as one step", async () => {
    const host = createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 48 }], pickAsset: { asset: SHEET } });
    const empty = { name: "", tileWidth: 16, tileHeight: 16, tileCount: 0, columns: 0, className: "", image: null, properties: [], wangSets: [], tiles: [] };
    const view = await renderView(TilesetView, { documentType: TILESET, content: empty, module: definition, host });
    await view.host.clock.advance(0);
    const form = view.getByRole("form", { name: "Where do the tiles come from?" });
    // A tileset without tiles is not called an image collection before it has any.
    expect(view.queryByText(/Image collection/)).toBeNull();
    // Pressing the button before an image is chosen says why nothing happened.
    await view.user.click(within(form).getByRole("button", { name: "Cut the tiles" }));
    expect(within(form).getByRole("status").textContent).toBe("Choose an image first.");
    expect((view.content() as { tileCount: number }).tileCount).toBe(0);

    await view.user.click(within(form).getByRole("button", { name: "Choose an image…" }));
    await waitFor(() => expect(within(form).getByText("meadow.png, 64 × 48 pixels")).toBeTruthy());
    expect(within(form).getByRole("status").textContent).toBe("That makes 12 tiles in 4 columns.");
    const tileWidth = within(form).getByLabelText("Tile width");
    await view.user.clear(tileWidth);
    await view.user.type(tileWidth, "32");
    expect(within(form).getByRole("status").textContent).toBe("That makes 6 tiles in 2 columns.");
    await view.user.type(within(form).getByLabelText("Tile height"), "{Enter}");

    const content = view.content() as Record<string, unknown>;
    // A tileset without a name of its own takes the document's, so the file and the sheet's label name it.
    expect(content).toMatchObject({ name: "Document", tileWidth: 32, tileHeight: 16, columns: 2, tileCount: 6, image: { source: "meadow.png", file: { asset: SHEET }, width: 64, height: 48 } });
    expect(view.document.handle.history.undoLabel).toBe("Cut 6 tiles from meadow.png");
    // The sheet shows the tiles now.
    expect(await view.findByRole("group", { name: "Tiles of Document" })).toBeTruthy();
    view.document.handle.history.undo();
    expect((view.content() as { tileCount: number }).tileCount).toBe(0);
  });

  test("a collision drag covers the pixel under the pointer where it starts and where it ends, wherever inside them the pointer is", async () => {
    const view = await renderEditor();
    choose(view, 2);
    const details = view.getByRole("complementary", { name: "Tile details" });
    const canvas = within(details).getByRole("img", { name: "Collision shapes of tile 2" });
    // A 16 px tile is drawn at 16 screen pixels per pixel. The drag starts low and right inside pixel (1, 1) and ends
    // low inside pixel (3, 2): the shape is those pixels and the ones between, never the next pixel down or right.
    fireEvent.pointerDown(canvas, { clientX: 30, clientY: 30, button: 0, pointerId: 1 });
    fireEvent.pointerMove(canvas, { clientX: 60, clientY: 46, buttons: 1, pointerId: 1 });
    fireEvent.pointerUp(canvas, { clientX: 60, clientY: 46, pointerId: 1 });
    const objects = (): unknown => ((view.content() as { tiles: Tiles }).tiles.find((entry) => entry.id === 2)?.collision as { objects: Raw[] }).objects.map(({ x, y, width, height }) => ({ x, y, width, height }));
    expect(objects()).toEqual([{ x: 1, y: 1, width: 3, height: 2 }]);
    // Dragged up and left, from low inside pixel (5, 6) to the top of pixel (4, 4): still both pixels and those between.
    fireEvent.pointerDown(canvas, { clientX: 94, clientY: 110, button: 0, pointerId: 1 });
    fireEvent.pointerMove(canvas, { clientX: 64, clientY: 64, buttons: 1, pointerId: 1 });
    fireEvent.pointerUp(canvas, { clientX: 64, clientY: 64, pointerId: 1 });
    expect(objects()).toEqual([
      { x: 1, y: 1, width: 3, height: 2 },
      { x: 4, y: 4, width: 2, height: 3 },
    ]);
    // Past the tile's edge the drag stops at the last pixel.
    fireEvent.pointerDown(canvas, { clientX: 300, clientY: 300, button: 0, pointerId: 1 });
    fireEvent.pointerMove(canvas, { clientX: 900, clientY: 236, buttons: 1, pointerId: 1 });
    fireEvent.pointerUp(canvas, { clientX: 900, clientY: 236, pointerId: 1 });
    expect(objects()).toContainEqual({ x: 15, y: 14, width: 1, height: 2 });
  });

  test("a collision shape is selected by a click, moved by a drag, resized at a corner, nudged by arrows, let go with Escape and removed with Delete", async () => {
    const view = await renderEditor();
    choose(view, 2);
    const details = view.getByRole("complementary", { name: "Tile details" });
    const canvas = within(details).getByRole("img", { name: "Collision shapes of tile 2" });
    const objects = (): unknown => ((view.content() as { tiles: Tiles }).tiles.find((entry) => entry.id === 2)?.collision as { objects: Raw[] } | undefined)?.objects.map(({ x, y, width, height }) => ({ x, y, width, height }));
    const press = (from: readonly [number, number], to: readonly [number, number]): void => {
      fireEvent.pointerDown(canvas, { clientX: from[0], clientY: from[1], button: 0, pointerId: 1 });
      fireEvent.pointerMove(canvas, { clientX: to[0], clientY: to[1], buttons: 1, pointerId: 1 });
      fireEvent.pointerUp(canvas, { clientX: to[0], clientY: to[1], pointerId: 1 });
    };
    // The enlarged tile says what its gestures do.
    expect(document.getElementById(canvas.getAttribute("aria-describedby") ?? "")?.textContent).toMatch(/Click a shape to select it, drag it to move it/);
    press([30, 30], [60, 46]);
    expect(objects()).toEqual([{ x: 1, y: 1, width: 3, height: 2 }]);

    // A click on the shape selects it and draws nothing.
    press([40, 24], [40, 24]);
    expect(within(details).getByText("Rectangle 1 selected").getAttribute("role")).toBe("status");
    expect(objects()).toEqual([{ x: 1, y: 1, width: 3, height: 2 }]);

    // A drag that starts on the shape moves it by the pixels the pointer crossed, instead of drawing a second one.
    press([40, 24], [72, 56]);
    expect(objects()).toEqual([{ x: 3, y: 3, width: 3, height: 2 }]);

    // The south-east corner of the selected shape resizes it to cover the pixel under the pointer.
    press([96, 80], [120, 100]);
    expect(objects()).toEqual([{ x: 3, y: 3, width: 5, height: 4 }]);

    fireEvent.keyDown(canvas, { key: "ArrowRight" });
    fireEvent.keyDown(canvas, { key: "ArrowUp", shiftKey: true });
    expect(objects()).toEqual([{ x: 4, y: -5, width: 5, height: 4 }]);
    view.document.handle.history.undo();
    expect(objects()).toEqual([{ x: 4, y: 3, width: 5, height: 4 }]);

    // Escape lets the shape go: Delete then removes nothing.
    fireEvent.keyDown(canvas, { key: "Escape" });
    fireEvent.keyDown(canvas, { key: "Delete" });
    expect(objects()).toEqual([{ x: 4, y: 3, width: 5, height: 4 }]);

    press([80, 64], [80, 64]);
    fireEvent.keyDown(canvas, { key: "Delete" });
    expect(objects() ?? []).toEqual([]);
    expect(document.activeElement).toBe(canvas);
    view.document.handle.history.undo();
    expect(objects()).toEqual([{ x: 4, y: 3, width: 5, height: 4 }]);
  });

  test("says why a collision drag of no size drew nothing", async () => {
    const view = await renderEditor();
    choose(view, 2);
    const details = view.getByRole("complementary", { name: "Tile details" });
    const canvas = within(details).getByRole("img", { name: "Collision shapes of tile 2" });
    fireEvent.pointerDown(canvas, { clientX: 10, clientY: 10, button: 0, pointerId: 1 });
    fireEvent.pointerUp(canvas, { clientX: 10, clientY: 10, pointerId: 1 });
    expect(within(details).getByText("Drag across the tile to give the shape a width and a height.")).toBeTruthy();
    fireEvent.pointerDown(canvas, { clientX: 10, clientY: 10, button: 0, pointerId: 1 });
    fireEvent.pointerMove(canvas, { clientX: 60, clientY: 60, pointerId: 1 });
    fireEvent.keyDown(canvas, { key: "Escape" });
    fireEvent.pointerUp(canvas, { clientX: 60, clientY: 60, pointerId: 1 });
    expect(within(details).getByText("Drawing withdrawn.")).toBeTruthy();
    expect((view.content() as { tiles: Tiles }).tiles.find((entry) => entry.id === 2)).toBeUndefined();
  });

  test("opens on the tile a map's dock asked for", async () => {
    const host = createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
    const view = await renderView(TilesetView, { documentType: TILESET, content: CONTENT, module: definition, host, intent: { tile: "5" } });
    await view.host.clock.advance(0);
    const details = view.getByRole("complementary", { name: "Tile details" });
    expect(within(details).getByRole("heading", { name: "Tile 5" })).toBeTruthy();
  });

  test("shows a viewer the tile and the terrains without anything to change", async () => {
    const host = createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
    const view = await renderView(TilesetView, { documentType: TILESET, content: CONTENT, module: definition, host, role: "VIEWER" });
    choose(view, 1);
    const details = view.getByRole("complementary", { name: "Tile details" });
    expect(within(details).getByText("speed")).toBeTruthy();
    expect(within(details).queryByRole("button", { name: "Add a frame" })).toBeNull();
    expect(within(details).queryByRole("button", { name: "Cover the whole tile" })).toBeNull();
    await view.user.click(view.getByRole("radio", { name: "Terrains" }));
    expect(within(details).queryByRole("button", { name: "Add a terrain set" })).toBeNull();
  });
});

/**
 * The panel a contributing module adds: it shows its payload and writes a new one.
 *
 * @param props - what the tileset editor hands a panel
 * @returns the panel
 */
function MaskPanel(props: TilesetPanelProps): ReactElement {
  const rows = (props.payload?.data as { rows?: string[] } | undefined)?.rows ?? [];
  return (
    <div>
      <p>{`mask of tile ${String(props.tile.id)}: ${rows.join("/") || "none"}`}</p>
      <button type="button" disabled={!props.canEdit} onClick={() => props.setPayload({ kind: "solid", rows: ["#."] }, `Masked tile ${String(props.tile.id)}`)}>
        Mask it
      </button>
    </div>
  );
}

/** A module that keeps masks on tiles. */
const maskModule = defineModule({
  id: "acme.engine",
  messages: defineMessages({ en: { mask: "Collision mask" }, de: { mask: "Kollisionsmaske" }, ja: { mask: "当たり判定マスク" } }),
  views: [],
  contributions: [contribute("core.map/tileset-panels@1", "mask", { title: "mask", payload: "acme.engine:mask", version: 2, load: async () => MaskPanel })],
});

describe("panels of other modules", () => {
  afterEach(cleanup);

  test("show the chosen tile's payload and store a new one as a labeled step", async () => {
    const view = await renderEditor([maskModule]);
    choose(view, 5);
    const details = view.getByRole("complementary", { name: "Tile details" });
    expect(await within(details).findByText("mask of tile 5: none")).toBeTruthy();
    expect(within(details).getByRole("heading", { name: "Collision mask" })).toBeTruthy();
    await view.user.click(within(details).getByRole("button", { name: "Mask it" }));
    const tile = (view.content() as { tiles: Tiles }).tiles.find((entry) => entry.id === 5);
    expect(tile?.payloads).toEqual([{ $payload: "acme.engine:mask", version: 2, data: { kind: "solid", rows: ["#."] } }]);
    expect(view.document.handle.history.undoLabel).toBe("Masked tile 5");
    expect(within(details).getByText("mask of tile 5: #.")).toBeTruthy();
  });
});

/**
 * A panel that fails while rendering.
 *
 * @throws Error always
 */
function BrokenPanel(): ReactElement {
  throw new Error("the panel broke");
}

/** A module whose panel fails. */
const brokenModule = defineModule({
  id: "acme.broken",
  messages: defineMessages({ en: { broken: "Broken data" }, de: { broken: "Kaputte Daten" }, ja: { broken: "壊れたデータ" } }),
  views: [],
  contributions: [contribute("core.map/tileset-panels@1", "broken", { title: "broken", load: async () => BrokenPanel })],
});

describe("a panel that fails", () => {
  afterEach(cleanup);

  test("is replaced by a note while the editor goes on", async () => {
    const view = await renderEditor([brokenModule]);
    choose(view, 2);
    const details = view.getByRole("complementary", { name: "Tile details" });
    expect(await within(details).findByText("This part of the tile could not be shown.")).toBeTruthy();
    commit(within(details).getByLabelText("Probability"), "0.5");
    expect((view.content() as { tiles: Tiles }).tiles.find((entry) => entry.id === 2)?.probability).toBe(0.5);
  });
});

describe("terrain drags", () => {
  afterEach(cleanup);

  /**
   * Opens the terrains with one corner set of two terrains.
   *
   * @returns the view, the sheet and the panel
   */
  async function terrainsReady(): Promise<{ readonly view: Awaited<ReturnType<typeof renderView>>; readonly palette: HTMLElement; readonly details: HTMLElement }> {
    const view = await renderEditor();
    await view.user.click(view.getByRole("radio", { name: "Terrains" }));
    const details = view.getByRole("complementary", { name: "Tile details" });
    await view.user.click(within(details).getByRole("button", { name: "Add a terrain set" }));
    await view.user.click(within(details).getByRole("button", { name: "Add a terrain" }));
    await view.user.click(within(details).getByRole("button", { name: "Add a terrain" }));
    return { view, palette: view.getByRole("group", { name: "Tiles of Meadow" }), details };
  }

  /**
   * Reads the stored marks of the first set.
   *
   * @param view - the view
   * @returns the marked tiles
   */
  function marked(view: Awaited<ReturnType<typeof renderView>>): unknown {
    return (view.content() as { wangSets: readonly { readonly tiles: unknown }[] }).wangSets[0]?.tiles;
  }

  test("a drag let go past the sheet's edge keeps its marks and starts the next drag afresh", async () => {
    const { view, palette } = await terrainsReady();
    fireEvent.pointerDown(palette, { clientX: 4, clientY: 4, button: 0, pointerId: 1 });
    fireEvent.pointerMove(palette, { clientX: 70, clientY: 4, buttons: 1, pointerId: 1 });
    fireEvent.pointerUp(palette, { clientX: 900, clientY: 900, pointerId: 1 });
    expect(marked(view)).toEqual([
      { tileId: 0, wangId: "0,0,0,0,0,0,0,2" },
      { tileId: 1, wangId: "0,0,0,0,0,0,0,2" },
    ]);
    fireEvent.pointerDown(palette, { clientX: 200, clientY: 4, button: 0, pointerId: 1 });
    fireEvent.pointerUp(palette, { clientX: 200, clientY: 4, pointerId: 1 });
    expect(view.document.handle.history.undoLabel, "the next drag counts only its own tiles").toBe("Marked terrains on 1 tile");
  });

  test("a cancelled drag is withdrawn and says so", async () => {
    const { view, palette } = await terrainsReady();
    fireEvent.pointerDown(palette, { clientX: 4, clientY: 4, button: 0, pointerId: 1 });
    fireEvent.pointerCancel(palette, { pointerId: 1 });
    expect(view.getByText("Marking withdrawn; nothing was changed.")).toBeTruthy();
    expect(marked(view)).toEqual([]);
  });

  test("writes only the places it touched, so another person's marks on the same tile stay", async () => {
    const { view, palette } = await terrainsReady();
    fireEvent.pointerDown(palette, { clientX: 4, clientY: 4, button: 0, pointerId: 1 });
    // While the drag goes on, another person marks the bottom right corner of the same tile.
    act(() =>
      view.document.handle.change((content) => {
        const sets = (content as { wangSets: readonly Readonly<Record<string, unknown>>[] }).wangSets;
        return { ...(content as object), wangSets: [{ ...sets[0], tiles: [{ tileId: 0, wangId: "0,0,0,1,0,0,0,0" }] }] };
      }),
    );
    fireEvent.pointerUp(palette, { clientX: 4, clientY: 4, pointerId: 1 });
    expect(marked(view)).toEqual([{ tileId: 0, wangId: "0,0,0,1,0,0,0,2" }]);
  });

  test("a terrain removed by another person during a drag ends it with a sentence, and nothing fails afterwards", async () => {
    const { view, palette, details } = await terrainsReady();
    fireEvent.pointerDown(palette, { clientX: 4, clientY: 4, button: 0, pointerId: 1 });
    act(() =>
      view.document.handle.change((content) => {
        const sets = (content as { wangSets: readonly Readonly<Record<string, unknown>>[] }).wangSets;
        const colors = sets[0]?.colors as readonly unknown[];
        return { ...(content as object), wangSets: [{ ...sets[0], colors: colors.slice(0, 1) }] };
      }),
    );
    fireEvent.pointerUp(palette, { clientX: 4, clientY: 4, pointerId: 1 });
    // The browser's click after the release must not replace the sentence with advice to choose a terrain.
    fireEvent.click(palette, { clientX: 4, clientY: 4 });
    expect(view.getByText("The terrain you marked with is no longer in the set, so the marks of that drag were not kept.")).toBeTruthy();
    expect(within(details).getAllByRole("radio").some((radio) => (radio as HTMLInputElement).checked), "no terrain is chosen any more").toBe(false);
    await view.user.click(within(details).getByRole("radio", { name: "Terrain 1" }));
    fireEvent.keyDown(palette, { key: "Enter" });
    expect(marked(view)).toEqual([{ tileId: 0, wangId: "0,1,0,1,0,1,0,1" }]);
  });

  /**
   * Removes a terrain as another person does, by changing the stored set.
   *
   * @param view - the view
   * @param number - the terrain's number, from 1
   */
  function removedElsewhere(view: Awaited<ReturnType<typeof renderView>>, number: number): void {
    act(() =>
      view.document.handle.change((content) => {
        const sets = (content as { wangSets: readonly Readonly<Record<string, unknown>>[] }).wangSets;
        const colors = sets[0]?.colors as readonly unknown[];
        return { ...(content as object), wangSets: [{ ...sets[0], colors: colors.filter((_, index) => index !== number - 1) }] };
      }),
    );
  }

  test("the terrain chosen by default, removed during a drag, ends the drag visibly instead of marking with the next one", async () => {
    const view = await renderEditor();
    await view.user.click(view.getByRole("radio", { name: "Terrains" }));
    const details = view.getByRole("complementary", { name: "Tile details" });
    await view.user.click(within(details).getByRole("button", { name: "Add a terrain set" }));
    // Terrains added by another person: nobody here clicked one, so the first is chosen by default.
    act(() => view.document.handle.change((content) => ({ ...(content as object), wangSets: [{ ...(content as { wangSets: readonly object[] }).wangSets[0], colors: [{ name: "Grass", color: "#00aa00", tile: -1, probability: 1 }, { name: "Dirt", color: "#aa5500", tile: -1, probability: 1 }] }] })));
    const palette = view.getByRole("group", { name: "Tiles of Meadow" });
    fireEvent.pointerDown(palette, { clientX: 4, clientY: 4, button: 0, pointerId: 1 });
    fireEvent.pointerMove(palette, { clientX: 70, clientY: 4, buttons: 1, pointerId: 1 });
    removedElsewhere(view, 1);
    fireEvent.pointerUp(palette, { clientX: 70, clientY: 4, pointerId: 1 });
    fireEvent.click(palette, { clientX: 70, clientY: 4 });
    expect(marked(view)).toEqual([]);
    expect(view.getByText("The terrain you marked with is no longer in the set, so the marks of that drag were not kept.")).toBeTruthy();
    expect((within(details).getByRole("radio", { name: "Dirt" }) as HTMLInputElement).checked, "Dirt was never chosen").toBe(false);
  });

  test("a terrain removed before the chosen one during a drag leaves the drag's marks on the terrain chosen", async () => {
    const { view, palette, details } = await terrainsReady();
    await view.user.click(within(details).getByRole("button", { name: "Add a terrain" }));
    await view.user.click(within(details).getByRole("radio", { name: "Terrain 2" }));
    fireEvent.pointerDown(palette, { clientX: 4, clientY: 4, button: 0, pointerId: 1 });
    fireEvent.pointerMove(palette, { clientX: 70, clientY: 4, buttons: 1, pointerId: 1 });
    removedElsewhere(view, 1);
    fireEvent.pointerMove(palette, { clientX: 140, clientY: 4, buttons: 1, pointerId: 1 });
    fireEvent.pointerUp(palette, { clientX: 140, clientY: 4, pointerId: 1 });
    fireEvent.click(palette, { clientX: 140, clientY: 4 });
    // Terrain 2 is now number 1: every mark of the drag, before and after the removal, is it.
    expect(marked(view)).toEqual([
      { tileId: 0, wangId: "0,0,0,0,0,0,0,1" },
      { tileId: 1, wangId: "0,0,0,0,0,0,0,1" },
      { tileId: 2, wangId: "0,0,0,0,0,0,0,1" },
    ]);
    expect((within(details).getByRole("radio", { name: "Terrain 2" }) as HTMLInputElement).checked).toBe(true);
  });

  test("renaming the chosen terrain keeps it chosen, and a new terrain's name takes the focus", async () => {
    const { view, palette, details } = await terrainsReady();
    await view.user.click(within(details).getByRole("button", { name: "Add a terrain" }));
    expect(globalThis.document.activeElement?.getAttribute("aria-label")).toBe("Name of terrain 3");
    await view.user.click(within(details).getByRole("radio", { name: "Terrain 2" }));
    commit(within(details).getByLabelText("Name of terrain 2"), "Dirt");
    expect((within(details).getByRole("radio", { name: "Dirt" }) as HTMLInputElement).checked).toBe(true);
    fireEvent.keyDown(palette, { key: "Home" });
    fireEvent.keyDown(palette, { key: "Enter" });
    expect(marked(view)).toEqual([{ tileId: 0, wangId: "0,2,0,2,0,2,0,2" }]);
  });

  test("a chosen terrain that moved when another before it was removed stays chosen when it is renamed", async () => {
    const { view, palette, details } = await terrainsReady();
    await view.user.click(within(details).getByRole("button", { name: "Add a terrain" }));
    await view.user.click(within(details).getByRole("radio", { name: "Terrain 3" }));
    removedElsewhere(view, 1);
    commit(within(details).getByLabelText("Name of terrain 2"), "Beach");
    expect((within(details).getByRole("radio", { name: "Beach" }) as HTMLInputElement).checked).toBe(true);
    fireEvent.keyDown(palette, { key: "Home" });
    fireEvent.keyDown(palette, { key: "Enter" });
    expect(marked(view)).toEqual([{ tileId: 0, wangId: "0,2,0,2,0,2,0,2" }]);
  });

  test("terrains that look alike are never confused: the drag is dropped visibly instead", async () => {
    const view = await renderEditor();
    await view.user.click(view.getByRole("radio", { name: "Terrains" }));
    const details = view.getByRole("complementary", { name: "Tile details" });
    await view.user.click(within(details).getByRole("button", { name: "Add a terrain set" }));
    act(() => view.document.handle.change((content) => ({ ...(content as object), wangSets: [{ ...(content as { wangSets: readonly object[] }).wangSets[0], colors: [{ name: "Grass", color: "#00aa00", tile: -1, probability: 1 }, { name: "Grass", color: "#00aa00", tile: -1, probability: 1 }] }] })));
    const palette = view.getByRole("group", { name: "Tiles of Meadow" });
    await view.user.click(within(details).getAllByRole("radio", { name: "Grass" })[0] as HTMLElement);
    fireEvent.pointerDown(palette, { clientX: 4, clientY: 4, button: 0, pointerId: 1 });
    fireEvent.pointerMove(palette, { clientX: 70, clientY: 4, buttons: 1, pointerId: 1 });
    removedElsewhere(view, 1);
    fireEvent.pointerUp(palette, { clientX: 70, clientY: 4, pointerId: 1 });
    fireEvent.click(palette, { clientX: 70, clientY: 4 });
    expect(marked(view)).toEqual([]);
    expect(view.getByText("The terrain you marked with is no longer in the set, so the marks of that drag were not kept.")).toBeTruthy();
    expect((within(details).getByRole("radio", { name: "Grass" }) as HTMLInputElement).checked, "the twin left is not chosen in its place").toBe(false);
  });

  test("a new terrain takes the first free name, so it never looks like one the set still has", async () => {
    const { view, details } = await terrainsReady();
    await view.user.click(within(details).getByRole("button", { name: "Remove Terrain 1" }));
    await view.user.click(within(details).getByRole("button", { name: "Add a terrain" }));
    expect(within(details).getAllByRole("radio").map((radio) => radio.getAttribute("aria-label"))).toEqual([null, "Terrain 2", "Terrain 1"]);
  });

  test("removing a terrain says how many tiles it marked, offers Undo, keeps the chosen terrain and the focus", async () => {
    const { view, palette, details } = await terrainsReady();
    await view.user.click(within(details).getByRole("button", { name: "Add a terrain" }));
    await view.user.click(within(details).getByRole("radio", { name: "Terrain 1" }));
    fireEvent.keyDown(palette, { key: "Home" });
    fireEvent.keyDown(palette, { key: "Enter" });
    await view.user.click(within(details).getByRole("radio", { name: "Terrain 3" }));
    await view.user.click(within(details).getByRole("button", { name: "Remove Terrain 1" }));
    expect(view.getByText("Removed the terrain Terrain 1, which marked 1 tile")).toBeTruthy();
    expect((within(details).getByRole("radio", { name: "Terrain 3" }) as HTMLInputElement).checked, "the chosen terrain stays chosen under its new number").toBe(true);
    expect(globalThis.document.activeElement?.textContent).toBe("Add a terrain");
    await view.user.click(view.getByRole("button", { name: "Undo" }));
    expect(within(details).getAllByRole("radio")).toHaveLength(4);
  });
});

describe("several tiles and undo", () => {
  afterEach(cleanup);

  test("Shift and Ctrl clicks and a drag choose several tiles, and a probability goes to all of them", async () => {
    const view = await renderEditor();
    const palette = view.getByRole("group", { name: "Tiles of Meadow" });
    const details = view.getByRole("complementary", { name: "Tile details" });
    fireEvent.click(palette, { clientX: 4, clientY: 4 });
    fireEvent.click(palette, { clientX: 70, clientY: 70, shiftKey: true });
    expect(within(details).getByRole("heading", { name: "4 tiles" })).toBeTruthy();
    fireEvent.click(palette, { clientX: 200, clientY: 4, ctrlKey: true });
    expect(within(details).getByRole("heading", { name: "5 tiles" })).toBeTruthy();
    commit(within(details).getByLabelText("Probability"), "0.5");
    expect(view.document.handle.history.undoLabel).toBe("Changed the probability of 5 tiles");
    const tiles = (view.content() as { tiles: Tiles }).tiles;
    expect(tiles.map((tile) => [tile.id, tile.probability])).toEqual([
      [0, 0.5],
      [1, 0.5],
      [3, 0.5],
      [4, 0.5],
      [5, 0.5],
    ]);
    expect(within(details).getByText("Choose one tile to edit its animation, its collision shapes and the data engine modules keep on it.")).toBeTruthy();
    fireEvent.pointerDown(palette, { clientX: 4, clientY: 140, button: 0, pointerId: 1 });
    fireEvent.pointerMove(palette, { clientX: 140, clientY: 140, buttons: 1, pointerId: 1 });
    fireEvent.pointerUp(palette, { clientX: 140, clientY: 140, pointerId: 1 });
    expect(within(details).getByRole("heading", { name: "3 tiles" })).toBeTruthy();
    fireEvent.keyDown(palette, { key: "Escape" });
    expect(within(details).getByText("Choose a tile in the sheet to edit it.")).toBeTruthy();
  });

  test("a drag over the sheet keeps its block after the click the browser sends on release", async () => {
    const view = await renderEditor();
    const details = view.getByRole("complementary", { name: "Tile details" });
    await drag(view, [[4, 140], [70, 140], [140, 140]]);
    expect(within(details).getByRole("heading", { name: "3 tiles" })).toBeTruthy();
    await drag(view, [[200, 200]]);
    expect(within(details).getByRole("heading", { name: "Tile 15" }), "a plain click still chooses one tile").toBeTruthy();
  });

  test("Shift and the arrows stretch the block from a fixed anchor", async () => {
    const view = await renderEditor();
    const palette = view.getByRole("group", { name: "Tiles of Meadow" });
    const details = view.getByRole("complementary", { name: "Tile details" });
    await drag(view, [[4, 4]]);
    fireEvent.keyDown(palette, { key: "ArrowRight", shiftKey: true });
    expect(within(details).getByRole("heading", { name: "2 tiles" })).toBeTruthy();
    fireEvent.keyDown(palette, { key: "ArrowRight", shiftKey: true });
    expect(within(details).getByRole("heading", { name: "3 tiles" })).toBeTruthy();
    fireEvent.keyDown(palette, { key: "ArrowDown", shiftKey: true });
    expect(within(details).getByRole("heading", { name: "6 tiles" })).toBeTruthy();
  });

  test("a value typed and left by clicking another tile is stored", async () => {
    const view = await renderEditor();
    const details = view.getByRole("complementary", { name: "Tile details" });
    await drag(view, [[70, 4]]);
    await view.user.click(within(details).getByLabelText("Probability"));
    await view.user.keyboard("{Control>}a{/Control}3");
    await drag(view, [[200, 4]]);
    expect(within(details).getByRole("heading", { name: "Tile 3" })).toBeTruthy();
    expect((view.content() as { tiles: Tiles }).tiles.find((entry) => entry.id === 1)?.probability).toBe(3);
  });

  test("a value typed in a field that goes away without a blur is stored", async () => {
    const view = await renderEditor();
    const palette = view.getByRole("group", { name: "Tiles of Meadow" });
    const details = view.getByRole("complementary", { name: "Tile details" });
    choose(view, 1);
    const field = within(details).getByLabelText("Probability");
    fireEvent.change(field, { target: { value: "4" } });
    // The tile changes while the field keeps the focus, as when another tile is chosen by a shortcut.
    fireEvent.keyDown(palette, { key: "ArrowRight" });
    expect(within(details).getByRole("heading", { name: "Tile 2" })).toBeTruthy();
    expect((view.content() as { tiles: Tiles }).tiles.find((entry) => entry.id === 1)?.probability).toBe(4);
  });

  test("lists the properties of every chosen tile, those not all of them share as Mixed", async () => {
    const view = await renderEditor();
    const details = view.getByRole("complementary", { name: "Tile details" });
    await drag(view, [[4, 4]]);
    await drag(view, [[70, 4]], ["Shift"]);
    expect(within(details).getByRole("heading", { name: "2 tiles" })).toBeTruthy();
    const speed = within(details).getByLabelText("speed") as HTMLInputElement;
    expect(speed.placeholder).toBe("Mixed");
  });

  test("a mixed value shows as Mixed", async () => {
    const view = await renderEditor();
    const palette = view.getByRole("group", { name: "Tiles of Meadow" });
    const details = view.getByRole("complementary", { name: "Tile details" });
    fireEvent.click(palette, { clientX: 4, clientY: 4 });
    commit(within(details).getByLabelText("Probability"), "0.5");
    fireEvent.click(palette, { clientX: 70, clientY: 4, shiftKey: true });
    expect((within(details).getByLabelText("Probability") as HTMLInputElement).placeholder).toBe("Mixed");
  });

  test("a removal says what went, with Undo beside it; the bar's buttons and Ctrl+Z on the page undo", async () => {
    const view = await renderEditor();
    choose(view, 2);
    const details = view.getByRole("complementary", { name: "Tile details" });
    await view.user.click(within(details).getByRole("button", { name: "Cover the whole tile" }));
    await view.user.click(within(details).getByRole("button", { name: "Cover the whole tile" }));
    await view.user.click(within(details).getByRole("button", { name: "Remove Rectangle 1" }));
    expect(globalThis.document.activeElement?.getAttribute("aria-label"), "the next shape's button takes the focus").toBe("Remove Rectangle 1");
    expect(view.getByText("Removed Rectangle 1 of tile 2")).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Undo" }));
    expect(view.getByText("Undone: Removed Rectangle 1 of tile 2")).toBeTruthy();
    const shapes = (): unknown[] => ((view.content() as { tiles: Tiles }).tiles.find((entry) => entry.id === 2)?.collision as { objects: unknown[] }).objects;
    expect(shapes()).toHaveLength(2);
    (globalThis.document.activeElement as HTMLElement | null)?.blur();
    fireEvent.keyDown(globalThis.document.body, { key: "z", ctrlKey: true });
    expect(shapes()).toHaveLength(1);
    fireEvent.keyDown(globalThis.document.body, { key: "z", ctrlKey: true, shiftKey: true });
    expect(shapes()).toHaveLength(2);
    expect(view.getByRole("button", { name: /^Undo: Changed the collision shapes of tile 2/ })).toBeTruthy();
  });

  test("a removal undone another way stops offering its Undo and says it was undone", async () => {
    const view = await renderEditor();
    choose(view, 2);
    const details = view.getByRole("complementary", { name: "Tile details" });
    await view.user.click(within(details).getByRole("button", { name: "Cover the whole tile" }));
    await view.user.click(within(details).getByRole("button", { name: "Remove Rectangle 1" }));
    expect(view.getByRole("button", { name: "Undo" })).toBeTruthy();
    // The shell's own Ctrl+Z, from a field or a button, goes to the document's history directly.
    act(() => view.document.handle.history.undo());
    expect(view.getByText("Undone: Removed Rectangle 1 of tile 2")).toBeTruthy();
    expect(view.queryByRole("button", { name: "Undo" }), "Undo would take back the step before").toBeNull();
  });
});

describe("a key pressed before a conflict's note could be read", () => {
  afterEach(() => {
    cleanup();
  });

  test("Escape too early keeps the note and says on screen, at the field, to read it first", async () => {
    const view = await renderEditor();
    choose(view, 1);
    const details = view.getByRole("complementary", { name: "Tile details" });
    const field = within(details).getByLabelText("Probability") as HTMLInputElement;
    type Tiles = readonly { readonly id: number; readonly probability?: number }[];
    fireEvent.change(field, { target: { value: "3" } });
    act(() => view.document.handle.change((content) => ({ ...(content as object), tiles: (content as { tiles: Tiles }).tiles.map((tile) => (tile.id === 1 ? { ...tile, probability: 4 } : tile)) })));
    expect(details.querySelector("[data-read-note-first]")).toBeNull();
    await view.host.clock.advance(NOTE_READ_MS - 1);
    fireEvent.keyDown(field, { key: "Escape" });
    expect(field.value).toBe("3");
    const reminder = details.querySelector("[data-read-note-first]");
    expect(reminder?.textContent).toBe("Not decided yet: read the note first, then press the key again.");
    expect(reminder?.closest(".sr-only")).toBeNull();
    await view.host.clock.advance(1);
    fireEvent.keyDown(field, { key: "Escape" });
    expect(field.value).toBe("4");
    expect(details.querySelector("[data-read-note-first]")).toBeNull();
  });
});

describe("Escape in the tileset editor", () => {
  afterEach(() => {
    cleanup();
  });

  test("lets go of the chosen tile from a button of the editor and from the page, not only from the sheet", async () => {
    for (const from of ["button", "page"] as const) {
      const view = await renderEditor();
      choose(view, 1);
      const details = view.getByRole("complementary", { name: "Tile details" });
      expect(within(details).queryByText("Choose a tile in the sheet to edit it.")).toBeNull();
      if (from === "button") {
        view.getByRole("radio", { name: "Tiles" }).focus();
      } else {
        (view.container.ownerDocument.activeElement as HTMLElement | null)?.blur();
      }
      expect(view.container.ownerDocument.activeElement?.getAttribute("role") ?? "body").toBe(from === "button" ? "radio" : "body");
      await view.user.keyboard("{Escape}");
      expect(within(details).getByText("Choose a tile in the sheet to edit it."), `Escape from the ${from}`).toBeTruthy();
      cleanup();
    }
  });

  test("in a field with nothing to revert, hands the keys back to the sheet and keeps the tile", async () => {
    const view = await renderEditor();
    choose(view, 1);
    const details = view.getByRole("complementary", { name: "Tile details" });
    const field = within(details).getByLabelText("Probability") as HTMLInputElement;
    await view.user.click(field);
    await view.user.keyboard("{Escape}");
    expect(view.container.ownerDocument.activeElement).toBe(view.getByRole("group", { name: "Tiles of Meadow" }));
    expect(within(details).getByLabelText("Probability")).toBeTruthy();
    await view.user.keyboard("{Escape}");
    expect(within(details).getByText("Choose a tile in the sheet to edit it.")).toBeTruthy();
  });
});
