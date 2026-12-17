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
 * Tests of the developer's view of a changed source text: the earlier texts by language, the count of translations a
 * change outdates, restoring an earlier text, and the changed part of a text.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { textHash } from "../../hash.ts";
import { textState } from "../../states.ts";
import { setText } from "../../table.ts";
import type { TranslationEntry, TranslationTable } from "../../table.ts";
import { sourceQueuesOf } from "../work/queues.ts";
import { changeKind, changedSpan, earlierSources, outdatedByChange, restoreSource } from "./source.ts";

/**
 * Makes a valid entry id from a number.
 *
 * @param n - the number
 * @returns the id
 */
function id(n: number): string {
  return `01900000-0000-7000-8000-${n.toString(16).padStart(12, "0")}`;
}

/** A string translated into four languages against "Fire". */
const BEFORE: TranslationTable = {
  sourceLocale: "en",
  locales: ["en", "de", "ja", "fr", "pt-BR"],
  entries: [
    {
      id: id(1),
      key: "shout",
      texts: { en: { text: "Fire" }, de: { text: "Feuer" }, ja: { text: "火" }, fr: { text: "Feu", basis: textHash("Fire") } },
    },
  ],
};

/**
 * Returns the first entry of a table.
 *
 * @param table - the table
 * @returns the entry
 */
function first(table: TranslationTable): TranslationEntry {
  const entry = table.entries[0];
  if (entry === undefined) {
    throw new Error("no entry");
  }
  return entry;
}

describe("a changed source", () => {
  const after = setText(BEFORE, id(1), "en", "Fire!");

  test("counts the translations the change outdates, before and after it", () => {
    assert.equal(outdatedByChange(BEFORE, first(BEFORE), "Fire", "Fire!"), 3);
    assert.equal(outdatedByChange(after, first(after), "Fire", "Fire!"), 3);
    assert.equal(outdatedByChange(after, first(after), "Fire!", "Fire!"), 0);
    assert.equal(outdatedByChange(after, first(after), "", "Fire!"), 0);
  });

  test("groups the outdated languages by the earlier text they were written against", () => {
    assert.deepEqual(earlierSources(after, first(after)), [{ text: "Fire", locales: ["de", "ja", "fr"] }]);
    assert.deepEqual(sourceQueuesOf(after, first(after)), ["made-outdated", "without-note"]);
    const twice = setText(setText(after, id(1), "de", "Feuer!"), id(1), "en", "Fire!!");
    assert.deepEqual(earlierSources(twice, first(twice)), [
      { text: "Fire", locales: ["ja", "fr"] },
      { text: "Fire!", locales: ["de"] },
    ]);
  });

  test("shows nothing without an outdated translation or without a source", () => {
    assert.deepEqual(earlierSources(BEFORE, first(BEFORE)), []);
    const unsourced = setText(after, id(1), "en", "");
    assert.deepEqual(earlierSources(unsourced, first(unsourced)), []);
  });

  test("restoring the previous text puts it back and clears outdated", () => {
    const restored = restoreSource(after, id(1), "Fire");
    const entry = first(restored);
    assert.equal(entry.texts["en"]?.text, "Fire");
    for (const locale of ["de", "ja", "fr"]) {
      assert.equal(textState(restored, entry, locale), "done");
    }
    assert.deepEqual(earlierSources(restored, entry), []);
    assert.ok(!sourceQueuesOf(restored, entry).includes("made-outdated"));
  });
});

describe("changedSpan", () => {
  test("finds an added, a removed and a replaced part", () => {
    assert.deepEqual(changedSpan("Fire", "Fire!"), { start: "Fire", removed: "", added: "!", end: "" });
    assert.deepEqual(changedSpan("Teh end", "The end"), { start: "T", removed: "eh", added: "he", end: " end" });
    assert.deepEqual(changedSpan("Open the door", "Open door"), { start: "Open ", removed: "the ", added: "", end: "door" });
    assert.deepEqual(changedSpan("same", "same"), { start: "same", removed: "", added: "", end: "" });
  });

  test("never splits a character outside the Basic Multilingual Plane", () => {
    assert.deepEqual(changedSpan("Go 😀", "Go 😃"), { start: "Go ", removed: "😀", added: "😃", end: "" });
  });
});

describe("changeKind", () => {
  test("names a change of only the casing, the punctuation or the spaces, and nothing for a change of wording", () => {
    assert.equal(changeKind("Settings menu", "Settings Menu"), "casing");
    assert.equal(changeKind("Fire", "Fire!"), "punctuation");
    assert.equal(changeKind("火", "火！"), "punctuation");
    assert.equal(changeKind("Open  the door", "Open the door\n"), "whitespace");
    assert.equal(changeKind("Open the door", "Open door"), null);
    assert.equal(changeKind("same", "same"), null);
  });
});
