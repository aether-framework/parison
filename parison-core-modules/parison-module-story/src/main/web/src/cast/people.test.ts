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
 * Tests who is in a story.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import type { ArcJson } from "../api.ts";
import { EMPTY_ARC } from "../model/arcs.ts";
import { EMPTY_POINT } from "../model/points.ts";
import { EMPTY_STORY, setAnswer } from "../model/story.ts";

import { castOf, names } from "./people.ts";

const CHARACTERS = new Map([["juno", "Juno"], ["keeper", "The Keeper"], ["ana", "Ana"], ["extra", "A passer-by"]]);

/**
 * Makes an arc.
 *
 * @param id - its document id
 * @param character - whose it is; absent for nobody
 * @param content - what it says
 * @returns the arc
 */
function arc(id: string, character: string | undefined, content: Partial<ArcJson> = {}) {
  return { id, name: `Arc ${id}`, content: { ...EMPTY_ARC, ...(character === undefined ? {} : { character: { character: { document: character } } }), ...content } };
}

/**
 * Makes a moment.
 *
 * @param people - who is in it
 * @returns the moment
 */
function moment(...people: readonly string[]) {
  return { content: { ...EMPTY_POINT, people: people.map((id, index) => ({ id: String(index), character: { character: { document: id } } })) } };
}

test("a name counts as a word of its own, in any case, and in scripts without spaces anywhere", () => {
  assert.ok(names("juno, who came back", "Juno"));
  assert.ok(names("Banana or Ana?", "Ana"));
  assert.ok(!names("Banana", "Ana"));
  assert.ok(!names("Anaïs", "Ana"));
  assert.ok(names("灯台守のジュノ", "ジュノ"));
  assert.ok(!names("anything", "  "));
});

test("whoever the first answers name, has an arc or is in a moment belongs to the cast, once and by role", () => {
  const story = setAnswer(setAnswer(EMPTY_STORY, "lead", "Juno, a diver"), "opposition", "the keeper of the light");
  const cast = castOf({ characters: CHARACTERS, arcs: [arc("a1", "juno", { role: "lead", want: "Home", lack: " " })], points: [moment("juno", "ana"), moment("juno", "juno")], story });

  assert.deepEqual(cast.map(({ character, role, answered, moments }) => ({ character, role, answered, moments })), [
    { character: "juno", role: "lead", answered: 1, moments: 2 },
    { character: "keeper", role: "opposition", answered: 0, moments: 0 },
    { character: "ana", role: null, answered: 0, moments: 1 },
  ]);
});

test("what the arc says about the role wins over the first answers", () => {
  const story = setAnswer(EMPTY_STORY, "lead", "Juno");
  assert.equal(castOf({ characters: CHARACTERS, arcs: [arc("a1", "juno", { role: "ally" })], points: [], story })[0]?.role, "ally");
});

test("an arc stays in the cast when its character is gone or it never had one, and so does a missing person", () => {
  const cast = castOf({ characters: new Map(), arcs: [arc("a1", "gone", { want: "Home" }), arc("a2", undefined)], points: [moment("lost")], story: EMPTY_STORY });

  assert.deepEqual(cast.map(({ character, name, found }) => ({ character, name, found })), [
    { character: "gone", name: "Arc a1", found: false },
    { character: null, name: "Arc a2", found: false },
    { character: "lost", name: null, found: false },
  ]);
});
