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
 * Seeded tests of two people who edit one scene with the edits of the editor: no step is lost or there twice, everyone
 * comes to rest with the same scene, and what one undoes is theirs alone.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { createProjectChaos, seedRange, seedsTitle } from "@parison/module-sdk/testing";
import type { ProjectChaosOptions } from "@parison/module-sdk/testing";

import type { SceneStepJson } from "../api.ts";
import { SCENE_DOCUMENT } from "../scene/document.ts";
import type { SceneContent } from "../scene/document.ts";
import { outlineOf } from "../scene/outline.ts";
import { answersOf } from "./answers.ts";
import { copySteps, pasteSteps } from "./copy.ts";
import { randomEdit, STRANGE } from "./randomEdit.ts";
import { addStep, changeField, moveSteps, removeSteps, together } from "./steps.ts";
import type { SceneEdit } from "./edit.ts";

/** A line as it is stored. */
const LINE = { $payload: "core.cutscene:line", version: 1, data: {} };

/** The scene of the runs. */
const OPTIONS: ProjectChaosOptions<SceneContent> = {
  documentType: SCENE_DOCUMENT,
  initial: {
    key: "festival",
    cast: [],
    steps: [
      { id: "hello", step: LINE },
      { id: "wave", step: LINE, start: { with: "hello", delay: 200 } },
      { id: "ask", step: { $payload: "core.cutscene:choice", version: 1, data: { answers: [{ id: "yes" }, { id: "no" }] } } },
      { id: "dance", in: { step: "ask", outcome: "yes" }, step: LINE },
      { id: "check", step: { $payload: "core.cutscene:if", version: 1, data: {} } },
      { id: "quiet", in: { step: "check", outcome: "else" }, step: LINE },
      { id: "sky", step: STRANGE },
    ] as unknown as readonly SceneStepJson[],
  },
  edit: (content, random) => randomEdit(content, random).apply(content),
  parts: (content) => content.steps.flatMap((step) => [step.id, ...answersOf(step).map((answer) => `${step.id}/${answer.id}`)]),
  slots: (content) => content.steps.flatMap((step) => answersOf(step).map((answer) => `step.${step.id}.answer.${answer.id}`)),
  people: 2,
};

describe("two people in one scene", () => {
  const chaos = createProjectChaos(OPTIONS);
  const seeds = seedRange(1, 200, 12);

  test(`lose no step and see the same one ${seedsTitle(seeds, 200)}`, async () => {
    await chaos.check(seeds);
  });

  /**
   * Lets two people who both started from the same scene do one edit each, while neither sees the other.
   *
   * @param first - the edit of one
   * @param second - the edit of the other
   * @returns the scene everyone sees in the end
   */
  async function meet(first: SceneEdit, second: SceneEdit): Promise<SceneContent> {
    let seen: SceneContent | undefined;
    const result = await chaos.replay([
      { t: "rest" },
      { t: "change", who: 0, change: first.apply },
      { t: "change", who: 1, change: second.apply },
      { t: "rest" },
      {
        t: "change",
        who: 0,
        change: (content) => {
          seen = content;
          return content;
        },
      },
    ]);
    assert.equal(result.failure, null, JSON.stringify(result.failure));
    assert.ok(seen !== undefined);
    return seen;
  }

  test("a block one deletes while the other writes in it leaves what was written", async () => {
    const content = await meet(removeSteps(["ask"]), addStep({ id: "new", step: LINE }, { in: { step: "ask", outcome: "yes" }, after: "dance" }));
    assert.ok(!content.steps.some((step) => step.id === "ask"));
    const { steps, loose } = outlineOf(content.steps);
    assert.ok([...steps, ...loose].some((row) => row.step.id === "new"), "it is in the scene or listed as a step without a place");
  });

  test("a block one deletes while the other pastes into it leaves the copies", async () => {
    const clip = copySteps("s", OPTIONS.initial, ["hello", "wave"]);
    assert.ok(clip !== null);
    let count = 0;
    const content = await meet(removeSteps(["ask"]), pasteSteps(clip, { in: { step: "ask", outcome: "no" } }, () => `copy${String((count += 1))}`));
    const { steps, loose } = outlineOf(content.steps);
    assert.deepEqual([...steps, ...loose].map((row) => row.step.id).filter((id) => id.startsWith("copy")), ["copy1", "copy2"]);
  });

  test("one moves a step while the other changes it: both stand", async () => {
    const content = await meet(moveSteps(["hello"], { after: "check" }), changeField("hello", "speaker", "mira"));
    assert.deepEqual(content.steps.find((step) => step.id === "hello")?.step?.data, { speaker: "mira" });
    assert.equal(content.steps.filter((step) => step.id === "hello").length, 1);
  });

  test("two who put two blocks into each other lose neither", async () => {
    const content = await meet(moveSteps(["ask"], { in: { step: "check", outcome: "then" } }), moveSteps(["check"], { in: { step: "ask", outcome: "no" } }));
    assert.deepEqual(new Set(content.steps.map((step) => step.id)), new Set(OPTIONS.initial.steps.map((step) => step.id)));
    const { steps, loose } = outlineOf(content.steps);
    const shown: string[] = [];
    const walk = (rows: typeof steps): void => {
      for (const row of rows) {
        shown.push(row.step.id);
        for (const way of row.ways) walk(way.steps);
      }
    };
    walk([...steps, ...loose]);
    assert.deepEqual(new Set(shown), new Set(content.steps.map((step) => step.id)), "every step is shown somewhere");
    assert.equal(shown.length, content.steps.length);
  });

  test("one puts a step with another while the other deletes that one: it stays and starts on its own for the reader", async () => {
    const content = await meet(together("ask"), removeSteps(["hello", "wave"]));
    assert.ok(content.steps.some((step) => step.id === "ask"));
  });
});
