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
 * Tests of where figures stand between the layers: who says so, the levels, the order within a level, and the whole
 * device pixels they are drawn on.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { seeded } from "../../chaos.test-support.ts";
import { MemoryCells } from "../fake.test-support.ts";
import { deviceOrigin, deviceRect, snapCamera } from "../geometry.ts";
import type { ObjectRenderLayer, RenderLayer, TileRenderLayer } from "../layers/layers.ts";
import type { VariantSelection } from "../layers/tiles.ts";
import { ABOVE_ALL, byLevel, findDepth, NO_HINT, onDevice } from "./place.ts";
import type { DepthHint } from "./place.ts";

const COMMON = { visible: true, opacity: 1, tint: null, offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1 };

/**
 * Makes a tile layer.
 *
 * @param id - the id
 * @param fields - fields to change
 * @returns the layer
 */
function tiles(id: string, fields: Partial<TileRenderLayer> = {}): RenderLayer {
  return { ...COMMON, kind: "tiles", id, cells: new MemoryCells(), ...fields };
}

/**
 * Makes an object layer.
 *
 * @param id - the id
 * @param fields - fields to change
 * @returns the layer
 */
function objects(id: string, fields: Partial<ObjectRenderLayer> = {}): RenderLayer {
  return { ...COMMON, kind: "objects", id, color: null, objects: new Map(), drawOrder: "topdown", ...fields };
}

const NONE: VariantSelection = new Map();

/**
 * Finds the place without variants.
 *
 * @param layers - the layers
 * @param hint - what is known of them
 * @param variants - the selected variants
 * @returns the place as text, such as `role ysort,lamps after lamps`
 */
function place(layers: readonly RenderLayer[], hint: Partial<DepthHint> = {}, variants: VariantSelection = NONE): string {
  const found = findDepth(layers, variants, NONE, { ...NO_HINT, ...hint });
  return `${found.from} ${found.sorted.join(",")} after ${found.after ?? "all"}`;
}

describe("the place of figures", () => {
  const village = [tiles("ground"), objects("ysort"), objects("lamps"), tiles("roofs"), objects("marks")];

  test("is what the caller says, then what the roles say, then a guess", () => {
    assert.equal(place(village, { caller: ["lamps"], roles: ["ysort"] }), "caller lamps after lamps");
    assert.equal(place(village, { roles: ["ysort"] }), "role ysort after ysort");
    assert.equal(place(village), "guess ysort after ysort");
  });

  test("passes over layers the map does not have", () => {
    assert.equal(place(village, { caller: ["gone"], roles: ["lamps"] }), "role lamps after lamps");
    assert.equal(place(village, { caller: ["gone"], roles: ["gone"] }), "guess ysort after ysort");
  });

  test("is above the highest of several layers, in the map's order", () => {
    assert.equal(place(village, { roles: ["lamps", "ysort"] }), "role ysort,lamps after lamps");
  });

  test("is above every layer when nothing is known and nothing can be guessed", () => {
    assert.deepEqual(findDepth([], NONE, NONE, NO_HINT), ABOVE_ALL);
    assert.equal(place([tiles("ground"), tiles("roofs")]), "none  after all");
    assert.equal(place([tiles("ground"), objects("marks")]), "none  after all");
    assert.equal(place([objects("marks"), tiles("roofs")]), "none  after all");
  });

  test("is guessed only from what shows, sorts and is not blended", () => {
    assert.equal(place([tiles("ground"), objects("a", { drawOrder: "index" }), objects("b", { blendMode: "add" }), objects("c", { visible: false }), objects("d"), tiles("roofs")]), "guess d after d");
    assert.equal(place([tiles("ground"), objects("a"), tiles("roofs", { visible: false })]), "none  after all");
  });

  test("does not change when a named layer is switched off", () => {
    const night = village.map((layer) => (layer.id === "lamps" ? { ...layer, visible: false } : layer));
    assert.equal(place(night, { roles: ["ysort", "lamps"] }), "role ysort,lamps after lamps");
  });

  test("does not take a layer of a variant that is not selected", () => {
    const seasons = [tiles("ground"), objects("ysort"), tiles("roofs"), objects("winter", { variant: { dimension: "season", value: "winter" } })];
    assert.equal(place(seasons, { roles: ["ysort", "winter"] }), "role ysort after ysort");
    assert.equal(place(seasons, { roles: ["ysort", "winter"] }, new Map([["season", "winter"]])), "role ysort,winter after winter");
  });

  test("may be above a layer of the caller that cannot sort, which is then not among the sorted", () => {
    assert.equal(place(village, { caller: ["roofs"] }), "caller  after roofs");
    assert.equal(place([tiles("a"), objects("b", { drawOrder: "index" }), tiles("c")], { roles: ["b"] }), "role  after b");
    // A role of a tile layer says nothing: only object layers sort.
    assert.equal(place(village, { roles: ["roofs"] }), "guess ysort after ysort");
  });
});

describe("the levels", () => {
  const layers = [tiles("ground"), tiles("bridge")];
  const at = (id: string, y: number, layer?: string): { id: string; foot: { x: number; y: number }; layer?: string } => ({ id, foot: { x: 0, y }, ...(layer === undefined ? {} : { layer }) });

  test("take a figure's layer, and the place for one that names none or one that is gone", () => {
    const levels = byLevel([at("a", 1), at("b", 2, "ground"), at("c", 3, "gone")], layers, { from: "role", sorted: [], after: "bridge" });
    assert.deepEqual([...levels].map(([level, figures]) => [level, figures.map((figure) => figure.id)]), [["bridge", ["a", "c"]], ["ground", ["b"]]]);
    assert.deepEqual([...byLevel([at("a", 1)], layers, ABOVE_ALL).keys()], [null]);
  });

  test("hold their figures from far to near, equal ones as listed, for every list (seeded)", () => {
    const seeds = process.env["PARISON_SEEDS"] === "all" ? 200 : 20;
    for (let seed = 1; seed <= seeds; seed++) {
      const random = seeded(seed);
      const figures = Array.from({ length: Math.floor(random() * 30) }, (_, index) => at(String(index), Math.floor(random() * 6) / 2, [undefined, "ground", "bridge", "gone"][Math.floor(random() * 4)]));
      const before = [...figures];
      const levels = byLevel(figures, layers, ABOVE_ALL);
      assert.deepEqual(figures, before, "the given list stays as it is");
      for (const level of ["ground", "bridge", null]) {
        // The slow reference: the furthest figure not taken yet, the first of equal ones.
        const left = figures.filter((figure) => (level === null ? figure.layer !== "ground" && figure.layer !== "bridge" : figure.layer === level));
        const expected: string[] = [];
        while (left.length > 0) {
          const next = left.reduce((best, figure) => (figure.foot.y < best.foot.y ? figure : best));
          expected.push(next.id);
          left.splice(left.indexOf(next), 1);
        }
        assert.deepEqual((levels.get(level) ?? []).map((figure) => figure.id), expected, `seed ${seed}`);
      }
    }
  });
});

describe("the camera a frame is drawn with", () => {
  test("lies on whole device pixels, less than one from the given camera", () => {
    for (const [camera, ratio] of [[{ x: 10.37, y: -3.21, zoom: 2 }, 1], [{ x: -0.4, y: 1000.123, zoom: 0.37 }, 1.25], [{ x: 5, y: 7, zoom: 1 }, 1]] as const) {
      const snapped = snapCamera(camera, ratio);
      const scale = camera.zoom * ratio;
      const off = snapped.x * scale - Math.round(snapped.x * scale);
      assert.ok(Math.abs(off) < 1e-6);
      assert.ok(Math.abs(snapped.x - camera.x) * scale <= 0.5 + 1e-9 && Math.abs(snapped.y - camera.y) * scale <= 0.5 + 1e-9);
      assert.deepEqual(deviceOrigin(snapped, ratio), deviceOrigin(camera, ratio));
    }
  });

  test("is the given one when that lies on whole pixels", () => {
    const camera = { x: 5, y: 7.5, zoom: 2 };
    assert.equal(snapCamera(camera, 1), camera);
  });

  test("keeps a standing figure still against the ground in a slow pan (seeded)", () => {
    const seeds = process.env["PARISON_SEEDS"] === "all" ? 200 : 20;
    for (let seed = 1; seed <= seeds; seed++) {
      const random = seeded(seed);
      const whole = seed % 2 === 0;
      const zoom = whole ? 1 + Math.floor(random() * 4) : 0.3 + random() * 3;
      const image = { x: Math.floor(random() * 4) * 512, y: 0, width: 512, height: 512 };
      const rect = { x: random() * 2000, y: random() * 500, width: 16, height: 32 };
      const gaps = new Set<number>();
      const sizes = new Set<number>();
      let x = random() * 1000 - 500;
      for (let step = 0; step < 60; step++) {
        x += random() * 0.4;
        const exact = { x, y: 0, zoom };
        const camera = snapCamera(exact, 1);
        const drawn = onDevice({ kind: "image", source: null, frame: null, rect, style: { description: "Mira" } }, zoom, deviceOrigin(camera, 1));
        assert.ok(drawn !== null);
        gaps.add(drawn.bounds.x - deviceRect(image, camera, 1, { x: 0, y: 0 }).x);
        sizes.add(drawn.bounds.width);
      }
      assert.equal(sizes.size, 1, `seed ${seed}: the size changed`);
      const spread = Math.max(...gaps) - Math.min(...gaps);
      assert.ok(spread <= (whole ? 0 : 1), `seed ${seed}: moved ${spread} pixels against the ground at zoom ${zoom}`);
    }
  });
});
