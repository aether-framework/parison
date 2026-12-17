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
 * Tests the rows of the list, and where steps go by the keys.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { addStep, moveSteps } from "../edit/steps.ts";
import { choicesOf, randomEdit } from "../edit/randomEdit.ts";
import { parseScene } from "../scene/document.ts";
import type { SceneContent } from "../scene/document.ts";
import { outlineOf } from "../scene/outline.ts";
import { rowsOf } from "./rows.ts";
import type { Row } from "./rows.ts";
import { castFor, NARRATOR, readLine } from "./speaker.ts";
import type { Speaker } from "./speaker.ts";
import { between, nextSpot, rowBefore } from "./walk.ts";

/** A line as it is stored. */
const LINE = { $payload: "core.cutscene:line", version: 1, data: {} };

/** Two lines around a choice with two answers, the first of which has two lines. */
const SCENE: SceneContent = parseScene({
  key: "k",
  cast: [{ id: "c1", who: { extra: "Mira" } }, { id: "c2", who: { player: true } }],
  steps: [
    { id: "a", step: LINE },
    { id: "q", step: { $payload: "core.cutscene:choice", version: 1, data: { answers: [{ id: "yes" }, { id: "no" }] } } },
    { id: "b", in: { step: "q", outcome: "yes" }, step: LINE },
    { id: "c", in: { step: "q", outcome: "yes" }, step: LINE },
    { id: "z", step: LINE },
  ],
});

/**
 * Returns every row of a scene.
 *
 * @param scene - the scene
 * @param folded - the ids of the folded steps
 * @returns the rows
 */
function all(scene: SceneContent, ...folded: readonly string[]): readonly Row[] {
  const { rows, loose } = rowsOf(outlineOf(scene.steps), new Set(folded), true);
  return [...rows, ...loose];
}

/**
 * Presses a key that moves steps.
 *
 * @param scene - the scene
 * @param ids - the marked steps
 * @param down - whether down
 * @returns the ids in reading order with where they lie
 */
function moved(scene: SceneContent, ids: readonly string[], down: boolean): string {
  const spot = nextSpot(all(scene), ids, down);
  const after = spot === null ? scene : moveSteps(ids, spot).apply(scene);
  return all(after)
    .filter((row) => row.is === "step")
    .map((row) => `${row.place?.outcome ?? ""}${row.step.id}`)
    .join(" ");
}

test("rows stand as the scene is read, with a place to write in each way", () => {
  assert.deepEqual(
    all(SCENE).map((row) => `${String(row.level)} ${row.key}`),
    ["1 a", "1 q", "2 q/yes", "3 b", "3 c", "3 q/yes/end", "2 q/no", "3 q/no/end", "2 q+", "1 z"],
  );
  assert.deepEqual(all(SCENE, "q").map((row) => row.key), ["a", "q", "z"]);
});

test("a step that comes in above leaves the key of every other row", () => {
  const grown = addStep({ id: "new", step: LINE }, { after: null }).apply(SCENE);
  assert.deepEqual(new Set(all(grown).map((row) => row.key)), new Set(["new", ...all(SCENE).map((row) => row.key)]));
});

test("keys tell every row apart in any scene, also with two steps of one id", () => {
  for (let seed = 1; seed <= 100; seed += 1) {
    const random = choicesOf(seed);
    let scene = SCENE;
    for (let each = 0; each < 15; each += 1) scene = randomEdit(scene, random).apply(scene);
    const keys = all({ ...scene, steps: [...scene.steps, ...scene.steps.slice(0, 2)] }).map((row) => row.key);
    assert.equal(new Set(keys).size, keys.length, `seed ${String(seed)}`);
  }
});

test("steps move by one place, and out of the block at its edge", () => {
  assert.equal(moved(SCENE, ["a"], true), "q yesb yesc a z");
  assert.equal(moved(SCENE, ["z"], false), "a z q yesb yesc");
  assert.equal(moved(SCENE, ["c"], false), "a q yesc yesb z");
  assert.equal(moved(SCENE, ["b"], false), "a b q yesc z");
  assert.equal(moved(SCENE, ["c"], true), "a q yesb c z");
  assert.equal(moved(SCENE, ["a"], false), "a q yesb yesc z");
  assert.equal(moved(SCENE, ["q", "c"], true), "a z q yesb yesc");
});

test("marking from one step to another takes what lies between, the goal last", () => {
  assert.deepEqual(between(all(SCENE), "a", "c"), ["a", "q", "b", "c"]);
  assert.deepEqual(between(all(SCENE), "c", "q"), ["c", "b", "q"]);
  assert.deepEqual(between(all(SCENE), "gone", "q"), ["q"]);
});

test("the field for the next line stands behind everything in the step above", () => {
  const rows = all(SCENE);
  assert.equal(rows[rowBefore(rows, { after: "q" })]?.key, "q+");
  assert.equal(rows[rowBefore(rows, { in: { step: "q", outcome: "yes" }, after: "b" })]?.key, "b");
  assert.equal(rows[rowBefore(rows, { in: { step: "q", outcome: "yes" }, after: "gone" })]?.key, "q/yes/end");
  assert.equal(rowBefore(rows, { in: { step: "gone", outcome: "yes" } }), -1);
});

test("a name in front of a line says who speaks, any other colon is part of it", () => {
  const mira: Speaker = { is: "member", id: "c1" };
  const names = new Map([["mira", mira]]);
  assert.deepEqual(readLine("Mira: Who wrote this?", names), { speaker: mira, words: "Who wrote this?" });
  assert.deepEqual(readLine("mira：Hm", names), { speaker: mira, words: "Hm" });
  assert.deepEqual(readLine("Listen: it rains", names), { words: "Listen: it rains" });
  assert.deepEqual(readLine("Mira:", names), { words: "Mira:" });
});

test("somebody already in the scene is never taken in twice", () => {
  assert.deepEqual(castFor(SCENE, { is: "named", name: "Mira" }, () => "new"), { id: "c1", edits: [] });
  assert.deepEqual(castFor(SCENE, { is: "player" }, () => "new"), { id: "c2", edits: [] });
  assert.deepEqual(castFor(SCENE, NARRATOR, () => "new"), { edits: [] });
  const taken = castFor(SCENE, { is: "named", name: "Tom" }, () => "new");
  assert.deepEqual([taken.id, taken.edits.length], ["new", 1]);
});
