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
 * Tests of who is asked before a structural change.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { asksFirst } from "./structural.ts";

describe("asksFirst", () => {
  test("asks a person whose chosen activities do not include the change's", () => {
    assert.equal(asksFirst("approve", ["translate"], "EDITOR"), true);
    assert.equal(asksFirst("renameKey", ["translate", "review"], "EDITOR"), true);
    assert.equal(asksFirst("createString", [], "EDITOR"), true);
  });

  test("asks nobody whose work it is, who has not chosen yet, or who leads the project", () => {
    assert.equal(asksFirst("approve", ["review"], "EDITOR"), false);
    assert.equal(asksFirst("renameKey", ["write-source"], "EDITOR"), false);
    assert.equal(asksFirst("createString", null, "EDITOR"), false);
    assert.equal(asksFirst("createString", ["translate"], "OWNER"), false);
    assert.equal(asksFirst("approve", ["translate"], "ADMIN"), false);
  });
});
