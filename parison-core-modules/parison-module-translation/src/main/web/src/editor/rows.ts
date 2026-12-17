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
 * What the grid shows of a table: the columns in their order, the rows the search and the queue chips leave, and
 * putting a removed string back.
 *
 * @remarks
 * Pure functions over the model, so the view stays a thin layer and the rules are tested without a DOM.
 *
 * The columns follow the person's question: the source first, then the language they work in, then the other
 * languages in table order, then the columns other modules contribute. There is no key, note or number column; the
 * key is the second line of the source cell and the note is an icon there.
 *
 * @packageDocumentation
 */

import { isOwned, isValidKey } from "../table.ts";
import type { TranslationEntry, TranslationTable } from "../table.ts";
import { inList } from "./work/queues.ts";
import type { ListId } from "./work/queues.ts";

/** The prefix of the id of a text column; the locale follows it. */
const TEXT_PREFIX = "text:";

/** The prefix of the id of a column another module contributes; the contribution's key follows it. */
const CONTRIBUTED_PREFIX = "slot:";

/**
 * One row of the grid: a string and its position in the whole table.
 */
export interface VisibleRow {
  /** The string. */
  readonly entry: TranslationEntry;
  /** The string's position in the table, counting from 1, whatever the filter hides. */
  readonly number: number;
}

/**
 * Returns the id of the text column of a locale.
 *
 * @param locale - the locale
 * @returns the column id, such as `text:de`
 */
export function textColumn(locale: string): string {
  return TEXT_PREFIX + locale;
}

/**
 * Returns the locale of a text column.
 *
 * @param columnId - the column id
 * @returns the locale, or `null` for a contributed column
 */
export function columnLocale(columnId: string): string | null {
  return columnId.startsWith(TEXT_PREFIX) ? columnId.slice(TEXT_PREFIX.length) : null;
}

/**
 * Returns the id of the column of a contribution.
 *
 * @param key - the contribution's key, such as `acme.npc:npc`
 * @returns the column id, such as `slot:acme.npc:npc`
 */
export function contributedColumn(key: string): string {
  return CONTRIBUTED_PREFIX + key;
}

/**
 * Returns the contribution of a contributed column.
 *
 * @param columnId - the column id
 * @returns the contribution's key, or `null` for a text column
 */
export function columnContribution(columnId: string): string | null {
  return columnId.startsWith(CONTRIBUTED_PREFIX) ? columnId.slice(CONTRIBUTED_PREFIX.length) : null;
}

/**
 * Returns the locales in the order of their columns: the source first, then the working language, then the others
 * in table order.
 *
 * @param table - the table
 * @param working - the language the person works in; the source language or a locale the table lacks changes nothing
 * @returns the locales
 */
export function orderedLocales(table: TranslationTable, working?: string): readonly string[] {
  const first = working !== undefined && working !== table.sourceLocale && table.locales.includes(working) ? [working] : [];
  return [
    table.sourceLocale,
    ...first,
    ...table.locales.filter((locale) => locale !== table.sourceLocale && !first.includes(locale)),
  ];
}

/**
 * Returns the visible columns: the text of every locale that is not hidden, then the contributed columns that are not.
 *
 * @param table - the table
 * @param hidden - the hidden locales and contribution keys
 * @param working - the language the person works in, whose column follows the source
 * @param contributed - the keys of the contributions to the column slot, in their order
 * @returns the column ids in display order
 */
export function visibleColumns(
  table: TranslationTable,
  hidden: readonly string[],
  working?: string,
  contributed: readonly string[] = [],
): readonly string[] {
  const off = new Set(hidden);
  const texts = orderedLocales(table, working).filter((locale) => !off.has(locale)).map(textColumn);
  return [...texts, ...contributed.filter((key) => !off.has(key)).map(contributedColumn)];
}

/**
 * The lower-case text the search looks in, per string; strings are immutable, so the text never goes stale.
 */
const haystacks = new WeakMap<TranslationEntry, string>();

/**
 * Tells whether a string's key, one of its texts, its note or its speaker contains a text, ignoring case.
 *
 * @param entry - the string
 * @param needle - the text in lower case; the empty text matches every string
 * @returns `true` if the string matches
 */
export function matchesQuery(entry: TranslationEntry, needle: string): boolean {
  if (needle === "") {
    return true;
  }
  let haystack = haystacks.get(entry);
  if (haystack === undefined) {
    haystack = [entry.key, ...Object.values(entry.texts).map((text) => text.text), entry.note ?? "", entry.speaker ?? ""]
      .join("\n")
      .toLocaleLowerCase();
    haystacks.set(entry, haystack);
  }
  return haystack.includes(needle);
}

/**
 * Returns the rows the search and the queue chip leave.
 *
 * @remarks
 * The chip names one of the lists of the working language, as the Work view counts them, so a chip's count and the
 * rows it leaves always agree. `pinned` strings are shown even when they do not match, so a row someone has just added
 * or translated does not vanish under their hands; the view clears the pins whenever the filter changes. A locale the
 * table no longer has shows every string.
 *
 * @example
 * ```ts
 * filterRows(table, "", "ja", "to-translate"); // the strings still to translate into Japanese
 * ```
 *
 * @param table - the table
 * @param query - the search text, as typed; blanks around it are ignored
 * @param locale - the working language the list belongs to
 * @param list - the list, `all` for every string
 * @param pinned - the ids of strings to show regardless of the filter
 * @returns the rows in table order
 */
export function filterRows(
  table: TranslationTable,
  query: string,
  locale: string,
  list: ListId,
  pinned: ReadonlySet<string> = new Set(),
): readonly VisibleRow[] {
  const needle = query.trim().toLocaleLowerCase();
  const listed = list !== "all" && table.locales.includes(locale);
  const rows: VisibleRow[] = [];
  table.entries.forEach((entry, index) => {
    if (pinned.has(entry.id) || (matchesQuery(entry, needle) && (!listed || inList(table, entry, locale, list)))) {
      rows.push({ entry, number: index + 1 });
    }
  });
  return rows;
}

/**
 * Puts a removed string back where it was, with the texts of the locales the table still has.
 *
 * @remarks
 * Used by the "Undo" of a removal, which must not undo whatever else happened since. Returns `table` itself when the
 * string is back already, and `null` when another string has taken its key in the meantime, or when the string belongs
 * to a module document ({@link isOwned}): only its module puts such a string in a table.
 *
 * @param table - the table
 * @param entry - the removed string
 * @param index - its former position; clamped to the strings
 * @returns the table with the string, `table` if it has it already, or `null` if its key is taken or it is owned
 */
export function restoreEntry(table: TranslationTable, entry: TranslationEntry, index: number): TranslationTable | null {
  if (table.entries.some((each) => each.id === entry.id)) {
    return table;
  }
  if (isOwned(entry)) {
    return null;
  }
  if (!isValidKey(entry.key) || table.entries.some((each) => each.key === entry.key)) {
    return null;
  }
  const locales = new Set(table.locales);
  const texts = Object.fromEntries(Object.entries(entry.texts).filter(([locale]) => locales.has(locale)));
  const entries = [...table.entries];
  entries.splice(Math.min(Math.max(0, index), entries.length), 0, { ...entry, texts });
  return { ...table, entries };
}

/**
 * Splits a key for an ellipsis in its middle: the start, which may be cut, and the end, which always shows, so keys
 * that share a long prefix stay apart.
 *
 * @example
 * ```ts
 * splitKey("dialogue.sonnenbach.shout_fire"); // ["dialogue.sonnenbach.", "shout_fire"]
 * ```
 *
 * @param key - the key
 * @param tail - how many code points the end keeps
 * @returns the start and the end; the end is empty for a key no longer than `tail`
 */
export function splitKey(key: string, tail = 10): readonly [string, string] {
  const points = [...key];
  if (points.length <= tail) {
    return [key, ""];
  }
  return [points.slice(0, -tail).join(""), points.slice(-tail).join("")];
}
