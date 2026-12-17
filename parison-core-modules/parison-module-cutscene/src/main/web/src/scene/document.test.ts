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
 * Tests what merges as one value in a scene, and which ids are refused.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { describe, test } from "node:test";

import type { JsonPath } from "@parison/module-sdk";

import { isOneSceneValue, isPartId, parseScene, sceneProblems } from "./document.ts";

/** The place of what the step `a` does. */
const PAYLOAD: JsonPath = ["steps", { id: "a" }, "step"];

/** The place of the data of the step `a`. */
const DATA: JsonPath = [...PAYLOAD, "data"];

/**
 * Asks whether an object both sides changed is one value.
 *
 * @param path - its place
 * @param mine - the person's object
 * @param theirs - the other object
 * @param base - what was there before
 * @returns the answer
 */
function whole(path: JsonPath, mine: object = { a: 1 }, theirs: object = { b: 1 }, base: unknown = {}): boolean {
  return isOneSceneValue(path, { base, mine: mine as Record<string, unknown>, theirs: theirs as Record<string, unknown> });
}

describe("what merges as one value", () => {
  test("a place, a reference, a condition, the trigger, the world and any nested object of another module", () => {
    const places: readonly JsonPath[] = [["map"], ["trigger"], ["world"], ["steps", { id: "a" }, "in"], ["steps", { id: "a" }, "start"], ["cast", { id: "m" }, "who"], ["cast", { id: "m" }, "from"]];
    for (const path of places) assert.equal(whole(path), true, JSON.stringify(path));
    for (const name of ["to", "at", "toward", "when", "map", "file", "world", "variant", "sparks"]) assert.equal(whole([...DATA, name]), true, name);
    assert.equal(whole([...DATA, "places", "mira"]), true, "one place of a memory");
    assert.equal(whole([...DATA, "answers", { id: "yes" }, "when"]), true, "the condition of an answer");
  });

  test("the scene, a step, its data, a cast member and an answer merge field by field", () => {
    for (const path of [[], ["steps", { id: "a" }], PAYLOAD, DATA, ["cast", { id: "m" }], [...DATA, "answers", { id: "yes" }]] as readonly JsonPath[]) assert.equal(whole(path), false, JSON.stringify(path));
  });

  test("the looks and places of a memory merge for each cast member, and a field of that name that is no such list is one value", () => {
    assert.equal(whole([...DATA, "places"], { mira: { x: 1, y: 1 } }, { tom: { x: 2, y: 2 } }), false);
    assert.equal(whole([...DATA, "places"], { x: 1, y: 2 }, { x: 2, y: 2 }), true);
    assert.equal(whole([...DATA, "looks"], { mira: "young" }, { tom: "old" }, undefined), false);
  });

  test("a step that became another kind, or another version of it, is never mixed", () => {
    const line = { $payload: "core.cutscene:line", version: 1, data: {} };
    assert.equal(whole(PAYLOAD, line, { ...line, $payload: "core.cutscene:wait" }, line), true);
    assert.equal(whole(PAYLOAD, line, { ...line, version: 2 }, line), true);
  });

  test("the frame of a camera and the direction somebody turns to are one value", () => {
    const payload = (data: object): object => ({ $payload: "core.cutscene:camera", version: 1, data });
    const at = { x: 1, y: 1 };
    const base = payload({ to: at, zoom: 1 });
    assert.equal(whole(PAYLOAD, payload({ to: { x: 9, y: 1 }, zoom: 1 }), payload({ to: at, zoom: 2 }), base), true, "one moves it, the other zooms");
    assert.equal(whole(PAYLOAD, payload({ to: at, zoom: 2 }), payload({ zoom: 2, to: { y: 1, x: 1 } }), base), false, "both do the same");
    assert.equal(whole(PAYLOAD, payload({ to: at, zoom: 2 }), payload({ to: at, zoom: 1, ease: "out" }), base), false, "only one changes the frame");
    assert.equal(whole(PAYLOAD, payload({ facing: "EAST" }), payload({ toward: at }), payload({ facing: "NORTH" })), true, "one turns them east, the other to a place");
  });
});

describe("the ids of a scene", () => {
  test("have 1 to 36 lower-case letters, digits, underscores and hyphens", () => {
    for (const id of ["a", "0", "a_b-c", "0193b0a0-0000-7000-8000-000000000a01", "a".repeat(36)]) assert.equal(isPartId(id), true, id);
    for (const id of ["", "-a", "_a", "A", "a.b", "a b", "ä", "a\n", "a".repeat(37), 1, undefined]) assert.equal(isPartId(id), false, String(id));
  });

  test("that the server would refuse are named with their place, in the person's language", () => {
    const scene = parseScene({
      key: "k",
      cast: [{ id: "Mira" }],
      steps: [{ id: "a" }, { id: "b", step: { $payload: "core.cutscene:choice", version: 1, data: { answers: [{ id: "yes" }, { id: "No!" }] } } }, { note: "nameless" }],
    });
    const problems = sceneProblems(scene, { language: "en" });
    assert.deepEqual(problems.map((problem) => problem.path), [["cast", 0], ["steps", 2], ["steps", 1, "step", "data", "answers", 1]]);
    assert.match(problems[2]?.message ?? "", /^Answer 2 of step 2 has the id "No!"\. An id has 1 to 36 /u);
    assert.match(sceneProblems(scene, { language: "de" })[0]?.message ?? "", /^Mitwirkender 1 hat die ID „Mira“/u);
    assert.deepEqual(sceneProblems(parseScene({ steps: [{ id: "a" }] }), { language: "ja" }), []);
  });
});

describe("the ids of a scene, against the server", () => {
  /** The scenes the server's codec accepts and refuses; its own test reads the same file. */
  const cases = JSON.parse(readFileSync(new URL("../../../../test/resources/scene-ids.json", import.meta.url), "utf8")) as readonly {
    readonly name: string;
    readonly accepted: boolean;
    readonly scene: Record<string, unknown>;
  }[];

  for (const each of cases) {
    test(`${each.accepted ? "accepts" : "refuses"}: ${each.name}`, () => {
      assert.equal(sceneProblems(parseScene(each.scene), { language: "en" }).length === 0, each.accepted);
    });
  }
});
