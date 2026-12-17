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
 * Tests that the world a memory shows is stored and shown without losing anything.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { effectsOf, worldOf } from "./worldData.ts";

/** A world that sets one of everything. */
const WORLD = { calendar: { document: "cal" }, minute: 600, flags: [{ flag: { document: "f" }, value: true }], variables: [{ variable: { document: "v" }, value: 3 }], facts: [{ fact: { document: "x" }, value: "old" }], inputs: { weather: "rain" } };

test("what is shown and stored again is the same", () => {
  assert.deepEqual(worldOf(WORLD, effectsOf(WORLD)), { world: WORLD });
  assert.deepEqual(effectsOf(undefined), []);
});

test("an unknown field and the calendar stay when the last change goes", () => {
  assert.deepEqual(worldOf({ ...WORLD, acme: 7 }, []), { world: { calendar: { document: "cal" }, acme: 7 } });
  assert.deepEqual(worldOf({ minute: 5 }, []), { world: undefined });
});

test("what is not finished, set twice or cannot be shown is never stored", () => {
  const flag = { set: "flag", flag: { document: "f" }, value: true };
  assert.deepEqual(worldOf(WORLD, [{ set: "flag", value: true }]), { refused: "half" });
  assert.deepEqual(worldOf(WORLD, [{ set: "time" }]), { refused: "half" });
  assert.deepEqual(worldOf(WORLD, [flag, { ...flag, value: false }]), { refused: "twice" });
  assert.deepEqual(worldOf(WORLD, [{ set: "variable", variable: { document: "v" }, change: "add", value: 1 }]), { refused: "add" });
  assert.deepEqual(worldOf(WORLD, [{ set: "acme" }]), { refused: "other" });
});
