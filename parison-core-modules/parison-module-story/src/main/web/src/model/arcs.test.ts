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
 * Tests the edits of an arc.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import type { ArcJson } from "../api.ts";

import { answerArc, ARC_QUESTIONS, EMPTY_ARC, setArcCharacter, setArcRole } from "./arcs.ts";

test("every answer changes its own question, and whose arc it is changes none", () => {
  const newer = { ...EMPTY_ARC, age: 41 } as ArcJson;
  const answered = ARC_QUESTIONS.reduce((arc, question) => answerArc(arc, question, `about ${question}`), newer);
  const arc = setArcRole(setArcCharacter(answered, { character: { document: "mira" } }), "lead");

  for (const question of ARC_QUESTIONS) assert.equal(arc[question], `about ${question}`);
  assert.deepEqual(arc, { ...answered, role: "lead", character: { character: { document: "mira" } } });
  assert.equal((arc as ArcJson & { age: number }).age, 41);
});

test("an edit with nothing to do returns the same arc", () => {
  const arc = setArcCharacter(EMPTY_ARC, { character: { document: "mira" } });

  assert.equal(setArcCharacter(arc, { character: { document: "mira" } }), arc);
  assert.equal(setArcRole(arc, "other"), arc);
  assert.equal(answerArc(arc, "want", ""), arc);
});
