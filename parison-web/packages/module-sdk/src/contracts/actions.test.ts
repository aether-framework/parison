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
 * Tests of action references and the problem code form.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { ACTION_ID_PATTERN, actionRef } from "./actions.ts";
import { PROBLEM_CODE_PATTERN } from "./problems.ts";

describe("actionRef", () => {
  test("keeps id and version and is frozen", () => {
    const ref = actionRef<{ readonly from: string }, { readonly changed: number }>("acme.dialogue.key_rename", 2);
    assert.equal(ref.id, "acme.dialogue.key_rename");
    assert.equal(ref.version, 2);
    assert.ok(Object.isFrozen(ref));
  });

  test("refuses an id without a module or with a bad name", () => {
    for (const id of ["key_rename", "acme.dialogue.Key", "acme.dialogue.", "acme.dialogue.1x", ""]) {
      assert.throws(() => actionRef(id, 1), TypeError, id);
    }
  });

  test("refuses a version that is not a whole number of at least 1", () => {
    for (const version of [0, -1, 1.5, Number.NaN]) {
      assert.throws(() => actionRef("acme.dialogue.key_rename", version), TypeError, String(version));
    }
  });

  test("bounds the id at 64 characters", () => {
    const name = "a".repeat(64 - "acme.x.".length);
    assert.ok(ACTION_ID_PATTERN.test(`acme.x.${name.slice(0, 47)}`));
    assert.ok(!ACTION_ID_PATTERN.test(`acme.${"x".repeat(52)}.${name.slice(0, 10)}`));
  });
});

describe("PROBLEM_CODE_PATTERN", () => {
  test("takes lower case words joined by single hyphens", () => {
    assert.ok(PROBLEM_CODE_PATTERN.test("missing-key"));
    assert.ok(PROBLEM_CODE_PATTERN.test("key2"));
    for (const code of ["Missing", "missing--key", "missing-", "-missing", "2key", "a".repeat(49)]) {
      assert.ok(!PROBLEM_CODE_PATTERN.test(code), code);
    }
  });
});
