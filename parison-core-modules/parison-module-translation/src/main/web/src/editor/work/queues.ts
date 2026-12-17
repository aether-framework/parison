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
 * The work queues of a table, the way the Work view lists them: which strings need someone in a language, and how
 * many, with the same ids, states and activities the server declares and the same counts it reports.
 *
 * @remarks
 * Kept free of React and the UI kit, so the Node tests and the contract test can load it.
 *
 * For a target language the queues are exclusive, because every text has exactly one state: *To translate* holds the
 * missing texts and the drafts (a text a reviewer sent back is a draft), *Outdated*, *Needs review* and *Problems*
 * hold their states, and what is left is *Done*. The counts of a language therefore add up to the number of strings.
 *
 * For the source language the queues answer the writer's questions and may overlap: a string can have made
 * translations outdated and lack a note at the same time.
 *
 * @packageDocumentation
 */

import { isBlank } from "../../checks.ts";
import { textState } from "../../states.ts";
import type { ProgressStateName, TextState } from "../../states.ts";
import { isMissingText } from "../../table.ts";
import type { TranslationEntry, TranslationTable } from "../../table.ts";

/**
 * The id of a work queue, as the server declares it and as a view intent names it.
 */
export type QueueId =
  | "to-translate"
  | "outdated"
  | "needs-review"
  | "problems"
  | "to-write"
  | "made-outdated"
  | "without-note"
  | "source-problems";

/**
 * A list the Work view offers: a work queue, the finished strings of a language, or every string.
 */
export type ListId = QueueId | "done" | "all";

/**
 * The state a list is drawn in by the kit's state components.
 */
export type ListLook = "missing" | "outdated" | "review" | "problem" | "done" | "all";

/**
 * A work queue as the server declares it.
 */
export interface QueueDefinition {
  /** The id. */
  readonly id: QueueId;
  /** The generic state that gives the queue its color and precedence in the shell. */
  readonly state: ProgressStateName;
  /** The module's activities the queue serves. */
  readonly activities: readonly string[];
  /** `target` for the queues of a language strings are translated into, `source` for those of the source language. */
  readonly scope: "target" | "source";
  /** Whether only a person who chose one of its activities sees the queue; absent when everybody does. */
  readonly exclusive?: true;
}

/**
 * Every work queue of a translation table, in the order the server declares them.
 */
export const QUEUES: readonly QueueDefinition[] = Object.freeze([
  { id: "to-translate", state: "MISSING", activities: ["translate"], scope: "target" },
  { id: "outdated", state: "ATTENTION", activities: ["translate"], scope: "target" },
  { id: "needs-review", state: "IN_PROGRESS", activities: ["review"], scope: "target" },
  { id: "problems", state: "PROBLEM", activities: ["translate", "review"], scope: "target" },
  { id: "to-write", state: "MISSING", activities: ["write-source"], scope: "source" },
  { id: "made-outdated", state: "ATTENTION", activities: ["write-source"], scope: "source" },
  { id: "without-note", state: "MISSING", activities: ["write-source"], scope: "source", exclusive: true },
  { id: "source-problems", state: "PROBLEM", activities: ["write-source"], scope: "source" },
] as const satisfies readonly QueueDefinition[]);

/**
 * The activities of the module, as the server declares them.
 */
export const ACTIVITIES: readonly string[] = Object.freeze(["translate", "review", "write-source"]);

/** The look of every list. */
const LOOKS: Readonly<Record<ListId, ListLook>> = {
  "to-translate": "missing",
  outdated: "outdated",
  "needs-review": "review",
  problems: "problem",
  "to-write": "missing",
  "made-outdated": "outdated",
  "without-note": "missing",
  "source-problems": "problem",
  done: "done",
  all: "all",
};

/**
 * One count of open work, in the shape the server reports a document's `work` in.
 */
export interface WorkCount {
  /** The queue. */
  readonly queue: QueueId;
  /** The language the work is in. */
  readonly scope: { readonly kind: "LANGUAGE"; readonly id: string };
  /** How many strings are in the queue; never 0, since empty queues are left out. */
  readonly count: number;
}

/**
 * Returns the look of a list, for its icon and color.
 *
 * @param list - the list
 * @returns the look
 */
export function listLook(list: ListId): ListLook {
  return LOOKS[list];
}

/**
 * Tells whether a language is the table's source language, where the writer's queues apply.
 *
 * @param table - the table
 * @param locale - one of the table's locales
 * @returns `true` for the source language
 */
export function isSourceScope(table: TranslationTable, locale: string): boolean {
  return locale === table.sourceLocale;
}

/**
 * Tells whether a person sees a list: every list but a queue exclusive to activities they did not choose.
 *
 * @remarks
 * "Notes to write" is such a queue: only the people who write the source can write notes, so nobody else is shown it.
 * A person who has not said what they do has chosen none of the activities.
 *
 * @example
 * ```ts
 * seesList("without-note", ["translate"]); // false
 * seesList("without-note", ["write-source"]); // true
 * seesList("to-translate", null); // true
 * ```
 *
 * @param list - the list
 * @param activities - the module's activities the person chose, or `null` while they have not chosen
 * @returns `true` when the list is shown to them
 */
export function seesList(list: ListId, activities: readonly string[] | null): boolean {
  const queue: QueueDefinition | undefined = QUEUES.find((each) => each.id === list);
  return queue?.exclusive !== true || (activities !== null && queue.activities.some((activity) => activities.includes(activity)));
}

/**
 * Returns the lists of a language in the order people see them: most urgent first, then *Done* and *All strings*.
 *
 * @remarks
 * The review queue is offered only when the table asks for reviews, so a small team never sees a queue it does not use.
 * The source language gets the writer's queues and no list of finished strings. Given the person's activities, a
 * queue exclusive to activities they did not choose is left out (see {@link seesList}).
 *
 * @param table - the table
 * @param locale - one of the table's locales
 * @param activities - the module's activities the person chose, `null` while they have not chosen, or `undefined` for
 *   every list whoever looks
 * @returns the lists
 */
export function listsOf(table: TranslationTable, locale: string, activities?: readonly string[] | null): readonly ListId[] {
  const lists: readonly ListId[] = isSourceScope(table, locale)
    ? ["to-write", "made-outdated", "without-note", "source-problems", "all"]
    : table.review === true
      ? ["to-translate", "outdated", "needs-review", "problems", "done", "all"]
      : ["to-translate", "outdated", "problems", "done", "all"];
  return activities === undefined ? lists : lists.filter((list) => seesList(list, activities));
}

/**
 * Returns the list a text of a target language belongs to by its state.
 *
 * @param state - the state of the text
 * @returns the queue, or `done`
 */
export function listOfState(state: TextState): ListId {
  switch (state) {
    case "missing":
    case "draft":
      return "to-translate";
    case "outdated":
      return "outdated";
    case "review":
      return "needs-review";
    case "problem":
      return "problems";
    case "done":
      return "done";
  }
}

/**
 * Tells whether an entry has a translation in any target language.
 *
 * @param table - the table
 * @param entry - the entry
 * @returns `true` if some target language has a text
 */
function translatedAnywhere(table: TranslationTable, entry: TranslationEntry): boolean {
  return table.locales.some((locale) => locale !== table.sourceLocale && !isMissingText(entry.texts[locale]?.text));
}

/**
 * Returns the source queues an entry is in; they may overlap.
 *
 * @param table - the table
 * @param entry - the entry
 * @returns the queues, in declaration order
 */
export function sourceQueuesOf(table: TranslationTable, entry: TranslationEntry): readonly QueueId[] {
  const queues: QueueId[] = [];
  const state = textState(table, entry, table.sourceLocale);
  // A source text missing under existing translations is a problem in the source, not a text still to write.
  const problem = state === "problem" || (state === "missing" && translatedAnywhere(table, entry));
  if (!problem && (state === "missing" || state === "draft")) {
    queues.push("to-write");
  }
  if (table.locales.some((locale) => locale !== table.sourceLocale && textState(table, entry, locale) === "outdated")) {
    queues.push("made-outdated");
  }
  if (entry.note === undefined || isBlank(entry.note)) {
    queues.push("without-note");
  }
  if (problem) {
    queues.push("source-problems");
  }
  return queues;
}

/**
 * Tells whether an entry is in a list of a language.
 *
 * @param table - the table
 * @param entry - the entry
 * @param locale - one of the table's locales
 * @param list - the list
 * @returns `true` if the entry is listed there
 */
export function inList(table: TranslationTable, entry: TranslationEntry, locale: string, list: ListId): boolean {
  if (list === "all") {
    return true;
  }
  if (isSourceScope(table, locale)) {
    return list !== "done" && sourceQueuesOf(table, entry).includes(list);
  }
  return listOfState(textState(table, entry, locale)) === list;
}

/**
 * Returns the entries of a list in the order the Work view walks them.
 *
 * @remarks
 * Table order, except in *To translate*, where the drafts come first: the translator started them and left them
 * there, so they are what to finish first.
 *
 * @param table - the table
 * @param locale - one of the table's locales
 * @param list - the list
 * @returns the entries
 */
export function listEntries(table: TranslationTable, locale: string, list: ListId): readonly TranslationEntry[] {
  const listed = table.entries.filter((entry) => inList(table, entry, locale, list));
  if (list !== "to-translate") {
    return listed;
  }
  const started = listed.filter((entry) => textState(table, entry, locale) === "draft");
  return started.length === 0 ? listed : [...started, ...listed.filter((entry) => !started.includes(entry))];
}

/**
 * Counts the strings of every list of a language.
 *
 * @param table - the table
 * @param locale - one of the table's locales
 * @returns the count per list of {@link listsOf}; the target queues and *Done* add up to the number of strings
 */
export function listCounts(table: TranslationTable, locale: string): Readonly<Partial<Record<ListId, number>>> {
  const counts: Partial<Record<ListId, number>> = {};
  for (const list of listsOf(table, locale)) {
    counts[list] = 0;
  }
  for (const entry of table.entries) {
    if (isSourceScope(table, locale)) {
      for (const queue of sourceQueuesOf(table, entry)) {
        counts[queue] = (counts[queue] ?? 0) + 1;
      }
    } else {
      const list = listOfState(textState(table, entry, locale));
      counts[list] = (counts[list] ?? 0) + 1;
    }
  }
  counts.all = table.entries.length;
  return counts;
}

/**
 * Returns the list the Work view opens on: the first one with strings in it, in the order people see them, with the
 * lists of the person's own activities first.
 *
 * @remarks
 * The finished strings are never the default; with nothing open, the view opens on *All strings*. A person who chose
 * activities lands on the first list one of them serves that has strings in it, so a reviewer opens on *Needs review*
 * while it has any; with none of theirs open, the view falls back to the first list with work. A queue the person does
 * not see (see {@link seesList}) is never the default.
 *
 * @param table - the table
 * @param locale - one of the table's locales
 * @param activities - the module's activities the person chose, or `null` while they have not chosen
 * @returns the list
 */
export function defaultList(table: TranslationTable, locale: string, activities: readonly string[] | null = null): ListId {
  const counts = listCounts(table, locale);
  const open = listsOf(table, locale, activities).filter((list) => list !== "done" && list !== "all" && (counts[list] ?? 0) > 0);
  if (activities !== null) {
    const mine = open.find((list) => QUEUES.find((queue) => queue.id === list)?.activities.some((activity) => activities.includes(activity)) === true);
    if (mine !== undefined) {
      return mine;
    }
  }
  return open[0] ?? "all";
}

/**
 * Computes the open work of a table, exactly as the server reports it in the document's summary.
 *
 * @remarks
 * One count per queue and language with at least one string in it: the target queues for every language except the
 * source, in column order, then the source queues in the source language.
 *
 * @example
 * ```ts
 * workCounts(table); // [{ queue: "to-translate", scope: { kind: "LANGUAGE", id: "de" }, count: 2 }, …]
 * ```
 *
 * @param table - the table
 * @returns the counts
 */
export function workCounts(table: TranslationTable): readonly WorkCount[] {
  const counts: WorkCount[] = [];
  const add = (queue: QueueId, locale: string, count: number | undefined): void => {
    if (count !== undefined && count > 0) {
      counts.push({ queue, scope: { kind: "LANGUAGE", id: locale }, count });
    }
  };
  for (const locale of table.locales) {
    if (locale === table.sourceLocale) {
      continue;
    }
    const counted = listCounts(table, locale);
    for (const queue of ["to-translate", "outdated", "needs-review", "problems"] as const) {
      // Without review, no text is in the review state, so the count is zero and left out, as on the server.
      add(queue, locale, counted[queue]);
    }
  }
  const source = listCounts(table, table.sourceLocale);
  for (const queue of ["to-write", "made-outdated", "without-note", "source-problems"] as const) {
    add(queue, table.sourceLocale, source[queue]);
  }
  return counts;
}
