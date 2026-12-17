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
 * The rows of one document in the project's translation tables, found without searching them for every field.
 *
 * @packageDocumentation
 */

import { textState } from "../states.ts";
import { ownerOf, textOf } from "../table.ts";
import type { TranslationEntry, TranslationTable } from "../table.ts";

/**
 * A row of a document, with the table it lies in.
 */
export interface OwnedRow {
  /** The row. */
  readonly entry: TranslationEntry;
  /** The table. */
  readonly table: TranslationTable;
}

/**
 * The languages a text is not ready in.
 */
export interface LanguageGaps {
  /** The tags of the languages without a text. */
  readonly missing: readonly string[];
  /** The tags of the languages whose text was made for an older line. */
  readonly outdated: readonly string[];
}

/** The rows by document and slot, kept as long as the content of their table. */
const indexes = new WeakMap<TranslationTable, ReadonlyMap<string, ReadonlyMap<string, TranslationEntry>>>();

/**
 * Sorts the rows of a table by the document and the slot they belong to.
 *
 * @param table - the table
 * @returns the rows
 */
function indexOf(table: TranslationTable): ReadonlyMap<string, ReadonlyMap<string, TranslationEntry>> {
  const known = indexes.get(table);
  if (known !== undefined) {
    return known;
  }
  const index = new Map<string, Map<string, TranslationEntry>>();
  for (const entry of table.entries) {
    const owner = ownerOf(entry);
    if (owner !== null) {
      const slots = index.get(owner.document) ?? new Map<string, TranslationEntry>();
      index.set(owner.document, slots);
      slots.set(owner.slot, entry);
    }
  }
  indexes.set(table, index);
  return index;
}

/**
 * Finds the rows of a document.
 *
 * @param tables - the tables a person sees
 * @param document - the document's id
 * @returns the rows by slot, also those that are set aside
 */
export function rowsOf(tables: readonly TranslationTable[], document: string): ReadonlyMap<string, OwnedRow> {
  const rows = new Map<string, OwnedRow>();
  for (const table of tables) {
    for (const [slot, entry] of indexOf(table).get(document) ?? []) {
      if (!rows.has(slot)) {
        rows.set(slot, { entry, table });
      }
    }
  }
  return rows;
}

/**
 * Returns the texts of rows in the language they are written in.
 *
 * @param rows - the rows by slot
 * @returns the texts by slot
 */
export function sourceTexts(rows: ReadonlyMap<string, OwnedRow>): ReadonlyMap<string, string> {
  return new Map([...rows].map(([slot, row]) => [slot, textOf(row.entry, row.table.sourceLocale) ?? ""]));
}

/**
 * Lists the languages a row is not ready in.
 *
 * @param row - the row
 * @returns the languages, in the order of the table; none for a row without a text of its own
 */
export function languageGaps(row: OwnedRow): LanguageGaps {
  const missing: string[] = [];
  const outdated: string[] = [];
  if ((textOf(row.entry, row.table.sourceLocale) ?? "") !== "") {
    for (const locale of row.table.locales) {
      const state = locale === row.table.sourceLocale ? "done" : textState(row.table, row.entry, locale);
      if (state === "missing") {
        missing.push(locale);
      } else if (state === "outdated") {
        outdated.push(locale);
      }
    }
  }
  return { missing, outdated };
}
