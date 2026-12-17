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
 * The demo project "Harbor Town" the release media are recorded in: a tileset, a map and a translation table.
 *
 * @remarks
 * Everything here is drawn and written by this code from a fixed seed, so the pictures in Parison's release notes show
 * content that belongs to the project and is licensed with it under the Apache License 2.0. No game's maps or tiles
 * are used. The tileset is 8 × 4 tiles of 16 pixels; the map is 40 × 25 tiles in Tiled's TMX format, with a ground
 * layer, a group of building layers, a decor layer, a collision layer and an object layer, so every panel of the Map
 * module has something to show.
 */

import { encodePng } from "./files.mjs";

/** The size of one tile in pixels. */
export const TILE = 16;
/** The tileset's columns. */
const COLUMNS = 8;
/** The tileset's rows. */
const ROWS = 4;
/** The map's width in tiles. */
const MAP_WIDTH = 40;
/** The map's height in tiles. */
const MAP_HEIGHT = 25;

/** The tiles by name, as their index in the sheet. */
export const T = Object.freeze({
  grass: 0, flowers: 1, tufts: 2, path: 3, sand: 4, water: 5, waterB: 6, stone: 7,
  cliff: 8, tree: 9, fence: 10, bush: 11, planks: 12, floor: 13, roof: 14, door: 15,
  table: 16, chair: 17, barrel: 18, crate: 19, pot: 20, rug: 21, bed: 22, lamp: 23,
  deep: 24, shore: 25, rock: 26, dock: 27, window: 28, cobble: 29, post: 30, well: 31,
});

/**
 * A seeded generator of numbers in [0, 1) (mulberry32), so every run draws the same pixels.
 *
 * @param {number} seed - the seed
 * @returns {() => number} the generator
 */
function random(seed) {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/**
 * Parses a color written as `#rrggbb`.
 *
 * @param {string} hex - the color
 * @returns {[number, number, number]} red, green and blue
 */
function rgb(hex) {
  const value = Number.parseInt(hex.slice(1), 16);
  return [(value >> 16) & 255, (value >> 8) & 255, value & 255];
}

/**
 * Draws the tileset: every tile from its own small drawing routine.
 *
 * @returns {{ png: Buffer, width: number, height: number }} the sheet as a PNG file and its size
 */
export function tilesetPng() {
  const width = COLUMNS * TILE;
  const height = ROWS * TILE;
  const pixels = new Uint8Array(width * height * 4);
  const rand = random(20261205);
  /** @type {(index: number) => { px: (x: number, y: number, color: string) => void, fill: (color: string) => void, rect: (x: number, y: number, w: number, h: number, color: string) => void, noise: (colors: string[], amount: number) => void, disc: (cx: number, cy: number, r: number, color: string) => void }} */
  const tile = (index) => {
    const ox = (index % COLUMNS) * TILE;
    const oy = Math.floor(index / COLUMNS) * TILE;
    const px = (x, y, color) => {
      if (x < 0 || y < 0 || x >= TILE || y >= TILE) {
        return;
      }
      const [r, g, b] = rgb(color);
      const at = ((oy + y) * width + ox + x) * 4;
      pixels[at] = r;
      pixels[at + 1] = g;
      pixels[at + 2] = b;
      pixels[at + 3] = 255;
    };
    const rect = (x, y, w, h, color) => {
      for (let j = y; j < y + h; j++) {
        for (let i = x; i < x + w; i++) {
          px(i, j, color);
        }
      }
    };
    return {
      px,
      rect,
      fill: (color) => rect(0, 0, TILE, TILE, color),
      noise: (colors, amount) => {
        for (let k = 0; k < amount; k++) {
          px(Math.floor(rand() * TILE), Math.floor(rand() * TILE), colors[Math.floor(rand() * colors.length)]);
        }
      },
      disc: (cx, cy, r, color) => {
        for (let y = 0; y < TILE; y++) {
          for (let x = 0; x < TILE; x++) {
            if ((x - cx) ** 2 + (y - cy) ** 2 <= r * r) {
              px(x, y, color);
            }
          }
        }
      },
    };
  };
  const grass = (t) => {
    t.fill("#5aa64b");
    t.noise(["#4e9642", "#68b357", "#4a8f3f"], 40);
  };
  const floor = (t) => {
    t.fill("#c48a4f");
    for (let y = 3; y < TILE; y += 4) {
      t.rect(0, y, TILE, 1, "#a8723f");
    }
    t.noise(["#b67d45", "#d09a5e"], 14);
  };
  const water = (t, shift) => {
    t.fill("#3f8fd2");
    t.noise(["#3a86c6", "#4799da"], 20);
    for (const [y, x0] of [[3, 2], [8, 9], [13, 4]]) {
      const x = (x0 + shift) % TILE;
      t.rect(x, y, 4, 1, "#8cc9f0");
      t.px(x + 4, y - 1, "#8cc9f0");
    }
  };
  const draw = [
    (t) => grass(t),
    (t) => {
      grass(t);
      for (const [x, y, c] of [[3, 4, "#f3d34a"], [11, 3, "#e86a8a"], [7, 10, "#ffffff"], [13, 12, "#f3d34a"], [2, 13, "#e86a8a"]]) {
        t.px(x, y, c);
        t.px(x + 1, y, c);
        t.px(x, y + 1, c);
        t.px(x + 1, y + 1, "#c9a43a");
      }
    },
    (t) => {
      grass(t);
      for (const [x, y] of [[3, 5], [9, 3], [12, 10], [5, 11]]) {
        t.rect(x, y, 1, 3, "#3f7f35");
        t.rect(x + 2, y + 1, 1, 2, "#3f7f35");
        t.px(x + 1, y + 2, "#3f7f35");
      }
    },
    (t) => {
      t.fill("#c9a66b");
      t.noise(["#b08d55", "#dcc08a", "#bf9a60"], 34);
    },
    (t) => {
      t.fill("#e8d29a");
      t.noise(["#d9c084", "#f2dfab"], 30);
    },
    (t) => water(t, 0),
    (t) => water(t, 5),
    (t) => {
      t.fill("#8a8f99");
      for (let y = 0; y < TILE; y += 5) {
        t.rect(0, y, TILE, 1, "#6d717a");
        const off = (y / 5) % 2 === 0 ? 0 : 4;
        for (let x = off; x < TILE; x += 8) {
          t.rect(x, y, 1, 5, "#6d717a");
        }
      }
      t.noise(["#9ba0aa", "#7d828c"], 16);
    },
    (t) => {
      t.fill("#7a5a3e");
      t.rect(0, 0, TILE, 3, "#5aa64b");
      t.rect(0, 3, TILE, 1, "#4a3a2a");
      for (const x of [3, 8, 12]) {
        t.rect(x, 5, 1, 8, "#5f452f");
      }
      t.noise(["#86664a", "#6b4e35"], 18);
    },
    (t) => {
      grass(t);
      t.rect(7, 11, 2, 5, "#6b4426");
      t.disc(8, 7, 6.5, "#2f7a3a");
      t.disc(6, 5, 3, "#3f9248");
      t.px(5, 4, "#5fb067");
      t.px(10, 6, "#3f9248");
    },
    (t) => {
      grass(t);
      t.rect(0, 6, TILE, 2, "#a0703f");
      t.rect(0, 11, TILE, 2, "#a0703f");
      t.rect(2, 4, 2, 11, "#7d5530");
      t.rect(12, 4, 2, 11, "#7d5530");
    },
    (t) => {
      grass(t);
      t.disc(8, 9, 5.5, "#3a8a3c");
      t.disc(6, 7, 2.5, "#4fa451");
      t.px(10, 11, "#e86a8a");
    },
    (t) => {
      t.fill("#a8723f");
      for (let x = 3; x < TILE; x += 4) {
        t.rect(x, 0, 1, TILE, "#8b5c31");
      }
      t.noise(["#b47d48"], 10);
    },
    (t) => floor(t),
    (t) => {
      t.fill("#b8473a");
      for (let y = 2; y < TILE; y += 4) {
        t.rect(0, y, TILE, 1, "#8f3329");
        const off = (y / 2) % 4 === 1 ? 0 : 3;
        for (let x = off; x < TILE; x += 6) {
          t.px(x, y + 1, "#d0604f");
        }
      }
    },
    (t) => {
      t.fill("#a8723f");
      t.rect(3, 2, 10, 14, "#6b4426");
      t.rect(4, 3, 8, 13, "#7d5530");
      t.px(10, 9, "#f3d34a");
    },
    (t) => {
      floor(t);
      t.rect(1, 4, 14, 7, "#7d5530");
      t.rect(1, 4, 14, 2, "#94683c");
      t.rect(2, 11, 2, 4, "#5f3f22");
      t.rect(12, 11, 2, 4, "#5f3f22");
    },
    (t) => {
      floor(t);
      t.rect(4, 2, 8, 6, "#7d5530");
      t.rect(4, 8, 8, 3, "#94683c");
      t.rect(4, 11, 2, 4, "#5f3f22");
      t.rect(10, 11, 2, 4, "#5f3f22");
    },
    (t) => {
      floor(t);
      t.rect(3, 2, 10, 13, "#8b5c31");
      t.rect(3, 4, 10, 1, "#555b66");
      t.rect(3, 12, 10, 1, "#555b66");
      t.rect(4, 2, 2, 13, "#a0703f");
    },
    (t) => {
      floor(t);
      t.rect(2, 2, 12, 12, "#b8864d");
      t.rect(2, 2, 12, 1, "#7d5530");
      t.rect(2, 13, 12, 1, "#7d5530");
      t.rect(2, 2, 1, 12, "#7d5530");
      t.rect(13, 2, 1, 12, "#7d5530");
      for (let i = 0; i < 10; i++) {
        t.px(3 + i, 3 + i, "#7d5530");
      }
    },
    (t) => {
      floor(t);
      t.rect(5, 9, 6, 6, "#b8473a");
      t.disc(8, 6, 4, "#3a8a3c");
      t.px(7, 4, "#f3d34a");
      t.px(9, 6, "#e86a8a");
    },
    (t) => {
      t.fill("#7a3b5c");
      t.rect(1, 1, 14, 14, "#9c4e74");
      t.rect(3, 3, 10, 10, "#3f6fa8");
      t.rect(5, 5, 6, 6, "#e8d29a");
    },
    (t) => {
      floor(t);
      t.rect(2, 1, 12, 14, "#7d5530");
      t.rect(3, 2, 10, 4, "#f2f2f2");
      t.rect(3, 6, 10, 8, "#3f6fa8");
    },
    (t) => {
      floor(t);
      t.rect(7, 6, 2, 9, "#555b66");
      t.disc(8, 4, 3, "#f3d34a");
      t.px(8, 4, "#fff6c8");
    },
    (t) => {
      t.fill("#2f6fb0");
      t.noise(["#2a64a0", "#3577ba"], 24);
    },
    (t) => {
      t.fill("#3f8fd2");
      t.rect(0, 0, TILE, 7, "#e8d29a");
      t.rect(0, 7, TILE, 1, "#f5f0e0");
      t.noise(["#d9c084"], 8);
    },
    (t) => {
      grass(t);
      t.disc(8, 9, 5, "#8a8f99");
      t.disc(7, 8, 2.5, "#a4a9b2");
      t.rect(4, 13, 9, 1, "#6d717a");
    },
    (t) => {
      water(t, 2);
      t.rect(0, 2, TILE, 12, "#9a6a3a");
      for (let x = 3; x < TILE; x += 4) {
        t.rect(x, 2, 1, 12, "#7d5530");
      }
    },
    (t) => {
      t.fill("#a8723f");
      for (let x = 3; x < TILE; x += 4) {
        t.rect(x, 0, 1, TILE, "#8b5c31");
      }
      t.rect(3, 4, 10, 8, "#5f3f22");
      t.rect(4, 5, 8, 6, "#9fd3f2");
      t.rect(7, 5, 2, 6, "#5f3f22");
    },
    (t) => {
      t.fill("#9ba0aa");
      for (let y = 0; y < TILE; y += 4) {
        for (let x = (y / 4) % 2 === 0 ? 0 : 2; x < TILE; x += 4) {
          t.rect(x, y, 3, 3, "#aeb3bc");
        }
      }
    },
    (t) => {
      t.fill("#c9a66b");
      t.noise(["#b08d55", "#dcc08a"], 20);
      t.rect(7, 5, 2, 10, "#555b66");
      t.rect(5, 1, 6, 5, "#3a3f48");
      t.rect(6, 2, 4, 3, "#f3d34a");
    },
    (t) => {
      grass(t);
      t.disc(8, 8, 6, "#8a8f99");
      t.disc(8, 8, 4, "#2f6fb0");
      t.px(7, 7, "#8cc9f0");
    },
  ];
  draw.forEach((paint, index) => paint(tile(index)));
  return { png: encodePng(width, height, pixels), width, height };
}

/**
 * The tileset in Tiled's TSX format, with collision shapes on the tiles that block.
 *
 * @param {number} width - the sheet's width in pixels
 * @param {number} height - the sheet's height in pixels
 * @returns {string} the TSX file
 */
export function tilesetTsx(width, height) {
  const shapes = {
    [T.stone]: [0, 0, 16, 16],
    [T.tree]: [5, 10, 6, 6],
    [T.barrel]: [3, 2, 10, 13],
    [T.rock]: [3, 5, 10, 9],
    [T.well]: [2, 2, 12, 12],
  };
  const tiles = Object.entries(shapes)
    .map(([id, [x, y, w, h]]) => `  <tile id="${id}">\n   <objectgroup draworder="index">\n    <object id="1" x="${x}" y="${y}" width="${w}" height="${h}"/>\n   </objectgroup>\n  </tile>`)
    .join("\n");
  return `<?xml version="1.0" encoding="UTF-8"?>
<tileset version="1.10" tiledversion="1.10.2" name="harbor" tilewidth="${TILE}" tileheight="${TILE}" tilecount="${COLUMNS * ROWS}" columns="${COLUMNS}">
 <image source="harbor.png" width="${width}" height="${height}"/>
${tiles}
</tileset>
`;
}

/**
 * Lays out the map's layers: a coast in the south-east with a dock, a path from the west to a house, trees, a fence
 * and lanterns.
 *
 * @returns {{ ground: number[], walls: number[], roofs: number[], decor: number[], collision: number[] }} tile indexes
 *   per layer, -1 where a layer is empty
 */
function layout() {
  const rand = random(42);
  const size = MAP_WIDTH * MAP_HEIGHT;
  const layer = () => new Array(size).fill(-1);
  const ground = new Array(size).fill(T.grass);
  const walls = layer();
  const roofs = layer();
  const decor = layer();
  const collision = layer();
  const at = (x, y) => y * MAP_WIDTH + x;
  for (let y = 0; y < MAP_HEIGHT; y++) {
    for (let x = 0; x < MAP_WIDTH; x++) {
      const r = rand();
      ground[at(x, y)] = r < 0.08 ? T.flowers : r < 0.18 ? T.tufts : T.grass;
      const coast = 27 - Math.round(y * 0.45) + Math.round(Math.sin(y * 0.7) * 1.5);
      if (x > coast + 3) {
        ground[at(x, y)] = x > coast + 7 ? T.deep : T.water;
      } else if (x > coast + 2) {
        ground[at(x, y)] = T.shore;
      } else if (x > coast) {
        ground[at(x, y)] = T.sand;
      }
    }
  }
  for (let x = 0; x < 30; x++) {
    const y = 15 + Math.round(Math.sin(x * 0.35) * 1.4);
    ground[at(x, y)] = T.path;
    ground[at(x, y + 1)] = T.path;
  }
  for (let y = 9; y < 15; y++) {
    ground[at(10, y)] = T.path;
    ground[at(11, y)] = T.path;
  }
  for (let x = 6; x < 16; x++) {
    roofs[at(x, 3)] = T.roof;
    roofs[at(x, 4)] = T.roof;
    for (let y = 5; y < 9; y++) {
      walls[at(x, y)] = x === 8 || x === 13 ? T.window : T.planks;
      collision[at(x, y)] = T.stone;
    }
  }
  walls[at(10, 8)] = T.door;
  walls[at(11, 8)] = T.door;
  collision[at(10, 8)] = -1;
  collision[at(11, 8)] = -1;
  for (let x = 4; x < 18; x++) {
    if (x < 9 || x > 12) {
      decor[at(x, 11)] = T.fence;
    }
  }
  for (const [x, y] of [[1, 1], [2, 4], [0, 8], [3, 21], [1, 23], [6, 22], [19, 2], [22, 4], [24, 1], [17, 20], [14, 23], [20, 22]]) {
    decor[at(x, y)] = T.tree;
    collision[at(x, y)] = T.stone;
  }
  for (const [x, y] of [[5, 18], [8, 20], [19, 9], [23, 11], [16, 13]]) {
    decor[at(x, y)] = T.bush;
  }
  for (const [x, y] of [[13, 19], [25, 7], [3, 12]]) {
    decor[at(x, y)] = T.rock;
    collision[at(x, y)] = T.stone;
  }
  for (const x of [4, 12, 20, 27]) {
    decor[at(x, 13 + (x % 2))] = T.post;
  }
  decor[at(18, 7)] = T.well;
  collision[at(18, 7)] = T.stone;
  for (let x = 28; x < 36; x++) {
    decor[at(x, 16)] = T.dock;
    decor[at(x, 17)] = T.dock;
  }
  decor[at(29, 15)] = T.barrel;
  decor[at(31, 15)] = T.crate;
  return { ground, walls, roofs, decor, collision };
}

/**
 * The map in Tiled's TMX format.
 *
 * @returns {string} the TMX file
 */
export function harborTmx() {
  const { ground, walls, roofs, decor, collision } = layout();
  const csv = (cells) => {
    const rows = [];
    for (let y = 0; y < MAP_HEIGHT; y++) {
      rows.push(cells.slice(y * MAP_WIDTH, (y + 1) * MAP_WIDTH).map((cell) => cell + 1).join(","));
    }
    return rows.join(",\n");
  };
  const tileLayer = (id, name, cells, extra = "") =>
    `  <layer id="${id}" name="${name}" width="${MAP_WIDTH}" height="${MAP_HEIGHT}"${extra}>\n   <data encoding="csv">\n${csv(cells)}\n</data>\n  </layer>`;
  const objects = [
    `<object id="1" name="Harbor master" type="npc" x="${22 * TILE}" y="${14 * TILE}"><point/></object>`,
    `<object id="2" name="Welcome sign" type="sign" x="${3 * TILE}" y="${16 * TILE}" width="${TILE}" height="${TILE}"/>`,
    `<object id="3" name="Fishing spot" type="spot" x="${33 * TILE}" y="${19 * TILE}" width="${3 * TILE}" height="${2 * TILE}"/>`,
  ].join("\n  ");
  return `<?xml version="1.0" encoding="UTF-8"?>
<map version="1.10" tiledversion="1.10.2" orientation="orthogonal" renderorder="right-down" width="${MAP_WIDTH}" height="${MAP_HEIGHT}" tilewidth="${TILE}" tileheight="${TILE}" infinite="0" nextlayerid="8" nextobjectid="4">
 <tileset firstgid="1" source="../tilesets/harbor.tsx"/>
${tileLayer(1, "Ground", ground).replace(/^ {2}/, " ")}
 <group id="2" name="Buildings">
${tileLayer(3, "Walls", walls)}
${tileLayer(4, "Roofs", roofs)}
 </group>
${tileLayer(5, "Decor", decor).replace(/^ {2}/, " ")}
${tileLayer(6, "Collision", collision, ' visible="0"').replace(/^ {2}/, " ")}
 <objectgroup id="7" name="Objects">
  ${objects}
 </objectgroup>
</map>
`;
}

/**
 * The game's interface texts as Translation reads them: a key column, English as the source, German and Japanese
 * partly done, so the Work view has something in each queue.
 *
 * @returns {string} the CSV file
 */
export function textsCsv() {
  const rows = [
    ["key", "en", "de", "ja", "note", "max_length"],
    ["menu.start", "Set sail on a brand new voyage", "Neue Reise beginnen", "新しい航海を始める", "Main menu button", "20"],
    ["menu.continue", "Continue", "Weiter", "続ける", "Main menu", ""],
    ["menu.settings", "Settings", "Einstellungen", "設定", "Main menu", ""],
    ["harbor.master.greeting", "Welcome to Harbor Town! The tide is kind today.", "Willkommen in Harbor Town! Die Flut meint es heute gut.", "", "Harbor master, first visit", ""],
    ["harbor.master.boat", "Your boat is ready at the dock.", "", "", "Harbor master", ""],
    ["shop.closed", "The shop opens at dawn.", "Der Laden öffnet im Morgengrauen.", "店は夜明けに開きます。", "", ""],
    ["shop.buy", "Buy {item} for {price} coins?", "Kaufe {item}?", "", "{item} and {price} are filled in by the game", ""],
    ["sign.welcome", "Harbor Town, est. long ago", "Harbor Town, gegründet vor langer Zeit", "", "Wooden sign by the road", ""],
    ["fishing.bite", "Something bites!", "", "", "Shown when a fish bites", ""],
    ["fishing.lost", "It got away.", "Er ist entwischt.", "逃げられた。", "", ""],
    ["weather.rain", "Rain is coming in from the sea.", "", "", "", ""],
    ["weather.fog", "", "", "", "Shown when fog rolls in from the harbor", ""],
    ["quest.lantern.title", "Light the lanterns", "Zünde die Laternen an", "", "Quest title", ""],
    ["quest.lantern.hint", "", "", "", "Hint after the second lantern", ""],
    ["quest.lantern.done", "The harbor glows again.", "", "", "Quest done", ""],
  ];
  const cell = (value) => (/[",\n]/.test(value) ? `"${value.replaceAll('"', '""')}"` : value);
  return rows.map((row) => row.map(cell).join(",")).join("\n") + "\n";
}
