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
 * Tests of the Work view's queues: membership, order, counts and the default list.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { textHash } from "../../hash.ts";
import type { TranslationTable } from "../../table.ts";
import { defaultList, listCounts, listEntries, listsOf, seesList, sourceQueuesOf, workCounts } from "./queues.ts";

/**
 * Makes a valid entry id from a number.
 *
 * @param n - the number
 * @returns the id
 */
function id(n: number): string {
  return `01900000-0000-7000-8000-${n.toString(16).padStart(12, "0")}`;
}

/** One string in every German state, and one with a source missing under a translation. */
const TABLE: TranslationTable = {
  sourceLocale: "en",
  locales: ["en", "de"],
  entries: [
    { id: id(1), key: "a", texts: { en: { text: "Yes" }, de: { text: "Ja" } }, note: "Answer" },
    { id: id(2), key: "b", texts: { en: { text: "No" } } },
    { id: id(3), key: "c", texts: { en: { text: "Maybe" }, de: { text: "Viell", draft: true } } },
    { id: id(4), key: "d", texts: { en: { text: "Fire!" }, de: { text: "Feuer", basis: textHash("Fire") } }, earlierSources: { [textHash("Fire")]: "Fire" } },
    { id: id(5), key: "e", texts: { de: { text: "Waise" } } },
  ],
};

describe("queues", () => {
  test("the lists of a target language follow urgency; review appears only when the table asks for it", () => {
    assert.deepEqual(listsOf(TABLE, "de"), ["to-translate", "outdated", "problems", "done", "all"]);
    assert.deepEqual(listsOf({ ...TABLE, review: true }, "de"), ["to-translate", "outdated", "needs-review", "problems", "done", "all"]);
    assert.deepEqual(listsOf(TABLE, "en"), ["to-write", "made-outdated", "without-note", "source-problems", "all"]);
  });

  test("the notes to write are a list only for the people who write the source", () => {
    assert.deepEqual(listsOf(TABLE, "en", ["write-source"]), ["to-write", "made-outdated", "without-note", "source-problems", "all"]);
    assert.deepEqual(listsOf(TABLE, "en", ["translate", "review"]), ["to-write", "made-outdated", "source-problems", "all"]);
    assert.deepEqual(listsOf(TABLE, "en", null), ["to-write", "made-outdated", "source-problems", "all"]);
    assert.deepEqual(listsOf(TABLE, "de", null), ["to-translate", "outdated", "problems", "done", "all"]);
    assert.equal(seesList("without-note", ["write-source"]), true);
    assert.equal(seesList("without-note", []), false);
    assert.equal(seesList("to-write", null), true);
    assert.notEqual(defaultList({ ...TABLE, entries: TABLE.entries.map((entry) => ({ ...entry, note: undefined })) }, "en", ["translate"]), "without-note");
  });

  test("the target queues are exclusive and add up to the strings", () => {
    const counts = listCounts(TABLE, "de");

    assert.deepEqual(counts, { "to-translate": 2, outdated: 1, problems: 1, done: 1, all: 5 });
  });

  test("drafts come first in To translate", () => {
    assert.deepEqual(
      listEntries(TABLE, "de", "to-translate").map((entry) => entry.key),
      ["c", "b"],
    );
  });

  test("the source queues may overlap", () => {
    const entry = TABLE.entries[3];
    assert.ok(entry !== undefined);
    assert.deepEqual(sourceQueuesOf(TABLE, entry), ["made-outdated", "without-note"]);
    const orphan = TABLE.entries[4];
    assert.ok(orphan !== undefined);
    assert.deepEqual(sourceQueuesOf(TABLE, orphan), ["without-note", "source-problems"]);
  });

  test("the default list is the first with work, never Done", () => {
    assert.equal(defaultList(TABLE, "de"), "to-translate");
    const finished: TranslationTable = { ...TABLE, entries: [TABLE.entries[0]].filter((entry) => entry !== undefined) };
    assert.equal(defaultList(finished, "de"), "all");
  });

  test("the default list is the first of the person's own activities with work, else the first with work", () => {
    const reviewed: TranslationTable = { ...TABLE, review: true };
    assert.equal(defaultList(reviewed, "de", ["review"]), "needs-review");
    assert.equal(defaultList(reviewed, "de", ["translate"]), "to-translate");
    assert.equal(defaultList(reviewed, "de", []), "to-translate");
    assert.equal(defaultList(TABLE, "de", ["review"]), "problems");
    assert.equal(defaultList(TABLE, "en", ["review"]), "made-outdated");
    assert.equal(defaultList(TABLE, "en", ["write-source"]), "made-outdated");
  });

  test("the work counts leave out empty queues", () => {
    assert.deepEqual(workCounts(TABLE), [
      { queue: "to-translate", scope: { kind: "LANGUAGE", id: "de" }, count: 2 },
      { queue: "outdated", scope: { kind: "LANGUAGE", id: "de" }, count: 1 },
      { queue: "problems", scope: { kind: "LANGUAGE", id: "de" }, count: 1 },
      { queue: "made-outdated", scope: { kind: "LANGUAGE", id: "en" }, count: 1 },
      { queue: "without-note", scope: { kind: "LANGUAGE", id: "en" }, count: 4 },
      { queue: "source-problems", scope: { kind: "LANGUAGE", id: "en" }, count: 1 },
    ]);
  });
});
