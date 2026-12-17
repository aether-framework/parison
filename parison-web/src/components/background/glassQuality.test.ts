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
 * Tests of the glass background's adaptive quality: the ladders, the drawing buffer's size, and the rule that walks a
 * ladder by what the frames measurably cost, which steps down and up but never stops the background moving.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import {
  adapt,
  bufferSize,
  ECONOMICAL_LADDER,
  FRAME_BUDGET,
  type FrameSample,
  GPU_LADDER,
  ladderFor,
  LONGEST_REST,
  OVER_BEFORE_DOWN,
  type Pace,
  predictCost,
  type QualityLadder,
  REST_AFTER_LATE,
  SCROLL_BUDGET,
  SOFTWARE_LADDER,
  startPace,
  UNDER_BEFORE_UP,
} from "./glassQuality.ts";

/**
 * Feeds the same measurement to the rule a number of times.
 *
 * @param pace - where to start
 * @param sample - the measurement
 * @param times - how often
 * @param ladder - the ladder walked
 * @returns the pace after the last one
 */
function feed(pace: Pace, sample: FrameSample, times: number, ladder: QualityLadder): Pace {
  let next = pace;
  for (let index = 0; index < times; index++) {
    next = adapt(next, sample, ladder);
  }
  return next;
}

/**
 * A measurement whose frames cost the given share of the budget's high mark on a step.
 *
 * @param ladder - the ladder
 * @param step - the step's index
 * @param share - the share of the high mark, 1 being exactly at it
 * @returns the measurement, on time
 */
function costing(ladder: QualityLadder, step: number, share: number): FrameSample {
  const fps = ladder.steps[step]?.fps ?? 30;
  return { costMs: (FRAME_BUDGET.high * share) / fps, late: false };
}

describe("the quality ladders", () => {
  it("draws in software on its own ladder, at a fraction of the size and a steady rate, in stacks", () => {
    assert.equal(ladderFor("software", false), SOFTWARE_LADDER);
    assert.equal(ladderFor("software", true), SOFTWARE_LADDER);
    const start = SOFTWARE_LADDER.steps[SOFTWARE_LADDER.start];
    assert.ok(start !== undefined);
    assert.ok(start.scale <= 1 / 4, "the frames start at a quarter of the size or less");
    assert.ok(start.fps >= 20 && start.fps <= 30, "the frames start at a steady 20 to 30 a second");
    assert.ok(SOFTWARE_LADDER.batch > 1, "the frames are drawn in stacks");
  });

  it("draws the full picture on a graphics card, and starts lower only on a device that should spare itself", () => {
    assert.equal(ladderFor("gpu", false), GPU_LADDER);
    assert.equal(GPU_LADDER.steps[GPU_LADDER.start]?.scale, 1);
    assert.equal(GPU_LADDER.batch, 1);
    assert.equal(ladderFor("gpu", true), ECONOMICAL_LADDER);
    assert.deepEqual(ECONOMICAL_LADDER.steps, GPU_LADDER.steps);
    assert.ok(ECONOMICAL_LADDER.start > GPU_LADDER.start);
  });

  it("orders every ladder from the costliest step to the cheapest", () => {
    for (const ladder of [GPU_LADDER, SOFTWARE_LADDER]) {
      for (let index = 1; index < ladder.steps.length; index++) {
        const finer = ladder.steps[index - 1];
        const coarser = ladder.steps[index];
        assert.ok(finer !== undefined && coarser !== undefined);
        const cost = (step: typeof finer) => step.scale * step.scale * step.octaves * step.fps;
        assert.ok(cost(coarser) < cost(finer), `step ${index} costs less than step ${index - 1}`);
      }
    }
  });
});

describe("the drawing buffer", () => {
  it("draws one pixel per CSS pixel at most, even on a high-density screen", () => {
    assert.deepEqual(bufferSize(1440, 900, 2, 1), { width: 1440, height: 900 });
    assert.deepEqual(bufferSize(1440, 900, 1, 0.5), { width: 720, height: 450 });
  });

  it("draws a quarter of the size each way on the software ladder's first step", () => {
    assert.deepEqual(bufferSize(1440, 900, 1, 1 / 4), { width: 360, height: 225 });
  });

  it("keeps to about a 1080p screen's pixels in a larger window", () => {
    const { width, height } = bufferSize(3840, 2160, 1, 1);
    assert.ok(width * height <= 1920 * 1080 + 4000);
    assert.ok(Math.abs(width / height - 16 / 9) < 0.01);
  });

  it("keeps within the driver's largest texture without changing the picture's proportions", () => {
    assert.deepEqual(bufferSize(400, 12_000, 1, 1, 4096), { width: 137, height: 4096 });
    assert.deepEqual(bufferSize(1440, 900, 1, 1, 4096), { width: 1440, height: 900 });
  });

  it("is at least one pixel each way", () => {
    assert.deepEqual(bufferSize(0, 0, 0, 1), { width: 1, height: 1 });
  });
});

describe("walking the ladder", () => {
  it("starts on the ladder's own first step", () => {
    assert.deepEqual(startPace(SOFTWARE_LADDER), { step: SOFTWARE_LADDER.start, over: 0, under: 0, rest: 0, lastRest: 0, climbed: false });
    assert.equal(startPace({ ...GPU_LADDER, start: 99 }).step, GPU_LADDER.steps.length - 1);
  });

  it("steps down only after frames cost too much several times in a row", () => {
    const ladder = SOFTWARE_LADDER;
    const start = startPace(ladder);
    const once = adapt(start, costing(ladder, start.step, 1.5), ladder);
    assert.equal(once.step, start.step, "one costly measurement is not enough");
    const down = feed(start, costing(ladder, start.step, 1.5), OVER_BEFORE_DOWN, ladder);
    assert.deepEqual(down, { ...start, step: start.step + 1 });
  });

  it("forgets a costly measurement once the next one is within the budget", () => {
    const ladder = SOFTWARE_LADDER;
    const start = startPace(ladder);
    const once = adapt(start, costing(ladder, start.step, 1.5), ladder);
    const calm = adapt(once, costing(ladder, start.step, 0.9), ladder);
    assert.equal(calm.over, 0);
    assert.equal(adapt(calm, costing(ladder, start.step, 1.5), ladder).step, start.step);
  });

  it("steps down when the frames come late, whatever they measured", () => {
    const ladder = SOFTWARE_LADDER;
    const down = feed(startPace(ladder), { costMs: 0.1, late: true }, OVER_BEFORE_DOWN, ladder);
    assert.equal(down.step, ladder.start + 1);
  });

  it("never leaves the lowest step downward, so the background keeps moving however slow the device", () => {
    const ladder = SOFTWARE_LADDER;
    const last = ladder.steps.length - 1;
    const bottom = feed(startPace(ladder), { costMs: 1000, late: true }, 100, ladder);
    assert.equal(bottom.step, last);
    assert.ok(bottom.over <= OVER_BEFORE_DOWN);
  });

  it("steps up only after the finer step would have fit several times in a row", () => {
    const ladder = SOFTWARE_LADDER;
    const start = startPace(ladder);
    const cheap = { costMs: 0.01, late: false };
    assert.equal(feed(start, cheap, UNDER_BEFORE_UP - 1, ladder).step, start.step);
    assert.deepEqual(feed(start, cheap, UNDER_BEFORE_UP, ladder), { ...start, step: start.step - 1, climbed: true });
  });

  it("stays on a step whose finer neighbor would not fit, though it fits itself", () => {
    const ladder = SOFTWARE_LADDER;
    const start = startPace(ladder);
    const near = costing(ladder, start.step, 0.9);
    assert.deepEqual(feed(start, near, 50, ladder), start);
  });

  it("never climbs above the finest step", () => {
    const top = feed(startPace(GPU_LADDER), { costMs: 0.001, late: false }, 100, GPU_LADDER);
    assert.equal(top.step, 0);
  });

  it("predicts a step's cost from the pixels and octaves it draws", () => {
    const from = { scale: 1 / 4, octaves: 3, fps: 24 };
    assert.equal(predictCost(4, from, { scale: 1 / 2, octaves: 3, fps: 24 }), 16);
    assert.ok(Math.abs(predictCost(3, from, { scale: 1 / 4, octaves: 2, fps: 24 }) - 2) < 1e-9);
  });

  it("starts over from the ladder's first step when the pace has left the ladder", () => {
    assert.deepEqual(adapt({ ...startPace(SOFTWARE_LADDER), step: 42, over: 1, under: 1 }, { costMs: 1, late: false }, SOFTWARE_LADDER), startPace(SOFTWARE_LADDER));
  });

  it("rests after late frames, and longer each time the finer step turns out late again", () => {
    const ladder = GPU_LADDER;
    const cheap = { costMs: 0.001, late: false };
    const late = { costMs: 0.001, late: true };
    let pace = startPace(ladder);
    const rests: number[] = [];
    for (let turn = 0; turn < 8; turn++) {
      pace = feed(pace, late, OVER_BEFORE_DOWN, ladder);
      assert.equal(pace.step, 1);
      let samples = 0;
      while (pace.step === 1 && samples < 10_000) {
        pace = adapt(pace, cheap, ladder);
        samples += 1;
      }
      assert.equal(pace.step, 0);
      rests.push(samples - UNDER_BEFORE_UP + 1);
    }
    assert.deepEqual(rests, [60, 120, 240, 480, 960, 1920, 1920, 1920]);
    assert.equal(rests[0], REST_AFTER_LATE);
    assert.equal(rests.at(-1), LONGEST_REST);
  });

  it("does not rest after frames that only cost too much, since their cost tells when the finer step fits again", () => {
    const start = startPace(GPU_LADDER);
    const down = feed(start, { costMs: 50, late: false }, OVER_BEFORE_DOWN, GPU_LADDER);
    assert.equal(feed(down, { costMs: 0.001, late: false }, UNDER_BEFORE_UP, GPU_LADDER).step, start.step);
  });

  it("moves down under the scrolling budget only when the drawing keeps the page busy, and never up", () => {
    const start = startPace(SOFTWARE_LADDER);
    const fps = SOFTWARE_LADDER.steps[start.step]?.fps ?? 1;
    let [busy, calm] = [start, start];
    for (let turn = 0; turn < 20; turn++) {
      busy = adapt(busy, { costMs: 410 / fps, late: false }, SOFTWARE_LADDER, SCROLL_BUDGET);
      calm = adapt(calm, { costMs: (turn % 2 === 0 ? 0 : 390) / fps, late: false }, SOFTWARE_LADDER, SCROLL_BUDGET);
    }
    assert.ok(busy.step > start.step);
    assert.equal(calm.step, start.step);
  });
});
