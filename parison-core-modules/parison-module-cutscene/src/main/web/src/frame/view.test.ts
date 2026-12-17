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
 * Tests what the editor remembers for a person.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { FRESH_VIEW, LIST_WIDTH, MOST_FOLDED, readView } from "./view.ts";

test("a view that was kept comes back as it was", () => {
  const view = { ...FRESH_VIEW, list: 500, time: true, step: "a", folded: ["b"] };
  assert.deepEqual(readView(JSON.parse(JSON.stringify(view))), view);
});

test("whatever was stored gives a view that can be used", () => {
  for (const strange of [null, 3, "x", [], { list: "wide", zoom: null, folded: "b", step: 4 }]) assert.deepEqual(readView(strange), FRESH_VIEW);
  assert.equal(readView({ list: 9_999 }).list, LIST_WIDTH[1]);
  assert.equal(readView({ list: Number.NaN }).list, FRESH_VIEW.list);
  assert.equal(readView({ step: "x".repeat(10_000) }).step, null);
  assert.deepEqual(readView({ folded: [1, "a", null] }).folded, ["a"]);
  assert.equal(readView({ folded: Array.from({ length: 5_000 }, String) }).folded.length, MOST_FOLDED);
});
