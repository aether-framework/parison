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
 * Tests of figures in the renderer: that they are drawn between the layers, cost no baking as they move, stay still
 * against the ground, and that a fault of one or of their source leaves the rest of the map as it was.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { seeded } from "../../chaos.test-support.ts";
import { destination, fakeClock, fakeContext, fakeImage, fakeSurfaces, MemoryCells } from "../fake.test-support.ts";
import type { FakeContext } from "../fake.test-support.ts";
import type { Camera } from "../geometry.ts";
import type { RenderLayer } from "../layers/layers.ts";
import { MapRenderer } from "../renderer.ts";
import type { FrameStats, MapRendererOptions, RenderProblem } from "../renderer.ts";
import type { StageFigure } from "./figure.ts";
import type { DepthHint } from "./place.ts";

const VIEW = { width: 512, height: 512, pixelRatio: 1 };
const HOME: Camera = { x: 0, y: 0, zoom: 1 };
const HINT: DepthHint = { caller: [], roles: ["ysort"] };
const PICTURE = fakeImage("figure", 16, 32);

/** What a test works with. */
interface Setup {
  /** The renderer. */
  readonly renderer: MapRenderer;
  /** The surfaces it made. */
  readonly surfaces: ReturnType<typeof fakeSurfaces>;
  /** What it reported. */
  readonly problems: RenderProblem[];
  /** Draws a frame. */
  readonly frame: (camera?: Camera) => { readonly stats: FrameStats; readonly fake: FakeContext };
}

/**
 * Makes a renderer of the ground, an object layer and roofs, every one with something in view.
 *
 * @param options - options to change
 * @returns what the test works with
 */
function setup(options: Partial<MapRendererOptions> = {}): Setup {
  const common = { visible: true, opacity: 1, tint: null, offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1 };
  const tiles = (id: string): RenderLayer => {
    const cells = new MemoryCells();
    cells.put(2, 2, 3);
    return { ...common, kind: "tiles", id, cells };
  };
  const surfaces = fakeSurfaces();
  const problems: RenderProblem[] = [];
  const renderer = new MapRenderer({
    map: {
      width: 64, height: 64, tileWidth: 16, tileHeight: 16, parallaxOriginX: 0, parallaxOriginY: 0, backgroundColor: null,
      layers: [tiles("ground"), { ...common, kind: "objects", id: "ysort", color: null, objects: new Map(), drawOrder: "topdown" }, tiles("roofs"), tiles("sky")],
    },
    tilesets: [{ firstGid: 1, tileWidth: 16, tileHeight: 16, columns: 10, tileCount: 100, margin: 0, spacing: 0, image: { base: fakeImage("sheet", 160, 160) }, offsetX: 0, offsetY: 0, tiles: new Map() }],
    surfaces,
    baking: "main",
    now: fakeClock().now,
    onError: (problem) => problems.push(problem),
    ...options,
  });
  return {
    renderer,
    surfaces,
    problems,
    frame: (camera = HOME) => {
      const { fake, context } = fakeContext("view", VIEW.width, VIEW.height);
      return { stats: renderer.render(context, camera, VIEW), fake };
    },
  };
}

/**
 * Makes a figure.
 *
 * @param id - the id, which is its name too
 * @param x - its foot across
 * @param y - its foot down
 * @param fields - fields to change
 * @returns the figure
 */
function figure(id: string, x: number, y: number, fields: Partial<StageFigure> = {}): StageFigure {
  return { id, name: id, foot: { x, y }, image: PICTURE, ...fields };
}

/**
 * Names the images a frame drew, in order.
 *
 * @param fake - the context
 * @returns `figure@x,y` for a figure's picture and `map` for a cached image
 */
function drawn(fake: FakeContext): string[] {
  return fake.calls
    .filter((call) => call.op === "drawImage")
    .map((call) => {
      const at = destination(call);
      return call.args[0] === PICTURE ? `figure@${at.x},${at.y}` : "map";
    });
}

/**
 * Draws frames until every cached image is there.
 *
 * @param made - the setup
 * @returns the last frame
 */
function settled(made: Setup): ReturnType<Setup["frame"]> {
  for (let count = 0; count < 20; count++) {
    const last = made.frame();
    if (last.stats.missing === 0 && last.stats.pendingBakes === 0) {
      return last;
    }
  }
  throw new Error("the cached images are not complete after 20 frames");
}

describe("figures in the renderer", () => {
  test("are drawn above the ground and below the roofs, the nearer one in front", () => {
    const made = setup();
    made.renderer.setFigures(() => [figure("near", 100, 90), figure("far", 100, 80)], HINT);
    assert.deepEqual(drawn(settled(made).fake), ["map", "figure@92,48", "figure@92,58", "map"]);
    assert.deepEqual(made.renderer.depth, { from: "role", sorted: ["ysort"], after: "ysort" });
    assert.deepEqual(made.problems, []);
  });

  test("stand directly above the layer they name, and by default when the map has no such layer", () => {
    const made = setup();
    made.renderer.setFigures(() => [figure("a", 100, 80, { layer: "roofs" }), figure("b", 100, 90, { layer: "gone" })], HINT);
    assert.deepEqual(drawn(settled(made).fake), ["map", "figure@92,58", "map", "figure@92,48", "map"]);
    made.frame();
    assert.equal(made.problems.length, 1);
    assert.deepEqual([made.problems[0]?.kind, made.problems[0]?.key], ["figures", "b"]);
  });

  test("leave the map as it was once they are gone", () => {
    const made = setup();
    const before = drawn(settled(made).fake);
    made.renderer.setFigures(() => [figure("a", 100, 80, { layer: "roofs" })], HINT);
    settled(made);
    made.renderer.setFigures(null);
    const after = settled(made);
    assert.deepEqual(drawn(after.fake), before);
    assert.equal(after.stats.figures, 0);
    assert.equal(made.renderer.depth.from, "none");
    assert.deepEqual(made.renderer.describeAt({ x: 100, y: 70 }, HOME, VIEW), []);
  });

  test("bake nothing however they move and appear, and cost at most a draw each (seeded)", () => {
    const seeds = process.env["PARISON_SEEDS"] === "all" ? 200 : 20;
    for (let seed = 1; seed <= seeds; seed++) {
      const random = seeded(seed);
      const made = setup();
      let figures = [figure("first", 10, 40), figure("second", 20, 40, { layer: "roofs" })];
      made.renderer.setFigures(() => figures, HINT);
      settled(made);
      const surfaces = made.surfaces.made.length;
      for (let step = 0; step < 25; step++) {
        figures = Array.from({ length: Math.floor(random() * 8) }, (_, index) => figure(String(index), random() * 900 - 200, random() * 900 - 200, random() < 0.3 ? { layer: "roofs" } : {}));
        const { stats, fake } = made.frame();
        const images = drawn(fake);
        assert.equal(stats.missing + stats.pendingBakes, 0, `seed ${seed}, step ${step}`);
        assert.equal(images.filter((name) => name !== "map").length, stats.figures);
        assert.ok(stats.figures <= figures.length);
        assert.ok(images.length - stats.figures <= 3, `seed ${seed}: the map took ${images.length - stats.figures} draws`);
        // The slow reference: a figure is drawn exactly when its picture meets the view.
        const inView = figures.filter(({ foot }) => Math.round(foot.x - 8) < 512 && Math.round(foot.x - 8) + 16 > 0 && Math.round(foot.y - 32) < 512 && Math.round(foot.y - 32) + 32 > 0);
        assert.equal(stats.figures, inView.length, `seed ${seed}, step ${step}`);
      }
      assert.equal(made.surfaces.made.length, surfaces);
      assert.deepEqual(made.problems, []);
    }
  });

  test("do not tremble against the ground in a slow pan", () => {
    const made = setup();
    made.renderer.setFigures(() => [figure("a", 100.3, 80.7)], HINT);
    settled(made);
    const gaps = new Set<number>();
    for (let step = 0; step < 40; step++) {
      const images = made.frame({ x: step * 0.13, y: 0, zoom: 2 }).fake.calls.filter((call) => call.op === "drawImage");
      const ground = images.find((call) => call.args[0] !== PICTURE);
      const actor = images.find((call) => call.args[0] === PICTURE);
      assert.ok(actor !== undefined);
      if (ground !== undefined) {
        gaps.add(destination(actor).x - destination(ground).x);
      }
    }
    assert.equal(gaps.size, 1);
  });

  test("are left out and told once when they are malformed, and the others are drawn", () => {
    const made = setup();
    made.renderer.setFigures(() => [figure("nowhere", Number.NaN, 10), figure("b", 100, 90), figure("", 50, 50), figure("a", 100, 80)], HINT);
    assert.deepEqual(drawn(settled(made).fake).filter((name) => name !== "map"), ["figure@92,48", "figure@92,58"]);
    made.frame();
    assert.deepEqual(made.problems.map((problem) => [problem.kind, problem.key]), [["figures", "nowhere"], ["figures", ""]]);
  });

  test("are switched off with a report when their source throws, until another is set", () => {
    const made = setup({ reducedMotion: true });
    let asked = 0;
    made.renderer.setFigures(() => {
      asked++;
      throw new Error("broken");
    }, HINT);
    assert.equal(settled(made).stats.figures, 0);
    assert.equal(asked, 1);
    assert.equal(made.renderer.needsFrame(), false);
    assert.deepEqual(made.problems.map((problem) => problem.kind), ["figures"]);
    made.renderer.setFigures(() => [figure("a", 100, 80)], HINT);
    assert.equal(settled(made).stats.figures, 1);
  });

  test("ask for frames while the view is live, and are told the view and the time", () => {
    const made = setup({ reducedMotion: true });
    settled(made);
    assert.equal(made.renderer.needsFrame(), false);
    const asked: unknown[] = [];
    made.renderer.setFigures((view, time) => {
      asked.push([view, time]);
      return [];
    }, HINT);
    made.frame({ x: 10, y: 20, zoom: 2 });
    assert.deepEqual(asked, [[{ x: 10, y: 20, width: 256, height: 256 }, 1000]]);
    settled(made);
    assert.equal(made.renderer.needsFrame(), true);
    made.renderer.setLive(false);
    assert.equal(made.renderer.needsFrame(), false);
  });

  test("show as a dot with their name while they have no picture, also without any overlay", () => {
    const made = setup();
    made.renderer.setFigures(() => [figure("Mira", 100, 80, { image: null })], HINT);
    const { fake, stats } = settled(made);
    assert.equal(stats.figures, 1);
    assert.ok(fake.calls.some((call) => call.op === "arc"));
    assert.ok(fake.calls.some((call) => call.op === "fillText" && call.args[0] === "Mira"));
  });

  test("are told under a point, the one in front first", () => {
    const made = setup();
    made.renderer.setFigures(() => [figure("near", 100, 90), figure("far", 100, 80)], HINT);
    settled(made);
    assert.deepEqual(made.renderer.describeAt({ x: 100, y: 70 }, HOME, VIEW).map((hit) => hit.description), ["near", "far"]);
    assert.deepEqual(made.renderer.describeAt({ x: 300, y: 300 }, HOME, VIEW), []);
  });
});
