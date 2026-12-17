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
 * The state of every text, derived from the stored fields exactly as the server derives it, the counts per state
 * that queues and progress bars show, and the progress the server reports.
 *
 * @remarks
 * Each text is in exactly one state, so the counts of a language add up to the number of entries. The first state
 * that applies wins:
 *
 * 1. `missing`: no text in the language, or only white space;
 * 2. `problem`, for a translation whose source text is missing;
 * 3. `outdated`: the translation's `basis` differs from the hash of the current source text;
 * 4. `problem`: a check fails with an error, or with a warning that is not dismissed;
 * 5. `draft`: the text is typed but not confirmed;
 * 6. `review`: the table asks for reviews, and the text is not approved as it stands;
 * 7. `done` otherwise.
 *
 * The source text is never outdated and never waits for a review.
 *
 * Counts are remembered per table and language: content is immutable, so a table that did not change is not counted
 * again, and the hashes of unchanged source texts are remembered by `hash.ts`.
 *
 * @packageDocumentation
 */

import { checkSource, checkTarget } from "./checks.ts";
import type { CheckFinding } from "./checks.ts";
import { textHash } from "./hash.ts";
import { isApproved, isMissingText, textOf } from "./table.ts";
import type { TranslationEntry, TranslationTable } from "./table.ts";

/**
 * The state of one text, which decides the queue it is listed in.
 */
export type TextState = "missing" | "outdated" | "problem" | "draft" | "review" | "done";

/**
 * Every state, in order of precedence.
 */
export const TEXT_STATES: readonly TextState[] = ["missing", "outdated", "problem", "draft", "review", "done"];

/**
 * The generic states the shell shows for a document's progress, as the server reports them.
 */
export type ProgressStateName = "MISSING" | "IN_PROGRESS" | "ATTENTION" | "PROBLEM" | "DONE";

/**
 * How far one target locale is translated, the same figures the server reports as the document's progress.
 */
export interface LocaleProgress {
  /** The locale. */
  readonly locale: string;
  /** The number of entries whose text in the locale is `done`. */
  readonly done: number;
  /** The number of entries. */
  readonly total: number;
  /** The number of entries in each generic state; states without an entry are absent. */
  readonly breakdown: Readonly<Partial<Record<ProgressStateName, number>>>;
}

/** The counts already computed, by table and locale. */
const countsCache = new WeakMap<TranslationTable, Map<string, Readonly<Record<TextState, number>>>>();

/**
 * Returns the failed checks of an entry's text in one locale.
 *
 * @remarks
 * A translation is checked against the source text, a source text only for its length. Dismissed warnings are
 * listed as well; {@link textState} leaves them out.
 *
 * @param table - the table
 * @param entry - the entry, one of the table's
 * @param locale - one of the table's locales
 * @returns the failed checks in check order, empty if the text is missing or passes every check
 */
export function textChecks(table: TranslationTable, entry: TranslationEntry, locale: string): readonly CheckFinding[] {
  const text = textOf(entry, locale);
  if (isMissingText(text) || text === undefined) {
    return [];
  }
  return locale === table.sourceLocale
    ? checkSource(text, entry.maxLength)
    : checkTarget(textOf(entry, table.sourceLocale), text, entry.maxLength);
}

/**
 * Returns the state of an entry's text in one locale, as described on this module.
 *
 * @example
 * ```ts
 * textState(table, entry, "ja"); // "outdated" after the English source changed
 * ```
 *
 * @param table - the table
 * @param entry - the entry, one of the table's
 * @param locale - one of the table's locales
 * @returns the state
 */
export function textState(table: TranslationTable, entry: TranslationEntry, locale: string): TextState {
  const text = Object.hasOwn(entry.texts, locale) ? entry.texts[locale] : undefined;
  if (text === undefined || isMissingText(text.text)) {
    return "missing";
  }
  const isSource = locale === table.sourceLocale;
  if (!isSource) {
    const source = textOf(entry, table.sourceLocale);
    if (source === undefined || isMissingText(source)) {
      return "problem";
    }
    if (text.basis !== undefined && text.basis !== textHash(source)) {
      return "outdated";
    }
  }
  const dismissed = text.dismissed ?? [];
  if (textChecks(table, entry, locale).some((finding) => finding.severity === "error" || !dismissed.includes(finding.id))) {
    return "problem";
  }
  if (text.draft === true) {
    return "draft";
  }
  if (!isSource && table.review === true && !isApproved(text)) {
    return "review";
  }
  return "done";
}

/**
 * Counts the texts of one locale by state, for the queues and the stacked bar.
 *
 * @remarks
 * The counts add up to the number of entries. They are remembered for the table and locale, so asking again for an
 * unchanged table costs nothing.
 *
 * @param table - the table
 * @param locale - one of the table's locales
 * @returns the number of entries in each state, zero for a state without one
 */
export function stateCounts(table: TranslationTable, locale: string): Readonly<Record<TextState, number>> {
  let byLocale = countsCache.get(table);
  if (byLocale === undefined) {
    byLocale = new Map();
    countsCache.set(table, byLocale);
  }
  let counts = byLocale.get(locale);
  if (counts === undefined) {
    const result: Record<TextState, number> = { missing: 0, outdated: 0, problem: 0, draft: 0, review: 0, done: 0 };
    for (const entry of table.entries) {
      result[textState(table, entry, locale)]++;
    }
    counts = result;
    byLocale.set(locale, counts);
  }
  return counts;
}

/**
 * Returns the generic state the shell shows for a state in the document's progress.
 *
 * @param state - the state
 * @returns `ATTENTION` for `outdated`, `IN_PROGRESS` for `draft` and `review`, and the state of the same name otherwise
 */
export function progressState(state: TextState): ProgressStateName {
  switch (state) {
    case "missing":
      return "MISSING";
    case "outdated":
      return "ATTENTION";
    case "problem":
      return "PROBLEM";
    case "draft":
    case "review":
      return "IN_PROGRESS";
    case "done":
      return "DONE";
  }
}

/**
 * Returns how far the table is translated, the same figures the server reports as the document's progress.
 *
 * @remarks
 * Every locale except the source locale gets one item, in column order; the source locale is where texts are written
 * first, so it is not translation work. `done` counts the `done` texts.
 *
 * @param table - the table
 * @returns the progress per target locale, empty for a table with only its source locale
 */
export function progress(table: TranslationTable): readonly LocaleProgress[] {
  return table.locales
    .filter((locale) => locale !== table.sourceLocale)
    .map((locale) => {
      const counts = stateCounts(table, locale);
      const breakdown: Partial<Record<ProgressStateName, number>> = {};
      for (const state of TEXT_STATES) {
        if (counts[state] > 0) {
          const name = progressState(state);
          breakdown[name] = (breakdown[name] ?? 0) + counts[state];
        }
      }
      return { locale, done: counts.done, total: table.entries.length, breakdown };
    });
}
