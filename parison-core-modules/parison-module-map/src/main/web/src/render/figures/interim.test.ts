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
 * Tests that no layer is gone while figures divide the layers anew: from the first frame on the map looks as before, or
 * as it must with the figures.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { seeded } from "../../chaos.test-support.ts";
import type { StageFigure } from "./figure.ts";
import type { PixelContext } from "./pixels.test-support.ts";
import { difference, figure, GROUND, lookedAt, objects, stage, theater, tiles, tree } from "./stages.test-support.ts";
import type { Shown, Theater } from "./stages.test-support.ts";

const SEEDS = process.env["PARISON_SEEDS"] === "all" ? 60 : 8;

/** The layers figures can stand directly above. */
const LEVELS = ["ground", "trees", "bridge", "roofs"];

/** A map with a layer of each kind; it stays the same one, as a changed map bakes its images anew. */
const MAP = stage([
  tiles("ground", GROUND),
  objects("trees", [tree("oak", 504, 516), tree("elm", 490, 530)]),
  tiles("bridge", [[31, 31, 6], [32, 31, 7]], { opacity: 0.5 }),
  tiles("roofs", [[30, 30, 5], [31, 32, 8], [33, 31, 6]], { tint: "#ffc080" }),
], []);

/**
 * Returns the map with figures.
 *
 * @param figures - the figures
 * @param zoom - the zoom
 * @returns the stage
 */
function between(figures: readonly StageFigure[], zoom = 1): Shown {
  return lookedAt({ ...MAP, figures }, zoom);
}

/**
 * Makes an image tile take a frame each to bake, as a busy worker does.
 *
 * @param made - the theater, shown its first stage
 */
function slowly(made: Theater): void {
  // Every look at the clock costs more than a frame's allowance, so a frame bakes as little as it can.
  let now = 0;
  Object.assign(made.renderer, { now: () => (now += 0.2) });
}

describe("while figures divide the layers anew", () => {
  test("each frame shows the map as before or as it must be (seeded)", () => {
    let earlier = 0;
    for (let seed = 1; seed <= SEEDS; seed++) {
      const random = seeded(seed);
      const zoom = [0.5, 1, 1, 2][Math.floor(random() * 4)] ?? 1;
      const made = theater(between([], zoom));
      slowly(made);
      made.settled();
      const figures: StageFigure[] = [];
      for (let step = 0; step < 3; step++) {
        const before = figures.slice();
        const index = Math.floor(random() * figures.length);
        const layer = LEVELS[Math.floor(random() * LEVELS.length)] ?? "ground";
        if (figures.length > 0 && random() < 0.4) {
          figures[index] = { ...(figures[index] as StageFigure), layer };
        } else {
          figures.push(figure(`f${step}`, 500 + random() * 20, 500 + random() * 20, { layer }));
        }
        made.show(between(figures.slice(), zoom));
        for (let frame = 0; frame < 40; frame++) {
          const { pixels, stats } = made.frame();
          const right = difference(pixels, between(figures, zoom));
          if (right !== null) {
            earlier++;
            assert.ok(stats.missing > 0, `seed ${seed}, step ${step}, frame ${frame}: ${right.message}`);
            const old = difference(pixels, between(before, zoom));
            assert.equal(old?.message, undefined, `seed ${seed}, step ${step}, frame ${frame}: neither as before nor as it must be`);
          } else if (stats.missing === 0) {
            break;
          }
        }
        assert.equal(difference(made.settled().pixels, between(figures, zoom))?.message, undefined, `seed ${seed}, step ${step}`);
      }
    }
    assert.ok(earlier > SEEDS, `only ${earlier} frames showed the map as before`);
  });

  test("also when the last figure goes, and when the division changes back before it was shown", () => {
    const people = between([figure("far", 510, 508, { layer: "ground" })]);
    const made = theater(people);
    slowly(made);
    made.settled();
    const nobody = between([]);
    const alike = (pixels: PixelContext): boolean => difference(pixels, nobody) === null;
    made.renderer.setFigures(null);
    assert.ok(alike(made.frame().pixels));
    made.renderer.setFigures(() => people.stage.figures);
    assert.equal(difference(made.frame().pixels, people)?.message, undefined);
    made.renderer.setFigures(null);
    for (let count = 0; count < 20; count++) {
      assert.ok(alike(made.frame().pixels), `frame ${count}`);
    }
    assert.equal(made.frame().stats.missing, 0);
  });

  test("it is given up after a second when an image cannot be baked", () => {
    const made = theater(between([]));
    made.settled();
    const given = made.surfaces.create;
    let broken = true;
    Object.assign(made.surfaces, { create: (width: number, height: number) => {
      if (broken && width === 512) {
        throw new Error("no canvas");
      }
      return given(width, height);
    } });
    made.show(between([figure("far", 510, 508, { layer: "ground" })]));
    assert.equal(made.frame().stats.figures, 0);
    assert.equal(made.renderer.needsFrame(), true);
    made.wait(1001);
    assert.equal(made.frame().stats.figures, 1);
    broken = false;
  });
});
