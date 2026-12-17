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
 * Tests of the ghost layer: suggestions read into ghosts per layer and tool call, outlines in every cell shape, and
 * the ghosts on the renderer — see-through and outlined, outdated ones apart, moving and hiding with their layer,
 * never in the overview and never in the layer's own images, gone when the suggestion is decided, and no cost per
 * frame on a large map once drawn.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { cellsSuggestionFixture, objectSuggestionFixture, pathSuggestionFixture, staleFixture } from "@parison/module-sdk/testing";
import type { Suggestion } from "@parison/module-sdk";

import { fakeClock, fakeContext, fakeImage, fakeSurfaces, MemoryCells } from "../render/fake.test-support.ts";
import type { Call, FakeContext } from "../render/fake.test-support.ts";
import type { ObjectRenderLayer, RenderLayer, RenderMap, TileRenderLayer } from "../render/layers/layers.ts";
import { MapGeometry } from "../render/orientation.ts";
import { MapRenderer } from "../render/renderer.ts";
import type { AtlasTileset, VariantImage } from "../render/layers/tiles.ts";
import { mapObjectOf } from "../model/objects.ts";
import type { MapObjectInfo } from "../model/objects.ts";
import { mapGhostsOf } from "./ghosts.ts";
import type { LayerGhosts } from "./ghosts.ts";
import { ghostOverlay, OPEN_TILE_OPACITY, STALE_TILE_OPACITY } from "./ghostOverlay.ts";
import type { GhostLayerInfo, GhostWords } from "./ghostOverlay.ts";
import { outlineOf } from "./outline.ts";

/** The map's document. */
const DOCUMENT = "00000000-0000-4000-8000-00000000d001";

/** The tileset sheet. */
const SHEET = fakeImage("sheet", 160, 160);

/** A view of 512 by 512 pixels. */
const VIEW = { width: 512, height: 512, pixelRatio: 1 };

/** The camera at the origin. */
const HOME = { x: 0, y: 0, zoom: 1 };

/** Words that name everything plainly, so tests read them. */
const WORDS: GhostWords = {
  agent: (agent) => `${agent.personName} (via ${agent.name})`,
  badge: (agent, status) => (status === "OPEN" ? `Suggested by ${agent}` : `Outdated: ${agent}`),
  cells: (agent, status, count) => `${status === "OPEN" ? "Suggestion" : "Outdated suggestion"} by ${agent}: ${count} cells`,
  cleared: (agent) => `${agent} clears`,
  data: (agent, value) => `${agent} sets ${value}`,
  object: (agent, ghost, object) => `${agent} ${ghost.op} ${object}`,
  unnamedObject: "an object",
};

/**
 * Makes the tilesets: gids 1-100 of 16 pixels.
 *
 * @returns the tilesets
 */
function tilesets(): AtlasTileset<VariantImage>[] {
  return [{ firstGid: 1, tileWidth: 16, tileHeight: 16, columns: 10, tileCount: 100, margin: 0, spacing: 0, image: { base: SHEET }, offsetX: 0, offsetY: 0, tiles: new Map() }];
}

/**
 * Makes a tile layer.
 *
 * @param id - the id
 * @param cells - its cells
 * @param fields - fields to change
 * @returns the layer
 */
function tileLayer(id: string, cells: MemoryCells, fields: Partial<TileRenderLayer> = {}): TileRenderLayer {
  return { kind: "tiles", id, visible: true, opacity: 1, tint: null, offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1, cells, ...fields };
}

/**
 * Makes a map of 16 pixel cells.
 *
 * @param layers - the layers
 * @param size - the cells per side
 * @returns the map
 */
function map(layers: RenderLayer[], size = 64): RenderMap {
  return { width: size, height: size, tileWidth: 16, tileHeight: 16, parallaxOriginX: 0, parallaxOriginY: 0, backgroundColor: null, layers };
}

/**
 * Makes a renderer that bakes on the main thread with fake surfaces.
 *
 * @param renderMap - the map
 * @returns the renderer and its surfaces
 */
function setup(renderMap: RenderMap): { readonly renderer: MapRenderer; readonly surfaces: ReturnType<typeof fakeSurfaces> } {
  const surfaces = fakeSurfaces();
  const renderer = new MapRenderer({ map: renderMap, tilesets: tilesets(), surfaces, baking: "main", now: fakeClock().now });
  return { renderer, surfaces };
}

/**
 * Renders a frame into a fresh fake view.
 *
 * @param renderer - the renderer
 * @param camera - the camera
 * @param size - the view's size
 * @param pending - whether pending overlays are drawn
 * @returns the view's fake context
 */
function frame(renderer: MapRenderer, camera = HOME, size = VIEW, pending = true): FakeContext {
  const { fake, context } = fakeContext("view", size.width, size.height);
  renderer.render(context, camera, size, { pending });
  return fake;
}

/**
 * Returns the tile draws of a context: the sheet drawn into it.
 *
 * @param context - the context
 * @returns the calls
 */
function sheetDraws(context: FakeContext): Call[] {
  return context.callsOf("drawImage").filter((call) => (call.args[0] as { name?: string }).name === "sheet");
}

/**
 * Returns the ghosts of one layer.
 *
 * @param suggestions - the suggestions
 * @param layerId - the layer
 * @returns its ghosts
 */
function ghostsOn(suggestions: readonly Suggestion[], layerId = "ground"): LayerGhosts {
  const ghosts = mapGhostsOf(suggestions, DOCUMENT).layers.get(layerId);
  assert.ok(ghosts !== undefined, `no ghosts on ${layerId}`);
  return ghosts;
}

/**
 * Returns a tile layer's details for the overlay.
 *
 * @param id - the layer
 * @returns the details
 */
function tilesInfo(id = "ground"): GhostLayerInfo {
  return { id, name: id, kind: "tiles", subdivision: 1, legend: [] };
}

/**
 * Makes an open cell suggestion of one chunk.
 *
 * @param chunkX - the chunk's column
 * @param chunkY - the chunk's row
 * @param list - the cells, chunk-local, `[x, y, gid]`
 * @param id - the suggestion's id
 * @param callId - the tool call
 * @returns the suggestion
 */
function cells(chunkX: number, chunkY: number, list: readonly (readonly [number, number, number])[], id: string, callId = "call-1"): Suggestion {
  return cellsSuggestionFixture({ chunkX, chunkY }, list.map(([x, y, value]) => ({ x, y, base: 0, value })), { id, callId });
}

describe("ghosts of a map's suggestions", () => {
  test("group the chunks of one tool call on one layer, open apart from outdated, in the layer's coordinates", () => {
    const ghosts = mapGhostsOf(
      [cells(0, 0, [[31, 0, 5]], "s1"), cells(1, 0, [[0, 0, 5]], "s2"), staleFixture(cells(1, 1, [[2, 3, 7]], "s3")), cells(0, 0, [[4, 4, 9]], "s4", "call-2")],
      DOCUMENT,
    );
    const ground = ghosts.layers.get("ground");
    assert.ok(ground !== undefined);
    assert.equal(ghosts.count, 4);
    assert.equal(ghosts.outdated, 1);
    assert.deepEqual(
      ground.cells.map((group) => ({ call: group.callId, status: group.status, ids: group.suggestionIds, cells: group.cells })),
      [
        { call: "call-1", status: "OPEN", ids: ["s1", "s2"], cells: [{ x: 31, y: 0, value: 5 }, { x: 32, y: 0, value: 5 }] },
        { call: "call-1", status: "STALE", ids: ["s3"], cells: [{ x: 34, y: 35, value: 7 }] },
        { call: "call-2", status: "OPEN", ids: ["s4"], cells: [{ x: 4, y: 4, value: 9 }] },
      ],
    );
  });

  test("leave out decided ones, other documents, kinds without a ghost and suggestions that cannot be read", () => {
    const good = cells(0, 0, [[1, 1, 5]], "good") as Extract<Suggestion, { kind: "CELLS" }>;
    const broken: Suggestion[] = [
      { ...good, id: "accepted", status: "ACCEPTED" },
      { ...good, id: "rejected", status: "REJECTED" },
      { ...good, id: "elsewhere", documentId: "00000000-0000-4000-8000-00000000d002" },
      { ...good, id: "short", proposed: [1, 1] },
      { ...good, id: "mismatch", base: [2, 1, 0] },
      { ...good, id: "outside", base: [32, 1, 0], proposed: [32, 1, 5] },
      { ...good, id: "negative", proposed: [1, 1, -1] },
      { ...good, id: "too-large", proposed: [1, 1, 2 ** 32] },
      { ...good, id: "twice", base: [1, 1, 0, 1, 1, 0], proposed: [1, 1, 5, 1, 1, 6] },
      pathSuggestionFixture("/name", "a", "b", { id: "path" }),
      { ...(objectSuggestionFixture({ id: "o1" }, "objects.move", { x: 1, y: 2 }, { x: 0, y: 0 }) as Extract<Suggestion, { kind: "OBJECT" }>), id: "bad-move", proposed: { kind: "objects.move", data: { x: "far" } } },
    ];
    const ghosts = mapGhostsOf([...broken, good], DOCUMENT);
    assert.equal(ghosts.count, 1);
    assert.deepEqual(ghosts.layers.get("ground")?.cells.map((group) => group.suggestionIds), [["good"]]);
  });

  test("change their signature exactly when a suggestion comes, goes or turns outdated", () => {
    const one = cells(0, 0, [[1, 1, 5]], "s1");
    const before = ghostsOn([one]).signature;
    assert.equal(ghostsOn([{ ...one }]).signature, before);
    assert.notEqual(ghostsOn([staleFixture(one)]).signature, before);
    assert.notEqual(ghostsOn([one, cells(0, 0, [[2, 1, 5]], "s2")]).signature, before);
    assert.equal(mapGhostsOf([{ ...one, status: "ACCEPTED" }], DOCUMENT).layers.size, 0);
  });
});

describe("the outline of cells", () => {
  const orthogonal = new MapGeometry({ width: 64, height: 64, tileWidth: 16, tileHeight: 16 });
  const grid = {
    corners: (x: number, y: number) => {
      const rect = orthogonal.cellRect(x, y);
      return [
        { x: rect.x, y: rect.y },
        { x: rect.x + rect.width, y: rect.y },
        { x: rect.x + rect.width, y: rect.y + rect.height },
        { x: rect.x, y: rect.y + rect.height },
      ];
    },
    cellAt: (point: { readonly x: number; readonly y: number }) => orthogonal.cellAt(point),
  };

  test("goes around a block once, its straight sides as single segments", () => {
    const loops = outlineOf(grid, [
      { x: 0, y: 0 },
      { x: 1, y: 0 },
      { x: 0, y: 1 },
      { x: 1, y: 1 },
    ]);
    assert.equal(loops.length, 1);
    const corners = (loops[0] ?? []).map((point) => `${point.x},${point.y}`).sort();
    assert.deepEqual(corners, ["0,0", "0,32", "32,0", "32,32"]);
  });

  test("finds the same outline by coordinates on square cells as by looking up the world", () => {
    const area = [];
    for (let y = 0; y < 6; y++) {
      for (let x = 0; x < 6; x++) {
        if ((x * 7 + y * 3) % 5 !== 0) {
          area.push({ x, y });
        }
      }
    }
    const corners = (loops: { readonly x: number; readonly y: number }[][]): string[] => loops.flat().map((point) => `${point.x},${point.y}`).sort();
    assert.deepEqual(corners(outlineOf({ ...grid, square: true }, area)), corners(outlineOf(grid, area)));
  });

  test("gives a ring two loops and separate areas one each", () => {
    const ring = [];
    for (let y = 0; y < 3; y++) {
      for (let x = 0; x < 3; x++) {
        if (x !== 1 || y !== 1) {
          ring.push({ x, y });
        }
      }
    }
    assert.equal(outlineOf(grid, ring).length, 2);
    assert.equal(outlineOf(grid, [{ x: 0, y: 0 }, { x: 5, y: 5 }]).length, 2);
  });

  test("follows diamonds on an isometric map", () => {
    const isometric = new MapGeometry({ width: 16, height: 16, tileWidth: 32, tileHeight: 16, orientation: "isometric" });
    const iso = { corners: (x: number, y: number) => isometric.cellPolygon(x, y), cellAt: (point: { readonly x: number; readonly y: number }) => isometric.cellAt(point) };
    const single = outlineOf(iso, [{ x: 3, y: 3 }]);
    assert.equal(single.length, 1);
    assert.deepEqual(single[0], isometric.cellPolygon(3, 3));
    const pair = outlineOf(iso, [{ x: 3, y: 3 }, { x: 4, y: 3 }]);
    assert.equal(pair.length, 1);
    assert.equal(pair[0]?.length, 4, "two diamonds side by side make one larger diamond-shaped outline of four corners");
  });
});

describe("the ghost layer on the renderer", () => {
  test("draws proposed tiles see-through where the layer would, with one outline and the agent's badge", () => {
    const ground = new MemoryCells();
    const { renderer } = setup(map([tileLayer("ground", ground)]));
    const ghosts = ghostsOn([cells(0, 0, [[1, 1, 5], [2, 1, 5], [1, 2, 6]], "s1")]);
    renderer.addOverlay(ghostOverlay({ geometry: new MapGeometry(map([])), layer: tilesInfo(), ghosts, words: WORDS, reach: 0 }));
    const view = frame(renderer);
    const tiles = sheetDraws(view);
    assert.equal(tiles.length, 3);
    for (const tile of tiles) {
      assert.equal(tile.alpha, OPEN_TILE_OPACITY);
    }
    // Destination of the cell (1, 1): 16 pixels in, 16 by 16.
    assert.deepEqual(tiles.map((call) => call.args.slice(5, 9)), [[16, 16, 16, 16], [32, 16, 16, 16], [16, 32, 16, 16]]);
    // One loop, as a halo and a line, solid.
    assert.equal(view.callsOf("stroke").length, 2);
    assert.ok(view.callsOf("setLineDash").every((call) => (call.args[0] as number[]).length === 0));
    assert.ok(view.callsOf("fillText").some((call) => call.args[0] === "Suggested by Aiko (via Claude)"));
    assert.deepEqual(new Set(renderer.describeAt({ x: 20, y: 20 }, HOME, VIEW).map((hit) => hit.description)), new Set(["Suggestion by Aiko (via Claude): 3 cells"]));
    assert.deepEqual(renderer.describeAt({ x: 100, y: 100 }, HOME, VIEW), []);
  });

  test("draws an outdated suggestion fainter and dashed, under its own badge", () => {
    const { renderer } = setup(map([tileLayer("ground", new MemoryCells())]));
    const ghosts = ghostsOn([staleFixture(cells(0, 0, [[1, 1, 5]], "s1"))]);
    renderer.addOverlay(ghostOverlay({ geometry: new MapGeometry(map([])), layer: tilesInfo(), ghosts, words: WORDS, reach: 0 }));
    const view = frame(renderer);
    assert.deepEqual(sheetDraws(view).map((call) => call.alpha), [STALE_TILE_OPACITY]);
    assert.ok(view.callsOf("setLineDash").some((call) => (call.args[0] as number[]).length > 0));
    assert.ok(view.callsOf("fillText").some((call) => call.args[0] === "Outdated: Aiko (via Claude)"));
  });

  test("never paints into the layer: its cells stay, and once the ghost is gone no image of the map holds it", () => {
    const ground = new MemoryCells();
    ground.put(0, 0, 2);
    const { renderer, surfaces } = setup(map([tileLayer("ground", ground)]));
    let changed = 0;
    ground.subscribeChunks(() => changed++);
    // Many cells, so the ghost is baked into images of its own, as a large proposal is.
    const many: [number, number, number][] = [];
    for (let y = 0; y < 10; y++) {
      for (let x = 0; x < 10; x++) {
        many.push([x, y, 7]);
      }
    }
    const remove = renderer.addOverlay(ghostOverlay({ geometry: new MapGeometry(map([])), layer: tilesInfo(), ghosts: ghostsOn([cells(0, 0, many, "s1")]), words: WORDS, reach: 0 }));
    frame(renderer);
    const withGhost = frame(renderer);
    assert.equal(changed, 0);
    assert.equal(ground.chunk(0, 0)?.[0], 2);
    assert.equal(ground.chunk(0, 0)?.[1], 0);
    // While it shows, every image holding the proposed tile is the ghost's own, drawn see-through.
    const images = (view: FakeContext): FakeContext[] =>
      view.callsOf("drawImage").map((call) => surfaces.made.find((surface) => surface.canvas === call.args[0])).filter((surface): surface is FakeContext => surface !== undefined);
    const holdsGhost = (surface: FakeContext): boolean => sheetDraws(surface).some((call) => call.alpha < 1);
    assert.ok(images(withGhost).some(holdsGhost));
    const mapImages = images(withGhost).filter((surface) => !holdsGhost(surface));
    assert.ok(mapImages.length > 0);
    for (const surface of mapImages) {
      assert.ok(sheetDraws(surface).every((call) => call.alpha === 1), `${surface.canvas.name} holds a ghost tile`);
    }
    remove();
    const after = frame(renderer);
    assert.ok(!images(after).some(holdsGhost));
    assert.equal(sheetDraws(after).filter((call) => call.alpha < 1).length, 0);
  });

  test("moves with its layer's offset, hides with its layer and stays out of the overview", () => {
    const ground = new MemoryCells();
    const shifted = map([tileLayer("ground", ground, { offsetX: 8, offsetY: 4 })]);
    const { renderer } = setup(shifted);
    renderer.addOverlay(ghostOverlay({ geometry: new MapGeometry(shifted), layer: tilesInfo(), ghosts: ghostsOn([cells(0, 0, [[1, 1, 5]], "s1")]), words: WORDS, reach: 0 }));
    assert.deepEqual(sheetDraws(frame(renderer)).map((call) => call.args.slice(5, 9)), [[16, 16, 16, 16]]);
    // Drawn in world pixels under a transform moved by the layer's offset.
    const shown = sheetDraws(frame(renderer))[0];
    assert.equal(shown?.transform[4], 8);
    assert.equal(shown?.transform[5], 4);
    assert.equal(sheetDraws(frame(renderer, HOME, VIEW, false)).length, 0, "the overview shows the map as it is");
    renderer.setMap(map([tileLayer("ground", ground, { offsetX: 8, offsetY: 4, visible: false })]));
    assert.equal(sheetDraws(frame(renderer)).length, 0, "a hidden layer hides its ghosts");
    assert.deepEqual(renderer.describeAt({ x: 28, y: 22 }, HOME, VIEW), []);
  });

  test("draws proposed objects where they would stand: added, moved with a line from where it is, removed crossed out", () => {
    const stored = { x: 100, y: 100, width: 32, height: 16, name: "Well" };
    const current = new Map<string, MapObjectInfo>([["o1", mapObjectOf("o1", stored)]]);
    const layer: ObjectRenderLayer = {
      kind: "objects",
      id: "spawns",
      visible: true,
      opacity: 1,
      tint: null,
      offsetX: 0,
      offsetY: 0,
      parallaxX: 1,
      parallaxY: 1,
      color: null,
      drawOrder: "topdown",
      objects: current,
    } as unknown as ObjectRenderLayer;
    const renderMap = map([layer]);
    const { renderer } = setup(renderMap);
    const suggestions = [
      objectSuggestionFixture({ layer: "spawns", id: "o2" }, "objects.create", { object: { x: 10, y: 10, width: 16, height: 16, name: "Chest" } }, null, { id: "a" }),
      objectSuggestionFixture({ layer: "spawns", id: "o1" }, "objects.move", { x: 200, y: 100 }, { x: 100, y: 100 }, { id: "b" }),
      objectSuggestionFixture({ layer: "spawns", id: "o1" }, "objects.delete", {}, { ...stored }, { id: "c" }),
      // Not loaded: nothing to draw, and nothing breaks.
      objectSuggestionFixture({ layer: "spawns", id: "gone" }, "objects.update", { changes: { name: "X" } }, { name: null }, { id: "d" }),
    ];
    renderer.addOverlay(
      ghostOverlay({
        geometry: new MapGeometry(renderMap),
        layer: { id: "spawns", name: "Spawns", kind: "objects", subdivision: 1, legend: [] },
        ghosts: ghostsOn(suggestions, "spawns"),
        words: WORDS,
        reach: 0,
        objects: { objects: () => current, subscribe: () => () => undefined },
      }),
    );
    frame(renderer);
    const said = (x: number, y: number): string[] => renderer.describeAt({ x, y }, HOME, VIEW).map((hit) => hit.description);
    assert.ok(said(18, 18).includes("Aiko (via Claude) objects.create Chest"));
    assert.ok(said(216, 108).includes("Aiko (via Claude) objects.move Well"));
    assert.ok(said(116, 108).includes("Aiko (via Claude) objects.delete Well"));
  });

  test("costs nothing per frame on a large map once drawn: no chunk recorded or image made again while the view rests", () => {
    const ground = new MemoryCells();
    const size = 1024;
    for (let y = 0; y < size; y += 7) {
      for (let x = 0; x < size; x += 5) {
        ground.put(x, y, 3);
      }
    }
    const big = map([tileLayer("ground", ground)], size);
    const { renderer, surfaces } = setup(big);
    // One tool call painting 16 by 16 chunks full: 262,144 proposed cells.
    const suggestions: Suggestion[] = [];
    for (let cy = 0; cy < 16; cy++) {
      for (let cx = 0; cx < 16; cx++) {
        const list: [number, number, number][] = [];
        for (let y = 0; y < 32; y++) {
          for (let x = 0; x < 32; x++) {
            list.push([x, y, 1 + ((x + y) % 9)]);
          }
        }
        suggestions.push(cells(cx, cy, list, `s${cx},${cy}`));
      }
    }
    let recorded = 0;
    const overlay = ghostOverlay({ geometry: new MapGeometry(big), layer: tilesInfo(), ghosts: ghostsOn(suggestions), words: WORDS, reach: 0 });
    const drawChunk = overlay.drawChunk;
    assert.ok(drawChunk !== undefined);
    renderer.addOverlay({ ...overlay, drawChunk: (painter, chunk) => {
      recorded++;
      drawChunk(painter, chunk);
    } });
    const camera = { x: 2048, y: 2048, zoom: 1 };
    const wide = { width: 1280, height: 800, pixelRatio: 1 };
    // Until everything in view is baked.
    for (let i = 0; i < 40; i++) {
      frame(renderer, camera, wide);
    }
    const recordedBefore = recorded;
    const madeBefore = surfaces.made.length;
    const steady = frame(renderer, camera, wide);
    assert.equal(recorded, recordedBefore, "a resting frame records no chunk again");
    assert.equal(surfaces.made.length, madeBefore, "a resting frame makes no image");
    // The ghosts reach the view as one image per visible image tile, not as single tiles.
    assert.equal(sheetDraws(steady).length, 0);
    const visibleTiles = Math.ceil(1280 / 512 + 1) * Math.ceil(800 / 512 + 1);
    assert.ok(steady.callsOf("drawImage").length <= visibleTiles * 2, `${steady.callsOf("drawImage").length} images drawn`);
    // Panning records only the image tiles that came into view.
    frame(renderer, { x: 2048 + 512, y: 2048, zoom: 1 }, wide);
    assert.ok(recorded - recordedBefore <= Math.ceil(800 / 512 + 1), `${recorded - recordedBefore} tiles recorded after a pan by one tile`);
  });
});
