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
 * Tests how characters and archetypes are named outside their editor.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import type { CharacterJson } from "../editor/inherit/model/inheritance.ts";

import { ARCHETYPE_DOCUMENT, CHARACTER_DOCUMENT } from "./documents.ts";

const DAY = {
  planSets: [{ id: "set-1", name: "Every day", when: {}, onNoPlan: "STAY_HOME", plans: [{ id: "p-1", name: "Work", when: {}, body: { stops: [] } }] }],
};

test("a change of the day plans is said by its plans, for characters and archetypes alike", () => {
  for (const type of [CHARACTER_DOCUMENT, ARCHETYPE_DOCUMENT]) {
    const { describe, describeChange } = type.options;
    assert.equal(describe?.(["values", "schedule"], {} as CharacterJson, { language: "en" }), "Day plans");
    assert.equal(describe?.(["values", "schedule"], {} as CharacterJson, { language: "de" }), "Tagespläne");
    assert.equal(
      describeChange?.(["values", "schedule"], undefined, DAY, { language: "en" }, {} as CharacterJson),
      "adds the plan set “Every day”; adds the plan “Work”",
    );
  }
});

test("other places keep their path, and other changes leave the words to the review", () => {
  const { describe, describeChange } = CHARACTER_DOCUMENT.options;
  assert.equal(describe?.(["values", "role"], {} as CharacterJson, { language: "en" }), "values.role");
  assert.equal(describe?.([], {} as CharacterJson, { language: "en" }), "The whole character");
  assert.equal(describeChange?.(["values", "role"], "a", "b", { language: "en" }, {} as CharacterJson), undefined);
});

/** A rig document's id. */
const RIG = "019a4f6f-0000-7000-8000-000000000001";

test("a look stored with an empty body type is repaired as it is read, for characters and archetypes alike", () => {
  // What a browser held after the earlier editor wrote the refused look: the look, and other unsaved changes.
  const held = {
    key: "mira",
    formerKeys: [],
    values: {
      name: "Mira",
      role: "baker",
      appearance: { look: { layered: { rig: { rig: { document: RIG } }, bodyType: "", parts: {}, locked: false, recolors: {} } }, variants: [] },
    },
    aspects: [],
    fields: { mood: "glad" },
    later: { kept: true },
  };
  for (const type of [CHARACTER_DOCUMENT, ARCHETYPE_DOCUMENT]) {
    const parse = type.options.parse;
    assert.ok(parse !== undefined, "the type repairs what it reads");
    const read = parse(structuredClone(held)) as unknown as typeof held;
    assert.equal("bodyType" in read.values.appearance.look.layered, false, "the empty body type is gone");
    assert.deepEqual({ ...read, values: { ...read.values, appearance: undefined } }, { ...held, values: { ...held.values, appearance: undefined } }, "everything else is kept");
    assert.deepEqual(read.values.appearance.look.layered.rig, held.values.appearance.look.layered.rig);
  }
});

test("content with nothing to repair, or not shaped like a character, is handed on unchanged", () => {
  const parse = CHARACTER_DOCUMENT.options.parse;
  assert.ok(parse !== undefined);
  const valid = { key: "mira", values: { appearance: { look: { layered: { rig: { rig: { document: RIG } }, bodyType: "slim", parts: {}, locked: false, recolors: {} } }, variants: [] } } };
  assert.equal(parse(valid), valid);
  for (const odd of [null, [], "text", { key: "mira" }, { values: { appearance: { look: 1 } } }, { values: { appearance: { look: {}, variants: [1] } } }]) {
    assert.equal(parse(odd), odd);
  }
});

test("a problem's place reads as the editor's section, never as the stored path", () => {
  const { describe } = CHARACTER_DOCUMENT.options;
  const rig = ["values", "appearance", "look", "layered", "rig"];
  assert.equal(describe?.(rig, {} as CharacterJson, { language: "en" }), "Look › Rig");
  assert.equal(describe?.(rig, {} as CharacterJson, { language: "de" }), "Aussehen › Rig");
  assert.equal(describe?.(rig, {} as CharacterJson, { language: "ja" }), "見た目 › リグ");
  assert.equal(describe?.(["values", "appearance"], {} as CharacterJson, { language: "de" }), "Aussehen");
  assert.equal(describe?.(["inherits"], {} as CharacterJson, { language: "de" }), "Archetyp");
});
