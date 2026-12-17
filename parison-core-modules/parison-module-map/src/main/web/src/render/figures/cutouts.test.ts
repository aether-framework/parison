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
 * Tests of cut-outs beside their picture, which the depth tests hold against the reference: what is kept from frame to
 * frame, how much memory they take, and that they fit the cached images without a seam.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { seeded } from "../../chaos.test-support.ts";
import type { PaintImage } from "../paintTypes.ts";
import { picture } from "./pixels.test-support.ts";
import type { Color, PixelContext } from "./pixels.test-support.ts";
import { difference, figure, GROUND, lookedAt, objects, stage, theater, tiles, tree } from "./stages.test-support.ts";
import type { Shown } from "./stages.test-support.ts";

const SEEDS = process.env["PARISON_SEEDS"] === "all" ? 200 : 20;

/** The most memory cut-outs may take while every figure finds room: the sheet at its largest. */
const SHEET = 2048 * 1024 * 4;

/**
 * Makes a stage with a tree in front of a figure.
 *
 * @returns the stage
 */
function behindATree(): Shown {
  return lookedAt(stage([tiles("ground", GROUND), objects("trees", [tree("oak", 504, 516)])], [figure("far", 510, 508)]));
}

/**
 * Makes a picture of one color.
 *
 * @param color - the color
 * @returns the picture, as large as a figure's
 */
function plain(color: Color): PaintImage {
  return picture(24, 20, () => color);
}

describe("cut-outs", () => {
  test("are kept while figures stand still, also in a pan by whole pixels", () => {
    const shown = behindATree();
    const made = theater(shown);
    assert.equal(made.settled().stats.cutOuts, 0);
    for (let step = 1; step <= 10; step++) {
      const moved = { ...shown, camera: { ...shown.camera, x: shown.camera.x + step, y: shown.camera.y - step } };
      made.show(moved);
      const { pixels, stats } = made.frame();
      assert.equal(stats.cutOuts, 0, `step ${step}`);
      assert.equal(difference(pixels, moved)?.message, undefined);
    }
    const walked = { ...shown, stage: { ...shown.stage, figures: [figure("far", 511, 508)] } };
    made.show(walked);
    assert.equal(made.frame().stats.cutOuts, 1);
    assert.equal(made.frame().stats.cutOuts, 0);
  });

  test("follow a picture that changes in place, such as a canvas of the caller's own", () => {
    let color: Color = [1, 0, 0, 1];
    const live = Object.assign(picture(24, 20, () => color) as object, { getContext: () => null }) as unknown as PaintImage;
    const shown = behindATree();
    const made = theater({ ...shown, stage: { ...shown.stage, figures: [figure("far", 510, 508, { image: live })] } });
    const at = (pixels: PixelContext): Color => pixels.canvas.at(Math.round(505 - shown.camera.x), Math.round(490 - shown.camera.y));
    assert.deepEqual(at(made.settled().pixels), [1, 0, 0, 1]);
    color = [0, 0, 1, 1];
    assert.deepEqual(at(made.frame().pixels), [0, 0, 1, 1]);
  });

  test("show two figures of one id as the two they are", () => {
    const shown = behindATree();
    const twins = { ...shown, stage: { ...shown.stage, figures: [figure("twin", 506, 508), figure("twin", 516, 509)] } };
    const made = theater(twins);
    assert.equal(difference(made.settled().pixels, twins)?.message, undefined);
    assert.equal(difference(made.frame().pixels, twins)?.message, undefined);
  });

  test("show three figures of one id as the three they are", () => {
    const shown = behindATree();
    const twins = { ...shown, stage: { ...shown.stage, figures: [figure("twin", 506, 508), figure("twin", 516, 509), figure("twin", 511, 507)] } };
    const made = theater(twins);
    assert.equal(difference(made.settled().pixels, twins)?.message, undefined);
    for (let frame = 0; frame < 3; frame++) {
      assert.equal(difference(made.frame().pixels, twins)?.message, undefined, `frame ${frame}`);
    }
  });

  test("fit the cached images without a seam, whatever the zoom, the place and the turn of a tree (seeded)", () => {
    for (let seed = 1; seed <= SEEDS; seed++) {
      const random = seeded(seed);
      const zoom = [0.3, 0.45, 0.7, 1, 1.2, 1.5, 1.7, 2, 2.6, 3][Math.floor(random() * 10)] ?? 1;
      const wood = Array.from({ length: 3 }, (_, index) =>
        tree(`t${index}`, 496 + random() * 24, 514 + random() * 12, { rotation: random() < 0.5 ? 0 : random() * 40 - 20, ...(random() < 0.5 ? { width: 21, height: 30 } : {}) }));
      const tint = random() < 0.5 ? null : "#a0c0ff";
      const layers = [tiles("ground", GROUND), objects("trees", wood, { tint, offsetX: random() * 3 })];
      const seen = [null, plain([1, 0, 0, 1]), plain([0, 1, 0, 1])].map((image) => {
        const people = image === null ? [] : [figure("far", 500 + (seed % 20), 505, { image, style: { width: 30, height: 40 } })];
        return theater(lookedAt(stage(layers, people), zoom)).settled().pixels.canvas;
      });
      const [empty, red, green] = seen;
      let covered = 0;
      for (let y = 0; y < (empty?.height ?? 0); y++) {
        for (let x = 0; x < (empty?.width ?? 0); x++) {
          const [map, first, second] = [empty?.at(x, y), red?.at(x, y), green?.at(x, y)];
          // Where the figure's color does not matter the map is seen, and there it looks as without any figure.
          if (first?.every((channel, index) => Math.abs(channel - (second?.[index] ?? 0)) < 1e-6) === true) {
            covered++;
            assert.ok(first.every((channel, index) => Math.abs(channel - (map?.[index] ?? 0)) < 2e-3), `seed ${seed}, zoom ${zoom}: pixel ${x},${y} is ${first.join(" ")} instead of ${map?.join(" ")}`);
          }
        }
      }
      assert.ok(covered > 0);
    }
  });

  test("stay within their memory and right when a crowd finds no room on the sheet", () => {
    const zoom = 16;
    const crowd = (count: number): Shown => lookedAt(stage(
      [tiles("ground", GROUND), objects("trees", [tree("oak", 506, 522)])],
      Array.from({ length: count }, (_, index) => figure(`f${index}`, 511 + (index % 8) * 0.25, 513 + index / 16)),
    ), zoom);
    const many = crowd(50);
    const made = theater(many);
    const none = theater({ ...many, stage: { ...many.stage, figures: [] } }).settled().stats.otherBytes;
    for (let count = 0; count < 3; count++) {
      const { pixels, stats } = made.settled();
      assert.equal(stats.figures, 50);
      assert.equal(difference(pixels, many)?.message, undefined);
      assert.ok(stats.otherBytes - none > SHEET && stats.otherBytes - none <= SHEET + 512 * 512 * 4, `${stats.otherBytes - none} bytes`);
    }
    // The canvas beside the sheet goes as soon as there is room again.
    made.show(crowd(3));
    made.frame();
    assert.ok(made.frame().stats.otherBytes - none <= SHEET);
    made.renderer.setFigures(null);
    assert.equal(made.settled().stats.otherBytes, none);
  });

  test("leave a figure as it is while a tree's picture was closed, and say so once", () => {
    const shown = behindATree();
    const made = theater(shown);
    made.settled();
    const trees = shown.stage.tilesets[1]?.image.base as unknown as { width: number; height: number };
    Object.assign(trees, { width: 0, height: 0 });
    made.show({ ...shown, stage: { ...shown.stage, figures: [figure("far", 512, 508)] } });
    for (let count = 0; count < 3; count++) {
      assert.equal(made.frame().stats.figures, 1);
    }
    assert.deepEqual(made.problems.map((problem) => problem.kind), ["tileset-image"]);
  });

  test("are drawn anew after the browser took the memory of the canvases", () => {
    const shown = behindATree();
    const made = theater(shown);
    made.settled();
    made.renderer.surfacesLost();
    assert.equal(difference(made.settled().pixels, shown)?.message, undefined);
  });

  test("leave the animated tiles above figures running", () => {
    const shown = behindATree();
    const water = { ...shown.stage.tilesets[0], tiles: new Map([[1, { animation: [{ tileId: 1, duration: 100 }, { tileId: 2, duration: 100 }] }]]) };
    const set = [water, ...shown.stage.tilesets.slice(1)] as Shown["stage"]["tilesets"];
    const roofed = (gid: number): Shown["stage"] => ({ ...stage([tiles("ground", GROUND.map(([x, y]) => [x, y, 1] as const)), objects("trees", [tree("oak", 504, 516)]), tiles("roofs", [[31, 31, gid]])], [figure("far", 510, 508)]), tilesets: set });
    const made = theater(lookedAt(roofed(2)));
    made.settled();
    made.wait(100);
    const { pixels, stats } = made.frame();
    assert.ok(stats.animated > 0);
    assert.equal(stats.cutOuts, 0);
    assert.equal(difference(pixels, lookedAt(roofed(3)))?.message, undefined);
  });
});
