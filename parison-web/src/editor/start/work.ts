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
 * What the start page shows, worked out without React: the person's open work by module and queue, where they left
 * off, and what others changed since their last visit.
 *
 * @remarks
 * Everything here treats every module alike. Queue names and states come from what the document types declare,
 * counts from what the modules report, the order from the person's setup.
 *
 * @packageDocumentation
 */

import type { MessageRefValue } from "@parison/module-sdk";

import { pickLocalized, type DocumentChange, type ModuleInfo, type ProgressState } from "../../api/types.ts";
import type { DocumentChanges, ProjectChanges } from "../../api/visits.ts";
import { hiddenQueues, type Setup } from "../../modules/runtime/setup.ts";
import { shownFacets } from "../explorer/explorer.ts";

/**
 * The part of a document summary the start page reads, as both the shell's list and the module SDK serve it.
 */
export interface WorkDocument {
  /** The document id. */
  readonly id: string;
  /** The module that owns the document type. */
  readonly module: string;
  /** The document type within the module. */
  readonly type: string;
  /** The name people see. */
  readonly name: string;
  /** How far the document is, by facet. */
  readonly progress: readonly {
    readonly kind: "LANGUAGE" | "PLAIN";
    readonly id: string;
    readonly done: number;
    readonly total: number;
    readonly breakdown?: Readonly<Partial<Record<string, number>>>;
  }[];
  /** The open work by queue; empty when nothing is open or the type reports no work. */
  readonly work: readonly {
    readonly queue: string;
    readonly scope?: { readonly kind: "LANGUAGE" | "PLAIN"; readonly id: string };
    readonly count: number;
  }[];
}

/**
 * How much of one kind of work is open: a declared queue, or, for a document whose module reported no work counts, a
 * state of its progress.
 */
export interface WorkCountLine {
  /** The queue id, or `null` for a count taken from the progress, which opens the document without an intent. */
  readonly queue: string | null;
  /** The queue's name in the interface language, or `null` for the kit's generic word of the state. */
  readonly name: string | null;
  /** The state, for the color, the icon and the generic word. */
  readonly state: ProgressState;
  /** How many items are open. */
  readonly count: number;
}

/**
 * One document with open work for the person.
 */
export interface DocumentWork {
  /** The document. */
  readonly document: WorkDocument;
  /** Its open work, in the order of the module's queues. */
  readonly counts: readonly WorkCountLine[];
  /** The sum of the counts. */
  readonly total: number;
  /** What to open the document on: its first queue with work, or `null` to open it plainly. */
  readonly intent: Readonly<Record<string, string>> | null;
  /** The progress to draw as its bar: the facet of the language focus, else its only facet; `null` for none. */
  readonly facet: WorkDocument["progress"][number] | null;
}

/**
 * One queue summed over a module's documents.
 */
export interface QueueTotal extends WorkCountLine {
  /** A key unique within the module: the queue id, or `state:<state>` for a count from progress. */
  readonly key: string;
  /** The document with the most of it, which the total opens. */
  readonly top: WorkDocument;
}

/**
 * The open work of one module.
 */
export interface ModuleWork {
  /** The module id. */
  readonly module: string;
  /** The queues with work, summed over the module's documents, in the module's order. */
  readonly totals: readonly QueueTotal[];
  /** The documents with work, the one with the most first. */
  readonly documents: readonly DocumentWork[];
  /** How many of the module's documents have nothing open and are complete. */
  readonly done: number;
}

/**
 * The open work of a project for one person.
 */
export interface StartWork {
  /** The work of the queues the person's setup puts first, by module in the project's order. */
  readonly mine: readonly ModuleWork[];
  /** The work of the other queues, by module; empty while the person has not chosen activities. */
  readonly other: readonly ModuleWork[];
  /** The sum of every count in {@link StartWork.mine}. */
  readonly open: number;
}

/**
 * The precedence of the states, the most urgent first, for counts taken from progress.
 */
const STATE_ORDER: readonly ProgressState[] = Object.freeze(["PROBLEM", "ATTENTION", "MISSING", "IN_PROGRESS"] as const);

/**
 * Tells whether a scoped count or a facet lies within the person's language focus.
 *
 * @param scope - the scope, or `undefined` for work that belongs to the whole document
 * @param focus - the language focus, or `null` for every language
 * @returns `true` when it counts for the person
 */
function inFocus(scope: { readonly kind: "LANGUAGE" | "PLAIN"; readonly id: string } | undefined, focus: string | null): boolean {
  return focus === null || scope === undefined || scope.kind !== "LANGUAGE" || scope.id.toLowerCase() === focus.toLowerCase();
}

/**
 * Folds a state the server sent into one the page knows: a state from a newer server reads like `ATTENTION`.
 *
 * @param state - the state as sent
 * @returns the state
 */
function knownState(state: string): ProgressState {
  return (["MISSING", "IN_PROGRESS", "ATTENTION", "PROBLEM", "DONE"] as const).find((known) => known === state) ?? "ATTENTION";
}

/**
 * A document's counts before they are sorted into the person's and the other work.
 */
interface SplitCounts {
  /** The counts of the person's queues. */
  readonly mine: WorkCountLine[];
  /** The counts of the other queues. */
  readonly other: WorkCountLine[];
}

/**
 * Splits one document's open work into the person's and the rest.
 *
 * @remarks
 * Counts of queues the type does not declare are no work (an older version of the module may have stored them), and
 * scopes outside the language focus do not count. A document with no counts of declared queues falls back to its
 * progress breakdowns within the focus, as the explorer's marker does; those counts are the person's when the type
 * has a queue for them, or no queue at all. A state for which the type has exactly one of the person's queues counts
 * as that queue, so the person reads one name for one kind of work; any other state keeps the kit's generic word.
 *
 * @param document - the document
 * @param declared - the queues its type declares, in declaration order
 * @param chosen - the ids of the queues the setup puts first, or `null` for all of them
 * @param hidden - the ids of the queues the person never sees, which count nowhere
 * @param focus - the language focus
 * @param language - the interface language
 * @returns the split counts
 */
function splitCounts(
  document: WorkDocument,
  declared: readonly { readonly id: string; readonly name: Parameters<typeof pickLocalized>[0]; readonly state: string }[],
  chosen: ReadonlySet<string> | null,
  hidden: ReadonlySet<string>,
  focus: string | null,
  language: string,
): SplitCounts {
  const mine: WorkCountLine[] = [];
  const other: WorkCountLine[] = [];
  const work = document.work.filter((count) => declared.some((queue) => queue.id === count.queue));
  if (work.length > 0) {
    for (const queue of declared) {
      const count = work
        .filter((entry) => entry.queue === queue.id && inFocus(entry.scope, focus) && Number.isFinite(entry.count) && entry.count > 0)
        .reduce((sum, entry) => sum + entry.count, 0);
      const state = knownState(queue.state);
      if (count > 0 && state !== "DONE" && !hidden.has(queue.id)) {
        const line = { queue: queue.id, name: pickLocalized(queue.name, language), state, count };
        (chosen === null || chosen.has(queue.id) ? mine : other).push(line);
      }
    }
    return { mine, other };
  }
  const byState = new Map<ProgressState, number>();
  for (const facet of document.progress.filter((candidate) => inFocus(candidate, focus))) {
    if (facet.breakdown === undefined) {
      // Only how much is done is known; the rest is not done yet, which is what "missing" says.
      byState.set("MISSING", (byState.get("MISSING") ?? 0) + Math.max(0, facet.total - facet.done));
    } else {
      for (const [state, count] of Object.entries(facet.breakdown)) {
        const known = knownState(state);
        if (known !== "DONE" && typeof count === "number" && Number.isFinite(count) && count > 0) {
          byState.set(known, (byState.get(known) ?? 0) + count);
        }
      }
    }
  }
  // A state the type has exactly one queue for is that queue's work, under the module's own name for it.
  const usable = declared.filter((queue) => !hidden.has(queue.id) && (chosen === null || chosen.has(queue.id)));
  const lines = STATE_ORDER.flatMap((state): WorkCountLine[] => {
    const count = byState.get(state) ?? 0;
    if (count <= 0) {
      return [];
    }
    const same = usable.filter((queue) => knownState(queue.state) === state);
    const only = same.length === 1 ? same[0] : undefined;
    return [only === undefined ? { queue: null, name: null, state, count } : { queue: only.id, name: pickLocalized(only.name, language), state, count }];
  });
  const mineToo = chosen === null || declared.length === 0 || declared.some((queue) => chosen.has(queue.id));
  (mineToo ? mine : other).push(...lines);
  return { mine, other };
}

/**
 * Picks the progress a document's bar shows: the facet of the language focus, else its only facet.
 *
 * @param document - the document
 * @param focus - the language focus
 * @returns the facet, or `null`
 */
function barFacet(document: WorkDocument, focus: string | null): WorkDocument["progress"][number] | null {
  if (focus !== null) {
    const focused = document.progress.find((facet) => facet.kind === "LANGUAGE" && facet.id.toLowerCase() === focus.toLowerCase());
    if (focused !== undefined) {
      return focused;
    }
  }
  return document.progress.length === 1 ? (document.progress[0] ?? null) : null;
}

/**
 * Sums the work of a module's documents per queue.
 *
 * @param module - the module id
 * @param documents - the documents with their counts
 * @param done - how many of the module's documents are done
 * @param collator - compares names in the interface language
 * @returns the module's work
 */
function moduleWork(module: string, documents: readonly DocumentWork[], done: number, collator: Intl.Collator): ModuleWork {
  const sorted = [...documents].sort((a, b) => b.total - a.total || collator.compare(a.document.name, b.document.name));
  const totals = new Map<string, { line: WorkCountLine; count: number; top: WorkDocument; topCount: number }>();
  for (const entry of sorted) {
    for (const line of entry.counts) {
      const key = line.queue ?? `state:${line.state}`;
      const total = totals.get(key);
      if (total === undefined) {
        totals.set(key, { line, count: line.count, top: entry.document, topCount: line.count });
      } else {
        total.count += line.count;
        if (line.count > total.topCount) {
          total.top = entry.document;
          total.topCount = line.count;
        }
      }
    }
  }
  return Object.freeze({
    module,
    totals: Object.freeze(
      [...totals.entries()].map(([key, total]) => Object.freeze({ ...total.line, key, count: total.count, top: total.top })),
    ),
    documents: Object.freeze(sorted),
    done,
  });
}

/**
 * Works out a person's open work in a project, by module and queue.
 *
 * @remarks
 * - The person's queues are those their setup puts first: the queues of the activities they chose, and queues that
 *   serve everybody. Without a setup, or without a choice, every queue is theirs.
 * - Only work within the language focus counts; work without a language counts for everyone.
 * - A queue exclusive to activities the person did not choose counts nowhere, not even as other work.
 * - Queue totals keep the order of the module's declarations, so a module decides which of its work comes first;
 *   counts taken from progress follow in the order problem, attention, missing, in progress.
 * - Within a module, the document with the most to do comes first. A document opens on its first queue with work.
 * - Modules appear in the order given, which is the project's. Documents of a module the project does not turn on
 *   are kept read only and ask nothing of anyone, so they count for nothing here.
 *
 * @example
 * ```ts
 * const work = startWork(documents, modules, project.modules, setup, "ja", "en");
 * work.mine[0]?.totals[0]; // { queue: "empty-regions", name: "Empty regions", state: "MISSING", count: 12, … }
 * ```
 *
 * @param documents - the project's documents
 * @param modules - the installed modules, for the queues each type declares; `undefined` while unknown
 * @param order - the module ids the project turns on, in the order it enables them
 * @param setup - the person's setup, or `null` while it is not known
 * @param focus - the language focus, or `null`
 * @param language - the interface language
 * @returns the work
 */
export function startWork(
  documents: readonly WorkDocument[],
  modules: readonly ModuleInfo[] | undefined,
  order: readonly string[],
  setup: Setup | null,
  focus: string | null,
  language: string,
): StartWork {
  const collator = new Intl.Collator(language, { numeric: true, sensitivity: "base" });
  const ids = order.filter((id, index, all) => all.indexOf(id) === index);
  const mine: ModuleWork[] = [];
  const other: ModuleWork[] = [];
  let open = 0;
  for (const module of ids) {
    const info = modules?.find((candidate) => candidate.id === module);
    const mineDocuments: DocumentWork[] = [];
    const otherDocuments: DocumentWork[] = [];
    let done = 0;
    for (const document of documents.filter((candidate) => candidate.module === module)) {
      const declared = info?.documents.find((type) => type.name === document.type)?.queues ?? [];
      const chosen =
        setup?.configured === true
          ? new Set(setup.queues.filter((queue) => queue.chosen && queue.module === module && queue.type === document.type).map((queue) => queue.queue))
          : null;
      const split = splitCounts(document, declared, chosen, hiddenQueues(setup, module, document.type), focus, language);
      const facet = barFacet(document, focus);
      const entry = (counts: readonly WorkCountLine[]): DocumentWork => {
        const first = counts.find((line) => line.queue !== null);
        return Object.freeze({
          document,
          counts: Object.freeze(counts),
          total: counts.reduce((sum, line) => sum + line.count, 0),
          intent: first?.queue === undefined || first.queue === null ? null : Object.freeze({ queue: first.queue }),
          facet,
        });
      };
      if (split.mine.length > 0) {
        mineDocuments.push(entry(split.mine));
      }
      if (split.other.length > 0) {
        otherDocuments.push(entry(split.other));
      }
      const facets = document.progress.filter((candidate) => inFocus(candidate, focus));
      if (split.mine.length === 0 && split.other.length === 0 && facets.length > 0 && facets.every((candidate) => candidate.done >= candidate.total)) {
        done += 1;
      }
    }
    if (mineDocuments.length > 0) {
      const work = moduleWork(module, mineDocuments, done, collator);
      open += work.totals.reduce((sum, total) => sum + total.count, 0);
      mine.push(work);
    }
    if (otherDocuments.length > 0) {
      other.push(moduleWork(module, otherDocuments, 0, collator));
    }
  }
  return Object.freeze({ mine: Object.freeze(mine), other: Object.freeze(other), open });
}

/**
 * The work of the whole team: every queue the person sees, in every language, whatever activities they chose.
 *
 * @remarks
 * What a project's owner reads below their own work, to see where the team stands. Queues exclusive to activities the
 * person did not choose stay hidden here too. It is {@link startWork} for a person who chose nothing and works in every
 * language, so the counts and the order follow the same rules.
 *
 * @param documents - the project's documents
 * @param modules - the installed modules; `undefined` while unknown
 * @param order - the module ids the project turns on, in the order it enables them
 * @param setup - the person's setup, or `null` while it is not known
 * @param language - the interface language
 * @returns the work, all of it in {@link StartWork.mine}
 */
export function teamWork(
  documents: readonly WorkDocument[],
  modules: readonly ModuleInfo[] | undefined,
  order: readonly string[],
  setup: Setup | null,
  language: string,
): StartWork {
  return startWork(documents, modules, order, setup === null ? null : { ...setup, configured: false }, null, language);
}

/**
 * How far one document is, as a status overview shows it.
 */
export interface DocumentStatus {
  /** The document. */
  readonly document: WorkDocument;
  /** How many items are done, summed over the facets shown. */
  readonly done: number;
  /** How many items there are, summed over the facets shown; 0 for a document that reports no progress. */
  readonly total: number;
  /** The items by state, for the bar; a facet without a breakdown counts only what is done. */
  readonly segments: readonly { readonly state: ProgressState; readonly count: number }[];
}

/**
 * How far the documents of one module are.
 */
export interface ModuleStatus {
  /** The module id. */
  readonly module: string;
  /** Its documents that report progress, the least far first. */
  readonly documents: readonly DocumentStatus[];
  /** How many of them are complete. */
  readonly complete: number;
}

/**
 * Works out how far a project is, per module and document, for a person who reads it and works on nothing.
 *
 * @remarks
 * A document's status is its facet in the language focus when it has one, else all its facets summed, so a document
 * in several languages reads as one bar. Documents that report no progress are left out, and so are modules without
 * such documents. The least finished documents come first, as they are the ones a reader asks about. Modules keep the
 * project's order; documents of a module the project turned off are left out like everywhere on the start page.
 *
 * @example
 * ```ts
 * projectStatus(documents, project.modules, null, "en")[0];
 * // { module: "acme.tilemap", documents: [{ document, done: 3, total: 12, segments: […] }, …], complete: 1 }
 * ```
 *
 * @param documents - the project's documents
 * @param order - the module ids the project turns on, in the order it enables them
 * @param focus - the language focus, or `null`
 * @param language - the interface language, for ordering names
 * @returns the status per module
 */
export function projectStatus(
  documents: readonly WorkDocument[],
  order: readonly string[],
  focus: string | null,
  language: string,
): readonly ModuleStatus[] {
  const collator = new Intl.Collator(language, { numeric: true, sensitivity: "base" });
  const result: ModuleStatus[] = [];
  for (const module of order.filter((id, index, all) => all.indexOf(id) === index)) {
    const statuses: DocumentStatus[] = [];
    for (const document of documents.filter((candidate) => candidate.module === module)) {
      const facets = shownFacets(document.progress, focus);
      const total = facets.reduce((sum, facet) => sum + Math.max(0, facet.total), 0);
      if (total === 0) {
        continue;
      }
      const byState = new Map<ProgressState, number>();
      for (const facet of facets) {
        const parts = facet.breakdown ?? { DONE: facet.done };
        for (const [state, count] of Object.entries(parts)) {
          if (typeof count === "number" && Number.isFinite(count) && count > 0) {
            const known = knownState(state);
            byState.set(known, (byState.get(known) ?? 0) + count);
          }
        }
      }
      const done = facets.reduce((sum, facet) => sum + Math.max(0, Math.min(facet.done, facet.total)), 0);
      statuses.push(Object.freeze({
        document,
        done,
        total,
        segments: Object.freeze([...byState.entries()].map(([state, count]) => Object.freeze({ state, count }))),
      }));
    }
    if (statuses.length > 0) {
      statuses.sort((a, b) => a.done / a.total - b.done / b.total || collator.compare(a.document.name, b.document.name));
      result.push(Object.freeze({
        module,
        documents: Object.freeze(statuses),
        complete: statuses.filter((status) => status.done >= status.total).length,
      }));
    }
  }
  return Object.freeze(result);
}

/**
 * Where the person can pick up their work.
 */
export interface ContinueTarget {
  /** The document. */
  readonly document: WorkDocument;
  /** The module whose words the label is in. */
  readonly module: string;
  /** The view's words for the place, a key in the module's strings with its values; `null` for a document last opened. */
  readonly label: { readonly key: string; readonly values?: Readonly<Record<string, MessageRefValue>> } | null;
  /** What to open the document on, or `null` to open it plainly. */
  readonly intent: Readonly<Record<string, string>> | null;
  /** When the person was last there, as an ISO instant, or `null` when it is not known. */
  readonly at: string | null;
}

/**
 * Works out where the person continues: the resume point a view reported, else the document they opened last.
 *
 * @remarks
 * A resume point or a recent document whose document is gone, or belongs to another project, is passed over.
 *
 * @param resume - the resume point from the person's profile, or `null`
 * @param recent - the documents the person opened last, the latest first, with when they did
 * @param documents - the project's documents
 * @returns the target, or `null` when there is nowhere to continue
 */
export function continueTarget(
  resume: {
    readonly module: string;
    readonly document: string;
    readonly label: { readonly key: string; readonly values?: Readonly<Record<string, MessageRefValue>> };
    readonly intent: Readonly<Record<string, string>>;
    readonly at?: string | null;
  } | null,
  recent: readonly { readonly document: { readonly id: string }; readonly touchedAt: string }[],
  documents: readonly WorkDocument[],
): ContinueTarget | null {
  if (resume !== null) {
    const document = documents.find((candidate) => candidate.id === resume.document);
    if (document !== undefined) {
      return Object.freeze({ document, module: resume.module, label: resume.label, intent: resume.intent, at: resume.at ?? null });
    }
  }
  for (const item of recent) {
    const document = documents.find((candidate) => candidate.id === item.document.id);
    if (document !== undefined) {
      return Object.freeze({ document, module: document.module, label: null, intent: null, at: item.touchedAt });
    }
  }
  return null;
}

/**
 * One change by someone else, with the document it was made in.
 */
export interface VisitChange {
  /** The change as the server reported it. */
  readonly entry: DocumentChanges;
  /** The document. */
  readonly document: WorkDocument;
}

/**
 * Lists the changes of others since the person's last visit that the page can show: those in documents that still
 * exist, the latest first.
 *
 * @param changes - the changes as the server reported them, or `undefined` while they load
 * @param documents - the project's documents
 * @returns the changes, `null` when there was no previous visit or they are not known yet
 */
export function visitChanges(changes: ProjectChanges | undefined, documents: readonly WorkDocument[]): readonly VisitChange[] | null {
  if (changes === undefined || changes.since === null) {
    return null;
  }
  return changes.entries.flatMap((entry) => {
    const document = documents.find((candidate) => candidate.id === entry.documentId);
    return document === undefined ? [] : [Object.freeze({ entry, document })];
  });
}

/**
 * One change by someone else to the project's tree since the person's last visit: a document renamed, moved, deleted
 * or restored, or a folder created, renamed, moved, deleted or restored.
 */
export interface TreeVisitChange {
  /** The latest change of the row as the server reported it. */
  readonly change: DocumentChange;
  /**
   * How many documents the row stands for: moves of several documents by one person into one place in a row read as
   * one line ("moved 4 documents to Chapters"); 1 for everything else.
   */
  readonly count: number;
}

/**
 * Lists the changes of others to the project's tree since the person's last visit, the newest first, with moves of
 * several documents by one person to one place in a row taken together.
 *
 * @example
 * ```ts
 * visitTreeChanges(changes); // [{ change: <Anna's latest MOVED to "Chapters">, count: 4 }, { change: <FOLDER_CREATED>, count: 1 }]
 * ```
 *
 * @param changes - the changes as the server reported them, or `undefined` while they load
 * @returns the rows, `null` when there was no previous visit or they are not known yet
 */
export function visitTreeChanges(changes: ProjectChanges | undefined): readonly TreeVisitChange[] | null {
  if (changes === undefined || changes.since === null) {
    return null;
  }
  const rows: { change: DocumentChange; count: number; ids: Set<string> }[] = [];
  for (const change of changes.tree ?? []) {
    const last = rows.at(-1);
    const moved = change.document;
    const together =
      last !== undefined
      && change.kind === "MOVED"
      && last.change.kind === "MOVED"
      && moved !== null
      && (last.change.user?.username ?? null) === (change.user?.username ?? null)
      && placeKey(last.change.to) === placeKey(change.to);
    if (together) {
      // A document moved twice to the same place counts once.
      last.ids.add(moved.id);
      last.count = last.ids.size;
    } else {
      rows.push({ change, count: 1, ids: new Set(change.document === null ? [] : [change.document.id]) });
    }
  }
  return rows.map(({ change, count }) => Object.freeze({ change, count }));
}

/**
 * Tells two places of a move apart: the folder, the top, or a place the reader does not see.
 *
 * @param place - where a move ended
 * @returns a key equal for the same place
 */
function placeKey(place: DocumentChange["to"]): string {
  return place === undefined ? "?" : place.hidden ? "hidden" : (place.folder ?? "top");
}

/**
 * Puts the values of a module's stored words into the reader's language: a value the host formats, such as
 * `{ kind: "language", tag: "de" }`, becomes the language's name in the interface language; texts and numbers stay.
 *
 * @example
 * ```ts
 * labelValues({ position: 37, language: { kind: "language", tag: "de" } }, "ja");
 * // { position: 37, language: "ドイツ語" }
 * ```
 *
 * @param values - the stored values
 * @param language - the interface language
 * @returns the values to interpolate
 */
export function labelValues(
  values: Readonly<Record<string, MessageRefValue>>,
  language: string,
): Readonly<Record<string, string | number>> {
  const result: Record<string, string | number> = {};
  for (const [key, value] of Object.entries(values)) {
    if (typeof value === "object" && value !== null) {
      result[key] = languageNameOf(value.tag, language);
    } else {
      result[key] = value;
    }
  }
  return result;
}

/**
 * Names a language in another, falling back to the tag where the browser cannot name it.
 *
 * @param tag - the language
 * @param language - the language to name it in
 * @returns the name
 */
function languageNameOf(tag: string, language: string): string {
  try {
    return new Intl.DisplayNames([language], { type: "language" }).of(tag) ?? tag;
  } catch {
    return tag;
  }
}
