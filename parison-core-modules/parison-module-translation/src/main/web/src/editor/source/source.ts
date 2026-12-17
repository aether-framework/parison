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
 * The developer's view of a changed source text: which earlier texts the translations were written against, in which
 * languages, what changed, and the two ways to settle it.
 *
 * @remarks
 * Pure functions over the model, kept free of React and the UI kit so the Node tests can load them.
 *
 * A source change outdates every translation written against the text before it. The writer settles it in one of
 * three ways: keep the translations, when the change did not change the meaning (a typo, punctuation, casing); put
 * the earlier text back, which makes the translations current again; or leave them outdated for the translators.
 *
 * @packageDocumentation
 */

import { textHash } from "../../hash.ts";
import { isMissingText, setText, sourceHash } from "../../table.ts";
import type { TranslationEntry, TranslationTable } from "../../table.ts";

/**
 * One earlier source text and the languages whose translations were written against it.
 */
export interface EarlierSource {
  /** The earlier source text. */
  readonly text: string;
  /** The languages still translated from it, in the table's column order. */
  readonly locales: readonly string[];
}

/**
 * Returns the earlier source texts an entry's outdated translations were written against, grouped by text.
 *
 * @remarks
 * Usually there is one: the text before the last change. There are several when some languages were already outdated
 * by an earlier change and were not kept or translated since. Translations whose earlier text is not known (written
 * by a tool that does not keep it) are left out, since there is nothing to show or restore for them.
 *
 * @example
 * ```ts
 * earlierSources(table, entry); // [{ text: "Fire", locales: ["de", "ja"] }]
 * ```
 *
 * @param table - the table
 * @param entry - the entry
 * @returns the groups, the one with the most languages first
 */
export function earlierSources(table: TranslationTable, entry: TranslationEntry): readonly EarlierSource[] {
  const current = sourceHash(table, entry);
  if (current === undefined) {
    return [];
  }
  const groups = new Map<string, string[]>();
  for (const locale of table.locales) {
    if (locale === table.sourceLocale) {
      continue;
    }
    const text = entry.texts[locale];
    if (text === undefined || isMissingText(text.text) || text.basis === undefined || text.basis === current) {
      continue;
    }
    const earlier = entry.earlierSources?.[text.basis];
    if (earlier !== undefined) {
      groups.set(earlier, [...(groups.get(earlier) ?? []), locale]);
    }
  }
  return [...groups.entries()].map(([text, locales]) => ({ text, locales })).sort((a, b) => b.locales.length - a.locales.length);
}

/**
 * Counts the translations a change of the source text from `previous` outdates.
 *
 * @remarks
 * Works on the table before the change, and on the table after it: a translation written against `previous`, or one
 * of unknown basis, which the change takes as written against `previous`, is outdated by it.
 *
 * @param table - the table
 * @param entry - the entry
 * @param previous - the source text before the change
 * @param next - the source text after the change
 * @returns the number of translations outdated by the change; 0 if the text did not change
 */
export function outdatedByChange(table: TranslationTable, entry: TranslationEntry, previous: string, next: string): number {
  if (previous === next || isMissingText(previous)) {
    return 0;
  }
  const basis = textHash(previous);
  return table.locales.filter((locale) => {
    const text = locale === table.sourceLocale ? undefined : entry.texts[locale];
    return text !== undefined && !isMissingText(text.text) && (text.basis === undefined || text.basis === basis);
  }).length;
}

/**
 * Puts an earlier source text back, which makes the translations written against it current again.
 *
 * @example
 * ```ts
 * document.change((table) => restoreSource(table, entry.id, "Fire"), { label: t("source.change.restore") });
 * ```
 *
 * @param table - the table
 * @param entryId - the id of the entry
 * @param earlier - the earlier source text
 * @returns the changed table, or `table` itself if the source already is that text
 * @throws {@link TableRuleError} with `unknownEntry` if the table has no such entry
 */
export function restoreSource(table: TranslationTable, entryId: string, earlier: string): TranslationTable {
  return setText(table, entryId, table.sourceLocale, earlier);
}

/**
 * What kind of change a source change is, when it cannot have changed the meaning: only the casing, only the
 * punctuation, or only spaces and line breaks.
 */
export type ChangeKind = "casing" | "punctuation" | "whitespace";

/** Punctuation as Unicode defines it. */
const PUNCTUATION = /\p{P}/gu;

/** Runs of white space. */
const SPACES = /\s+/gu;

/**
 * Tells whether a source change can only be cosmetic, so the developer sees at once whether it matters.
 *
 * @example
 * ```ts
 * changeKind("Settings menu line 1", "Settings Menu line 1"); // "casing"
 * changeKind("Fire", "Fire!");                                 // "punctuation"
 * changeKind("Open the door", "Open door");                    // null: the wording changed
 * ```
 *
 * @param before - the earlier text
 * @param after - the current text
 * @returns the kind, or `null` when the wording changed or nothing did
 */
export function changeKind(before: string, after: string): ChangeKind | null {
  if (before === after) {
    return null;
  }
  if (before.replace(SPACES, " ").trim() === after.replace(SPACES, " ").trim()) {
    return "whitespace";
  }
  if (before.toLocaleLowerCase() === after.toLocaleLowerCase()) {
    return "casing";
  }
  const bare = (text: string): string => text.replace(PUNCTUATION, "").replace(SPACES, " ").trim();
  return bare(before) === bare(after) ? "punctuation" : null;
}

/**
 * The part of a text that changed, between the part both versions start with and the part both end with.
 */
export interface ChangedSpan {
  /** What both versions start with. */
  readonly start: string;
  /** What the earlier version has in the middle; empty when text was only added. */
  readonly removed: string;
  /** What the current version has in the middle; empty when text was only removed. */
  readonly added: string;
  /** What both versions end with. */
  readonly end: string;
}

/**
 * Finds the part of a text that changed, so a typo fix shows as the one character it is rather than as two whole
 * texts.
 *
 * @remarks
 * Compares code points, so an emoji or a character outside the Basic Multilingual Plane is never split.
 *
 * @example
 * ```ts
 * changedSpan("Fire", "Fire!"); // { start: "Fire", removed: "", added: "!", end: "" }
 * ```
 *
 * @param before - the earlier text
 * @param after - the current text
 * @returns the common start and end, and what changed between them
 */
export function changedSpan(before: string, after: string): ChangedSpan {
  const a = [...before];
  const b = [...after];
  let start = 0;
  while (start < a.length && start < b.length && a[start] === b[start]) {
    start += 1;
  }
  let end = 0;
  while (end < a.length - start && end < b.length - start && a[a.length - 1 - end] === b[b.length - 1 - end]) {
    end += 1;
  }
  return {
    start: a.slice(0, start).join(""),
    removed: a.slice(start, a.length - end).join(""),
    added: b.slice(start, b.length - end).join(""),
    end: a.slice(a.length - end).join(""),
  };
}
