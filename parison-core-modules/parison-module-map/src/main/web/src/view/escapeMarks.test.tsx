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
 * Tests that what one click marks on the map, one Escape takes off again, whatever kind it is: a cell picked with
 * Inspect over an object marks the object too, and the step of Escape that clears the selection clears both, as do
 * the inspector's x and a click on a cell where no object is.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { cleanup, fireEvent, waitFor, within } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { MAP } from "../documents.ts";
import definition from "../index.ts";
import { StageEnvironmentContext } from "./context.ts";
import { fakeStage, MAP_CONTENT, SHEET } from "./fixture.test-support.ts";
import { MapView } from "./MapView.tsx";

/** The rendered map view. */
type View = Awaited<ReturnType<typeof renderView>>;

/** The stroke an outlined object carries on the map, selected by the view or by the object tools; never the cursor's. */
const OBJECT_MARK = "stroke:var(--primary);stroke-width:2;";

/** The stroke of the cell box. */
const CELL_BOX = "stroke:var(--primary);stroke-width:2.5;";

afterEach(cleanup);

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
 * @returns the rendered view
 */
async function renderMap(): Promise<View> {
  const view = await renderView(TestedMap, {
    documentType: MAP,
    content: unlocked(),
    parted: true,
    module: definition,
    host: createFakeHost({ language: "en", assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }], references: { "core.map/location": {} } }),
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
 * Returns the marks the map draws over itself, once they were drawn.
 *
 * @param view - the rendered view
 * @returns the markup of the marks
 */
async function marks(view: View): Promise<string> {
  await view.host.clock.advance(20);
  return view.getByRole("application").querySelector("svg[aria-hidden]")?.innerHTML ?? "";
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
 * Picks the cell of the bakery door with Inspect, by the keyboard: the cell and the object on it are marked.
 *
 * @param view - the rendered view
 * @returns the map's region
 */
async function inspectTheDoor(view: View): Promise<HTMLElement> {
  const map = view.getByRole("application");
  map.focus();
  await view.user.keyboard("v");
  expect(pressed(view)).toBe("Inspect (V)");
  walkTo(map, 2, 2);
  fireEvent.keyDown(map, { key: "Enter" });
  await view.host.clock.advance(0);
  await waitFor(() => expect(view.getByRole("heading", { level: 2, name: /Bakery door/ })).toBeTruthy());
  expect(await marks(view)).toContain(OBJECT_MARK);
  return map;
}

describe("what one click marks, one Escape takes off", () => {
  test("Escape after Inspect picked a cell with an object on it takes the object's mark off with the selection", async () => {
    const view = await renderMap();
    await inspectTheDoor(view);
    await view.user.keyboard("{Escape}");
    await waitFor(() => expect(view.queryByRole("heading", { level: 2, name: /Bakery door/ })).toBeNull());
    expect(await marks(view)).not.toContain(OBJECT_MARK);
    expect(pressed(view)).toBe("Inspect (V)");
  });

  test("one Escape clears a tile selection and an inspected object together, the next one leaves the tool", async () => {
    const view = await renderMap();
    const map = await inspectTheDoor(view);
    // The rectangle selection marks two cells beside the door; the door stays inspected.
    await view.user.keyboard("r");
    walkTo(map, 4, 4);
    fireEvent.keyDown(map, { key: "Enter" });
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "Enter" });
    const bar = (): HTMLElement => view.getByRole("toolbar", { name: "Painting options" });
    await waitFor(() => expect(within(bar()).getByText("2 cells selected")).toBeTruthy());
    expect(await marks(view)).toContain(OBJECT_MARK);
    await view.user.keyboard("{Escape}");
    await waitFor(() => expect(within(bar()).queryByText("2 cells selected")).toBeNull());
    expect(await marks(view)).not.toContain(OBJECT_MARK);
    expect(view.queryByRole("heading", { level: 2, name: /Bakery door/ })).toBeNull();
    expect(pressed(view)).toBe("Rectangle select (R)");
    await view.user.keyboard("{Escape}");
    expect(pressed(view)).toBe("Inspect (V)");
  });

  test("the inspector's x takes the object's mark and the cell box off the map", async () => {
    const view = await renderMap();
    await inspectTheDoor(view);
    await view.user.click(view.getByRole("button", { name: "Clear the selection" }));
    await waitFor(() => expect(view.queryByRole("heading", { level: 2, name: /Bakery door/ })).toBeNull());
    const shown = await marks(view);
    expect(shown).not.toContain(OBJECT_MARK);
    expect(shown).not.toContain(CELL_BOX);
  });

  test("Inspect on a cell where no object is leaves no object marked", async () => {
    const view = await renderMap();
    const map = await inspectTheDoor(view);
    for (let step = 0; step < 4; step++) {
      fireEvent.keyDown(map, { key: "ArrowRight" });
    }
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(0);
    await waitFor(() => expect(view.getByRole("heading", { level: 2, name: "Cell 6, 2" })).toBeTruthy());
    expect(await marks(view)).not.toContain(OBJECT_MARK);
  });

  test("on the object layer one Escape takes off the selected object and the inspector that showed it", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("treeitem", { name: /^Places/ }));
    await view.host.clock.advance(0);
    const map = view.getByRole("application");
    map.focus();
    await view.user.keyboard("s");
    expect(pressed(view)).toBe("Select objects (S)");
    walkTo(map, 2, 2);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(0);
    await waitFor(() => expect(view.getByRole("heading", { level: 2, name: /Bakery door/ })).toBeTruthy());
    expect(await marks(view)).toContain(OBJECT_MARK);
    await view.user.keyboard("{Escape}");
    await waitFor(() => expect(view.queryByRole("heading", { level: 2, name: /Bakery door/ })).toBeNull());
    expect(await marks(view)).not.toContain(OBJECT_MARK);
  });
});
