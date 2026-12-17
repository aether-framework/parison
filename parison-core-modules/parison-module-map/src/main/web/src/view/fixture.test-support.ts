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
 * A small map in the server's stored form, and a stage environment with fake canvases, for the view's tests.
 *
 * @packageDocumentation
 */

import { encodeGridChunk, GRID_CHUNK_CELLS } from "@parison/module-sdk";

import { fakeContext, fakeSurfaces } from "../render/fake.test-support.ts";
import { MapRenderer } from "../render/renderer.ts";
import type { StageEnvironment } from "./canvas/stage.ts";

/** The id of the tileset sheet's file. */
export const SHEET = "019a0000-0000-7000-8000-0000000000f1";

/**
 * Encodes a chunk of 32 by 32 cells as the server stores it.
 *
 * @param cells - the values by index (`y * 32 + x`)
 * @returns the stored chunk
 */
export function chunk(cells: Readonly<Record<number, number>>): { readonly cells: string } {
  const values = new Uint32Array(GRID_CHUNK_CELLS);
  for (const [index, value] of Object.entries(cells)) {
    values[Number(index)] = value;
  }
  return { cells: encodeGridChunk(values) ?? "" };
}

/** The stored map: 40 by 40 cells of 16 pixels, a group of tiles, a winter layer, a data layer and a place. */
export const MAP_CONTENT = {
  head: {
    orientation: "orthogonal",
    renderOrder: "right-down",
    width: 40,
    height: 40,
    tileWidth: 16,
    tileHeight: 16,
    tilesets: [
      {
        firstGid: 1,
        source: "",
        embedded: {
          name: "Meadow",
          tileWidth: 16,
          tileHeight: 16,
          tileCount: 16,
          columns: 4,
          image: { source: "meadow.png", file: { asset: SHEET }, width: 64, height: 64, variants: [] },
          tiles: [
            { id: 2, type: "Grass", properties: [{ name: "speed", type: "float", value: "1.5" }] },
            { id: 5, animation: [{ tileId: 5, duration: 100 }, { tileId: 6, duration: 100 }] },
          ],
        },
        tileCount: 16,
      },
    ],
    layers: [
      {
        id: "terrain",
        kind: "GROUP",
        name: "Terrain",
        layers: [{ id: "ground", kind: "TILES", name: "Ground", width: 40, height: 40 }],
      },
      { id: "snow", kind: "TILES", name: "Snow", width: 40, height: 40, variant: { dimension: "season", value: "winter" } },
      { id: "walk", kind: "DATA", name: "Walkable", spec: { bits: 2, subdivision: 1, legend: [{ value: 1, name: "Blocked", color: "#ffc62828" }] } },
      { id: "places", kind: "OBJECTS", name: "Places", locked: true },
    ],
    variants: [{ id: "season", name: "Season", values: ["summer", "winter"], base: "summer" }],
  },
  parts: {
    "tiles/ground/0,0": chunk({ [2 * 32 + 2]: 3, [2 * 32 + 3]: 6 }),
    "tiles/snow/0,0": chunk({ [2 * 32 + 2]: 4 }),
    "data/walk/0,0": chunk({ [2 * 32 + 2]: 1 }),
    "objects/places/0,0": {
      "019a0000-0000-7000-8000-0000000000d1": { x: 32, y: 32, tmxId: 1, order: "00000", name: "Bakery door", type: "door", width: 16, height: 16, properties: [{ name: "target", value: "Bakery" }] },
      "019a0000-0000-7000-8000-0000000000d2": { x: 200, y: 200, tmxId: 2, order: "00001", width: 32, height: 16 },
    },
    // Far beyond the map's edge, in a bucket the view never loads: only a search on the server finds it.
    "objects/places/30,30": {
      "019a0000-0000-7000-8000-0000000000d3": { x: 15400, y: 15400, tmxId: 3, order: "00002", name: "Far tower", type: "landmark" },
    },
  },
};

/**
 * Returns a stage environment with fake canvases, a fixed size and frames on the next task.
 *
 * @param size - the canvas box's size
 * @returns the environment
 */
export function fakeStage(size = { width: 320, height: 240 }): StageEnvironment {
  const { context } = fakeContext("view", size.width, size.height);
  return {
    renderer: (options) => new MapRenderer({ ...options, surfaces: fakeSurfaces(), baking: "main" }),
    context: () => context,
    frame: (callback) => setTimeout(callback, 0) as unknown as number,
    cancel: (handle) => clearTimeout(handle),
    measure: () => size,
  };
}
