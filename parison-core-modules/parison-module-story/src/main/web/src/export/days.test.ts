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
 * Tests of what the browser knows about the documents behind a file.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { afterEach, test } from "node:test";

import { changedDays, stateOf } from "./days.ts";
import type { ChangedDocument } from "./days.ts";
import { DAYS_LIMIT } from "./requests.ts";

/** The time zone the tests run in. */
const ZONE = process.env["TZ"];

afterEach(() => {
  if (ZONE === undefined) delete process.env["TZ"];
  else process.env["TZ"] = ZONE;
});

/**
 * Describes a document.
 *
 * @param id - its id
 * @param updatedAt - when it was last changed
 * @param type - its type
 * @param module - its module
 * @returns the document
 */
function document(id: string, updatedAt = "2026-01-31T12:00:00Z", type = "point", module = "core.story"): ChangedDocument {
  return { id, module, type, version: 1, updatedAt };
}

test("a moment changed at the same time was changed on the day the person's calendar shows", () => {
  process.env["TZ"] = "Asia/Tokyo";
  assert.deepEqual(changedDays([document("p", "2026-01-31T23:30:00Z")]), [{ id: "p", day: "2026-02-01" }]);
  process.env["TZ"] = "America/Los_Angeles";
  assert.deepEqual(changedDays([document("p", "2026-01-31T03:30:00Z")]), [{ id: "p", day: "2026-01-30" }]);
});

test("only moments with a readable time have a day, and no more than a request may name", () => {
  assert.deepEqual(changedDays([document("a", "soon"), document("b", "2026-01-31T12:00:00Z", "arc"), document("c", "2026-01-31T12:00:00Z", "point", "other")]), []);
  assert.equal(changedDays(Array.from({ length: DAYS_LIMIT + 5 }, (_, index) => document(`p${String(index)}`))).length, DAYS_LIMIT);
});

test("the state follows every change of the story, its characters and its flags, and no other one", () => {
  const before = [document("a"), document("b", "", "character", "core.npc"), document("c", "", "map", "core.map")];
  assert.equal(stateOf(before.toReversed()), stateOf(before));
  assert.equal(stateOf(before.map((each) => (each.id === "c" ? { ...each, version: 2 } : each))), stateOf(before));
  assert.notEqual(stateOf(before.map((each) => (each.id === "b" ? { ...each, version: 2 } : each))), stateOf(before));
  assert.notEqual(stateOf(before.slice(1)), stateOf(before));
});
