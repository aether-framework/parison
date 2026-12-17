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
 * Finding the rows of a document and the languages that miss a text.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import type { TranslationEntry, TranslationTable } from "../table.ts";
import { languageGaps, rowsOf, sourceTexts } from "./rows.ts";

/**
 * Makes a row.
 *
 * @param document - the owning document
 * @param slot - the slot
 * @param texts - the texts by language
 * @returns the row
 */
function row(document: string, slot: string, texts: TranslationEntry["texts"]): TranslationEntry {
  return { id: `${document}-${slot}`, key: `${document}.${slot}`, texts, owner: { document, slot, module: "acme.scenes" } };
}

/** A table with two rows of one scene, one of another, and one of its own. */
const TABLE: TranslationTable = {
  sourceLocale: "en",
  locales: ["en", "de", "ja"],
  entries: [
    row("s1", "a", { en: { text: "Hello" }, ja: { text: "やあ" } }),
    row("s1", "b", { en: { text: "" } }),
    row("s2", "a", { en: { text: "Other" } }),
    { id: "own", key: "menu.start", texts: { en: { text: "Start" } } },
  ],
};

test("finds only the rows of the document, in every table", () => {
  const second: TranslationTable = { ...TABLE, entries: [row("s1", "c", { en: { text: "Third" } })] };
  assert.deepEqual([...sourceTexts(rowsOf([TABLE, second], "s1"))], [["a", "Hello"], ["b", ""], ["c", "Third"]]);
  assert.equal(rowsOf([TABLE], "s3").size, 0);
});

test("names the languages that miss a text, and none while the line itself is empty", () => {
  const rows = rowsOf([TABLE], "s1");
  const [hello, empty] = [rows.get("a"), rows.get("b")];
  assert.ok(hello !== undefined && empty !== undefined);
  assert.deepEqual(languageGaps(hello), { missing: ["de"], outdated: [] });
  assert.deepEqual(languageGaps(empty), { missing: [], outdated: [] });
});
