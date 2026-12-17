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
 * Checks the steps, the time window, the current step and the way on one map that the day preview shows.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { routeOn, staysOn, stepAt, stepsOf, windowOf } from "./dayWalk.ts";
import type { SimulatedDayJson, SimulatedSpanJson } from "./wire.ts";

/**
 * Makes a span.
 *
 * @param over - what differs from a stay
 * @returns the span
 */
function span(over: Partial<SimulatedSpanJson>): SimulatedSpanJson {
  return { walking: false, from: 0, until: 0, late: 0, cost: 0, stretches: [], ...over };
}

/** Sleeps at home on m1 till 7:00, walks through the door to the market on m2, sells till 18:00. */
const MIRA: SimulatedDayJson = {
  character: "mira",
  reused: [],
  misses: [],
  spans: [
    span({ from: 0, until: 420, place: "m1#home", cell: { x: 1, y: 1 } }),
    span({
      walking: true,
      from: 420,
      until: 450,
      stop: "s1",
      stretches: [
        { map: "m1", cells: [{ x: 1, y: 1 }, { x: 2, y: 1 }, { x: 3, y: 1 }] },
        { map: "m2", cells: [{ x: 0, y: 4 }, { x: 1, y: 4 }] },
      ],
    }),
    span({ from: 450, until: 1080, stop: "s1", place: "m2#stall", cell: { x: 1, y: 4 }, activity: "cast#sell" }),
  ],
};

test("each span is a step with its time, what happens and the maps it lies on", () => {
  assert.deepEqual(stepsOf(MIRA), [
    { from: 0, until: 420, walking: false, activity: null, maps: ["m1"] },
    { from: 420, until: 450, walking: true, activity: null, maps: ["m1", "m2"] },
    { from: 450, until: 1080, walking: false, activity: "cast#sell", maps: ["m2"] },
  ]);
});

test("the time window runs from the first step to the last minute of the last one", () => {
  assert.deepEqual(windowOf(MIRA), { start: 0, end: 1079 });
  assert.equal(windowOf({ ...MIRA, spans: [] }), null);
});

test("the current step is the one the minute falls in, else none", () => {
  assert.equal(stepAt(MIRA, 0), 0);
  assert.equal(stepAt(MIRA, 419), 0);
  assert.equal(stepAt(MIRA, 420), 1);
  assert.equal(stepAt(MIRA, 1079), 2);
  assert.equal(stepAt(MIRA, 1080), -1);
});

test("the way on a map is each stretch of a walk on it, and the stays on it are its stops", () => {
  assert.deepEqual(routeOn(MIRA, "m1"), [[{ x: 1, y: 1 }, { x: 2, y: 1 }, { x: 3, y: 1 }]]);
  assert.deepEqual(routeOn(MIRA, "m2"), [[{ x: 0, y: 4 }, { x: 1, y: 4 }]]);
  assert.deepEqual(routeOn(MIRA, "m3"), []);
  assert.deepEqual(staysOn(MIRA, "m2"), [{ cell: { x: 1, y: 4 }, activity: "cast#sell" }]);
  assert.deepEqual(staysOn(MIRA, "m1"), [{ cell: { x: 1, y: 1 }, activity: null }]);
});
