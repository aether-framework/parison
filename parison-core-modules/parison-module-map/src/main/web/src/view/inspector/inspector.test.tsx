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
 * Tests of the object inspector in the map view against the SDK's fake host: fields that take their value on Enter as
 * labeled live operations, properties typed by the project's classes with their problems, object references picked
 * on the map, several objects at once, adding a property, and the read-only form for viewers.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor, within } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { MAP } from "../../documents.ts";
import definition from "../../index.ts";
import { StageEnvironmentContext } from "../context.ts";
import { fakeStage, MAP_CONTENT, SHEET } from "../fixture.test-support.ts";
import { MapView } from "../MapView.tsx";

/** The door of the fixture, at 32, 32 on the layer Places. */
const DOOR = "019a0000-0000-7000-8000-0000000000d1";

/** The unnamed box of the fixture, at 200, 200, Tiled id 2. */
const BOX = "019a0000-0000-7000-8000-0000000000d2";

/** A types document with a class for the door: an enum, a whole number with a range and an object reference. */
const TYPES = {
  types: [
    {
      id: 1,
      name: "door",
      type: "class",
      useAs: ["object"],
      members: [
        { name: "facing", type: "string", propertyType: "Facing", value: { kind: "string", text: "down", members: [], items: [] } },
        { name: "uses", type: "int", value: { kind: "number", text: "1", members: [], items: [] } },
        { name: "partner", type: "object", value: { kind: "number", text: "0", members: [], items: [] } },
      ],
      values: [],
    },
    { id: 2, name: "Facing", type: "enum", useAs: [], members: [], storageType: "string", values: ["down", "up"], valuesAsFlags: false },
  ],
};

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
 * Returns the fixture with the layer Places unlocked.
 *
 * @returns the content
 */
function unlocked(): typeof MAP_CONTENT {
  const head = MAP_CONTENT.head as { readonly layers: readonly Record<string, unknown>[] };
  return { ...MAP_CONTENT, head: { ...head, layers: head.layers.map((layer) => (layer.id === "places" ? { ...layer, locked: false } : layer)) } } as typeof MAP_CONTENT;
}

/**
 * Renders the map view over the fixture, with Places active and the select tool chosen.
 *
 * @param options - whether the project has the door's class (or which types it has), and the person's role
 * @returns the rendered view
 */
async function renderMap(options: { readonly types?: boolean | typeof TYPES; readonly role?: "VIEWER" | "EDITOR" } = {}): Promise<Awaited<ReturnType<typeof renderView>>> {
  const host = createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
  if (options.types !== undefined && options.types !== false) {
    host.server.add({ module: "core.map", type: "types", name: "Project types", content: options.types === true ? TYPES : options.types });
  }
  const view = await renderView(TestedMap, { documentType: MAP, content: unlocked(), parted: true, module: definition, host, ...(options.role === undefined ? {} : { role: options.role }) });
  await view.host.clock.advance(0);
  await view.findByRole("application");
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
 * Selects the door with the select tool.
 *
 * @param view - the rendered view
 * @returns the inspector's form
 */
async function selectDoor(view: Awaited<ReturnType<typeof renderView>>): Promise<HTMLElement> {
  await view.user.click(view.getByRole("treeitem", { name: /^Places/ }));
  await view.host.clock.advance(0);
  const map = view.getByRole("application");
  fireEvent.keyDown(map, { key: "s" });
  walkTo(map, 2, 2);
  fireEvent.keyDown(map, { key: "Enter" });
  await view.host.clock.advance(0);
  return view.findByRole("form", { name: "Object fields" });
}

/**
 * Returns the object updates the test sent.
 *
 * @param view - the rendered view
 * @returns the payloads, in order
 */
function updates(view: Awaited<ReturnType<typeof renderView>>): Record<string, unknown>[] {
  return view.host.live
    .sent(view.documentId)
    .filter((op) => op.kind === "objects.update")
    .map((op) => op.data as Record<string, unknown>);
}

/**
 * Types into a field and presses Enter.
 *
 * @param field - the field
 * @param text - the text
 */
async function enter(field: HTMLElement, text: string): Promise<void> {
  await act(async () => {
    fireEvent.change(field, { target: { value: text } });
    fireEvent.keyDown(field, { key: "Enter" });
  });
}

describe("the object inspector", () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
  });

  test("the name is taken on Enter, not on each key, as one labeled step that names the object as it is now", async () => {
    const view = await renderMap();
    const form = await selectDoor(view);
    const name = within(form).getByRole("textbox", { name: "Name" });
    expect((name as HTMLInputElement).value).toBe("Bakery door");
    fireEvent.change(name, { target: { value: "Front door" } });
    await view.host.clock.advance(100);
    expect(updates(view)).toEqual([]);
    await enter(name, "Front door");
    await view.host.clock.advance(100);
    expect(updates(view).at(-1)).toMatchObject({ id: DOOR, changes: { name: "Front door" } });
    await waitFor(() => expect(view.getByRole("button", { name: "Undo: Changed Name of Front door" })).toBeTruthy());
  });

  test("a name typed and not left is not shown as saved and is sent when the page goes away", async () => {
    const view = await renderMap();
    const form = await selectDoor(view);
    const name = within(form).getByRole("textbox", { name: "Name" });
    fireEvent.change(name, { target: { value: "Front door" } });
    expect(view.document.handle.saveState.status).toBe("pending");
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(100);
    expect(updates(view).at(-1)).toMatchObject({ id: DOOR, changes: { name: "Front door" } });
  });

  test("a value that does not fit, left typed when the page goes away, is not sent and stays with its words", async () => {
    const view = await renderMap({ types: true });
    const form = await selectDoor(view);
    await waitFor(() => expect(within(form).getByRole("heading", { name: "Properties of Door" })).toBeTruthy());
    const uses = within(form).getByRole("textbox", { name: "uses" });
    fireEvent.change(uses, { target: { value: "1.5" } });
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(100);
    expect(updates(view)).toEqual([]);
    expect((uses as HTMLInputElement).value).toBe("1.5");
    expect(within(form).getByText("Enter a whole number.")).toBeTruthy();
    expect(view.document.handle.saveState.status).toBe("pending");
  });

  test("a class of the project types the properties, and a value that does not fit is said and not sent", async () => {
    const view = await renderMap({ types: true });
    const form = await selectDoor(view);
    await waitFor(() => expect(within(form).getByRole("heading", { name: "Properties of Door" })).toBeTruthy());
    const uses = within(form).getByRole("textbox", { name: "uses" });
    expect((uses as HTMLInputElement).placeholder).toBe("Default: 1");
    await enter(uses, "1.5");
    await view.host.clock.advance(100);
    expect(within(form).getByText("Enter a whole number.")).toBeTruthy();
    expect(uses.getAttribute("aria-invalid")).toBe("true");
    expect(updates(view)).toEqual([]);
    await enter(uses, "4");
    await view.host.clock.advance(100);
    const properties = (updates(view).at(-1)?.changes as { properties: unknown[] }).properties;
    expect(properties).toEqual([{ name: "target", value: "Bakery" }, { name: "uses", type: "int", value: "4" }]);
    await waitFor(() => expect(view.getByRole("button", { name: "Undo: Changed uses of Bakery door" })).toBeTruthy());
    // The door's own property that the class does not name stays editable as text, with its Tiled type.
    expect(within(form).getByRole("heading", { name: "Other properties" })).toBeTruthy();
    expect(within(form).getByRole("textbox", { name: "target" })).toBeTruthy();
  });

  test("an object reference is picked on the map by the keyboard, by stable id beside its Tiled id", async () => {
    const view = await renderMap({ types: true });
    const form = await selectDoor(view);
    const pick = await within(form).findByRole("button", { name: "Pick partner on the map" });
    await view.user.click(pick);
    expect(view.getByText("Click the object for partner, or move to it and press Enter.")).toBeTruthy();
    const map = view.getByRole("application");
    // The cursor is on the door's cell, 2, 2; the box covers the cells 12 to 14 across and 12 to 13 down.
    for (let step = 0; step < 10; step++) {
      fireEvent.keyDown(map, { key: "ArrowDown" });
      fireEvent.keyDown(map, { key: "ArrowRight" });
    }
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    const properties = (updates(view).at(-1)?.changes as { properties: unknown[] }).properties;
    expect(properties).toContainEqual({ name: "partner", type: "object", value: "2", object: BOX });
    // The map's selection stayed with the door.
    expect((within(form).getByRole("textbox", { name: "Name" }) as HTMLInputElement).value).toBe("Bakery door");
  });

  test("a pick asked from a second reference field waits for that field, and the first gives way", async () => {
    const door = TYPES.types[0] as (typeof TYPES.types)[0];
    const rival = { name: "rival", type: "object", value: { kind: "number", text: "0", members: [], items: [] } };
    const view = await renderMap({ types: { types: [{ ...door, members: [...door.members, rival] }, ...TYPES.types.slice(1)] } as typeof TYPES });
    const form = await selectDoor(view);
    await view.user.click(await within(form).findByRole("button", { name: "Pick partner on the map" }));
    await view.user.click(within(form).getByRole("button", { name: "Pick rival on the map" }));
    await view.host.clock.advance(0);
    expect(view.getByText("Click the object for rival, or move to it and press Enter.")).toBeTruthy();
    expect(within(form).getAllByRole("button", { name: "Cancel" }).length).toBe(1);
  });

  test("several objects edit together: a field they do not share says Mixed, and a change sets every one", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("treeitem", { name: /^Places/ }));
    await view.host.clock.advance(0);
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "s" });
    // A band over the whole view selects both objects in it.
    fireEvent.pointerDown(map, { clientX: 1, clientY: 1, button: 0, buttons: 1, pointerId: 1 });
    fireEvent.pointerMove(map, { clientX: 319, clientY: 239, buttons: 1, pointerId: 1 });
    fireEvent.pointerUp(map, { clientX: 319, clientY: 239, button: 0, pointerId: 1 });
    await view.host.clock.advance(0);
    expect(await view.findByRole("heading", { name: "2 objects" })).toBeTruthy();
    const form = view.getByRole("form", { name: "Object fields" });
    const name = within(form).getByRole("textbox", { name: "Name" }) as HTMLInputElement;
    expect(name.value).toBe("");
    expect(name.placeholder).toBe("Mixed");
    // Leaving a mixed field untouched keeps each object's own name.
    fireEvent.blur(name);
    await view.host.clock.advance(100);
    expect(updates(view)).toEqual([]);
    await enter(name, "Gate");
    await view.host.clock.advance(100);
    expect(updates(view).map((update) => [update.id, update.changes])).toEqual([
      [DOOR, { name: "Gate" }],
      [BOX, { name: "Gate" }],
    ]);
    await waitFor(() => expect(view.getByRole("button", { name: "Undo: Changed Name of 2 objects" })).toBeTruthy());
  });

  test("a property is added with a name and a Tiled type", async () => {
    const view = await renderMap();
    const form = await selectDoor(view);
    await view.user.click(within(form).getByRole("button", { name: "Add property" }));
    const group = within(form).getByRole("group", { name: "Add property" });
    const name = within(group).getByRole("textbox", { name: "Name" });
    await enter(name, "target");
    expect(within(group).getByText("There is a property target already.")).toBeTruthy();
    await enter(name, "seed");
    await view.host.clock.advance(100);
    const properties = (updates(view).at(-1)?.changes as { properties: unknown[] }).properties;
    expect(properties).toEqual([{ name: "target", value: "Bakery" }, { name: "seed", value: "" }]);
    await waitFor(() => expect(view.getByRole("button", { name: "Undo: Added seed to Bakery door" })).toBeTruthy());
  });

  test("visible is a box, and taking it away is one labeled step", async () => {
    const view = await renderMap();
    const form = await selectDoor(view);
    await view.user.click(within(form).getByRole("checkbox", { name: "Visible" }));
    await view.host.clock.advance(100);
    expect(updates(view).at(-1)).toMatchObject({ id: DOOR, changes: { visible: false } });
  });

  test("people who may only look read the fields, with no form", async () => {
    const view = await renderMap({ role: "VIEWER" });
    const map = view.getByRole("application");
    walkTo(map, 2, 2);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(0);
    await waitFor(() => expect(view.getAllByText("Bakery door").length).toBeGreaterThan(0));
    expect(view.queryByRole("form", { name: "Object fields" })).toBeNull();
  });
});
