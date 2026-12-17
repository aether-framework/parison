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
 * Tests that people who write one scene at the same time lose nothing: steps are added, deleted, moved into and out of
 * answers and conditions, answers come and go, requests get lost, pages are reloaded and steps are undone.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { createProjectChaos, seedRange, seedsTitle } from "@parison/module-sdk/testing";
import type { ChaosRandom, ProjectChaosOptions, ProjectChaosStep } from "@parison/module-sdk/testing";

import type { SceneStepJson } from "../api.ts";
import { isObject, SCENE_DOCUMENT } from "./document.ts";
import type { SceneContent } from "./document.ts";

/** The seeds of the runs with two people. */
const SEEDS = seedRange(1, 400, 25);

/**
 * Makes a step.
 *
 * @param id - its id
 * @param kind - the name of a kind Parison brings, or the whole id of another
 * @param data - its data
 * @param inside - where it lies; left out for the top
 * @returns the step
 */
function step(id: string, kind: string, data: unknown, inside?: SceneStepJson["in"]): SceneStepJson {
  return { id, ...(inside === undefined ? {} : { in: inside }), step: { $payload: kind.includes(":") ? kind : `core.cutscene:${kind}`, version: 1, data } };
}

/**
 * Returns the ids of the answers of a step.
 *
 * @param each - the step
 * @returns the ids; none when it is no choice
 */
function answersOf(each: SceneStepJson): readonly string[] {
  const data = each.step?.data;
  return isObject(data) && Array.isArray(data.answers) ? (data.answers as { readonly id: string }[]).map((answer) => answer.id) : [];
}

/**
 * Returns the places steps can be moved to.
 *
 * @param content - the scene
 * @param moved - the step that moves; it and what lies in it are no places
 * @returns the places, the top first
 */
function placesOf(content: SceneContent, moved?: SceneStepJson): readonly (SceneStepJson["in"] | null)[] {
  const blocked = new Set(moved === undefined ? [] : [moved.id]);
  for (let size = -1; size !== blocked.size; ) {
    size = blocked.size;
    for (const each of content.steps) if (each.in !== undefined && blocked.has(each.in.step)) blocked.add(each.id);
  }
  return [
    null,
    ...content.steps
      .filter((each) => !blocked.has(each.id))
      .flatMap((each) => (each.step?.$payload === "core.cutscene:if" ? ["then", "else"] : answersOf(each)).map((outcome) => ({ step: each.id, outcome }))),
  ];
}

/**
 * Makes the edit of a person who is in the middle of writing.
 *
 * @param content - the scene
 * @param random - the choices
 * @returns the edited scene
 */
function edit(content: SceneContent, random: ChaosRandom): SceneContent {
  const chosen = content.steps.length === 0 ? undefined : random.pick(content.steps);
  const at = random.int(content.steps.length + 1);
  const put = (list: readonly SceneStepJson[], each: SceneStepJson): SceneContent => ({ ...content, steps: [...list.slice(0, at), each, ...list.slice(at)] });
  const inside = random.pick(placesOf(content, chosen)) ?? undefined;
  const change = (update: (each: SceneStepJson) => SceneStepJson): SceneContent => ({ ...content, steps: content.steps.map((each) => (each === chosen ? update(each) : each)) });
  switch (chosen === undefined ? 0 : random.int(9)) {
    case 2: {
      // Deleting a step deletes what lies in it, as a person sees it on the screen.
      const gone = new Set([chosen?.id]);
      for (let size = 0; size !== gone.size; ) {
        size = gone.size;
        for (const each of content.steps) if (each.in !== undefined && gone.has(each.in.step)) gone.add(each.id);
      }
      return { ...content, steps: content.steps.filter((each) => !gone.has(each.id)) };
    }
    case 3:
    case 4: {
      const moved = Object.fromEntries(Object.entries({ ...chosen, in: inside }).filter(([, value]) => value !== undefined)) as unknown as SceneStepJson;
      return put(content.steps.filter((each) => each !== chosen), moved);
    }
    case 5:
      return change((each) => ({ ...each, note: `note ${String(random.int(50))}` }));
    case 6:
      return change((each) => ({ ...each, start: random.chance(0.5) ? { with: random.id(), delay: random.int(9) } : { after: random.id() } }));
    case 7:
      return change((each) => {
        const data = each.step?.data;
        if (!isObject(data) || !Array.isArray(data.answers)) return each;
        const answers = data.answers as readonly unknown[];
        return { ...each, step: { ...each.step, data: { ...data, answers: random.chance(0.3) ? answers.slice(1) : [...answers, { id: random.id() }] } } } as SceneStepJson;
      });
    default: {
      const id = random.id();
      const made = [step(id, "line", {}, inside), step(id, "choice", { answers: [{ id: random.id() }, { id: random.id() }] }, inside), step(id, "if", {}, inside), step(id, "acme.sky:fireworks", { rockets: 3 }, inside)];
      return put(content.steps, random.pick(made));
    }
  }
}

/** The scene of the runs: a line, a choice with something in it, a condition and a step of another module. */
const OPTIONS: ProjectChaosOptions<SceneContent> = {
  documentType: SCENE_DOCUMENT,
  initial: {
    key: "festival",
    cast: [{ id: "mira", who: { player: true } }],
    steps: [
      step("hello", "line", {}),
      step("ask", "choice", { answers: [{ id: "yes" }, { id: "no" }] }),
      step("dance", "line", {}, { step: "ask", outcome: "yes" }),
      step("check", "if", {}),
      step("quiet", "line", {}, { step: "check", outcome: "else" }),
      step("sky", "acme.sky:fireworks", { rockets: 12 }),
    ],
  },
  edit,
  parts: (content) => content.steps.flatMap((each) => [each.id, ...answersOf(each).map((answer) => `${each.id}/${answer}`)]),
  slots: (content) =>
    content.steps.flatMap((each) => [...(each.step?.$payload === "core.cutscene:line" ? [`step.${each.id}.text`] : []), ...answersOf(each).map((answer) => `step.${each.id}.answer.${answer}`)]),
};

/**
 * Runs two edits that meet and returns what both people see once everything is saved.
 *
 * @param mine - the edit of the first person
 * @param theirs - the edit of the second
 * @param initial - the scene they start with
 * @returns the scene and how often somebody was asked
 */
async function meet(mine: (content: SceneContent) => SceneContent, theirs: (content: SceneContent) => SceneContent, initial = OPTIONS.initial): Promise<{ readonly content: SceneContent; readonly decisions: number }> {
  let seen: SceneContent | undefined;
  const steps: readonly ProjectChaosStep<SceneContent>[] = [
    { t: "rest" },
    { t: "change", who: 0, change: mine },
    { t: "change", who: 1, change: theirs },
    { t: "rest" },
    {
      t: "change",
      who: 0,
      change: (content) => {
        seen = content;
        return content;
      },
    },
  ];
  const result = await createProjectChaos({ ...OPTIONS, initial }).replay(steps);
  assert.equal(result.failure, null);
  assert.ok(seen !== undefined);
  return { content: seen, decisions: result.stats.decisions };
}

/**
 * Makes an edit that changes one step.
 *
 * @param id - the step
 * @param fields - the new fields
 * @returns the edit
 */
function set(id: string, fields: Partial<SceneStepJson>): (content: SceneContent) => SceneContent {
  return (content) => ({ ...content, steps: content.steps.map((each) => (each.id === id ? ({ ...each, ...fields } as SceneStepJson) : each)) });
}

describe("people writing one scene", () => {
  test(`two lose no step, no answer and no text, ${seedsTitle(SEEDS, 400)}`, async () => {
    const stats = await createProjectChaos(OPTIONS).check(SEEDS);
    for (const [what, count] of Object.entries(stats)) assert.ok(count > 0, `no run had any ${what}`);
  });

  test("three lose nothing either", async () => {
    await createProjectChaos({ ...OPTIONS, people: 3 }).check(seedRange(1_001, 100, 6));
  });

  test("a step one moves while the other edits it has both, and nobody is asked", async () => {
    const { content, decisions } = await meet(set("hello", { in: { step: "ask", outcome: "no" } }), set("hello", { note: "softly" }));
    const hello = content.steps.find((each) => each.id === "hello");
    assert.deepEqual(hello?.in, { step: "ask", outcome: "no" });
    assert.equal(hello?.note, "softly");
    assert.equal(decisions, 0);
  });

  test("a step both move lands where one of them put it, never half and half", async () => {
    const mine = { step: "ask", outcome: "no" };
    const theirs = { step: "check", outcome: "then" };
    const { content, decisions } = await meet(set("dance", { in: mine }), set("dance", { in: theirs }));
    const dance = content.steps.find((each) => each.id === "dance")?.in;
    assert.ok([mine, theirs].some((place) => JSON.stringify(place) === JSON.stringify(dance)), JSON.stringify(dance));
    assert.ok(decisions > 0, "somebody is asked");
  });

  test("a target both move is where one of them put it, never where nobody did", async () => {
    const spot = (x: number, y: number, map = "one"): object => ({ map: { document: map }, x, y });
    const walk = (to: object): Partial<SceneStepJson> => ({ step: { $payload: "core.cutscene:walk", version: 1, data: { who: "mira", to } } });
    const scene = (content: SceneContent): SceneContent => ({ ...content, steps: content.steps.map((each) => (each.id === "hello" ? { ...each, ...walk(spot(5, 5)) } : each)) });
    for (const [mine, theirs] of [[spot(8, 5), spot(5, 9)], [spot(5, 5, "two"), spot(5, 9)]] as const) {
      const { content, decisions } = await meet(set("hello", walk(mine)), set("hello", walk(theirs)), scene(OPTIONS.initial));
      const to = JSON.stringify((content.steps.find((each) => each.id === "hello")?.step?.data as { readonly to: unknown }).to);
      assert.ok([mine, theirs].some((place) => JSON.stringify(place) === to), to);
      assert.ok(decisions > 0, "somebody is asked");
    }
  });

  test("a step both give another start has the start of one of them", async () => {
    const { content } = await meet(set("sky", { start: { with: "hello", delay: 5 } }), set("sky", { start: { after: "ask" } }));
    const start = JSON.stringify(content.steps.find((each) => each.id === "sky")?.start);
    assert.ok(start === '{"with":"hello","delay":5}' || start === '{"after":"ask"}', start);
  });

  test("what one adds to a choice the other deletes is still in the scene", async () => {
    const { content } = await meet(
      (scene) => ({ ...scene, steps: scene.steps.filter((each) => each.id !== "ask" && each.id !== "dance") }),
      (scene) => ({ ...scene, steps: [...scene.steps, step("late", "line", {}, { step: "ask", outcome: "no" })] }),
    );
    assert.ok(content.steps.some((each) => each.id === "late"));
  });
});
