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
 * The Map module's live demo: paint a path, in the real map view on a small map of dunes.
 *
 * @remarks
 * Contributed to the shell's `shell/demo@1` through the public SDK alone, like any module's demos, and shown on the
 * card of the activity "Paint maps" and in "what's new". Free of React and the kit, so the entry loads it; the view
 * loads only when the demo shows. The map is stored in parts, as every map is, and its tileset sheet is a real image
 * of 64 by 16 pixels carried in the demo, so the painted stones show.
 *
 * @packageDocumentation
 */

import { contribute, demo, demoDocument, encodeGridChunk, GRID_CHUNK_CELLS, type DemoContribution } from "@parison/module-sdk";

import { MAP } from "./documents.ts";
import { messages } from "./messages.ts";

/** The names of the demos, as the server's activity and release notes name them. */
export const DEMOS = Object.freeze({ paintPath: "paint-path" });

/** The file id of the demo's tileset sheet. */
const SHEET = "019a5000-0000-7000-8000-0000000000e1";

/** The sheet: sand, trodden sand, cobblestones and water, 16 by 16 pixels each. */
const SHEET_PNG =
  "iVBORw0KGgoAAAANSUhEUgAAAEAAAAAQCAYAAACm53kpAAABSUlEQVR42s1XOwrCQBDd83kJW7G3EAQvYG1hJQTsFUtFEAQbOwtBe48RWWFkMpnZmc1ucIvHZjNp3vzei3vfqxrwOC9az/jEccBxPa5vu9nvlADx12XZeL8/XL9YVdsWhqOJGh/MT0lwlBBNBHfHCJHW4JNRRAKk6lpAq4w7whOknYHv/pkjhglqcU9iunk2wBGVvnFapbXE4GqGWp/7LlcCso+AhTjEJaLSnXaAJ5GC3kfA2gFQXY44JY3jsTNP4711gDURFhXACgAJgR1RVAJC1ZbkMESYW4ShHWCZefou+wjQM0YFYgBdkDsBsYrgcIWtKoDfce3N6b20A4pYgimQZFCSP7ozinKCXQwRrrrkBULeoEgrHCOD0vbX/g04GSzKCFlBZ98ih8UmoMv/AKfzmj3OuQS7+P/kDqA+ABubkAvURuAfRugDupObsKr+SPIAAAAASUVORK5CYII=";

/**
 * Loads the view the demo shows.
 *
 * @returns the real map view
 */
const VIEW: DemoContribution["load"] = async () => (await import("./view/MapView.tsx")).MapView;

/** The map's size in cells. */
const SIZE = { width: 15, height: 9 } as const;

/** The gids of the sheet's tiles. */
const TILE = { sand: 1, trodden: 2, stones: 3, water: 4 } as const;

/**
 * Decodes base64 text.
 *
 * @param text - the text
 * @returns the bytes
 */
function bytesOf(text: string): Uint8Array {
  const binary = atob(text);
  const bytes = new Uint8Array(binary.length);
  for (let index = 0; index < binary.length; index++) {
    bytes[index] = binary.charCodeAt(index);
  }
  return bytes;
}

/**
 * Lays out the ground: sand, a trodden way from the left edge to the right one through the middle, and two ponds.
 *
 * @returns the ground's only chunk, as stored
 */
function ground(): { readonly cells: string } {
  const cells = new Uint32Array(GRID_CHUNK_CELLS);
  const set = (x: number, y: number, value: number): void => {
    cells[y * 32 + x] = value;
  };
  for (let y = 0; y < SIZE.height; y++) {
    for (let x = 0; x < SIZE.width; x++) {
      set(x, y, TILE.sand);
    }
  }
  const way: (readonly [number, number])[] = [];
  for (let x = 0; x <= 3; x++) {
    way.push([x, 6]);
  }
  way.push([3, 5]);
  for (let x = 3; x <= 11; x++) {
    way.push([x, 4]);
  }
  way.push([11, 3]);
  for (let x = 11; x < SIZE.width; x++) {
    way.push([x, 2]);
  }
  for (const [x, y] of way) {
    set(x, y, TILE.trodden);
  }
  for (const [x, y] of [[1, 1], [2, 1], [1, 2], [2, 2], [12, 6], [13, 6], [12, 7], [13, 7]] as const) {
    set(x, y, TILE.water);
  }
  return { cells: encodeGridChunk(cells) ?? "" };
}

/** The demo map, as the server stores it: a head and one chunk. */
const DUNES = {
  head: {
    orientation: "orthogonal",
    renderOrder: "right-down",
    width: SIZE.width,
    height: SIZE.height,
    tileWidth: 16,
    tileHeight: 16,
    tilesets: [
      {
        firstGid: 1,
        source: "",
        embedded: {
          name: "Dunes",
          tileWidth: 16,
          tileHeight: 16,
          tileCount: 4,
          columns: 4,
          image: { source: "dunes.png", file: { asset: SHEET }, width: 64, height: 16, variants: [] },
          tiles: [
            { id: 0, type: "Sand" },
            { id: 1, type: "Trodden sand" },
            { id: 2, type: "Cobblestones" },
            { id: 3, type: "Water" },
          ],
        },
        tileCount: 4,
      },
    ],
    layers: [{ id: "ground", kind: "TILES", name: "Ground", width: SIZE.width, height: SIZE.height }],
    variants: [],
  },
  parts: { "tiles/ground/0,0": ground() },
};

/**
 * The name of a tab of the dock, by its key, in a language.
 *
 * @param key - the key
 * @returns the name in the language asked for
 */
function word(key: "dock.tilesets" | "edit.tools.bucket"): (language: string) => string {
  return (language) => messages.translate(key, undefined, language);
}

/**
 * Paint a path: the pointer takes the cobblestones in the dock, chooses the bucket fill and fills the trodden way
 * through the dunes with one click.
 */
export const paintPathDemo = contribute("shell/demo@1", DEMOS.paintPath, {
  load: VIEW,
  document: demoDocument(MAP, DUNES, "Dunes", { parted: true }),
  assets: [{ id: SHEET, name: "dunes.png", width: 64, height: 16, bytes: bytesOf(SHEET_PNG) }],
  // Small enough that the map is drawn large on a card: the tiles, the dock and the rail read at a glance.
  size: { width: 640, height: 360 },
  steps: [
    demo.pointTo(demo.role("tab", word("dock.tilesets"))),
    demo.click(),
    demo.pointTo(demo.marker("tile:Dunes:2")),
    demo.click(),
    demo.pointTo(demo.role("button", (language) => `${word("edit.tools.bucket")(language)} (F)`)),
    demo.click(),
    demo.pointTo(demo.role("application", "Dunes")),
    demo.click(),
    demo.still(),
    demo.hold(2200),
  ],
});
