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
 * Tests of depth: whatever map, figures and camera, the renderer's picture is the one the slow reference works out
 * pixel by pixel, and figures cost what they are and never what the map is.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { report, seeded, sequenceOf, shrink } from "../../chaos.test-support.ts";
import { blend, parseColor } from "./pixels.test-support.ts";
import type { Color, Picture } from "./pixels.test-support.ts";
import { inFrontOf, reference } from "./reference.test-support.ts";
import { difference, figure, GROUND, lookedAt, objects, played, stage, stageOf, taken, theater, tiles, tilesets, tree, TREES, uncovered } from "./stages.test-support.ts";
import type { Shown, Step, StepKind } from "./stages.test-support.ts";

const SEEDS = process.env["PARISON_SEEDS"] === "all" ? 200 : 20;

/** The steps of a sequence with their weights. */
const STEPS: readonly (readonly [StepKind, number])[] = [["walk", 4], ["still", 2], ["pan", 3], ["zoom", 1], ["object", 3], ["layer", 2], ["season", 1], ["time", 1]];

/**
 * Makes the steps of a seed.
 *
 * @param seed - the seed
 * @returns the steps
 */
function stepsOf(seed: number): Step[] {
  const random = seeded(seed * 7919);
  return sequenceOf(random, 8, STEPS).map((kind) => ({ kind, seed: Math.floor(random() * 1e9) }));
}

/**
 * Plays every seed and tells the first failure with the shortest steps that show it.
 *
 * @param scenario - the scenario's name
 * @param change - changes each state before it is shown
 */
async function playAll(scenario: string, change?: (shown: Shown) => Shown): Promise<void> {
  for (let seed = 1; seed <= SEEDS; seed++) {
    const steps = stepsOf(seed);
    const failure = played(seed, steps, change);
    if (failure !== null) {
      const shorter = await shrink(steps, failure, (some) => Promise.resolve(played(seed, some, change)));
      assert.fail(report(scenario, seed, failure, shorter));
    }
  }
}

/**
 * Draws a stage and holds it against the reference.
 *
 * @param shown - the stage
 */
function assertRight(shown: Shown): void {
  const made = theater(shown);
  const found = difference(made.settled().pixels, shown);
  assert.equal(found?.message, undefined);
  assert.deepEqual(made.problems, []);
}

/** A tree's shadow is half transparent in the second half of the sheet. */
const SHADOWED = { gid: TREES + 5 };

describe("the reference", () => {
  test("puts a tree between the figure behind it and the one before it, and a figure before a tree with equal feet", () => {
    const shown = lookedAt(stage([tiles("ground", GROUND), objects("trees", [tree("oak", 504, 516)])], [figure("far", 512, 510), figure("near", 512, 522), figure("equal", 517, 516)]));
    const at = reference(shown.stage, shown.camera, shown.view);
    const { x, y } = shown.camera;
    assert.deepEqual(at(509 - x, 508 - y).by.slice(-4), ["trees/oak", "figure far", "trees/oak", "figure near"]);
    assert.deepEqual(at(516 - x, 501 - y).by.slice(-2), ["trees/oak", "figure equal"]);
    assert.deepEqual(inFrontOf(shown.stage, shown.camera, shown.view, shown.stage.figures[0] ?? figure("", 0, 0)), ["trees/oak"]);
    assert.deepEqual(inFrontOf(shown.stage, shown.camera, shown.view, shown.stage.figures[2] ?? figure("", 0, 0)), []);
  });

  test("mixes the map without a figure and the map with the opaque figure by how much the figure is there", () => {
    // The tree stands before the figure, and the half transparent bridge lies over the tree but under the figure.
    const layers = [tiles("ground", GROUND), objects("trees", [tree("oak", 504, 516)]), tiles("bridge", [[31, 31, 2], [32, 31, 2], [31, 32, 2], [32, 32, 2]], { opacity: 0.5 })];
    const hint = { caller: ["trees", "bridge"], roles: [] };
    const shownAt = (opacity: number | null): Shown => lookedAt(stage(layers, opacity === null ? [] : [figure("mira", 512, 510, { style: { opacity } })], { hint }));
    const [bare, gone, faint, whole] = [null, 0, 0.5, 1].map((opacity) => shownAt(opacity)).map((shown) => reference(shown.stage, shown.camera, shown.view));
    const { camera, view } = shownAt(null);
    const treeOnly = reference(stage([objects("trees", [tree("oak", 504, 516)])], []), camera, view);
    assert.ok(bare !== undefined && gone !== undefined && faint !== undefined && whole !== undefined);
    const [x, y] = [509 - camera.x, 508 - camera.y];
    // With the opaque figure the tree is seen as it is; without it the bridge lies over the tree.
    assert.deepEqual(whole(x, y).color, treeOnly(x, y).color);
    assert.notDeepEqual(bare(x, y).color, whole(x, y).color);
    let mixed = 0;
    for (let py = 0; py < view.height; py++) {
      for (let px = 0; px < view.width; px++) {
        const [none, half, full]: readonly [Color, Color, Color] = [bare(px, py).color, faint(px, py).color, whole(px, py).color];
        assert.deepEqual(gone(px, py).color, none);
        assert.equal(none[3] === 1 && full[3] === 1, half[3] === 1);
        if (half[3] === 1) {
          assert.ok([0, 1, 2].every((index) => Math.abs((half[index] ?? 0) - ((none[index] ?? 0) + (full[index] ?? 0)) / 2) < 1e-9), `pixel ${px},${py}`);
          mixed += none.some((channel, index) => channel !== full[index]) ? 1 : 0;
        }
      }
    }
    assert.ok(mixed > 100, `${mixed} pixels are mixed`);
    for (const opacity of [0, 0.5, 1]) {
      assertRight(shownAt(opacity));
    }
  });

  test("is asked about trees in front of figures in most seeds, and about figures without any in front in most too", () => {
    let covered = 0;
    let free = 0;
    for (let seed = 1; seed <= SEEDS; seed++) {
      const states = stepsOf(seed).reduce<Shown[]>((all, step) => [...all, taken(all.at(-1) ?? stageOf(seed), step)], [stageOf(seed)]);
      const hidden = (shown: Shown): number => shown.stage.figures.filter((one) => inFrontOf(shown.stage, shown.camera, shown.view, one).length > 0).length;
      covered += states.some((shown) => hidden(shown) > 0) ? 1 : 0;
      free += states.some((shown) => hidden(shown) < shown.stage.figures.length) ? 1 : 0;
    }
    assert.ok(covered > SEEDS / 2 && free > SEEDS / 2, `${covered} and ${free} of ${SEEDS}`);
  });
});

describe("the picture of a map with figures", () => {
  test("is the reference's while nothing stands in front of a figure (seeded)", () => playAll("depth without cut-outs", uncovered));

  test("is the reference's whatever stands where (seeded)", () => playAll("depth"));

  test("shows a tree in front of who is behind it and behind who is before it", () => {
    for (const zoom of [0.5, 1, 1.5, 2]) {
      assertRight(lookedAt(stage([tiles("ground", GROUND), objects("trees", [tree("oak", 504, 516)]), tiles("roofs", [[31, 30, 2]])], [figure("near", 516, 524), figure("far", 510, 508), figure("equal", 520, 516)]), zoom));
    }
  });

  test("has a tree's own colors times its layer's tint also where the tree is half transparent", () => {
    const oak = tree("oak", 504, 516, SHADOWED);
    const at = { x: 512 - 504 + 16, y: 512 - 492 + 24 };
    const shown = lookedAt(stage([objects("trees", [oak], { tint: "#8090ff" })], []));
    const tint = parseColor("#8090ff");
    const own = (tilesets()[1]?.image.base as unknown as Picture).at(at.x, at.y);
    const right = blend(parseColor("#203040"), [own[0] * tint[0], own[1] * tint[1], own[2] * tint[2], own[3]]);
    const seen = theater(shown).settled().pixels.canvas.at(512 - shown.camera.x, 512 - shown.camera.y);
    assert.equal(own[3], 0.5);
    assert.ok(seen.every((channel, index) => Math.abs(channel - (right[index] ?? 0)) < 0.01), `${seen.join(" ")} instead of ${right.join(" ")}`);
  });

  test("lays a half transparent shadow over a figure once, and not a second time over the ground", () => {
    assertRight(lookedAt(stage([tiles("ground", GROUND), objects("trees", [tree("oak", 504, 516, SHADOWED)])], [figure("far", 510, 514)])));
  });

  test("keeps trees that cover each other one sheet, with their layer's opacity and tint, in front of a figure", () => {
    const two = [tree("oak", 504, 516), tree("elm", 508, 520, SHADOWED)];
    assertRight(lookedAt(stage([tiles("ground", GROUND), objects("trees", two, { opacity: 0.5, tint: "#80ff9060" })], [figure("far", 512, 512)])));
  });

  test("follows a tree that changes while the figure behind it stands still", () => {
    const person = [figure("far", 510, 508)];
    const states = [tree("oak", 504, 516), tree("oak", 510, 516), tree("oak", 510, 506), tree("oak", 504, 516, { opacity: 0.5 }), tree("oak", 504, 516, { visible: false }), tree("oak", 504, 516, SHADOWED)]
      .map((oak) => lookedAt(stage([tiles("ground", GROUND), objects("trees", [oak])], person)));
    const made = theater(states[0] as Shown);
    for (const [index, shown] of states.entries()) {
      made.show(shown);
      assert.equal(difference(made.settled().pixels, shown)?.message, undefined, `state ${index}`);
    }
  });

  test("sorts a figure among the trees of the level it stands on, and of no other", () => {
    const layers = [tiles("ground", GROUND), objects("trees", [tree("low", 500, 518)]), tiles("bridge", [[32, 31, 2]]), objects("lamps", [tree("high", 512, 520)])];
    assertRight(lookedAt(stage(layers, [figure("below", 508, 512, { layer: "trees" }), figure("above", 512, 514)])));
  });
});

describe("the cost of figures", () => {
  test("is no baked image: walking bakes what standing bakes, also in a pan (seeded)", () => {
    for (let seed = 1; seed <= SEEDS; seed++) {
      const steps = stepsOf(seed).filter(({ kind }) => kind !== "object" && kind !== "layer");
      const counts = [true, false].map((walks) => {
        let shown = stageOf(seed);
        // Every level is used from the start: the first figure on one splits the layers there, once.
        const levels = shown.stage.map.layers.map((layer) => figure(`stays on ${layer.id}`, -900, -900, { layer: layer.id }));
        const made = theater({ ...shown, stage: { ...shown.stage, figures: levels } }, false);
        made.settled();
        made.show(shown);
        for (const step of steps) {
          shown = step.kind === "walk" && !walks ? shown : taken(shown, step);
          made.show(shown);
          made.settled();
        }
        return made.baked();
      });
      assert.equal(counts[0], counts[1], `seed ${seed}`);
    }
  });

  /**
   * Makes a wood with a crowd, half of it behind trees.
   *
   * @param width - how many trees stand in a row, most of them out of view
   * @param looked - told of every tree that is looked at
   * @returns the stage
   */
  function wood(width: number, looked: (id: string) => void = () => undefined): Shown {
    const trees = Array.from({ length: width * 4 }, (_, index) => {
      const made = tree(`t${index}`, 480 + (index % width) * 18, 500 + Math.floor(index / width) * 10);
      return new Proxy(made, {
        get: (target, name) => {
          looked(target.id);
          return Reflect.get(target, name) as unknown;
        },
      });
    });
    const crowd = Array.from({ length: 40 }, (_, index) => figure(`f${index}`, 480 + (index % 10) * 7, 496 + Math.floor(index / 10) * 10));
    return lookedAt(stage([tiles("ground", GROUND), objects("trees", trees), tiles("roofs", [[31, 31, 2]])], crowd));
  }

  test("does not grow with the map: as many draws, and few trees looked at", () => {
    const counts = [40, 4000].map((width) => {
      const looked = new Set<string>();
      const made = theater(wood(width, (id) => looked.add(id)));
      made.settled();
      looked.clear();
      return { images: made.frame().images, looked: looked.size };
    });
    assert.equal(counts[1]?.images, counts[0]?.images);
    // The trees of the four cached images in view, which the index hands out together.
    assert.ok((counts[1]?.looked ?? 0) <= 4 * 4 * 30, `${counts[1]?.looked} trees were looked at`);
  });

  test("is at most one image per cached image and figure while a crowd stands still", () => {
    const shown = wood(40);
    const made = theater(shown);
    const { stats } = made.settled();
    const { images } = made.frame();
    assert.ok(images <= stats.drawn + shown.stage.figures.length, `${images} images`);
  });

  test("is, for a figure behind trees that walks, its image twice and each of those trees once", () => {
    const shown = wood(40);
    const made = theater(shown);
    made.settled();
    const walked = { ...shown, stage: { ...shown.stage, figures: shown.stage.figures.map((one) => ({ ...one, foot: { x: one.foot.x + 1, y: one.foot.y } })) } };
    made.show(walked);
    const { images, pixels, stats } = made.frame();
    assert.equal(difference(pixels, walked)?.message, undefined);
    // The index may hand out trees by their padded bounds, 9 pixels more on every side.
    const covering = walked.stage.figures.map((one) => inFrontOf(walked.stage, walked.camera, walked.view, one, 9).length);
    const most = stats.drawn + covering.reduce((sum, count) => sum + (count === 0 ? 1 : 2 + count), 0);
    assert.ok(images <= most, `${images} images instead of at most ${most}`);
  });
});
