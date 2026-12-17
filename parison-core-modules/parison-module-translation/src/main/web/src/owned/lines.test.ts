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
 * Tests that a deleted line comes back as it was, once, and in its place.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { missingPlace, putBack, rememberLine } from "./lines.ts";

/** A line of a scene. */
interface Line {
  /** The line's id. */
  readonly id: string;
  /** The lines in it, when it is a block. */
  readonly steps?: readonly Line[];
}

/**
 * Makes a scene.
 *
 * @param steps - its lines
 * @returns the scene
 */
function scene(...steps: readonly Line[]): { readonly title: string; readonly steps: readonly Line[] } {
  return { title: "Dawn", steps };
}

const A = { id: "a" };
const B = { id: "b" };
const C = { id: "c" };
const BLOCK = { id: "x", steps: [A, { id: "y", steps: [B] }, C] };
const IN_BLOCK = ["steps", { id: "x" }, "steps", { id: "y" }, "steps", { id: "b" }] as const;

describe("a deleted line", () => {
  test("comes back after the line that was before it", () => {
    const memory = rememberLine(scene(A, B, C), ["steps", { id: "b" }]);
    assert.ok(memory !== null);
    assert.deepEqual(putBack(scene(A, C), ["steps", { id: "b" }], memory), scene(A, B, C));
    assert.deepEqual(putBack(scene(C, A), ["steps", { id: "b" }], memory), scene(C, A, B), "its neighbor moved");
    assert.deepEqual(putBack(scene(C), ["steps", { id: "b" }], memory), scene(B, C), "its neighbor is gone too");
    assert.deepEqual(putBack(scene(), ["steps", { id: "b" }], memory), scene(B));
  });

  test("comes back once", () => {
    const memory = rememberLine(scene(A, B), ["steps", { id: "b" }]);
    assert.ok(memory !== null);
    const back = putBack(scene(A), ["steps", { id: "b" }], memory);
    assert.equal(putBack(back, ["steps", { id: "b" }], memory), back);
  });

  test("brings back the whole block when the block was deleted, and only itself when the block is there", () => {
    const memory = rememberLine(scene(C, BLOCK), IN_BLOCK);
    assert.ok(memory !== null);
    assert.deepEqual(missingPlace(scene(C), IN_BLOCK), ["steps", { id: "x" }]);
    assert.deepEqual(putBack(scene(C), IN_BLOCK, memory), scene(C, BLOCK));
    const withoutInner = scene(C, { id: "x", steps: [A, C] });
    assert.deepEqual(putBack(withoutInner, IN_BLOCK, memory), scene(C, BLOCK));
    const withoutLine = scene(C, { id: "x", steps: [A, { id: "y", steps: [] }] });
    assert.deepEqual(putBack(withoutLine, IN_BLOCK, memory), scene(C, { id: "x", steps: [A, { id: "y", steps: [B] }] }));
  });

  test("survives the storage", () => {
    const memory = rememberLine(scene(A, B), ["steps", { id: "b" }]);
    assert.deepEqual(JSON.parse(JSON.stringify(memory)), memory);
  });

  test("has no memory and no place where none is", () => {
    assert.equal(rememberLine(scene(A), ["steps", { id: "b" }]), null);
    assert.equal(rememberLine({ title: "Dawn" }, ["title"]), null);
    const memory = rememberLine(scene(A, B), ["steps", { id: "b" }]);
    assert.ok(memory !== null);
    assert.equal(putBack({ steps: "none" }, ["steps", { id: "b" }], memory), null);
    assert.equal(missingPlace(scene(A, B), ["steps", { id: "b" }]), null);
  });
});
