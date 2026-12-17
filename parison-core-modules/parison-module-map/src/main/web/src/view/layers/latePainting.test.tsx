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
 * Tests of late painting in the map view against the SDK's fake host: somebody paints offline, a colleague paints the
 * same cells, and the person sees the colleague's cells, how many of theirs wait and where, and decides.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, within } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { MAP } from "../../documents.ts";
import definition from "../../index.ts";
import { StageEnvironmentContext } from "../context.ts";
import { fakeStage, MAP_CONTENT, SHEET } from "../fixture.test-support.ts";
import { MapView } from "../MapView.tsx";

/** The rendered view. */
type View = Awaited<ReturnType<typeof renderView>>;

/** The name of the list of late painting. */
const LIST = "Your painting that isn't on the map";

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
 * Renders the map and takes a tile to paint with.
 *
 * @returns the view
 */
async function renderMap(): Promise<View> {
  const host = createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
  const view = await renderView(TestedMap, { documentType: MAP, content: MAP_CONTENT, parted: true, module: definition, host });
  await view.host.clock.advance(0);
  await view.findByRole("application");
  await view.user.click(view.getByRole("tab", { name: "Tilesets" }));
  const palette = await view.findByRole("group", { name: "Tiles of Meadow" });
  palette.focus();
  fireEvent.keyDown(palette, { key: "Home" });
  fireEvent.keyDown(palette, { key: "Enter" });
  view.getByRole("application").focus();
  fireEvent.keyDown(view.getByRole("application"), { key: "b" });
  return view;
}

/**
 * Lets time pass.
 *
 * @param view - the view
 * @param seconds - how many seconds
 */
async function settle(view: View, seconds = 3): Promise<void> {
  for (let step = 0; step < seconds; step++) {
    await view.host.clock.advance(1000);
  }
}

/**
 * Returns the cells the person's strokes named so far, as column, row and value.
 *
 * @param view - the view
 * @returns the cells
 */
function painted(view: View): readonly (readonly [number, number, number])[] {
  return view.host.live.sent(view.documentId).flatMap((op) => {
    const cells = (op.data as { readonly cells?: readonly number[] }).cells ?? [];
    return Array.from({ length: cells.length / 3 }, (_, at) => [cells[at * 3] ?? 0, cells[at * 3 + 1] ?? 0, cells[at * 3 + 2] ?? 0] as const);
  });
}

/**
 * Returns a stored chunk of Ground.
 *
 * @param view - the view
 * @returns the chunk as stored
 */
function ground(view: View): unknown {
  return (view.host.server.get(view.documentId)?.content as { readonly parts: Record<string, unknown> }).parts["tiles/ground/0,0"];
}

/**
 * Paints two cells on Ground without a connection, lets a colleague paint them too, and brings the person back.
 *
 * @param view - the view
 */
async function paintLate(view: View): Promise<void> {
  const peer = view.host.live.join({ displayName: "Erik" }, view.documentId);
  view.host.live.setStatus("offline");
  const map = view.getByRole("application");
  for (let cell = 0; cell < 2; cell++) {
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "Enter" });
  }
  await view.host.clock.advance(200);
  const cells = painted(view).flatMap(([x, y]) => [x, y, 7]);
  expect(cells.length).toBe(6);
  peer.send("grid.set", { part: "tiles", layer: "ground", stroke: "erik", cells });
  view.host.live.setStatus("online");
  await settle(view);
}

/**
 * Presses a button in the list of late painting.
 *
 * @param view - the view
 * @param name - the button
 */
async function press(view: View, name: string): Promise<void> {
  const list = await view.findByRole("region", { name: LIST });
  await view.user.click(within(list).getByRole("button", { name }));
  await settle(view);
}

describe("painting that arrives after a colleague painted the same cells", () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
  });

  test("the colleague's cells stay, the person is told once and decides; one click puts theirs on top and one undo takes it back", async () => {
    const view = await renderMap();
    await paintLate(view);
    const theirs = ground(view);
    const told = view.host.toasts.filter((toast) => toast.message.includes("you painted aren't on the map"));
    expect(told.map((toast) => toast.message)).toEqual(["2 cells you painted aren't on the map: someone painted them while you were offline, the layer was locked, or you couldn't change it any more. They're kept in Layers until you decide."]);
    await act(async () => {
      told[0]?.action?.run();
    });
    const list = await view.findByRole("region", { name: LIST });
    expect(within(list).getByText("Ground: 2 cells you painted aren't on the map: someone painted them while you were offline, the layer was locked, or you couldn't change it any more. Yours are kept here until you decide.")).toBeTruthy();
    expect(within(list).getAllByRole("button").map((button) => button.textContent)).toEqual(["Show", "Leave the map as it is", "Put mine on top"]);
    await press(view, "Show");
    expect(ground(view), "looking changes nothing").toEqual(theirs);
    await press(view, "Put mine on top");
    expect(ground(view)).not.toEqual(theirs);
    expect(view.queryByRole("region", { name: LIST })).toBeNull();
    expect(document.activeElement, "the keys go on working on the map").toBe(view.getByRole("application"));
    await view.user.click(view.getByRole("button", { name: "Undo: Your kept painting put on top" }));
    await settle(view);
    expect(ground(view)).toEqual(theirs);
    expect(await view.findByRole("region", { name: LIST })).toBeTruthy();
  });

  test("a cell refused because Ground was locked while it was painted is kept, said once and honestly, and lands once Ground is open again", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    view.host.live.rejectNext("locked");
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "Enter" });
    await settle(view);
    const before = ground(view);
    const messages = view.host.toasts.map((toast) => toast.message);
    expect(messages.filter((message) => /wasn't saved|weren't saved|\(locked\)/u.test(message)), "nothing says the cell was lost").toEqual([]);
    const told = view.host.toasts.filter((toast) => toast.message.includes("you painted isn't on the map"));
    expect(told.map((toast) => toast.message)).toEqual(["One cell you painted isn't on the map: someone painted it while you were offline, the layer was locked, or you couldn't change it any more. It's kept in Layers until you decide."]);
    expect(messages.filter((message) => /lock/u.test(message)), "the lock is said once, by the notice that leads to the decision").toEqual(told.map((toast) => toast.message));
    await act(async () => {
      told[0]?.action?.run();
    });
    const list = await view.findByRole("region", { name: LIST });
    expect(within(list).getByText("Ground: one cell you painted isn't on the map: someone painted it while you were offline, the layer was locked, or you couldn't change it any more. Yours is kept here until you decide.")).toBeTruthy();
    await press(view, "Put mine on top");
    expect(ground(view), "the kept cell is stored now").not.toEqual(before);
    expect(view.queryByRole("region", { name: LIST })).toBeNull();
  });

  test("an undo refused because Ground was locked meanwhile says nothing changed, and the same undo works once Ground is open", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    const empty = ground(view);
    fireEvent.keyDown(map, { key: "ArrowRight" });
    fireEvent.keyDown(map, { key: "Enter" });
    await settle(view);
    const painted = structuredClone(ground(view));
    expect(painted).not.toEqual(empty);
    view.host.live.rejectNext("locked");
    await view.user.click(view.getByRole("button", { name: /^Undo/u }));
    await settle(view);
    expect(ground(view), "nothing was undone").toEqual(painted);
    const messages = view.host.toasts.map((toast) => toast.message);
    expect(messages.filter((message) => /lock/u.test(message))).toEqual(["The layer is locked, so nothing was undone there and nothing changed. Undo again once it’s unlocked."]);
    expect(messages.filter((message) => /\(locked\)|wasn't saved/u.test(message))).toEqual([]);
    expect(view.queryByRole("region", { name: LIST }), "an undo is no painting to decide about").toBeNull();
    await view.user.click(view.getByRole("button", { name: /^Undo/u }));
    await settle(view);
    expect(ground(view), "the same undo works once the layer is open").not.toEqual(painted);
  });

  test("keeping theirs ends it, with nothing sent", async () => {
    const view = await renderMap();
    await paintLate(view);
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    const before = [ground(view), view.host.live.sent(view.documentId).length];
    await press(view, "Leave the map as it is");
    expect([ground(view), view.host.live.sent(view.documentId).length]).toEqual(before);
    expect(view.queryByRole("region", { name: LIST })).toBeNull();
  });

  test("a layer deleted or locked since says so and offers no click that could not work", async () => {
    const view = await renderMap();
    await paintLate(view);
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    /**
     * Changes the layer Ground as a colleague.
     *
     * @param change - returns the group's layers
     */
    const edit = async (change: (layers: readonly Record<string, unknown>[]) => readonly Record<string, unknown>[]): Promise<void> => {
      view.host.server.editPart(view.documentId, "@head", (head) => {
        const record = head as { readonly layers: readonly { readonly id: string; readonly layers?: readonly Record<string, unknown>[] }[] };
        return { ...record, layers: record.layers.map((layer) => (layer.id === "terrain" ? { ...layer, layers: change(layer.layers ?? []) } : layer)) };
      }, { username: "ada", displayName: "Ada" });
      view.host.live.resync(view.documentId, ["@head"]);
      await settle(view);
    };
    await edit((layers) => layers.map((layer) => ({ ...layer, locked: true })));
    let list = await view.findByRole("region", { name: LIST });
    expect(within(list).getByText("Ground is locked. Unlock it to put yours on top.")).toBeTruthy();
    expect(within(list).queryByRole("button", { name: "Put mine on top" })).toBeNull();
    await edit(() => []);
    list = await view.findByRole("region", { name: LIST });
    expect(within(list).getByText("2 cells you painted belong on a layer that was deleted meanwhile.")).toBeTruthy();
    expect(within(list).getAllByRole("button").map((button) => button.textContent)).toEqual(["Discard mine"]);
    await press(view, "Discard mine");
    expect(view.queryByRole("region", { name: LIST })).toBeNull();
  });
});
