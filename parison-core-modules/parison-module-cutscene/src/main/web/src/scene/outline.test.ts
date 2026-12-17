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
 * Tests that every stored step is shown exactly once, however damaged the order of a scene is.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { SceneStepJson } from "../api.ts";
import { outlineOf } from "./outline.ts";
import type { OutlineStep } from "./outline.ts";

/**
 * Lists the steps of an outline in reading order.
 *
 * @param steps - the steps
 * @returns every row, with those inside
 */
function all(steps: readonly OutlineStep[]): OutlineStep[] {
  return steps.flatMap((row) => [row, ...row.ways.flatMap((way) => all(way.steps))]);
}

/**
 * Returns a step.
 *
 * @param id - its id
 * @param kind - its kind
 * @param holder - where it lies, as `step.outcome`
 * @param data - its data
 * @returns the step
 */
function step(id: string, kind: string, holder?: string, data?: unknown): SceneStepJson {
  const [at = "", outcome = ""] = holder?.split(".") ?? [];
  return { id, ...(holder === undefined ? {} : { in: { step: at, outcome } }), step: { $payload: kind, version: 1, data } };
}

const CHOICE = { answers: [{ id: "yes" }, { id: "no" }] };

test("steps are read below the answer they lie in, in stored order", () => {
  const outline = outlineOf([step("in-no", "x:y", "ask.no"), step("ask", "core.cutscene:choice", undefined, CHOICE), step("after", "x:y"), step("in-yes", "x:y", "ask.yes")]);
  assert.deepEqual(all(outline.steps).map((row) => `${row.number} ${row.step.id}`), ["1 ask", "2 in-yes", "3 in-no", "4 after"]);
  assert.deepEqual(outline.steps[0]?.ways.map((way) => way.answer), [1, 2]);
  assert.deepEqual(outline.loose, []);
});

test("steps in a removed answer, a removed step or one another have no place and are still there", () => {
  const outline = outlineOf([
    step("ask", "core.cutscene:choice", undefined, CHOICE),
    step("a", "x:y", "ask.gone"),
    step("b", "x:y", "nobody.yes"),
    step("c", "acme:box", "d.in"),
    step("d", "acme:box", "c.in"),
  ]);
  assert.deepEqual(all(outline.steps).map((row) => row.step.id), ["ask"]);
  assert.deepEqual(all(outline.loose).map((row) => row.step.id).sort(), ["a", "b", "c", "d"]);
});

/** The seeds of the random lists. */
const SEEDS = seedRange(1, 2_000, 200);

test(`any list of steps is shown completely and once, ${seedsTitle(SEEDS, 2_000)}`, () => {
  for (const seed of SEEDS) {
    let state = seed;
    const random = (): number => (state = (state * 48_271) % 2_147_483_647) / 2_147_483_647;
    const pick = (list: readonly string[]): string => list[Math.floor(random() * list.length)] ?? "a";
    const ids = ["a", "b", "c", "d", "e", "f", "g"];
    const steps = Array.from({ length: 1 + Math.floor(random() * 12) }, () =>
      step(pick(ids), pick(["core.cutscene:choice", "core.cutscene:if", "core.cutscene:wait", "acme:box"]), random() < 0.3 ? undefined : `${pick([...ids, "gone"])}.${pick(["yes", "no", "then", "in"])}`, CHOICE),
    );
    const outline = outlineOf(steps);
    const shown = [...all(outline.steps), ...all(outline.loose)];
    assert.deepEqual(shown.map((row) => row.index).sort((a, b) => a - b), steps.map((_step, index) => index));
    assert.deepEqual(shown.map((row) => row.number), steps.map((_step, index) => index + 1));
  }
});
