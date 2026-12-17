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
 * Tests of the editor's pure parts: the document type, the rows and columns, the language field and row windowing.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { ContentContext } from "@parison/module-sdk";

import { growthBetween } from "../growth.test-support.ts";
import { emptyTable } from "../table.ts";
import type { TranslationTable } from "../table.ts";
import { TABLE, describePlace, displayLanguage } from "./document.ts";
import { typedLanguage } from "./languages.ts";
import {
  columnContribution,
  columnLocale,
  contributedColumn,
  filterRows,
  orderedLocales,
  restoreEntry,
  splitKey,
  textColumn,
  visibleColumns,
} from "./rows.ts";
import { layoutRows, rowAt, scrollToRow, visibleRange } from "./windowing.ts";

/**
 * Makes a valid entry id from a number.
 *
 * @param n - the number
 * @returns the id
 */
function id(n: number): string {
  return `01900000-0000-7000-8000-${n.toString(16).padStart(12, "0")}`;
}

/** A table with gaps: German misses the second text, Japanese the third. */
const TABLE_CONTENT: TranslationTable = {
  sourceLocale: "en",
  locales: ["de", "en", "ja"],
  entries: [
    { id: id(1), key: "menu.start", texts: { en: { text: "Start" }, de: { text: "Starten" }, ja: { text: "スタート" } } },
    { id: id(2), key: "menu.options", texts: { en: { text: "Options" }, ja: { text: "設定" } }, note: "Main menu" },
    { id: id(3), key: "menu.quit", texts: { en: { text: "Quit" }, de: { text: "Beenden" } } },
  ],
};

/**
 * Returns the keys of rows.
 *
 * @param rows - the rows
 * @returns the keys
 */
function keys(rows: readonly { readonly entry: { readonly key: string } }[]): string[] {
  return rows.map((row) => row.entry.key);
}

describe("the document type", () => {
  test("names the type as the server registers it, frozen, reading content with the model", () => {
    assert.equal(TABLE.module, "core.translation");
    assert.equal(TABLE.name, "table");
    assert.equal(Object.isFrozen(TABLE), true);
    assert.equal(Object.isFrozen(TABLE.options), true);
    assert.deepEqual(TABLE.options.parse?.({ sourceLocale: "en", locales: ["en"] }), emptyTable());
  });

  test("checks content with messages in the reader's language", () => {
    const broken = { ...emptyTable(), locales: ["en", "en"] };
    const context = (language: string): ContentContext => ({ language });
    assert.deepEqual(TABLE.options.validate?.(broken, context("en")), [
      { path: ["locales", 1], message: "The locale en is listed twice" },
    ]);
    assert.deepEqual(TABLE.options.validate?.(broken, context("de")), [
      { path: ["locales", 1], message: "Die Sprache en steht doppelt in der Liste" },
    ]);
    assert.deepEqual(TABLE.options.validate?.(broken, context("ja")), [
      { path: ["locales", 1], message: "言語 en が重複しています" },
    ]);
  });

  test("names places by key and language", () => {
    const en: ContentContext = { language: "en" };
    assert.equal(describePlace(["entries", { id: id(2) }, "texts", "de"], TABLE_CONTENT, en), "menu.options · German");
    assert.equal(describePlace(["entries", { id: id(2) }, "texts", "de"], TABLE_CONTENT, { language: "de" }), "menu.options · Deutsch");
    assert.equal(describePlace(["entries", { id: id(2) }, "note"], TABLE_CONTENT, en), "menu.options · note");
    assert.equal(describePlace(["entries", { id: id(3) }, "key"], TABLE_CONTENT, en), "menu.quit · key");
    assert.equal(describePlace(["entries", { id: id(1) }], TABLE_CONTENT, en), "menu.start");
    assert.equal(describePlace(["entries", { id: id(9) }], TABLE_CONTENT, en), id(9));
    assert.equal(describePlace(["locales"], TABLE_CONTENT, en), "the languages");
    assert.equal(describePlace(["sourceLocale"], TABLE_CONTENT, { language: "ja" }), "原文の言語");
    assert.equal(describePlace([], TABLE_CONTENT, en), "the table");
  });

  test("names languages, and returns a tag it cannot name", () => {
    assert.equal(displayLanguage("de", "en"), "German");
    assert.equal(displayLanguage("ja", "de"), "Japanisch");
    assert.equal(displayLanguage("not a tag", "en"), "not a tag");
  });
});

describe("rows and columns", () => {
  test("puts the source first, then the working language, then the others, then contributed columns", () => {
    assert.deepEqual(orderedLocales(TABLE_CONTENT), ["en", "de", "ja"]);
    assert.deepEqual(orderedLocales(TABLE_CONTENT, "ja"), ["en", "ja", "de"]);
    assert.deepEqual(orderedLocales(TABLE_CONTENT, "en"), ["en", "de", "ja"]);
    assert.deepEqual(orderedLocales(TABLE_CONTENT, "fr"), ["en", "de", "ja"]);
    assert.deepEqual(visibleColumns(TABLE_CONTENT, []), ["text:en", "text:de", "text:ja"]);
    assert.deepEqual(visibleColumns(TABLE_CONTENT, [], "ja", ["acme.npc:npc"]), ["text:en", "text:ja", "text:de", "slot:acme.npc:npc"]);
    assert.deepEqual(visibleColumns(TABLE_CONTENT, ["de", "acme.npc:npc"], "ja", ["acme.npc:npc"]), ["text:en", "text:ja"]);
    assert.equal(textColumn("pt-BR"), "text:pt-BR");
    assert.equal(columnLocale("text:pt-BR"), "pt-BR");
    assert.equal(columnLocale("slot:acme.npc:npc"), null);
    assert.equal(contributedColumn("acme.npc:npc"), "slot:acme.npc:npc");
    assert.equal(columnContribution("slot:acme.npc:npc"), "acme.npc:npc");
    assert.equal(columnContribution("text:de"), null);
  });

  test("searches keys, texts, notes and speakers, ignoring case and blanks around the search", () => {
    assert.deepEqual(keys(filterRows(TABLE_CONTENT, "", "de", "all")), ["menu.start", "menu.options", "menu.quit"]);
    assert.deepEqual(keys(filterRows(TABLE_CONTENT, "  QUIT ", "de", "all")), ["menu.quit"]);
    assert.deepEqual(keys(filterRows(TABLE_CONTENT, "スタ", "de", "all")), ["menu.start"]);
    assert.deepEqual(keys(filterRows(TABLE_CONTENT, "main", "de", "all")), ["menu.options"]);
    assert.deepEqual(filterRows(TABLE_CONTENT, "quit", "de", "all").map((row) => row.number), [3]);
    const spoken = { ...TABLE_CONTENT, entries: [{ id: id(9), key: "line.a", texts: { en: { text: "Hi" } }, speaker: "Mira" }] };
    assert.deepEqual(keys(filterRows(spoken, "mira", "de", "all")), ["line.a"]);
  });

  test("leaves the strings of one list of the working language, and pins rows", () => {
    assert.deepEqual(keys(filterRows(TABLE_CONTENT, "", "de", "to-translate")), ["menu.options"]);
    assert.deepEqual(keys(filterRows(TABLE_CONTENT, "", "ja", "to-translate")), ["menu.quit"]);
    assert.deepEqual(keys(filterRows(TABLE_CONTENT, "", "de", "done")), ["menu.start", "menu.quit"]);
    assert.deepEqual(keys(filterRows(TABLE_CONTENT, "", "fr", "to-translate")), ["menu.start", "menu.options", "menu.quit"]);
    assert.deepEqual(keys(filterRows(TABLE_CONTENT, "", "de", "to-translate", new Set([id(1)]))), ["menu.start", "menu.options"]);
  });

  test("keeps the end of a long key for an ellipsis in the middle", () => {
    assert.deepEqual(splitKey("menu.quit"), ["menu.quit", ""]);
    assert.deepEqual(splitKey("dialogue.sonnenbach.shout_fire"), ["dialogue.sonnenbach.", "shout_fire"]);
    assert.deepEqual(splitKey("abcdef", 2), ["abcd", "ef"]);
  });

  test("puts a removed entry back where it was, dropping texts of removed locales", () => {
    const removed = TABLE_CONTENT.entries[1];
    assert.ok(removed !== undefined);
    const without = { ...TABLE_CONTENT, locales: ["de", "en"], entries: TABLE_CONTENT.entries.filter((entry) => entry !== removed) };
    const back = restoreEntry(without, removed, 1);
    assert.ok(back !== null);
    assert.deepEqual(keys(back.entries.map((entry) => ({ entry }))), ["menu.start", "menu.options", "menu.quit"]);
    assert.deepEqual(back.entries[1]?.texts, { en: { text: "Options" } });
    assert.equal(back.entries[1]?.note, "Main menu");
    assert.equal(restoreEntry(back, removed, 1), back);
    const taken = { ...without, entries: [...without.entries, { id: id(7), key: "menu.options", texts: {} }] };
    assert.equal(restoreEntry(taken, removed, 1), null);
    assert.deepEqual(restoreEntry(without, removed, 99)?.entries.at(-1)?.id, id(2));
  });
});

describe("the language field", () => {
  test("accepts well-formed tags, in the case tables store", () => {
    assert.equal(typedLanguage(" pt-BR "), "pt-BR");
    assert.equal(typedLanguage("DE"), "de");
    assert.equal(typedLanguage("GSW-CH"), "gsw-CH");
    assert.equal(typedLanguage("German"), null);
    assert.equal(typedLanguage(""), null);
    assert.equal(typedLanguage("de-"), null);
  });
});

describe("row windowing", () => {
  const ids = ["a", "b", "c", "d", "e"];
  const measured = new Map([["b", 60], ["d", 10]]);
  const layout = layoutRows(ids, (rowId) => measured.get(rowId), 30);

  test("lays rows out with measured heights and the estimate", () => {
    assert.deepEqual([...layout.offsets], [0, 30, 90, 120, 130, 160]);
    assert.deepEqual([...layoutRows([], () => undefined, 30).offsets], [0]);
  });

  test("finds the row at a height", () => {
    assert.equal(rowAt(layout, 0), 0);
    assert.equal(rowAt(layout, 29.9), 0);
    assert.equal(rowAt(layout, 30), 1);
    assert.equal(rowAt(layout, 125), 3);
    assert.equal(rowAt(layout, 9999), 4);
    assert.equal(rowAt(layout, -5), 0);
  });

  test("returns the rows of a viewport with overscan", () => {
    assert.deepEqual(visibleRange(layout, 0, 50, 0), { start: 0, end: 2 });
    assert.deepEqual(visibleRange(layout, 95, 20, 0), { start: 2, end: 3 });
    assert.deepEqual(visibleRange(layout, 95, 20, 40), { start: 1, end: 5 });
    assert.deepEqual(visibleRange(layoutRows([], () => undefined, 30), 0, 100, 10), { start: 0, end: 0 });
  });

  test("scrolls as little as needed to show a row", () => {
    assert.equal(scrollToRow(layout, 1, 0, 100), 0);
    assert.equal(scrollToRow(layout, 2, 0, 100), 20);
    assert.equal(scrollToRow(layout, 4, 0, 100), 60);
    assert.equal(scrollToRow(layout, 0, 50, 100), 0);
    assert.equal(scrollToRow(layout, 1, 40, 20), 30);
    assert.equal(scrollToRow(layout, 1, 20, 20), 30);
    assert.equal(scrollToRow(layout, 9, 40, 100), 40);
  });

  test("windows 5,000 rows at a cost that grows no faster than the rows", (context) => {
    // Laying out is one pass over the rows and finding the window a binary search, so 32 times the rows may cost at
    // most 160 times the time (linear work grows about 32-fold); a step that went quadratic grows about 1,000-fold.
    const rows = (count: number): string[] => Array.from({ length: count }, (_, index) => `row-${index}`);
    const window = (rowIds: readonly string[]) => visibleRange(layoutRows(rowIds, () => undefined, 33), 80_000, 700, 480);
    const small = rows(156);
    const many = rows(5000);
    const range = window(many);
    assert.ok(range.end - range.start < 60);
    const { growth, fastest } = growthBetween(() => window(small), () => window(many));
    context.diagnostic(`layout and window of 5,000 rows: ${fastest.toFixed(3)} ms, ${growth.toFixed(1)}× the time at 156`);
    assert.ok(growth < 160, `32 times the rows took ${growth.toFixed(1)} times the time`);
  });
});
