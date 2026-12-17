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
 * Tests of writing a history value back into content.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { parseHistoryPath } from "./paths.ts";
import { restoreRevision } from "./restore.ts";
import type { ContentRevision, HistoryValue } from "./types.ts";

/**
 * Builds a change.
 *
 * @param path - the history path
 * @param before - the value before
 * @param after - the value after
 * @param restorable - whether it can be restored
 * @returns the change
 */
function change(path: string, before: HistoryValue, after: HistoryValue, restorable = true): ContentRevision {
  return { id: "c1", path, segments: parseHistoryPath(path), kind: "edit", revision: 2, dataVersion: 1, at: "2026-11-27T10:00:00Z", user: null, before, after, restorable };
}

const content = { title: "x", items: [{ id: "a", name: "A", tags: ["t"] }, { id: "b", name: "B" }] };

describe("restoreRevision", () => {
  test("sets a leaf inside an element and keeps everything else by identity", () => {
    const result = restoreRevision(content, change("/items/{b}/name", { state: "present", value: "Bee" }, { state: "present", value: "B" }), "before");
    assert.deepEqual(result.items[1], { id: "b", name: "Bee" });
    assert.equal(result.items[0], content.items[0]);
    assert.equal(content.items[1]?.name, "B");
  });

  test("removes a property the change had not had, and adds a missing element with its id", () => {
    const removed = restoreRevision(content, change("/title", { state: "absent" }, { state: "present", value: "x" }), "before");
    assert.equal(Object.hasOwn(removed, "title"), false);
    const added = restoreRevision(content, change("/items/{c}/name", { state: "absent" }, { state: "present", value: "C" }));
    assert.deepEqual(added.items[2], { id: "c", name: "C" });
  });

  test("refuses what cannot be restored", () => {
    assert.throws(() => restoreRevision(content, change("/title", { state: "absent" }, { state: "present", value: "y" }, false)), RangeError);
    assert.throws(() => restoreRevision(content, change("/title", { state: "absent" }, { state: "tooLarge", length: 20000 })), RangeError);
    assert.throws(() => restoreRevision(content, change("/title/deeper", { state: "absent" }, { state: "present", value: 1 })), TypeError);
  });
});
