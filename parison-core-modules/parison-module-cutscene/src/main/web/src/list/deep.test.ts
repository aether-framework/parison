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
 * Tests the rows of steps that lie too deep to indent: each opens as its own level, and no step is hidden for good.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { choicesOf, randomEdit } from "../edit/randomEdit.ts";
import { parseScene } from "../scene/document.ts";
import type { SceneContent } from "../scene/document.ts";
import { outlineOf } from "../scene/outline.ts";
import { INDENTED, pathTo, rowsInside } from "./deep.ts";
import { rowsOf } from "./rows.ts";
import type { Row, StepRow } from "./rows.ts";

/** A line as it is stored. */
const LINE = { $payload: "core.cutscene:line", version: 1, data: {} };

/** An "if" as it is stored. */
const IF = { $payload: "core.cutscene:if", version: 1, data: {} };

/** Three "if"s one inside the other, a choice inside the third, and a line in its first answer. */
const SCENE: SceneContent = parseScene({
  key: "k",
  cast: [],
  steps: [
    { id: "s1", step: IF },
    { id: "s2", in: { step: "s1", outcome: "then" }, step: IF },
    { id: "s3", in: { step: "s2", outcome: "else" }, step: IF },
    { id: "s4", in: { step: "s3", outcome: "then" }, step: { $payload: "core.cutscene:choice", version: 1, data: { answers: [{ id: "yes" }, { id: "no" }] } } },
    { id: "s5", in: { step: "s4", outcome: "yes" }, step: LINE },
    { id: "z", step: LINE },
  ],
});

/**
 * Returns the ids of the steps among rows.
 *
 * @param rows - the rows
 * @returns the ids
 */
function ids(rows: readonly Row[]): readonly string[] {
  return rows.filter((row): row is StepRow => row.is === "step").map((row) => row.step.id);
}

test("a block inside three ways is one row, and the rows the keys move by still hold everything", () => {
  const outline = outlineOf(SCENE.steps);
  const { rows } = rowsOf(outline, new Set(), true, INDENTED);
  assert.deepEqual(ids(rows), ["s1", "s2", "s3", "s4", "z"]);
  const deep = rows.find((row): row is StepRow => row.is === "step" && row.step.id === "s4");
  assert.equal(deep?.deep, true);
  assert.equal(rows.some((row) => row.key.startsWith("s4/")), false, "nothing of the deep block is drawn inline");
  assert.deepEqual(ids(rowsOf(outline, new Set(), true).rows), ["s1", "s2", "s3", "s4", "s5", "z"]);
});

test("a deep block opened on its own stands at the first level, with its ways and their steps", () => {
  const outline = outlineOf(SCENE.steps);
  const rows = rowsInside(outline, "s4", new Set(), true);
  assert.equal(rows[0]?.key, "s4");
  assert.equal(rows[0]?.level, 1);
  assert.equal((rows[0] as StepRow).deep, false);
  assert.deepEqual(ids(rows), ["s4", "s5"]);
  assert.deepEqual(
    rows.map((row) => row.key),
    ["s4", "s4/yes", "s5", "s4/yes/end", "s4/no", "s4/no/end", "s4+"],
  );
  assert.deepEqual(rowsInside(outline, "gone", new Set(), true), []);
});

test("the path to a deep block names each block and way above it", () => {
  const path = pathTo(outlineOf(SCENE.steps), "s4");
  assert.deepEqual(
    path.map((each) => [each.step.step.id, each.way?.outcome]),
    [
      ["s1", "then"],
      ["s2", "else"],
      ["s3", "then"],
      ["s4", undefined],
    ],
  );
  assert.deepEqual(pathTo(outlineOf(SCENE.steps), "gone"), []);
});

test("in any scene every step can be reached: in the list, or by opening the deep rows one after the other", () => {
  for (let seed = 1; seed <= 200; seed += 1) {
    const random = choicesOf(seed);
    let scene = SCENE;
    for (let each = 0; each < 25; each += 1) scene = randomEdit(scene, random).apply(scene);
    const outline = outlineOf(scene.steps);
    const reached: string[] = [];
    const visit = (rows: readonly Row[], root: string | null): void => {
      for (const row of rows) {
        if (row.is !== "step" || row.step.id === root) continue;
        reached.push(row.step.id);
        if (row.deep) visit(rowsInside(outline, row.step.id, new Set(), true), row.step.id);
      }
    };
    const { rows, loose } = rowsOf(outline, new Set(), true, INDENTED);
    visit([...rows, ...loose], null);
    assert.deepEqual(reached.toSorted(), ids([...rowsOf(outline, new Set(), true).rows, ...rowsOf(outline, new Set(), true).loose]).toSorted(), `seed ${String(seed)}`);
  }
});
