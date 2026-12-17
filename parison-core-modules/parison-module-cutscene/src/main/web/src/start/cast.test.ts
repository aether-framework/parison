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
 * Tests that changing the cast, what starts a scene and what a step does touches nothing else: no step is lost, nothing
 * of an unknown kind changes, and a value never lands where it was not meant.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { SceneStepJson } from "../api.ts";
import { changeData, changeWhen } from "../details/kindData.ts";
import type { SceneEdit } from "../edit/edit.ts";
import { choicesOf } from "../edit/randomEdit.ts";
import { CORE_KINDS } from "../scene/coreKinds.ts";
import type { SceneContent } from "../scene/document.ts";
import { outlineOf } from "../scene/outline.ts";
import { changeMember, memberOf, removeMember, usesOf } from "./cast.ts";
import type { Leaving } from "./cast.ts";
import { addMoment, MOMENTS, stepsOf } from "./moments.ts";
import { peopleOf } from "./people.ts";
import { changeTrigger, chooseTrigger, openIn, triggerOf } from "./trigger.ts";

/** The kinds of steps by type. */
const KINDS = new Map(CORE_KINDS.map((kind) => [kind.type, kind]));

/**
 * Makes a step.
 *
 * @param id - its id
 * @param kind - its kind
 * @param data - what it does
 * @param more - its place and everything else
 * @returns the step
 */
function step(id: string, kind: string, data: unknown, more: object = {}): SceneStepJson {
  return { id, ...more, step: { $payload: kind.includes(":") ? kind : `core.cutscene:${kind}`, version: 1, data } };
}

/** A step of a module that is not there, which names people in its own way. */
const FIREWORKS = step("sky", "acme.sky:fireworks", { who: "mira", z: [1, { b: null, a: "ß" }], looks: { mira: "x" } });

/** A scene in which Mira is everywhere she can be. */
const SCENE = {
  key: "letter",
  trigger: { kind: "talk", who: "mira", once: true, acme: 7 },
  cast: [
    { id: "mira", who: { character: { document: "doc-mira" } }, look: "coat", mood: "calm" },
    { id: "tom", who: { extra: "Tom" }, from: { at: "near", who: "mira" } },
    { id: "me", who: { player: true } },
  ],
  steps: [
    step("hello", "line", { speaker: "mira", extra: 1 }),
    step("go", "walk", { who: "mira", to: { at: "near", who: "tom" }, pace: 80 }, { note: "slow" }),
    step("come", "walk", { who: "tom", to: { at: "near", who: "mira", direction: { x: 1, y: 0 } } }),
    step("then", "memory", { name: "Back then", looks: { mira: "young", tom: "old" }, places: { mira: { at: "near", who: "tom" }, tom: { at: "near", who: "mira" } } }),
    step("in", "line", { speaker: "mira" }, { in: { step: "then", outcome: "inside" } }),
    FIREWORKS,
    step("bye", "leave", { who: "mira" }, { start: { with: "come" } }),
  ],
} as unknown as SceneContent;

/**
 * Does an edit that has to work.
 *
 * @param scene - the scene
 * @param edits - the edits
 * @returns the scene afterward
 */
function done(scene: SceneContent, ...edits: readonly SceneEdit[]): SceneContent {
  return edits.reduce((now, each) => {
    assert.equal(each.refused(now), null);
    return each.apply(now);
  }, scene);
}

/**
 * Returns what a step stores.
 *
 * @param scene - the scene
 * @param id - the step
 * @returns its fields
 */
function data(scene: SceneContent, id: string): unknown {
  return scene.steps.find((each) => each.id === id)?.step?.data;
}

describe("somebody who goes", () => {
  test("is counted everywhere they are named, and nowhere in a step nobody can read", () => {
    const uses = usesOf(SCENE, "mira", KINDS);
    assert.deepEqual(uses, { steps: ["hello", "go", "come", "then", "in", "bye"], own: ["hello", "go", "in", "bye"], starts: true, beside: ["tom"] });
  });

  test("hands everything to the one who takes over", () => {
    const after = done(SCENE, removeMember("mira", { steps: "to", to: "tom" }, KINDS));
    assert.deepEqual(data(after, "hello"), { speaker: "tom", extra: 1 });
    assert.deepEqual(data(after, "come"), { who: "tom", to: { at: "near", who: "tom", direction: { x: 1, y: 0 } } });
    assert.deepEqual((data(after, "then") as { readonly looks: unknown }).looks, { tom: "old" }, "what Tom had already stays his");
    assert.equal(triggerOf(after)?.who, "tom");
    assert.equal((memberOf(after, "tom") as { readonly from?: unknown }).from, undefined, "nobody stands beside themselves");
    assert.equal(after.steps.length, SCENE.steps.length);
  });

  test("leaves open steps with everything else in them", () => {
    const after = done(SCENE, removeMember("mira", { steps: "open" }, KINDS));
    assert.deepEqual(data(after, "go"), { to: { at: "near", who: "tom" }, pace: 80 });
    assert.equal(after.steps[1]?.note, "slow");
    assert.deepEqual(data(after, "come"), { who: "tom" });
    assert.deepEqual(triggerOf(after), { kind: "talk", once: true, acme: 7 });
    assert.equal(after.steps.length, SCENE.steps.length);
  });

  test("takes only their own steps along when asked to", () => {
    const after = done(SCENE, removeMember("mira", { steps: "delete" }, KINDS));
    assert.deepEqual(after.steps.map((each) => each.id), ["come", "then", "sky"]);
  });

  test("is refused when the one who takes over is gone by now", () => {
    const without = done(SCENE, removeMember("tom", { steps: "open" }, KINDS));
    assert.equal(removeMember("mira", { steps: "to", to: "tom" }, KINDS).refused(without), "nobody");
    assert.equal(removeMember("tom", { steps: "open" }, KINDS).refused(without), "nobody");
    assert.equal(changeMember("tom", "after", "stays").refused(without), "nobody");
  });

  test("never changes a step of a module that is not there, whatever happens to the cast", () => {
    for (let seed = 1; seed <= 200; seed += 1) {
      const random = choicesOf(seed);
      let scene = SCENE;
      for (let turn = 0; turn < 6 && scene.cast.length > 1; turn += 1) {
        const { id } = random.pick(scene.cast);
        const other = random.pick(scene.cast.filter((member) => member.id !== id)).id;
        const leaving = random.pick<Leaving>([{ steps: "open" }, { steps: "delete" }, { steps: "to", to: other }]);
        const edit = random.chance(0.6) ? removeMember(id, leaving, KINDS) : changeMember(id, "who", { extra: random.id() });
        const before = scene;
        scene = edit.apply(scene);
        assert.equal(scene.steps.find((each) => each.id === "sky"), FIREWORKS, `seed ${String(seed)}`);
        if (leaving.steps !== "delete") assert.equal(scene.steps.length, before.steps.length, `seed ${String(seed)}`);
        const known = new Set(scene.cast.map((member) => member.id));
        for (const each of scene.steps) for (const member of peopleOf(each, KINDS)) assert.ok(known.has(member), `seed ${String(seed)}: ${each.id} names ${member}`);
      }
    }
  });
});

describe("changing somebody", () => {
  test("swaps who it is for every step at once and keeps the rest", () => {
    const after = done(SCENE, changeMember("mira", "who", { extra: "Anna" }));
    assert.deepEqual(after.cast[0], { id: "mira", who: { extra: "Anna" }, mood: "calm" });
    assert.equal(after.steps, SCENE.steps);
  });
});

describe("what starts the scene", () => {
  test("keeps the condition and what nobody knows when another way is chosen", () => {
    const after = done(SCENE, changeTrigger("talk", "when", { all: [] }), chooseTrigger("enter"));
    assert.deepEqual(triggerOf(after), { kind: "enter", once: true, acme: 7, when: { all: [] } });
    assert.equal(openIn(triggerOf(after) ?? { kind: "" }), "place");
    assert.equal(triggerOf(done(after, chooseTrigger(null))), null);
  });

  test("refuses a value for a way somebody replaced meanwhile", () => {
    const after = done(SCENE, chooseTrigger("after"));
    assert.equal(changeTrigger("talk", "who", "tom").refused(after), "changed");
  });
});

describe("the form of a step", () => {
  test("changes one field and keeps every other", () => {
    const after = done(SCENE, changeData("hello", "core.cutscene:line", { path: ["speaker"], value: "tom" }));
    assert.deepEqual(data(after, "hello"), { speaker: "tom", extra: 1 });
  });

  test("never writes into a step that became another kind, or is gone", () => {
    const edit = changeData("go", "core.cutscene:walk", { path: ["pace"], value: 5 });
    const other = { ...SCENE, steps: SCENE.steps.map((each) => (each.id === "go" ? step("go", "wait", { millis: 5 }) : each)) };
    assert.equal(edit.refused(other), "changed");
    assert.equal(edit.refused({ ...SCENE, steps: [] }), "gone");
    const broken = { ...SCENE, steps: [step("go", "walk", "broken")] };
    assert.equal(edit.refused(broken), "changed", "what cannot be read is not written over");
  });

  test("turns somebody to a side or to somebody, never both", () => {
    const turning = { ...SCENE, steps: [step("turn", "turn", { who: "tom", facing: "NORTH" })] };
    const after = done(turning, changeData("turn", "core.cutscene:turn", { path: ["toward"], value: { at: "near", who: "mira" } }));
    assert.deepEqual(data(after, "turn"), { who: "tom", toward: { at: "near", who: "mira" } });
  });

  test("says when a step happens at all, and takes it away again", () => {
    const after = done(SCENE, changeWhen("go", { flag: "x" }));
    assert.deepEqual(after.steps[1]?.when, { flag: "x" });
    assert.deepEqual(done(after, changeWhen("go", undefined)).steps[1], SCENE.steps[1]);
  });
});

describe("a moment", () => {
  test("puts two to four steps in one piece where it was asked for, without a name or a word", () => {
    for (const moment of MOMENTS) {
      const made = stepsOf(moment, KINDS, choicesOf(1).id);
      assert.ok(made.length >= 2 && made.length <= 4, moment);
      const ids = choicesOf(2);
      const steps = stepsOf(moment, KINDS, ids.id);
      const after = done(SCENE, addMoment(steps, { after: "hello" }));
      const outline = outlineOf(after.steps);
      assert.equal(outline.loose.length, 0, moment);
      assert.equal(after.steps[1]?.id, steps[0]?.id, moment);
      for (const each of steps) {
        assert.ok(KINDS.has(each.step?.$payload ?? ""), moment);
        assert.equal(peopleOf(each, KINDS).size, 0);
      }
      assert.deepEqual(after.steps.filter((each) => !steps.some((one) => one.id === each.id)), SCENE.steps, "no other step changes");
    }
  });
});
