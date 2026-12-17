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
 * Tests of the tileset view and the world view against the SDK's fake host.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { cleanup, fireEvent, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import { MAP, TILESET, WORLD } from "../documents.ts";
import definition from "../index.ts";
import { MAP_CONTENT, SHEET } from "../view/fixture.test-support.ts";
import { shortNames, WorldView } from "../world/WorldView.tsx";
import { TilesetView } from "./TilesetView.tsx";

/** A tileset document: a sheet of 16 tiles, one with a class and one animated. */
const TILESET_CONTENT = {
  name: "Meadow",
  tileWidth: 16,
  tileHeight: 16,
  tileCount: 16,
  columns: 4,
  className: "Ground",
  image: { source: "meadow.png", file: { asset: SHEET }, width: 64, height: 64, variants: [] },
  properties: [{ name: "biome", value: "meadow" }],
  tiles: [
    { id: 1, type: "Grass", properties: [{ name: "speed", type: "float", value: "1.5" }] },
    { id: 2, animation: [{ tileId: 2, duration: 120 }, { tileId: 3, duration: 80 }] },
  ],
};

describe("the tileset view", () => {
  afterEach(cleanup);

  test("shows a viewer the tiles, walks them with the keys and previews an animation with its pause control", async () => {
    const host = createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
    const view = await renderView(TilesetView, { documentType: TILESET, content: TILESET_CONTENT, module: definition, host, role: "VIEWER" });
    expect(view.getByText("16 tiles of 16 × 16 pixels")).toBeTruthy();
    expect(view.getByText("biome")).toBeTruthy();
    const palette = view.getByRole("group", { name: "Tiles of Meadow" });
    fireEvent.keyDown(palette, { key: "ArrowRight" });
    fireEvent.keyDown(palette, { key: "ArrowRight" });
    const details = view.getByRole("complementary", { name: "Tile details" });
    expect(within(details).getByRole("heading", { name: "Tile 1" })).toBeTruthy();
    expect(within(details).getByText("speed")).toBeTruthy();
    fireEvent.keyDown(palette, { key: "ArrowRight" });
    expect(within(details).getByText("2 frames, 200 ms in all")).toBeTruthy();
    expect(within(details).getByRole("button", { name: "Pause the animation" })).toBeTruthy();
  });

  test("starts an animation paused under reduced motion", async () => {
    const host = createFakeHost({ theme: { reducedMotion: true }, assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
    const view = await renderView(TilesetView, { documentType: TILESET, content: TILESET_CONTENT, module: definition, host });
    const palette = view.getByRole("group", { name: "Tiles of Meadow" });
    fireEvent.keyDown(palette, { key: "End" });
    fireEvent.keyDown(palette, { key: "Home" });
    for (let step = 0; step < 2; step++) {
      fireEvent.keyDown(palette, { key: "ArrowRight" });
    }
    expect(view.getByRole("button", { name: "Play the animation" })).toBeTruthy();
  });
});

describe("the world view", () => {
  afterEach(cleanup);

  test("labels the chunks of a world by what tells them apart", () => {
    expect(shortNames(["town_0_0", "town_0_1", "town_10_2"])).toEqual(["0_0", "0_1", "10_2"]);
    expect(shortNames(["harbor", "hills"])).toEqual(["harbor", "hills"]);
    expect(shortNames(["cave", "cave_deep"])).toEqual(["cave", "cave_deep"]);
    expect(shortNames(["only"])).toEqual(["only"]);
  });

  test("lays the maps out, opens one on a click, never on a drag, and names files the project lacks", async () => {
    const host = createFakeHost();
    const placed = host.server.add({ module: "core.map", type: MAP.name, name: "Harbor", content: MAP_CONTENT, parted: true });
    const world = {
      maps: [
        { fileName: "world/harbor.tmx", map: { document: placed.summary.id }, x: 0, y: 0, width: 1024, height: 1024 },
        { fileName: "world/lost.tmx", x: 1024, y: 0, width: 1024, height: 1024 },
        { fileName: "world/deleted.tmx", map: { document: "019a0000-0000-7000-8000-00000000dead" }, x: 0, y: 1024, width: 1024, height: 1024 },
        { fileName: "world/harbor.tmx", map: { document: placed.summary.id }, x: 0, y: 0, width: 1024, height: 1024 },
      ],
    };
    const view = await renderView(WorldView, { documentType: WORLD, content: world, module: definition, host });
    await view.host.clock.advance(0);
    expect(view.getByText("4 maps")).toBeTruthy();
    const layout = view.getByRole("group", { name: "Maps at their places in the world" });
    expect((within(layout).getByRole("button", { name: "world/lost.tmx isn't in this project." }) as HTMLButtonElement).disabled).toBe(true);
    await waitFor(() => expect((within(layout).getByRole("button", { name: "world/deleted.tmx isn't in this project." }) as HTMLButtonElement).disabled).toBe(true));

    const [harbor] = within(layout).getAllByRole("button", { name: "Open Harbor" });
    if (harbor === undefined) {
      throw new Error("the harbor is not laid out");
    }
    fireEvent.pointerDown(layout, { clientX: 100, clientY: 100, buttons: 1 });
    fireEvent.pointerMove(layout, { clientX: 160, clientY: 130, buttons: 1 });
    fireEvent.pointerUp(layout, { clientX: 160, clientY: 130 });
    fireEvent.click(harbor);
    expect(view.host.openedDocuments).toEqual([]);
    await new Promise((resolve) => setTimeout(resolve, 5));

    await view.user.click(harbor);
    expect(view.host.openedDocuments.map((entry) => entry.documentId)).toEqual([placed.summary.id]);
    const list = view.getByRole("complementary", { name: "Maps of this world" });
    expect(within(list).getAllByText("Harbor")).toHaveLength(2);
    expect(within(list).getByText("world/lost.tmx isn't in this project.")).toBeTruthy();
  });

  test("keeps a world with far-flung coordinates to the maps in view", async () => {
    const world = {
      maps: [
        { fileName: "near.tmx", x: 0, y: 0, width: 1024, height: 1024 },
        { fileName: "far.tmx", x: 1e9, y: -1e9, width: 1024, height: 1024 },
      ],
    };
    const view = await renderView(WorldView, { documentType: WORLD, content: world, module: definition });
    const layout = view.getByRole("group", { name: "Maps at their places in the world" });
    for (const box of within(layout).queryAllByRole("button")) {
      const width = Number.parseFloat((box as HTMLElement).style.width);
      expect(width).toBeLessThan(10_000);
    }
  });
});
