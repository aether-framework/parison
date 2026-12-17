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
 * Tests that what the server would refuse for its size is found, with its place.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { LIST_LIMIT, overLimit, TEXT_LIMIT } from "./limits.ts";
import { addNote, editNote, EMPTY_POINT } from "./points.ts";
import { EMPTY_STORY, setAnswer } from "./story.ts";

test("a text at the limit fits, and one above it is found by the way a document names it", () => {
  const fits = "a".repeat(TEXT_LIMIT);

  assert.equal(overLimit(setAnswer(EMPTY_STORY, "opposition", fits)), null);
  assert.deepEqual(overLimit(setAnswer(EMPTY_STORY, "opposition", `${fits}a`)), { path: ["answers", "opposition"], kind: "text" });
  assert.deepEqual(overLimit(editNote(addNote(EMPTY_POINT, "n", ""), "n", `${fits}a`)), { path: ["notes", { id: "n" }, "text"], kind: "text" });
});

test("a list at the limit fits, and one entry more does not", () => {
  const notes = Array.from({ length: LIST_LIMIT }, (_, at) => ({ id: String(at), text: "" }));

  assert.equal(overLimit({ ...EMPTY_POINT, notes }), null);
  assert.deepEqual(overLimit(addNote({ ...EMPTY_POINT, notes }, "more", "")), { path: ["notes"], kind: "list" });
});
