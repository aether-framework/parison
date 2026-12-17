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
 * Tests of reading the person's own changes, the time a text changed, and the newest-first order.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { LastChange } from "@parison/module-sdk";

import { myChanges, newestFirst, placeOfPath, textChangedAt } from "./changes.ts";

/** Erik, the person. */
const ERIK = { username: "erik", displayName: "Erik" };

/** Aiko, someone else. */
const AIKO = { username: "aiko", displayName: "Aiko" };

/** The latest changes of two strings. */
const CHANGES: ReadonlyMap<string, LastChange> = new Map([
  ["/entries/{a}/key", { user: AIKO, at: "2026-11-27T09:00:00Z" }],
  ["/entries/{a}/texts/de/text", { user: ERIK, at: "2026-11-27T10:00:00Z" }],
  ["/entries/{a}/texts/en/text", { user: AIKO, at: "2026-11-27T08:00:00Z" }],
  ["/entries/{b}/note", { user: ERIK, at: "2026-11-27T07:00:00Z" }],
  ["/entries/{b}/texts/de/text", { user: ERIK, at: "2026-11-27T11:00:00Z" }],
  ["/entries/{c}/texts/en/text", { user: AIKO, at: "2026-11-27T12:00:00Z" }],
  ["/title", { user: ERIK, at: "2026-11-27T13:00:00Z" }],
]);

describe("changes", () => {
  test("a path names its string and, for a text, its language", () => {
    assert.deepEqual(placeOfPath("/entries/{a}/texts/de/text"), { entryId: "a", locale: "de" });
    assert.deepEqual(placeOfPath("/entries/{a}/note"), { entryId: "a", locale: null });
    assert.equal(placeOfPath("/title"), null);
    assert.equal(placeOfPath("not a path"), null);
  });

  test("the person's strings are those they changed last, with their latest change", () => {
    assert.deepEqual([...myChanges(CHANGES, "erik")], [
      ["a", "2026-11-27T10:00:00Z"],
      ["b", "2026-11-27T11:00:00Z"],
    ]);
    assert.deepEqual([...myChanges(CHANGES, "mara")], []);
  });

  test("a change an agent made for the person is not the person's own", () => {
    const agent = { connectionId: "c-1", name: "Claude", ownParticipant: false, personId: "user-erik", personName: "Erik" };
    const changes: ReadonlyMap<string, LastChange> = new Map([
      ["/entries/{a}/texts/de/text", { user: { ...ERIK, agent }, at: "2026-11-27T10:00:00Z" }],
      ["/entries/{b}/texts/de/text", { user: ERIK, at: "2026-11-27T11:00:00Z" }],
    ]);
    assert.deepEqual([...myChanges(changes, "erik")], [["b", "2026-11-27T11:00:00Z"]]);
  });

  test("a text's change time is read per language", () => {
    assert.deepEqual([...textChangedAt(CHANGES, "en")], [
      ["a", "2026-11-27T08:00:00Z"],
      ["c", "2026-11-27T12:00:00Z"],
    ]);
  });

  test("the newest come first, strings without a time keep their order after them", () => {
    const entries = [{ id: "x" }, { id: "a" }, { id: "y" }, { id: "c" }];
    assert.deepEqual(newestFirst(entries, textChangedAt(CHANGES, "en")).map((entry) => entry.id), ["c", "a", "x", "y"]);
  });
});
