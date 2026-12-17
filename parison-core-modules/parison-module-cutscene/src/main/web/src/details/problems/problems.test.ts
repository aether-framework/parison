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
 * Tests that what is open is told apart from what is broken, that one cause is one problem, and that nothing is said
 * about what could not be read.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { SceneStepJson } from "../../api.ts";
import { choicesOf, randomEdit } from "../../edit/randomEdit.ts";
import { CORE_KINDS } from "../../scene/coreKinds.ts";
import type { SceneContent } from "../../scene/document.ts";
import { outlineOf } from "../../scene/outline.ts";
import { addMoment, MOMENTS, stepsOf } from "../../start/moments.ts";
import type { TimedStep, Timeline } from "../../timeline/timeline.ts";
import { adoptStranger, beginsUnseen, holesOf, problemsOf } from "./problems.ts";
import type { Known, Problem } from "./problems.ts";

/** The kinds of steps by type. */
const KINDS = new Map(CORE_KINDS.map((kind) => [kind.type, kind]));

/** A project in which everything is there. */
const FINE: Known = { allKinds: true, character: () => "ready", map: () => true, place: () => true };

/** A project of which nothing could be read. */
const UNREAD: Known = { allKinds: false, character: () => null, map: () => null, place: () => null };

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

/**
 * Makes a spot at a named place.
 *
 * @param object - the place
 * @returns the spot
 */
function at(object: string): object {
  return { at: "place", location: { map: { document: "village" }, object } };
}

/**
 * Makes a scene.
 *
 * @param steps - its steps
 * @param more - everything else
 * @returns the scene
 */
function scene(steps: readonly SceneStepJson[], more: object = {}): SceneContent {
  return { key: "k", cast: [{ id: "tom", who: { character: { document: "doc-tom" } } }, { id: "me", who: { player: true } }], steps, ...more } as unknown as SceneContent;
}

/**
 * Finds what is broken.
 *
 * @param content - the scene
 * @param known - what is known of the project
 * @returns the problems
 */
function broken(content: SceneContent, known: Known = FINE): readonly Problem[] {
  return problemsOf(content, outlineOf(content.steps), KINDS, known);
}

describe("what is open", () => {
  test("is asked for in reading order, and a finished step asks for nothing", () => {
    const content = scene([step("a", "walk", {}), step("b", "walk", { who: "tom", to: at("well") }), step("c", "turn", { who: "tom" }), step("d", "turn", { who: "tom", toward: { at: "near", who: "me" } })], { trigger: { kind: "talk" } });
    assert.deepEqual(
      holesOf(content, KINDS).map((hole) => [hole.step, hole.field, hole.asks]),
      [
        [null, "who", "who"],
        ["a", "who", "who"],
        ["a", "to", "where"],
        ["c", "facing", "where"],
      ],
    );
    assert.deepEqual(broken(content), [], "what is open is not broken");
  });

  test("a line without a speaker is told by the narrator, and a choice without answers asks in its own place", () => {
    assert.deepEqual(holesOf(scene([step("a", "line", {}), step("q", "choice", {}), step("s", "line", { speaker: "" })]), KINDS), []);
  });

  test("the camera comes back without being asked where to, but only when it was away", () => {
    assert.deepEqual(holesOf(scene([step("a", "camera", { to: at("well") }), step("b", "camera", {})]), KINDS), []);
    assert.deepEqual(holesOf(scene([step("b", "camera", {})]), KINDS).map((hole) => hole.asks), ["where"]);
  });

  test("a step nobody knows asks for nothing", () => {
    assert.deepEqual(holesOf(scene([step("x", "acme.sky:fireworks", {})]), KINDS), []);
  });
});

describe("what is broken", () => {
  test("a character who is gone is one problem, however many steps name them", () => {
    const content = scene([step("a", "line", { speaker: "tom" }), step("b", "leave", { who: "tom" }), step("c", "line", {}), step("d", "turn", { who: "me", toward: { at: "near", who: "tom" } })]);
    assert.deepEqual(broken(content, { ...FINE, character: () => "missing" }), [{ id: "character:tom", is: "character_missing", steps: ["a", "b", "d"], about: "tom" }]);
  });

  test("a place that is gone is one problem, and a map that is gone takes its places along", () => {
    const content = scene([step("a", "walk", { who: "tom", to: at("well") }), step("b", "walk", { who: "me", to: at("well") }), step("c", "walk", { who: "me", to: at("gate") })], { map: { document: "village" } });
    assert.deepEqual(broken(content, { ...FINE, place: (_map, object) => object !== "well" }).map((each) => [each.is, each.steps]), [["place", ["a", "b"]]]);
    assert.deepEqual(broken(content, { ...FINE, map: () => false, place: () => false }).map((each) => each.is), ["map"]);
  });

  test("nothing is said about what could not be read", () => {
    const content = scene([step("a", "walk", { who: "tom", to: at("well") }), step("x", "acme.sky:fireworks", { who: "nobody" })], { map: { document: "village" } });
    assert.deepEqual(broken(content, UNREAD), []);
  });

  test("steps of a module that is not there are one problem and never read", () => {
    const content = scene([step("x", "acme.sky:fireworks", { who: "nobody" }), step("y", "acme.sky:smoke", {})]);
    assert.deepEqual(broken(content), [{ id: "module:acme.sky", is: "module", steps: ["x", "y"], about: "acme.sky" }]);
  });

  test("a step that lost its place, one that waits for nobody, somebody twice and a wild flash are found", () => {
    const content = scene(
      [step("a", "line", {}, { in: { step: "gone", outcome: "yes" } }), step("b", "line", {}, { start: { with: "never" } }), step("f", "flash", { times: 4 }), step("g", "flash", { times: 6 }, { length: 2_000 }), step("h", "flash", { times: 3 })],
      { cast: [{ id: "m1", who: { player: true } }, { id: "m2", who: { player: true } }] },
    );
    assert.deepEqual(broken(content).map((each) => each.id).sort(), ["flash:f", "loose:a", "start:b", "twice:m2"]);
  });

  test("flashes one right after the other are counted together, and each says how often it may flash beside the others", () => {
    const content = scene([step("a", "flash", { times: 2 }, { length: 300 }), step("b", "flash", { times: 2 }, { length: 300 }), step("w", "wait", { millis: 2_000 }), step("c", "flash", { times: 3 }, { length: 300 })]);
    const time = (millis: number): TimedStep["from"] => ({ known: true, stretch: 0, millis });
    const timed = (from: number, length: number): TimedStep => ({ from: time(from), to: time(from + length), length: { known: true, millis: length }, reached: true, waitsFor: [], ways: [], before: {}, assumes: [], rests: [] });
    const timeline = { of: "t", steps: { a: timed(0, 300), b: timed(300, 300), w: timed(600, 2_000), c: timed(2_600, 300) }, order: ["a", "b", "w", "c"] } as unknown as Timeline;
    const found = broken(content, { ...FINE, timeline }).filter((each) => each.is === "flash" || each.is === "flashTogether");
    assert.deepEqual(found, [
      { id: "flash:a", is: "flashTogether", steps: ["a"], times: 1 },
      { id: "flash:b", is: "flashTogether", steps: ["b"], times: 1 },
    ]);
    assert.deepEqual(broken(content).filter((each) => each.is === "flash" || each.is === "flashTogether"), [], "without a timeline each counts alone");
  });

  test("somebody who is not in the cast is handed over in every step at once, and a cast member never is", () => {
    const content = scene([step("a", "line", { speaker: "ghost" }), step("b", "walk", { who: "ghost", to: { at: "near", who: "ghost" } }), step("x", "acme.sky:fireworks", { who: "ghost" })]);
    assert.deepEqual(broken(content, { ...FINE, allKinds: false }).map((each) => [each.is, each.steps]), [["stranger", ["a", "b"]]]);
    const after = adoptStranger("ghost", "tom", KINDS).apply(content);
    assert.deepEqual(broken(after, { ...FINE, allKinds: false }), []);
    assert.equal(after.steps[2], content.steps[2]);
    assert.equal(adoptStranger("tom", "me", KINDS).refused(content), "changed");
    assert.equal(adoptStranger("ghost", "nobody", KINDS).refused(content), "nobody");
  });

  test("every moment a scene can begin with leaves things open and nothing broken", () => {
    for (const moment of MOMENTS) {
      let id = 0;
      const content = addMoment(stepsOf(moment, KINDS, () => `n${String((id += 1))}`)).apply(scene([]));
      assert.deepEqual(broken(content), [], moment);
    }
  });

  test("a memory that nothing announces is told, and one with a fade or another look is not", () => {
    const memory = step("m", "memory", {});
    const inside = { in: { step: "m", outcome: "inside" } };
    assert.equal(beginsUnseen(scene([step("a", "line", {}), memory, step("b", "line", {}, inside)]), memory), true);
    assert.equal(beginsUnseen(scene([step("a", "fade", {}), memory]), memory), false);
    assert.equal(beginsUnseen(scene([memory, step("b", "fade", {}, inside)]), memory), false);
    const worn = step("m", "memory", { looks: { tom: "young" } });
    assert.equal(beginsUnseen(scene([worn]), worn), false);
  });

  test("no scene, however odd, stops the search", () => {
    const odd = scene([null, { id: "a" }, { id: "b", step: null }, step("c", "walk", 7), step("d", "flash", { times: "x" }), step("e", "memory", { looks: 3, places: [] })] as unknown as SceneStepJson[], { cast: [null, { id: "q" }], trigger: 5, map: 3 });
    assert.doesNotThrow(() => [holesOf(odd, KINDS), broken(odd)]);
    for (let seed = 1; seed <= 50; seed += 1) {
      const random = choicesOf(seed);
      let content = scene([]);
      for (let turn = 0; turn < 20; turn += 1) content = randomEdit(content, random).apply(content);
      const ids = new Set(content.steps.map((each) => each.id));
      for (const each of broken(content)) for (const of of each.steps) assert.ok(ids.has(of), `seed ${String(seed)}`);
    }
  });
});
