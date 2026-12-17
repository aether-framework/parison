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
 * Tests of the bulk actions: what each applies to, what it does, and how its Undo puts back exactly what it changed.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { textHash } from "../../hash.ts";
import { textState } from "../../states.ts";
import { setNote, setText, textOf } from "../../table.ts";
import type { TranslationEntry, TranslationTable } from "../../table.ts";
import { applyBulk, bulkChange, bulkCounts, keepAllTranslations, outdatedBases, revertBulk, sameContent } from "./bulk.ts";
import type { BulkAction } from "./bulk.ts";

/**
 * Makes a valid entry id from a number.
 *
 * @param n - the number
 * @returns the id
 */
function id(n: number): string {
  return `01900000-0000-7000-8000-${n.toString(16).padStart(12, "0")}`;
}

/** The hash of the earlier source "Fire". */
const FIRE = textHash("Fire");

/** One string per German state, with Japanese beside it. */
const TABLE: TranslationTable = {
  sourceLocale: "en",
  locales: ["en", "de", "ja"],
  review: true,
  entries: [
    { id: id(1), key: "a", texts: { en: { text: "Yes" }, de: { text: "Ja", draft: true } } },
    { id: id(2), key: "b", texts: { en: { text: "No" } } },
    {
      id: id(3),
      key: "c",
      texts: { en: { text: "Fire!" }, de: { text: "Feuer", basis: FIRE }, ja: { text: "火", basis: FIRE } },
      earlierSources: { [FIRE]: "Fire" },
    },
    { id: id(4), key: "d", texts: { en: { text: "Maybe" }, de: { text: "Vielleicht", basis: textHash("Maybe") } } },
    { id: id(5), key: "e", texts: { en: { text: "Hi {name}" }, de: { text: "Hallo", draft: true } }, maxLength: 20 },
  ],
};

/** Every string's id. */
const ALL = TABLE.entries.map((entry) => entry.id);

/**
 * Returns an entry of a table by its number.
 *
 * @param table - the table
 * @param n - the number of the id
 * @returns the entry
 */
function entry(table: TranslationTable, n: number): TranslationEntry {
  const found = table.entries.find((each) => each.id === id(n));
  if (found === undefined) {
    throw new Error(`no entry ${n}`);
  }
  return found;
}

describe("counts", () => {
  test("each action counts the selected strings it applies to in the working language", () => {
    assert.deepEqual(bulkCounts(TABLE, ALL, "de"), {
      confirm: 1,
      keep: 1,
      approve: 1,
      copySource: 1,
      maxLength: 5,
      speaker: 5,
      clear: 4,
      delete: 5,
    });
  });

  test("a draft with an error is not confirmed, review counts only with review on, and unselected strings are left out", () => {
    const counts = bulkCounts({ ...TABLE, review: undefined }, [id(1), id(4), id(5)], "de");
    assert.equal(counts.confirm, 1);
    assert.equal(counts.approve, 0);
    assert.equal(counts.delete, 3);
  });

  test("in the source language only keeping translations and the string actions apply", () => {
    const counts = bulkCounts(TABLE, ALL, "en");
    assert.deepEqual([counts.confirm, counts.approve, counts.copySource, counts.clear], [0, 0, 0, 0]);
    assert.equal(counts.keep, 1);
    assert.equal(counts.delete, 5);
  });

  test("ids the table no longer has are ignored", () => {
    assert.equal(bulkCounts(TABLE, [id(99)], "de").delete, 0);
  });
});

describe("actions", () => {
  test("Confirm drafts confirms the drafts it applies to and nothing else", () => {
    const next = applyBulk(TABLE, "confirm", ALL, "de");
    assert.equal(entry(next, 1).texts["de"]?.draft, undefined);
    assert.equal(entry(next, 5).texts["de"]?.draft, true);
    assert.equal(entry(next, 3), entry(TABLE, 3));
  });

  test("Keep translations on 9 strings makes them current in every language", () => {
    const entries: TranslationEntry[] = Array.from({ length: 9 }, (_, at) => ({
      id: id(at + 1),
      key: `k${at}`,
      texts: { en: { text: `Fire ${at}!` }, de: { text: `Feuer ${at}!`, basis: textHash(`Fire ${at}`) }, ja: { text: `火${at}！`, basis: textHash(`Fire ${at}`) } },
      earlierSources: { [textHash(`Fire ${at}`)]: `Fire ${at}` },
    }));
    const table: TranslationTable = { sourceLocale: "en", locales: ["en", "de", "ja"], entries };
    assert.equal(bulkCounts(table, entries.map((each) => each.id), "de").keep, 9);
    const next = applyBulk(table, "keep", entries.map((each) => each.id), "de");
    for (const each of next.entries) {
      assert.equal(textState(next, each, "de"), "done");
      assert.equal(textState(next, each, "ja"), "done");
      assert.equal(each.earlierSources, undefined);
    }
  });

  test("Keep translations keeps translations outdated by different changes at once", () => {
    const maybe = textHash("Maybe");
    const table: TranslationTable = {
      sourceLocale: "en",
      locales: ["en", "de", "ja"],
      entries: [
        {
          id: id(1),
          key: "a",
          texts: { en: { text: "Fire!" }, de: { text: "Feuer!", basis: FIRE }, ja: { text: "火！", basis: maybe } },
          earlierSources: { [FIRE]: "Fire", [maybe]: "Maybe" },
        },
      ],
    };
    assert.deepEqual(outdatedBases(table, entry(table, 1)), ["Fire", "Maybe"]);
    const next = keepAllTranslations(table, id(1));
    assert.equal(textState(next, entry(next, 1), "de"), "done");
    assert.equal(textState(next, entry(next, 1), "ja"), "done");
    assert.throws(() => keepAllTranslations(table, id(9)));
  });

  test("Approve approves the texts waiting for a review", () => {
    const next = applyBulk(TABLE, "approve", ALL, "de");
    assert.equal(textState(next, entry(next, 4), "de"), "done");
    assert.equal(entry(next, 1), entry(TABLE, 1));
  });

  test("Copy source fills only the empty texts, confirmed and current", () => {
    const next = applyBulk(TABLE, "copySource", ALL, "de");
    assert.equal(textOf(entry(next, 2), "de"), "No");
    assert.equal(entry(next, 2).texts["de"]?.basis, textHash("No"));
    assert.equal(textOf(entry(next, 1), "de"), "Ja");
  });

  test("the maximum length and the speaker are set on every selected string, and removed with no value", () => {
    const limited = applyBulk(TABLE, "maxLength", [id(1), id(2)], "de", { maxLength: 12 });
    assert.deepEqual(limited.entries.map((each) => each.maxLength), [12, 12, undefined, undefined, 20]);
    const unlimited = applyBulk(limited, "maxLength", [id(1), id(5)], "de", {});
    assert.deepEqual(unlimited.entries.map((each) => each.maxLength), [undefined, 12, undefined, undefined, undefined]);
    const spoken = applyBulk(TABLE, "speaker", ALL, "de", { speaker: "Mira" });
    assert.ok(spoken.entries.every((each) => each.speaker === "Mira"));
    const silent = applyBulk(spoken, "speaker", [id(2)], "de", { speaker: "" });
    assert.equal(entry(silent, 2).speaker, undefined);
  });

  test("Clear translations deletes the working language's texts only", () => {
    const next = applyBulk(TABLE, "clear", ALL, "de");
    assert.ok(next.entries.every((each) => textOf(each, "de") === undefined));
    assert.equal(textOf(entry(next, 3), "ja"), "火");
    assert.equal(textOf(entry(next, 3), "en"), "Fire!");
  });

  test("Delete strings deletes the selected strings in every language", () => {
    const next = applyBulk(TABLE, "delete", [id(2), id(4)], "de");
    assert.deepEqual(next.entries.map((each) => each.key), ["a", "c", "e"]);
  });

  test("an action that applies to nothing changes nothing", () => {
    assert.equal(applyBulk(TABLE, "copySource", [id(1)], "de"), TABLE);
    assert.equal(applyBulk(TABLE, "delete", [], "de"), TABLE);
    assert.equal(applyBulk(TABLE, "clear", ALL, "en"), TABLE);
  });
});

describe("undo", () => {
  const actions: readonly BulkAction[] = ["confirm", "keep", "approve", "copySource", "maxLength", "speaker", "clear", "delete"];
  for (const action of actions) {
    test(`undoing ${action} puts back exactly what it changed`, () => {
      const next = applyBulk(TABLE, action, ALL, "de", { maxLength: 7, speaker: "Mira" });
      const change = bulkChange(TABLE, next);
      assert.ok(change.after.size > 0);
      const reverted = revertBulk(next, change);
      assert.equal(reverted.skipped, 0);
      assert.ok(sameContent(reverted.table, TABLE), action);
    });
  }

  test("a string someone changed since keeps that change, and the others go back", () => {
    const next = applyBulk(TABLE, "speaker", ALL, "de", { speaker: "Mira" });
    const change = bulkChange(TABLE, next);
    const later = setNote(next, id(2), "Main menu");
    const reverted = revertBulk(later, change);
    assert.equal(reverted.skipped, 1);
    assert.equal(entry(reverted.table, 2).note, "Main menu");
    assert.equal(entry(reverted.table, 2).speaker, "Mira");
    assert.equal(entry(reverted.table, 1).speaker, undefined);
  });

  test("an Undo leaves changes to other strings made since", () => {
    const next = applyBulk(TABLE, "confirm", [id(1)], "de");
    const change = bulkChange(TABLE, next);
    const later = setText(next, id(2), "de", "Nein");
    const reverted = revertBulk(later, change);
    assert.equal(textOf(entry(reverted.table, 2), "de"), "Nein");
    assert.equal(entry(reverted.table, 1).texts["de"]?.draft, true);
  });

  test("deleted strings come back in place, except one whose key was taken since", () => {
    const next = applyBulk(TABLE, "delete", [id(2), id(4)], "de");
    const change = bulkChange(TABLE, next);
    const taken: TranslationTable = { ...next, entries: [...next.entries, { id: id(9), key: "d", texts: {} }] };
    const reverted = revertBulk(taken, change);
    assert.equal(reverted.skipped, 1);
    assert.deepEqual(reverted.table.entries.map((each) => each.key), ["a", "b", "c", "e", "d"]);
  });

  test("an Undo with nothing left to put back returns the table itself", () => {
    const next = applyBulk(TABLE, "speaker", [id(1)], "de", { speaker: "Mira" });
    const change = bulkChange(TABLE, next);
    const later = setNote(next, id(1), "changed");
    const reverted = revertBulk(later, change);
    assert.equal(reverted.table, later);
  });

  test("texts of a language removed since stay gone", () => {
    const next = applyBulk(TABLE, "speaker", [id(3)], "de", { speaker: "Mira" });
    const change = bulkChange(TABLE, next);
    const without: TranslationTable = {
      ...next,
      locales: ["en", "de"],
      entries: next.entries.map((each) =>
        each.id === id(3) ? { ...each, texts: Object.fromEntries(Object.entries(each.texts).filter(([locale]) => locale !== "ja")) } : each,
      ),
    };
    const reverted = revertBulk(without, change);
    assert.equal(reverted.skipped, 1);
    assert.equal(textOf(entry(reverted.table, 3), "ja"), undefined);
  });
});

describe("sameContent", () => {
  test("compares property by property, ignoring the order of keys", () => {
    assert.ok(sameContent({ a: 1, b: [1, { c: 2 }] }, { b: [1, { c: 2 }], a: 1 }));
    assert.ok(!sameContent({ a: 1 }, { a: 1, b: undefined }));
    assert.ok(!sameContent([1], { 0: 1 }));
    assert.ok(!sameContent(null, {}));
  });
});
