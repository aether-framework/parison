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
 * Tests that an edit does what it says and nothing else, with edits picked at random and with the cases that are easy to
 * get wrong.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { SceneStepJson } from "../api.ts";
import type { SceneContent } from "../scene/document.ts";
import { outlineOf } from "../scene/outline.ts";
import { addAnswer, answersOf, removeAnswer } from "./answers.ts";
import { copySteps, pasteSteps, readClip } from "./copy.ts";
import type { SceneEdit } from "./edit.ts";
import { stepsIn, withInner } from "./place.ts";
import { choicesOf, randomEdit, STRANGE } from "./randomEdit.ts";
import { startOf, Starts } from "./start.ts";
import { addStep, apart, changeField, changeProperty, changeStep, dissolveStep, moveSteps, removeSteps, together } from "./steps.ts";
import { without } from "./without.ts";

/**
 * Makes a step.
 *
 * @param id - its id
 * @param more - its place, its start and what it does; a line by default
 * @returns the step
 */
function step(id: string, more: Partial<SceneStepJson> & Readonly<Record<string, unknown>> = {}): SceneStepJson {
  return { id, step: { $payload: "core.cutscene:line", version: 1, data: {} }, ...more } as SceneStepJson;
}

/**
 * Makes a scene.
 *
 * @param steps - its steps
 * @returns the scene
 */
function scene(...steps: readonly SceneStepJson[]): SceneContent {
  return { key: "k", cast: [], steps };
}

/** A condition. */
const IF = { step: { $payload: "core.cutscene:if", version: 1, data: {} } };

/**
 * Tells a scene in one line: each step with what it starts with, and what lies in it.
 *
 * @param content - the scene
 * @returns such as `a b+a c(then:d else:)`
 */
function told(content: SceneContent): string {
  const { steps, loose } = outlineOf(content.steps);
  const tell = (rows: typeof steps): string =>
    rows
      .map(({ step: each, ways }) => {
        const start = startOf(each);
        const on = start === null ? "" : `${start.with === undefined ? `>${String(start.after)}` : `+${start.with}`}${start.delay === undefined ? "" : `@${String(start.delay)}`}`;
        return `${each.id}${on}${ways.length === 0 ? "" : `(${ways.map((way) => `${way.outcome}:${tell(way.steps)}`).join(" ")})`}`;
      })
      .join(" ");
  return `${tell(steps)}${loose.length === 0 ? "" : ` | ${tell(loose)}`}`;
}

/**
 * Freezes a value and everything in it, so that an edit that writes into it throws.
 *
 * @typeParam T - the value
 * @param value - the value
 * @returns the value
 */
function frozen<T>(value: T): T {
  if (typeof value === "object" && value !== null && !Object.isFrozen(value)) {
    Object.freeze(value);
    for (const each of Object.values(value)) frozen(each);
  }
  return value;
}

/**
 * Checks what holds for every edit.
 *
 * @param before - the scene before
 * @param after - the scene after
 * @param done - the edit
 */
function check(before: SceneContent, after: SceneContent, done: SceneEdit): void {
  const ids = after.steps.map((each) => each.id);
  assert.equal(new Set(ids).size, ids.length, "every step is there once");
  assert.deepEqual(outlineOf(after.steps).loose, [], "every step has a place");
  assert.equal(after === before, done.refused(before) !== null, "a refusal changes nothing and says so");
  assert.deepEqual(done.apply(before), after, "the same edit gives the same scene");
  const starts = new Starts(after.steps);
  const old = new Starts(before.steps);
  for (const each of after.steps) {
    const start = startOf(each);
    if (start !== null) assert.ok(starts.holds(each, start.with ?? start.after ?? ""), `${each.id} starts with a step above it in its place`);
    const origin = old.byId.get(each.id);
    if (origin === undefined) continue;
    assert.equal(each.step?.$payload, origin.step?.$payload);
    if (done.name !== "change" && each.step?.$payload === STRANGE.$payload) assert.equal(JSON.stringify(each.step), JSON.stringify(origin.step), "what nobody knows stays byte for byte");
  }
  if (done.name === "add") {
    assert.deepEqual(after.steps.filter((each) => old.byId.has(each.id)), before.steps, "adding a step changes no other");
    for (const each of after.steps) if (old.byId.has(each.id)) assert.equal(each, old.byId.get(each.id));
  }
  if (done.name === "move") assert.deepEqual(new Set(ids), new Set(before.steps.map((each) => each.id)), "moving keeps every step");
}

describe("an edit", () => {
  for (let first = 1; first <= 400; first += 100) {
    test(`of any kind keeps the scene whole, seeds ${String(first)} to ${String(first + 99)}`, () => {
      for (let seed = first; seed < first + 100; seed += 1) {
        const random = choicesOf(seed);
        let now = frozen(scene(step("hello"), step("sky", { step: STRANGE })));
        const told: string[] = [];
        for (let count = 0; count < 60; count += 1) {
          const next = randomEdit(now, random);
          told.push(`${next.name} ${JSON.stringify(now.steps)}`);
          const after = frozen(next.apply(now));
          try {
            check(now, after, next);
          } catch (broken) {
            throw new Error(`seed ${String(seed)}, edit ${String(count)}: ${told.at(-1) ?? ""}\n-> ${JSON.stringify(after.steps)}`, { cause: broken });
          }
          now = after;
        }
      }
    });
  }

  test("a step cannot lie in itself, however deep", () => {
    const content = scene(step("a", IF), step("b", { ...IF, in: { step: "a", outcome: "then" } }), step("c", { in: { step: "b", outcome: "else" } }));
    for (const holder of ["a", "b"]) {
      const moved = moveSteps(["a"], { in: { step: holder, outcome: "then" } });
      assert.equal(moved.refused(content), "into-itself");
      assert.equal(moved.apply(content), content);
    }
    assert.equal(told(moveSteps(["c"], { in: { step: "a", outcome: "else" } }).apply(content)), "a(then:b(then: else:) else:c)");
  });

  test("a step in a block that is gone moves back into the scene", () => {
    const content = scene(step("a"), step("late", { in: { step: "gone", outcome: "then" } }));
    assert.equal(told(moveSteps(["late"], { after: null }).apply(content)), "late a");
  });

  test("the deepest place holds nothing deeper", () => {
    const holders = Array.from({ length: 8 }, (_, index) => step(`h${String(index)}`, { ...IF, ...(index === 0 ? {} : { in: { step: `h${String(index - 1)}`, outcome: "then" } }) }));
    const content = scene(...holders, step("x", IF), step("y", { in: { step: "x", outcome: "then" } }));
    assert.equal(addStep(step("z") as never, { in: { step: "h7", outcome: "then" } }).refused(content), null);
    assert.equal(moveSteps(["x"], { in: { step: "h7", outcome: "then" } }).refused(content), "too-deep");
    const clip = copySteps("s", content, ["x"]);
    assert.ok(clip !== null);
    assert.equal(pasteSteps(clip, { in: { step: "h7", outcome: "then" } }, () => crypto.randomUUID()).refused(content), "too-deep");
  });

  test("steps that start together stay together without the first", () => {
    const content = scene(step("a"), step("b", { start: { with: "a", delay: 200 } }), step("c", { start: { with: "a", delay: 500 } }), step("d", { start: { after: "b" } }), step("e"));
    assert.equal(told(removeSteps(["a"]).apply(content)), "b c+b@300 d>b e");
    assert.equal(told(moveSteps(["a"], { after: "e" }).apply(content)), "b c+b@300 d>b e a");
    assert.equal(told(removeSteps(["b"]).apply(content)), "a c+a@500 d+a@200 e");
    assert.equal(told(moveSteps(["c"], { after: "e" }).apply(content)), "a b+a@200 d>b e c");
    assert.equal(told(moveSteps(["a", "b", "c", "d"], { after: "e" }).apply(content)), "e a b+a@200 c+a@500 d>b");
  });

  test("a step moved among others starts on its own, and one moved within its group stays in it", () => {
    const content = scene(step("a"), step("b", { start: { with: "a" } }), step("c", { start: { with: "a" } }), step("d"));
    assert.equal(told(moveSteps(["c"], { after: "a" }).apply(content)), "a c+a b+a d");
    assert.equal(told(together("d").apply(content)), "a b+a c+a d+a");
    assert.equal(told(apart("b").apply(content)), "a b c+b d");
    assert.equal(together("a").refused(content), "not-together");
  });

  test("a block can go and leave what is in it", () => {
    const content = scene(step("a"), step("q", IF), step("y", { in: { step: "q", outcome: "then" } }), step("n", { ...IF, in: { step: "q", outcome: "else" } }), step("m", { in: { step: "n", outcome: "then" } }), step("z"));
    assert.equal(told(dissolveStep("q", ["then", "else"]).apply(content)), "a y n(then:m else:) z");
    assert.equal(told(dissolveStep("q", ["else", "then"]).apply(content)), "a n(then:m else:) y z");
    assert.equal(told(removeSteps(["q"]).apply(content)), "a z");
  });

  test("what is pasted or written into a block that is gone comes last in the scene", () => {
    const content = scene(step("a", IF), step("b", { in: { step: "a", outcome: "then" } }), step("c"));
    const clip = copySteps("s", content, ["b"]);
    assert.ok(clip !== null);
    const spot = { in: { step: "a", outcome: "then" }, after: "b" };
    const without = removeSteps(["a"]).apply(content);
    const pasted = pasteSteps(clip, spot, () => "new");
    assert.equal(pasted.refused(without), null);
    assert.equal(told(pasted.apply(without)), "c new");
    assert.equal(told(addStep(step("w") as never, spot).apply(without)), "c w");
  });

  test("a copy has new ids everywhere, keeps what it does not know and names the texts to copy", () => {
    const choice = { step: { $payload: "core.cutscene:choice", version: 1, data: { answers: [{ id: "yes", color: "red" }, { id: "no" }], mood: 3 } }, shiny: true };
    const content = scene(step("q", choice), step("y", { in: { step: "q", outcome: "yes" } }), step("y2", { in: { step: "q", outcome: "yes" }, start: { with: "y", odd: 1 } }), step("sky", { step: STRANGE, start: { with: "q" } }));
    const clip = copySteps("doc", content, ["q", "y", "sky"], (name) => (name === "step.q.answer.yes" ? { text: "Yes!", row: { table: { document: "t" }, entry: "e" } } : null));
    assert.ok(clip !== null);
    assert.deepEqual(readClip(JSON.stringify(clip)), clip);
    let count = 0;
    const paste = pasteSteps(clip, {}, () => `n${String((count += 1))}`);
    const after = paste.apply(content);
    assert.deepEqual(after.steps.slice(0, 4), content.steps);
    const [question, first, second, sky] = after.steps.slice(4);
    assert.ok(question !== undefined && first !== undefined && second !== undefined && sky !== undefined);
    assert.deepEqual(paste.mark, [question.id, sky.id]);
    assert.equal((question as unknown as { shiny: boolean }).shiny, true);
    const answers = answersOf(question);
    assert.deepEqual(answers.map((answer) => without(answer, "id")), [{ color: "red" }, {}]);
    assert.deepEqual(first.in, { step: question.id, outcome: answers[0]?.id });
    assert.deepEqual((second as { start?: unknown }).start, { odd: 1, with: first.id });
    assert.equal(JSON.stringify(sky.step), JSON.stringify(STRANGE));
    const all = after.steps.flatMap((each) => [each.id, ...answersOf(each).map((answer) => answer.id)]);
    assert.equal(new Set(all).size, all.length);
    assert.deepEqual(paste.texts, [{ to: `step.${question.id}.answer.${answers[0]?.id ?? ""}`, text: { text: "Yes!", row: { table: { document: "t" }, entry: "e" } } }]);
    assert.equal(paste.refused(after), "nothing", "the same paste twice is one paste");
  });

  test("pasting into another scene brings the people along who are not in it", () => {
    const from = { ...scene(step("a", { step: { $payload: "core.cutscene:line", version: 1, data: { speaker: "mira" } } })), cast: [{ id: "mira", who: { extra: "Mira" } }, { id: "tom", who: { player: true } }] };
    const clip = copySteps("from", from, ["a"]);
    assert.ok(clip !== null);
    const after = pasteSteps(clip, {}, () => "n").apply(scene());
    assert.deepEqual(after.cast, [from.cast[0]]);
    assert.equal(after.steps.length, 1);
  });

  test("text that is no copy of steps is not read as one", () => {
    for (const text of ["", "hello", '{"parison":"core.cutscene/steps"}', '{"parison":"core.cutscene/steps","version":2,"scene":"a","steps":[{"id":"a"}]}', '{"parison":"core.cutscene/steps","version":1,"scene":"a","steps":[{"id":"a"},{"id":"a"}]}', "core.cutscene/steps {"]) assert.equal(readClip(text), null);
  });

  test("changing a step keeps its id, its place and fields nobody knows", () => {
    const content = scene(step("a", { odd: [1], step: { $payload: "core.cutscene:wait", version: 1, data: { millis: 1, odd: 2 } } } as never), step("b"));
    const after = changeField("a", "millis", 500).apply(content);
    assert.deepEqual(after.steps[0], { id: "a", odd: [1], step: { $payload: "core.cutscene:wait", version: 1, data: { millis: 500, odd: 2 } } });
    assert.equal(after.steps[1], content.steps[1]);
    assert.equal(changeField("a", "millis", 1).refused(content), "nothing");
    assert.equal(changeProperty("a", "note", "n").refused(scene()), "gone");
    assert.deepEqual(changeStep("a", () => ({ id: "b", in: { step: "b", outcome: "x" } })).apply(content).steps[0], { id: "a" });
  });

  test("an answer goes with what is in it, and a choice has eight at most", () => {
    const content = scene(step("q", { step: { $payload: "core.cutscene:choice", version: 1, data: { answers: [{ id: "yes" }, { id: "no" }] } } }), step("y", { in: { step: "q", outcome: "yes" } }), step("n", { in: { step: "q", outcome: "no" } }));
    assert.equal(told(removeAnswer("q", "yes").apply(content)), "q(no:n)");
    assert.equal(told(addAnswer("q", { id: "maybe" }, "yes").apply(content)), "q(yes:y maybe: no:n)");
    let full = content;
    for (let index = 0; index < 6; index += 1) full = addAnswer("q", { id: String(index) }).apply(full);
    assert.equal(addAnswer("q", { id: "ninth" }).refused(full), "too-many-answers");
  });

  test("damaged entries stay where they are", () => {
    const content = scene(step("a"), null as never, step("b"));
    const after = moveSteps(["b"], { after: null }).apply(content);
    assert.deepEqual(after.steps, [content.steps[2], content.steps[0], null]);
    assert.equal(withInner(content.steps, ["a"]).size, 1);
    assert.equal(stepsIn(content.steps, undefined).length, 2);
  });
});
