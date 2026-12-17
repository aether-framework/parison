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
 * Tests which legal texts are too complex to be laid out; the server's tests hold the same examples.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { tooComplex } from "./complexity.ts";

describe("a legal text", () => {
  it("is too complex when it nests too deeply, whatever opens the levels", () => {
    assert.equal(tooComplex(`${"> ".repeat(101)}x`), true);
    assert.equal(tooComplex(`${">".repeat(5000)}x`), true);
    assert.equal(tooComplex(`${"- ".repeat(101)}x`), true);
    assert.equal(tooComplex(`${"1. ".repeat(101)}x`), true);
    assert.equal(tooComplex(`start\n${" ".repeat(300)}- x`), true);
  });

  it("is too complex when one paragraph holds too many emphasis signs", () => {
    assert.equal(tooComplex("*a _b ".repeat(1500)), true);
    assert.equal(tooComplex("**bold** text\n\n".repeat(5000)), false);
  });

  it("may nest as people write", () => {
    assert.equal(tooComplex(`${"> ".repeat(100)}x`), false);
    assert.equal(tooComplex("- - - - -"), false);
    assert.equal(tooComplex("-".repeat(500)), false);
    assert.equal(tooComplex(`${" ".repeat(400)}code`), false);
    assert.equal(tooComplex("# Title\n\n1. one\n   - two\n     > three\n\n**bold** and _more_"), false);
    assert.equal(tooComplex(""), false);
  });
});
