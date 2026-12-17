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
 * Tests where a row lands when it is let go over another, and that a drop keeps every step of the scene.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { choicesOf, randomEdit } from "../edit/randomEdit.ts";
import { moveSteps } from "../edit/steps.ts";
import { parseScene } from "../scene/document.ts";
import type { SceneContent } from "../scene/document.ts";
import { outlineOf } from "../scene/outline.ts";
import { dropAt, dropEdit } from "./drop.ts";
import { rowsOf } from "./rows.ts";
import type { Row } from "./rows.ts";

/** A line as it is stored. */
const LINE = { $payload: "core.cutscene:line", version: 1, data: {} };

/** A line, a choice with two lines in its first answer, and a last line. */
const SCENE: SceneContent = parseScene({
  key: "k",
  cast: [],
  steps: [
    { id: "a", step: LINE },
    { id: "q", step: { $payload: "core.cutscene:choice", version: 1, data: { answers: [{ id: "yes" }, { id: "no" }] } } },
    { id: "b", in: { step: "q", outcome: "yes" }, step: LINE },
    { id: "c", in: { step: "q", outcome: "yes" }, step: LINE },
    { id: "z", step: LINE },
  ],
});

/**
 * Returns the rows of a scene with every way open.
 *
 * @param scene - the scene
 * @returns the rows
 */
function rowsFor(scene: SceneContent): readonly Row[] {
  const { rows, loose } = rowsOf(outlineOf(scene.steps), new Set(), true);
  return [...rows, ...loose];
}

test("over a step the upper third lands above it, the middle starts together with it, the lower third lands after it", () => {
  const rows = rowsFor(SCENE);
  assert.deepEqual(dropAt(rows, "c", 0.1, ["a"]), { key: "c", edge: "above", spot: { in: { step: "q", outcome: "yes" }, after: "b" }, with: null, says: { kind: "after", step: "b" } });
  assert.deepEqual(dropAt(rows, "c", 0.5, ["a"]), { key: "c", edge: "on", spot: { in: { step: "q", outcome: "yes" }, after: "c" }, with: "c", says: { kind: "with", step: "c" } });
  assert.deepEqual(dropAt(rows, "c", 0.9, ["a"]), { key: "c", edge: "below", spot: { in: { step: "q", outcome: "yes" }, after: "c" }, with: null, says: { kind: "after", step: "c" } });
  assert.deepEqual(dropAt(rows, "b", 0.1, ["a"])?.says, { kind: "into", place: { step: "q", outcome: "yes" } });
  assert.deepEqual(dropAt(rows, "a", 0.1, ["z"])?.says, { kind: "start" });
  assert.equal(dropAt(rows, "c", 0.5, ["a", "z"])?.edge, "below", "several steps never start together with one");
  assert.equal(dropAt(rows, "a", 0.5, ["a"]), null, "a step over itself lands nowhere");
});

test("over a way the steps go first in it, over the end of a way last in it, and over nothing they land nowhere", () => {
  const rows = rowsFor(SCENE);
  assert.deepEqual(dropAt(rows, "q/yes", 0.5, ["a"]), { key: "q/yes", edge: "below", spot: { in: { step: "q", outcome: "yes" }, after: null }, with: null, says: { kind: "into", place: { step: "q", outcome: "yes" } } });
  assert.deepEqual(dropAt(rows, "q/no/end", 0.5, ["a"]), { key: "q/no/end", edge: "above", spot: { in: { step: "q", outcome: "no" } }, with: null, says: { kind: "into", place: { step: "q", outcome: "no" } } });
  assert.equal(dropAt(rows, "nowhere", 0.5, ["a"]), null);
});

test("a drop is refused for the same reasons as a move by keys, and starting together is one change with the move", () => {
  const rows = rowsFor(SCENE);
  const into = dropAt(rows, "q/yes", 0.5, ["q"]);
  assert.ok(into !== null);
  assert.equal(dropEdit(["q"], into).refused(SCENE), moveSteps(["q"], into.spot).refused(SCENE));
  assert.equal(dropEdit(["q"], into).refused(SCENE), "into-itself");
  const on = dropAt(rows, "z", 0.5, ["a"]);
  assert.ok(on !== null);
  const after = dropEdit(["a"], on).apply(SCENE);
  assert.deepEqual(after.steps.map((each) => each.id), ["q", "b", "c", "z", "a"]);
  assert.deepEqual(after.steps.at(-1)?.start, { with: "z" });
});

test("in any scene a drop anywhere keeps every step and what it says, or changes nothing and says why", () => {
  let done = 0;
  for (let seed = 1; seed <= 200; seed += 1) {
    const random = choicesOf(seed);
    let scene = SCENE;
    for (let each = 0; each < 20; each += 1) scene = randomEdit(scene, random).apply(scene);
    for (let each = 0; each < 10; each += 1) {
      const rows = rowsFor(scene);
      const steps = scene.steps.map((step) => step.id);
      if (rows.length === 0 || steps.length === 0) break;
      const ids = steps.filter(() => random.chance(0.3));
      const target = rows[random.int(rows.length)];
      const drop = target === undefined ? null : dropAt(rows, target.key, random.int(100) / 100, ids.length === 0 ? [steps[0] ?? ""] : ids);
      if (drop === null) continue;
      const moving = ids.length === 0 ? [steps[0] ?? ""] : ids;
      const change = dropEdit(moving, drop);
      const refused = change.refused(scene);
      if (refused !== null) continue;
      const after = change.apply(scene);
      const key = `seed ${String(seed)}, drop ${String(each)}`;
      assert.deepEqual(after.steps.map((step) => step.id).toSorted(), steps.toSorted(), key);
      for (const step of after.steps) assert.deepEqual(step.step, scene.steps.find((old) => old.id === step.id)?.step, key);
      scene = after;
      done += 1;
    }
  }
  assert.ok(done > 300, `only ${String(done)} drops were done`);
});
