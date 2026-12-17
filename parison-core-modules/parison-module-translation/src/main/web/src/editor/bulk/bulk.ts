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
 * The bulk actions on the strings selected in the grid: what each one applies to, what it does, and how its Undo puts
 * back exactly what it changed.
 *
 * @remarks
 * Pure functions over the model, kept free of React and the UI kit so the Node tests can load them; the bulk bar is a
 * thin layer over them.
 *
 * An action works on the selected strings it applies to and leaves the others alone, so a selection can mix strings
 * in every state. The language actions (confirm, approve, copy the source, clear) work in the working language and
 * never in the source language; keeping translations works in every language at once; the string actions (maximum
 * length, speaker, delete) work on every selected string.
 *
 * @packageDocumentation
 */

import { isBlank } from "../../checks.ts";
import { textState } from "../../states.ts";
import {
  TableRuleError,
  approveText,
  confirmText,
  isMissingText,
  isOwned,
  keepTranslations,
  removeEntries,
  setMaxLength,
  setSpeaker,
  setText,
  sourceHash,
  textOf,
} from "../../table.ts";
import type { TranslationEntry, TranslationTable } from "../../table.ts";
import { restoreEntry } from "../rows.ts";

/**
 * A bulk action of the grid.
 *
 * @remarks
 * - `confirm`: confirms the drafts of the working language that have no error.
 * - `keep`: keeps the translations of every language that a change of the source outdated, as after a typo fix.
 * - `approve`: approves the texts of the working language waiting for a review.
 * - `copySource`: copies the source text into the empty texts of the working language, for names that stay the same.
 * - `maxLength`: sets or removes the maximum length.
 * - `speaker`: sets or removes the speaker.
 * - `clear`: deletes the texts of the working language.
 * - `delete`: deletes the strings in every language.
 */
export type BulkAction = "confirm" | "keep" | "approve" | "copySource" | "maxLength" | "speaker" | "clear" | "delete";

/** Every bulk action, in the order the bulk bar offers them. */
export const BULK_ACTIONS: readonly BulkAction[] = Object.freeze([
  "confirm",
  "keep",
  "approve",
  "copySource",
  "maxLength",
  "speaker",
  "clear",
  "delete",
]);

/**
 * The value an action sets: the maximum length (`undefined` removes it) or the speaker (the empty string removes it).
 */
export interface BulkValue {
  /** The maximum length for `maxLength`; `undefined` removes the limit. */
  readonly maxLength?: number;
  /** The speaker for `speaker`; the empty string removes it. */
  readonly speaker?: string;
}

/**
 * Returns the earlier source texts an entry's outdated translations were written against, each once.
 *
 * @param table - the table
 * @param entry - the entry
 * @returns the earlier texts that are still known, in the order of the table's locales
 */
export function outdatedBases(table: TranslationTable, entry: TranslationEntry): readonly string[] {
  const current = sourceHash(table, entry);
  if (current === undefined) {
    return [];
  }
  const earlier: string[] = [];
  for (const locale of table.locales) {
    const basis = locale === table.sourceLocale ? undefined : entry.texts[locale]?.basis;
    const text = basis === undefined || basis === current ? undefined : entry.earlierSources?.[basis];
    if (text !== undefined && !earlier.includes(text)) {
      earlier.push(text);
    }
  }
  return earlier;
}

/**
 * Keeps every translation of an entry that a change of its source outdated: each counts as written against the
 * current source text.
 *
 * @param table - the table
 * @param entryId - the id of the entry
 * @returns the changed table, or `table` itself if nothing of the entry was outdated
 * @throws {@link TableRuleError} with `unknownEntry` if the table has no such entry
 */
export function keepAllTranslations(table: TranslationTable, entryId: string): TranslationTable {
  const entry = table.entries.find((each) => each.id === entryId);
  if (entry === undefined) {
    // Let the model's own rule name the missing entry.
    return keepTranslations(table, entryId, "");
  }
  let next = table;
  for (const earlier of outdatedBases(table, entry)) {
    next = keepTranslations(next, entryId, earlier);
  }
  return next;
}

/**
 * Tells whether an action applies to one entry.
 *
 * @param table - the table
 * @param entry - the entry
 * @param action - the action
 * @param locale - the working language
 * @returns `true` if the action would change the entry
 */
export function appliesTo(table: TranslationTable, entry: TranslationEntry, action: BulkAction, locale: string): boolean {
  const target = locale !== table.sourceLocale && table.locales.includes(locale);
  switch (action) {
    case "confirm":
      return target && textState(table, entry, locale) === "draft";
    case "keep":
      return outdatedBases(table, entry).length > 0;
    case "approve":
      return target && table.review === true && textState(table, entry, locale) === "review";
    case "copySource": {
      const source = textOf(entry, table.sourceLocale);
      return target && isMissingText(textOf(entry, locale)) && source !== undefined && !isBlank(source);
    }
    case "clear":
      return target && textOf(entry, locale) !== undefined;
    case "maxLength":
    case "speaker":
      return true;
    case "delete":
      // A string of a module document goes only with its document.
      return !isOwned(entry);
  }
}

/**
 * Counts, for every action, how many of the selected strings it applies to.
 *
 * @example
 * ```ts
 * bulkCounts(table, selection, "de"); // { confirm: 4, keep: 9, approve: 0, …, delete: 12 }
 * ```
 *
 * @param table - the table
 * @param ids - the ids of the selected strings; ids the table no longer has are left out
 * @param locale - the working language
 * @returns the count per action
 */
export function bulkCounts(table: TranslationTable, ids: Iterable<string>, locale: string): Readonly<Record<BulkAction, number>> {
  const counts: Record<BulkAction, number> = { confirm: 0, keep: 0, approve: 0, copySource: 0, maxLength: 0, speaker: 0, clear: 0, delete: 0 };
  for (const entry of selectedEntries(table, ids)) {
    for (const action of BULK_ACTIONS) {
      if (appliesTo(table, entry, action, locale)) {
        counts[action] += 1;
      }
    }
  }
  return counts;
}

/**
 * Returns the selected entries the table still has, in table order.
 *
 * @param table - the table
 * @param ids - the ids of the selected strings
 * @returns the entries
 */
export function selectedEntries(table: TranslationTable, ids: Iterable<string>): readonly TranslationEntry[] {
  const wanted = new Set(ids);
  return table.entries.filter((entry) => wanted.has(entry.id));
}

/**
 * Applies an operation of the model, keeping the content when its rule refuses it.
 *
 * @param table - the current content
 * @param operation - the operation
 * @returns the changed content, or `table` if the operation was refused
 */
function attempt(table: TranslationTable, operation: (table: TranslationTable) => TranslationTable): TranslationTable {
  try {
    return operation(table);
  } catch (error) {
    if (error instanceof TableRuleError) {
      return table;
    }
    throw error;
  }
}

/**
 * Applies a bulk action to the selected strings it applies to.
 *
 * @remarks
 * Strings the action does not apply to stay as they are, and so does a string whose change the model refuses, such
 * as one someone else removed a moment ago. The whole action is one change, so it is one step of the undo history.
 *
 * @example
 * ```ts
 * document.change((table) => applyBulk(table, "keep", selection, locale), { label: t("bulk.change.keep") });
 * ```
 *
 * @param table - the table
 * @param action - the action
 * @param ids - the ids of the selected strings
 * @param locale - the working language
 * @param value - the maximum length or the speaker, for the actions that set one
 * @returns the changed table, or `table` itself if the action changed nothing
 */
export function applyBulk(
  table: TranslationTable,
  action: BulkAction,
  ids: Iterable<string>,
  locale: string,
  value: BulkValue = {},
): TranslationTable {
  const entries = selectedEntries(table, ids).filter((entry) => appliesTo(table, entry, action, locale));
  if (action === "delete") {
    return entries.length === 0 ? table : removeEntries(table, entries.map((entry) => entry.id));
  }
  let next = table;
  for (const entry of entries) {
    next = attempt(next, (current) => {
      switch (action) {
        case "confirm":
          return confirmText(current, entry.id, locale);
        case "keep":
          return keepAllTranslations(current, entry.id);
        case "approve":
          return approveText(current, entry.id, locale);
        case "copySource":
          return setText(current, entry.id, locale, textOf(entry, current.sourceLocale) ?? "");
        case "clear":
          return setText(current, entry.id, locale, "");
        case "maxLength":
          return setMaxLength(current, entry.id, value.maxLength);
        case "speaker":
          return setSpeaker(current, entry.id, value.speaker ?? "");
      }
    });
  }
  return next;
}

/**
 * What a bulk action changed: every touched string as it was before and after, so its Undo can put back exactly that.
 */
export interface BulkChange {
  /** The strings before the action, with their positions. */
  readonly before: ReadonlyMap<string, { readonly entry: TranslationEntry; readonly index: number }>;
  /** The strings after the action; `undefined` for a deleted string. */
  readonly after: ReadonlyMap<string, TranslationEntry | undefined>;
}

/**
 * Records what an action changed between two tables, string by string.
 *
 * @param before - the table before the action
 * @param after - the table after it
 * @returns the strings that differ, with both versions
 */
export function bulkChange(before: TranslationTable, after: TranslationTable): BulkChange {
  const was = new Map<string, { readonly entry: TranslationEntry; readonly index: number }>();
  const now = new Map<string, TranslationEntry | undefined>();
  const afterById = new Map(after.entries.map((entry) => [entry.id, entry]));
  before.entries.forEach((entry, index) => {
    const changed = afterById.get(entry.id);
    if (changed !== entry) {
      was.set(entry.id, { entry, index });
      now.set(entry.id, changed);
    }
  });
  return { before: was, after: now };
}

/**
 * Tells whether two values of the model are equal, property by property.
 *
 * @param a - one value
 * @param b - the other
 * @returns `true` if both hold the same content
 */
export function sameContent(a: unknown, b: unknown): boolean {
  if (a === b) {
    return true;
  }
  if (typeof a !== "object" || typeof b !== "object" || a === null || b === null || Array.isArray(a) !== Array.isArray(b)) {
    return false;
  }
  const keysA = Object.keys(a);
  const keysB = Object.keys(b);
  return (
    keysA.length === keysB.length
    && keysA.every((key) => Object.hasOwn(b, key) && sameContent((a as Record<string, unknown>)[key], (b as Record<string, unknown>)[key]))
  );
}

/**
 * The result of undoing a bulk action.
 */
export interface BulkRevert {
  /** The table with the action undone where it could be. */
  readonly table: TranslationTable;
  /** How many strings were left as they are because someone changed them since, or took a deleted string's key. */
  readonly skipped: number;
}

/**
 * Undoes a bulk action on the current table, string by string.
 *
 * @remarks
 * Undo must not undo what happened since, so a string goes back only while it is exactly as the action left it; a
 * string someone changed meanwhile, by hand or in another change, keeps that change and counts as skipped. A deleted
 * string comes back where it was, unless another string has taken its key. Texts of languages the table no longer has
 * stay gone.
 *
 * @param current - the table now
 * @param change - what the action changed
 * @returns the table and the number of strings skipped
 */
export function revertBulk(current: TranslationTable, change: BulkChange): BulkRevert {
  let skipped = 0;
  const locales = new Set(current.locales);
  const withLocales = (entry: TranslationEntry): TranslationEntry => ({
    ...entry,
    texts: Object.fromEntries(Object.entries(entry.texts).filter(([locale]) => locales.has(locale))),
  });
  const entries = current.entries.map((entry) => {
    if (!change.after.has(entry.id)) {
      return entry;
    }
    const was = change.before.get(entry.id);
    const left = change.after.get(entry.id);
    if (was === undefined || left === undefined) {
      return entry;
    }
    if (!sameContent(entry, left)) {
      skipped += 1;
      return entry;
    }
    return withLocales(was.entry);
  });
  let table: TranslationTable = { ...current, entries };
  const deleted = [...change.before.values()].filter(({ entry }) => change.after.get(entry.id) === undefined).sort((a, b) => a.index - b.index);
  for (const { entry, index } of deleted) {
    const restored = restoreEntry(table, entry, index);
    if (restored === null) {
      skipped += 1;
    } else {
      table = restored;
    }
  }
  const unchanged = table.entries.length === current.entries.length && table.entries.every((entry, at) => entry === current.entries[at]);
  return { table: unchanged ? current : table, skipped };
}
