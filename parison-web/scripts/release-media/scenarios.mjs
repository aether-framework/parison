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
 * What the recorder films: one scenario per screenshot or clip a release declares, each setting up the real screen
 * in the demo project.
 *
 * @remarks
 * A screenshot's scenario runs once, in English by day, and leaves the screen as the picture should show it; the
 * recorder then switches language and theme in place and takes the six pictures. A clip's scenario runs once per
 * variant while the screen is filmed, so it finds what it presses by what does not change with the language: the
 * order of tools, icons, layer and tile names from the project, and positions on the map. Scenarios that change the
 * project undo it in `reset`, so every variant starts alike.
 */

import { find, sleep } from "./cdp.mjs";
import { T } from "./harbor.mjs";

/** The directory of each owner's module below the repository's root. */
export const OWNERS = Object.freeze({
  map: "parison-core-modules/parison-module-map",
  translation: "parison-core-modules/parison-module-translation",
  glazz2d: "parison-core-modules/parison-module-glazz2d",
  world: "parison-core-modules/parison-module-world",
  npc: "parison-core-modules/parison-module-npc",
  parison: "parison-server",
});

/** Chromium's code for a held Shift key. */
const SHIFT = 8;
/** Chromium's code for a held Control key. */
const CONTROL = 2;

/**
 * Opens a document of the demo project by its type.
 *
 * @param {{ page: import("./cdp.mjs").Page, base: string, demo: { project: { id: string }, documents: Array<{ id: string, type: string }> } }} context - the recorder's context
 * @param {string} type - the document type, such as `map`
 * @returns {Promise<void>} resolved when it has settled
 */
async function openDocument(context, type) {
  const document = context.demo.documents.find((candidate) => candidate.type === type);
  const { page } = context;
  await page.go(`${context.base}/projects/${context.demo.project.id}/documents/${document.id}`, 4500);
  // A document can take longer than the fixed wait to load; go on once its view stands.
  await page.until(type === "map"
    ? `[...document.querySelectorAll("main [role=tab]")].some(t=>t.getClientRects().length && t.getBoundingClientRect().x > 1000) && !!document.querySelector("main canvas")`
    : `[...document.querySelectorAll("main button")].filter(b=>b.getClientRects().length).length > 6`, `the ${type} open`, 30000);
  await sleep(800);
  if (type === "map") {
    // The map remembers each person's view; the pictures start from the whole map without the overview.
    const hide = `[...document.querySelectorAll("main button")].find(b=>b.getClientRects().length && b.querySelector("svg.lucide-minimize-2"))`;
    if (await page.eval(`!!(${find.named("Hide the overview")})`)) {
      await page.click(find.named("Hide the overview"));
    } else if (await page.eval(`!!(${hide}) && (${hide}).getBoundingClientRect().y > 600`)) {
      await page.click(hide);
    }
    if (await page.eval(`!!(${find.named("Show the whole map")})`)) {
      await page.click(find.named("Show the whole map"));
      await sleep(600);
    }
  }
}

/**
 * Finds where the tiles of a tileset sheet lie on the screen: the sheet of the tileset editor, or the palette in the
 * map's Tilesets tab.
 *
 * @param {import("./cdp.mjs").Page} page - the page
 * @param {"sheet" | "palette"} which - the tileset editor's sheet, or the map's palette on the right
 * @returns {Promise<(index: number) => [number, number]>} the screen center of a tile by its index
 */
async function sheet(page, which) {
  const box = await page.eval(`(()=>{const c=[...document.querySelectorAll("main canvas")].filter(c=>c.getClientRects().length).find(c=>${which === "palette" ? "c.getBoundingClientRect().x>1000" : "true"}); const b=c.getBoundingClientRect(); return [b.x,b.y,b.width,b.height]})()`);
  const [x, y, width, height] = box;
  return (index) => [x + ((index % 8) + 0.5) * (width / 8), y + (Math.floor(index / 8) + 0.5) * (height / 4)];
}

/**
 * Scrolls the side panel so that a heading stands at its top, without moving anything else.
 *
 * @param {import("./cdp.mjs").Page} page - the page
 * @param {string} text - the heading's text
 * @returns {Promise<void>} resolved when scrolled
 */
async function scrollPanelTo(page, text) {
  await page.eval(`(()=>{
    const heading=[...document.querySelectorAll("main *")].find(e=>e.children.length===0 && e.getClientRects().length && (e.innerText||"").trim()===${JSON.stringify(text)});
    let box=heading.parentElement; while (box && !(box.scrollHeight>box.clientHeight+4 && /auto|scroll/.test(getComputedStyle(box).overflowY))) box=box.parentElement;
    if (box) box.scrollTop += heading.getBoundingClientRect().top - box.getBoundingClientRect().top - 12;
    return true;
  })()`);
  await sleep(300);
}

/**
 * Chooses an option of one of the map's view settings by its place, which is the same in every language.
 *
 * @param {import("./cdp.mjs").Page} page - the page with a map open
 * @param {number} setting - the setting's place: 0 season's colors, 1 time of day, 2 weather
 * @param {number} option - the option's place, 0 for the first
 * @returns {Promise<void>} resolved when chosen
 */
async function viewSetting(page, setting, option) {
  await page.click(`[...document.querySelectorAll("main [role=combobox]")].filter(b=>b.getClientRects().length)[${setting}]`);
  await page.until(`document.querySelectorAll("[role=option]").length > ${option}`, "the options of a view setting", 5000);
  await page.click(`document.querySelectorAll("[role=option]")[${option}]`);
  await sleep(500);
}

/**
 * Opens a place of the project or the server.
 *
 * @param {{ page: import("./cdp.mjs").Page, base: string, demo: { project: { id: string } } }} context - the recorder's context
 * @param {string} path - the place below the project, such as `export`, or a path from the root starting with `/`
 * @returns {Promise<void>} resolved when it has settled
 */
async function openPlace(context, path) {
  const url = path.startsWith("/") ? `${context.base}${path}` : `${context.base}/projects/${context.demo.project.id}/${path}`;
  await context.page.go(url, 4000);
}

/**
 * Finds where the map's cells lie on the screen, from the cell the status bar names under the pointer.
 *
 * @param {import("./cdp.mjs").Page} page - the page with a map open
 * @returns {Promise<{ cell: (x: number, y: number) => [number, number], corner: (x: number, y: number) => [number, number], size: number }>}
 *   the screen center of a cell, the screen position of a cell's top left corner, and a cell's size on the screen
 */
async function mapGrid(page) {
  const cellAt = async (x, y) => {
    await page.move(x, y);
    await sleep(50);
    const text = await page.eval(`([...document.querySelectorAll("main span.figures")].map(e=>e.innerText.trim()).find(t=>/^\\d+, \\d+$/.test(t)))||""`);
    return text === "" ? null : text.split(", ").map(Number);
  };
  const edge = async (axis, low, high, fixed) => {
    const at = (value) => (axis === 0 ? cellAt(value, fixed) : cellAt(fixed, value));
    const startCell = await at(low);
    if (startCell === null) {
      throw new Error("the pointer is not over the map");
    }
    let lo = low;
    let hi = high;
    while (hi - lo > 1) {
      const middle = Math.floor((lo + hi) / 2);
      const cell = await at(middle);
      if (cell !== null && cell[axis] > startCell[axis]) {
        hi = middle;
      } else {
        lo = middle;
      }
    }
    return [hi, startCell[axis] + 1];
  };
  const box = await page.eval(`(()=>{const c=document.querySelector("main canvas"); const r=c.getBoundingClientRect(); return [r.x+r.width/2, r.y+r.height/2]})()`);
  const [cx, cy] = box;
  const [x1, column1] = await edge(0, cx - 60, cx - 20, cy);
  const [x2, column2] = await edge(0, cx + 20, cx + 60, cy);
  const [y1, row1] = await edge(1, cy - 40, cy, cx);
  const size = (x2 - x1) / (column2 - column1);
  const ox = x1 - column1 * size;
  const oy = y1 - row1 * size;
  return {
    cell: (x, y) => [ox + (x + 0.5) * size, oy + (y + 0.5) * size],
    corner: (x, y) => [ox + x * size, oy + y * size],
    size,
  };
}

/**
 * Clicks one of the map's tools by its place in the tool bar, which is the same in every language.
 *
 * @param {import("./cdp.mjs").Page} page - the page with a map open
 * @param {string} key - the tool's key as its English name shows it, such as `R`
 * @returns {Promise<void>} resolved when chosen
 */
async function tool(page, key) {
  await page.click(`[...document.querySelectorAll("main button[aria-label]")].find(b=>b.getClientRects().length && b.getAttribute("aria-label").endsWith("(${key})"))`);
}

/**
 * Chooses a tab of the map's side panel by its place: Layers, Places, Comments, Inspector, Tilesets, History.
 *
 * @param {import("./cdp.mjs").Page} page - the page with a map open
 * @param {number} index - the tab's place, from 0
 * @returns {Promise<void>} resolved when chosen
 */
async function sideTab(page, index) {
  await page.click(`[...document.querySelectorAll("main [role=tab]")].filter(t=>t.getClientRects().length && t.getBoundingClientRect().x > 1000)[${index}]`);
  await sleep(400);
}

/**
 * Clicks a layer in the Layers panel by its name, which comes from the project.
 *
 * @param {import("./cdp.mjs").Page} page - the page with a map open
 * @param {string} name - the layer's name
 * @returns {Promise<void>} resolved when it is the active layer
 */
async function layer(page, name) {
  await page.click(`[...document.querySelectorAll("main *")].find(e=>e.children.length===0 && e.getClientRects().length && e.getBoundingClientRect().x>1080 && (e.innerText||"").trim()===${JSON.stringify(name)})`);
  await sleep(300);
}

/**
 * Undoes the last changes with Ctrl+Z.
 *
 * @param {import("./cdp.mjs").Page} page - the page
 * @param {number} times - how many steps
 * @returns {Promise<void>} resolved when undone
 */
async function undo(page, times) {
  for (let i = 0; i < times; i++) {
    await page.key("z", CONTROL);
    await sleep(250);
  }
}

/**
 * Every scenario, in the order they are recorded.
 *
 * Each names the `region` of the 1440 × 900 window its picture shows, as x, y, width and height in CSS pixels, always
 * 16:10, so the feature is large enough to read on a card.
 *
 * @type {ReadonlyArray<{ name: string, owner: keyof typeof OWNERS, region: [number, number, number, number], clip?: boolean, run: (context: any, variant: { language: string, dark: boolean }) => Promise<void>, reset?: (context: any) => Promise<void> }>}
 */
export const SCENARIOS = [
  {
    name: "paint-selection",
    region: [270, 290, 960, 600],
    owner: "map",
    async run(context) {
      const { page } = context;
      await openDocument(context, "map");
      await layer(page, "Ground");
      await tool(page, "R");
      const { cell } = await mapGrid(page);
      await page.drag(cell(3, 13), cell(9, 18), { steps: 8 });
      await page.drag(cell(13, 6), cell(17, 10), { steps: 8, modifiers: SHIFT });
      await page.drag(cell(21, 13), cell(26, 17), { steps: 8, modifiers: SHIFT });
      await page.move(...cell(26, 17), SHIFT);
    },
    async settle(context) {
      await context.page.move(700, 820);
    },
    async reset(context) {
      await context.page.key("Escape");
      await context.page.key("Escape");
    },
  },
  {
    name: "place-object-1",
    region: [632, 195, 800, 500],
    owner: "map",
    async run(context) {
      const { page } = context;
      await openDocument(context, "map");
      await sideTab(page, 0);
      await layer(page, "Objects");
      await tool(page, "R");
      await page.move(700, 820);
    },
  },
  {
    name: "place-object-2",
    region: [270, 395, 800, 500],
    owner: "map",
    perVariant: true,
    async run(context) {
      const { page } = context;
      if (!(await page.eval(`location.pathname.includes("/documents/")`))) {
        await openDocument(context, "map");
      }
      await sideTab(page, 0);
      await layer(page, "Objects");
      await tool(page, "R");
      const { corner } = await mapGrid(page);
      const [x0, y0] = corner(12, 18);
      const [x1, y1] = corner(19, 23);
      await page.clickAt(x0 + 1, y0 + 1);
      for (let i = 1; i <= 10; i++) {
        await page.move(x0 + 1 + ((x1 - x0 - 2) * i) / 10, y0 + 1 + ((y1 - y0 - 2) * i) / 10);
        await sleep(20);
      }
    },
    async reset(context) {
      const { page } = context;
      await page.key("Escape");
      await page.key("Escape");
    },
  },
  {
    name: "place-object-3",
    region: [480, 200, 960, 600],
    owner: "map",
    async run(context) {
      const { page } = context;
      await openDocument(context, "map");
      await sideTab(page, 0);
      await layer(page, "Objects");
      await tool(page, "R");
      const before = await mapGrid(page);
      const [x0, y0] = before.corner(12, 18);
      const [x1, y1] = before.corner(19, 23);
      await page.clickAt(x0 + 1, y0 + 1);
      await page.clickAt(x1 - 1, y1 - 1);
      await tool(page, "S");
      const { corner } = await mapGrid(page);
      const [left, top] = corner(12, 18);
      const [right, bottom] = corner(19, 23);
      await page.clickAt((left + right) / 2, (top + bottom) / 2);
      const middle = (left + right) / 2;
      await page.drag([middle, top - 22], [middle + 60, top - 10], { steps: 14, pause: 25 });
      await sideTab(page, 3);
      await page.move(700, 820);
    },
    async reset(context) {
      // The turned object is still selected: remove it, so later pictures show the map as it was.
      await context.page.key("Delete");
      await sleep(400);
      await context.page.key("Escape");
    },
  },
  {
    name: "layers-panel",
    region: [472, 260, 960, 600],
    owner: "map",
    async run(context) {
      const { page } = context;
      await openDocument(context, "map");
      await sideTab(page, 0);
      await layer(page, "Roofs");
      await tool(page, "R");
      await page.click(`[...document.querySelectorAll("main [role=slider], main input[type=range]")].find(s=>s.getClientRects().length)`);
      await page.key("Home");
      for (let i = 0; i < 6; i++) {
        await page.key("ArrowRight");
      }
      await page.eval(`document.activeElement instanceof HTMLElement && document.activeElement.blur()`);
      await page.move(700, 820);
    },
    async reset(context) {
      const { page } = context;
      await page.click(`[...document.querySelectorAll("main [role=slider], main input[type=range]")].find(s=>s.getClientRects().length)`);
      await page.key("End");
      await page.eval(`document.activeElement instanceof HTMLElement && document.activeElement.blur()`);
    },
  },
  {
    name: "collision-shapes",
    region: [480, 170, 960, 600],
    owner: "map",
    async run(context) {
      const { page } = context;
      await openDocument(context, "tileset");
      const tile = await sheet(page, "sheet");
      await page.clickAt(...tile(T.barrel));
      await sleep(600);
      await scrollPanelTo(page, "Collision shapes");
      await page.move(700, 820);
    },
  },
  {
    name: "animate-tiles",
    region: [460, 150, 960, 600],
    owner: "map",
    clip: true,
    async run(context) {
      const { page } = context;
      if (!(await page.eval(`location.pathname.endsWith(${JSON.stringify(context.demo.documents.find((d) => d.type === "tileset").id)})`))) {
        await openDocument(context, "tileset");
      }
      let tile = await sheet(page, "sheet");
      await page.move(700, 780);
      await sleep(500);
      await glide(page, [700, 780], tile(T.water));
      await page.clickAt(...tile(T.water));
      await sleep(900);
      const fromSheet = `[...document.querySelectorAll("main button")].find(b=>b.getClientRects().length && b.querySelector("svg.lucide-square-mouse-pointer"))`;
      await page.eval(`(${fromSheet}).scrollIntoView({block:"center"})`);
      await sleep(400);
      const [bx, by] = await page.center(fromSheet);
      await glide(page, tile(T.water), [bx, by]);
      await page.clickAt(bx, by);
      await sleep(700);
      tile = await sheet(page, "sheet");
      await glide(page, [bx, by], tile(T.water));
      await page.clickAt(...tile(T.water));
      await sleep(600);
      await glide(page, tile(T.water), tile(T.waterB));
      await page.clickAt(...tile(T.waterB));
      await sleep(600);
      await page.key("Escape");
      await sleep(400);
      await page.move(700, 780);
      await sleep(3500);
    },
    async reset(context) {
      const { page } = context;
      const remove = `[...document.querySelectorAll("main button")].filter(b=>b.getClientRects().length && b.querySelector("svg.lucide-trash-2, svg.lucide-trash") && b.getBoundingClientRect().x>1300)[0]`;
      for (let i = 0; i < 4 && (await page.eval(`!!(${remove})`)); i++) {
        await page.click(remove);
        await sleep(400);
      }
      await page.eval(`(()=>{for (const e of document.querySelectorAll("main *")) if (e.scrollTop) e.scrollTop=0; return true})()`);
    },
  },
  {
    name: "work-view",
    region: [265, 120, 960, 600],
    owner: "translation",
    async run(context) {
      await openDocument(context, "table");
      await context.page.move(700, 860);
    },
  },
  {
    name: "source-queues",
    region: [265, 120, 960, 600],
    owner: "translation",
    async run(context) {
      const { page } = context;
      await openDocument(context, "table");
      await page.click(find.startsWith("Write English"));
      await sleep(1500);
      await page.move(700, 860);
    },
    async reset(context) {
      const { page } = context;
      await page.click(`[...document.querySelectorAll("main button,main a,main [role=tab]")].find(e=>e.getClientRects().length && (e.innerText||"").includes("Deutsch"))`);
      await sleep(1000);
    },
  },
  {
    name: "mask-panel",
    region: [480, 170, 960, 600],
    owner: "glazz2d",
    async run(context) {
      const { page } = context;
      await openDocument(context, "tileset");
      const tile = await sheet(page, "sheet");
      await page.clickAt(...tile(T.tree));
      await sleep(600);
      if (await page.eval(`!!(${find.named("Add a mask")})`)) {
        await page.click(find.named("Add a mask"));
      } else {
        await page.click(find.named("Clear all"));
      }
      await sleep(800);
      await scrollPanelTo(page, "Glazz2D collision mask");
      const mask = await page.eval(`(()=>{const c=[...document.querySelectorAll("main canvas")].filter(c=>c.getClientRects().length && c.getBoundingClientRect().x>1080).pop(); const b=c.getBoundingClientRect(); return [b.x,b.y,b.width,b.height]})()`);
      const [mx, my, mw, mh] = mask;
      const px = (x, y) => [mx + ((x + 0.5) * mw) / 16, my + ((y + 0.5) * mh) / 16];
      for (const row of [3, 4, 5, 6, 7, 8, 9]) {
        await page.drag(px(4, row), px(11, row), { steps: 8 });
      }
      await page.move(700, 820);
    },
    async reset(context) {
      await undo(context.page, 8);
    },
  },
  {
    name: "light-preview",
    region: [270, 120, 960, 600],
    owner: "glazz2d",
    async run(context) {
      const { page } = context;
      await openDocument(context, "map");
      await viewSetting(page, 1, 3);
      await viewSetting(page, 2, 2);
      await page.key("Escape");
      await page.move(700, 860);
    },
    async reset(context) {
      const { page } = context;
      await viewSetting(page, 1, 0);
      await viewSetting(page, 2, 0);
    },
  },
  {
    name: "stroke-history",
    region: [472, 200, 960, 600],
    owner: "map",
    async run(context) {
      const { page } = context;
      await openDocument(context, "map");
      await sideTab(page, 0);
      await layer(page, "Decor");
      const { cell } = await mapGrid(page);
      await sideTab(page, 4);
      const palette = await sheet(page, "palette");
      await page.clickAt(...palette(T.lamp));
      await sleep(300);
      await tool(page, "B");
      for (const x of [6, 11, 16]) {
        await page.clickAt(...cell(x, 12));
        await sleep(500);
      }
      await page.clickAt(...palette(T.barrel));
      await sleep(300);
      await page.drag(cell(18, 9), cell(20, 9), { steps: 6 });
      await sleep(600);
      await sideTab(page, 5);
      await sleep(1200);
      const refresh = `[...document.querySelectorAll("main button")].find(b=>b.getClientRects().length && b.querySelector("svg.lucide-refresh-cw"))`;
      if (await page.eval(`!!(${refresh})`)) {
        await page.click(refresh);
        await sleep(1000);
      }
      const show = `[...document.querySelectorAll("main button")].filter(b=>b.getClientRects().length && b.getBoundingClientRect().x>1080 && (b.innerText||"").trim()==="Show")[1]`;
      if (await page.eval(`!!(${show})`)) {
        await page.click(show);
        await sleep(600);
      }
      if (await page.eval(`!!(${find.named("Hide the overview")})`)) {
        await page.click(find.named("Hide the overview"));
        await sleep(300);
      }
      await page.move(700, 820);
    },
    async reset(context) {
      // The strokes stay: this is the last scenario on the map, and its history shows them.
      await context.page.key("Escape");
    },
  },
  {
    name: "export-profile",
    region: [265, 85, 960, 600],
    owner: "glazz2d",
    async run(context) {
      const { page } = context;
      await openPlace(context, "export");
      for (const name of ["Glazz2D world", "Glazz2D collision masks"]) {
        const box = `[...document.querySelectorAll("main label")].find(l=>l.getClientRects().length && (l.innerText||"").includes(${JSON.stringify(name)}))`;
        if (await page.eval(`!!(${box}) && !((${box}).querySelector("input")?.checked || (${box}).querySelector("[aria-checked=true]"))`)) {
          await page.click(box);
          await sleep(500);
        }
      }
      await page.eval(`(()=>{const h=[...document.querySelectorAll("main h2,main h3")].find(e=>(e.innerText||"").trim()==="Maps"); let box=h.parentElement; while (box && !(box.scrollHeight>box.clientHeight+4 && /auto|scroll/.test(getComputedStyle(box).overflowY))) box=box.parentElement; if (box) box.scrollTop += h.getBoundingClientRect().top - box.getBoundingClientRect().top - 16; return true})()`);
      await page.move(1300, 860);
    },
  },
  {
    name: "server-modules",
    region: [265, 130, 960, 600],
    owner: "parison",
    async run(context) {
      await openPlace(context, "/server/modules");
      await context.page.move(1300, 860);
    },
  },
  {
    name: "security-log",
    region: [265, 130, 960, 600],
    owner: "parison",
    async run(context) {
      await openPlace(context, "/server/security-log");
      await context.page.move(1300, 860);
    },
  },
];

/**
 * Moves the pointer from one point to another in small steps, so a clip shows where it goes.
 *
 * @param {import("./cdp.mjs").Page} page - the page
 * @param {[number, number]} from - where the pointer is
 * @param {[number, number]} to - where it goes
 * @returns {Promise<void>} resolved when it is there
 */
async function glide(page, from, to) {
  const steps = 14;
  for (let i = 1; i <= steps; i++) {
    const t = i / steps;
    const eased = 1 - (1 - t) * (1 - t);
    await page.move(from[0] + (to[0] - from[0]) * eased, from[1] + (to[1] - from[1]) * eased);
    await sleep(30);
  }
}

