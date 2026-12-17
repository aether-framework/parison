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
 * A string's content history read as what people did: who wrote or changed which language's text, what state it was
 * left in, and what a restore writes back.
 *
 * @remarks
 * The server records one change per property, so one save that confirms a translation records its text, its basis
 * and the removed draft mark separately. These functions put the changes of one save, one person and one language
 * back together into one event, and replay them backwards from the current table to tell the state each event left
 * the text in, the same way the editor computes states now.
 *
 * @packageDocumentation
 */

import { restoreRevision } from "@parison/module-sdk";
import type { ContentChangeKind, ContentRevision, HistoryPerson } from "@parison/module-sdk";
import type { WorkState } from "@parison/ui";

import { textState } from "../../states.ts";
import { isApproved } from "../../table.ts";
import type { TranslationEntry, TranslationTable, TranslationText } from "../../table.ts";

/** The properties of an entry, other than its texts, whose changes the history names. */
export type DetailField = "key" | "note" | "speaker" | "maxLength";

/**
 * A change of one language's text, with what it was left in.
 */
export interface TextEvent {
  /** Marks a text event. */
  readonly kind: "text";
  /** A key unique in the list: the newest change id of the event. */
  readonly id: string;
  /** The language. */
  readonly locale: string;
  /** When it happened. */
  readonly at: string;
  /** Who did it; `null` for a former member. */
  readonly user: HistoryPerson | null;
  /** Why: an edit, a restore or an import. */
  readonly change: ContentChangeKind;
  /** The text before; `null` when there was none or it is not known. */
  readonly before: string | null;
  /** The text after; `null` when there is none. */
  readonly after: string | null;
  /** Whether the words changed, rather than only the state. */
  readonly textChanged: boolean;
  /** The state the event left the text in; `null` when it cannot be told. */
  readonly state: WorkState | null;
  /** The reason a reviewer gave when the event sent the text back; otherwise `null`. */
  readonly returned: string | null;
  /** What a restore of this event writes back; `null` removes the text; `undefined` when it cannot be restored. */
  readonly restore: TranslationText | null | undefined;
  /** Whether a change of the event is from an earlier version of the module. */
  readonly older: boolean;
}

/**
 * A change of the entry itself: its key, note, speaker or maximum length, or the entry being added or removed.
 */
export interface DetailEvent {
  /** Marks a detail event. */
  readonly kind: "detail";
  /** A key unique in the list. */
  readonly id: string;
  /** What changed. */
  readonly field: DetailField | "created" | "removed";
  /** When it happened. */
  readonly at: string;
  /** Who did it. */
  readonly user: HistoryPerson | null;
  /** Why. */
  readonly change: ContentChangeKind;
  /** The value before, as text; `null` for none. */
  readonly before: string | null;
  /** The value after, as text; `null` for none. */
  readonly after: string | null;
}

/** One event of a string's history. */
export type EntryEvent = TextEvent | DetailEvent;

/** Which events a history shows: one language with the source changes that explain it, the source, or everything. */
export type HistoryScope = { readonly kind: "language"; readonly locale: string } | { readonly kind: "source" } | { readonly kind: "all" };

/**
 * Returns a value of a change side as text.
 *
 * @param revision - the change, or `undefined`
 * @param side - which side
 * @returns the value as text; `null` when absent, too large or not a value
 */
function textOfSide(revision: ContentRevision | undefined, side: "before" | "after"): string | null {
  const value = revision?.[side];
  if (value === undefined || value.state !== "present" || value.value === null) {
    return null;
  }
  return typeof value.value === "string" ? value.value : JSON.stringify(value.value);
}

/**
 * Tells where in the entry a change is.
 *
 * @param revision - the change
 * @param entryId - the entry
 * @returns the language and field of a text, the detail field, or `null` for something else
 */
function placeOf(revision: ContentRevision, entryId: string): { readonly locale: string; readonly field: string } | { readonly detail: DetailField | "id" } | null {
  const [entries, element, area, locale, field] = revision.segments;
  if (entries !== "entries" || typeof element !== "object" || element.id !== entryId) {
    return null;
  }
  if (area === "texts" && typeof locale === "string" && typeof field === "string") {
    return { locale, field };
  }
  if (revision.segments.length === 3 && (area === "key" || area === "note" || area === "speaker" || area === "maxLength" || area === "id")) {
    return { detail: area };
  }
  return null;
}

/**
 * Returns the state a text is in, as the editor names it, with approval as its own word.
 *
 * @param table - the table
 * @param entry - the entry, or `undefined` when it did not exist
 * @param locale - the language
 * @returns the state; `missing` for no text
 */
function stateIn(table: TranslationTable, entry: TranslationEntry | undefined, locale: string): WorkState {
  if (entry === undefined) {
    return "missing";
  }
  const state = textState(table, entry, locale);
  const text = Object.hasOwn(entry.texts, locale) ? entry.texts[locale] : undefined;
  return state === "done" && text !== undefined && locale !== table.sourceLocale && isApproved(text) ? "approved" : state;
}

/**
 * Turns the changes under one entry into events, newest first.
 *
 * @remarks
 * Changes of one save (the same document version), one person and one kind form one moment; within it, each
 * language's changes are one text event and each detail one detail event. To tell the state each event left, the
 * function starts from the current table and undoes the moments one by one; once a change cannot be undone (its value
 * was too large to keep, or it is from an earlier version of the module), older events have no state and no restore.
 *
 * @param table - the current table
 * @param entryId - the entry
 * @param revisions - the changes at or below the entry, newest first, as `useDocumentHistory` returns them
 * @returns the events, newest first
 */
export function entryEvents(table: TranslationTable, entryId: string, revisions: readonly ContentRevision[]): readonly EntryEvent[] {
  // One moment per save, person and kind, in the order the changes arrive.
  const moments: ContentRevision[][] = [];
  for (const revision of revisions) {
    const last = moments.at(-1);
    const first = last?.[0];
    if (first !== undefined && first.revision === revision.revision && first.kind === revision.kind && first.user?.username === revision.user?.username) {
      last?.push(revision);
    } else {
      moments.push([revision]);
    }
  }

  const events: EntryEvent[] = [];
  let snapshot: TranslationTable | null = table;
  for (const moment of moments) {
    const after = snapshot;
    const entryAfter = after?.entries.find((each) => each.id === entryId);
    const byLocale = new Map<string, ContentRevision[]>();
    for (const revision of moment) {
      const place = placeOf(revision, entryId);
      if (place === null) {
        continue;
      }
      if ("locale" in place) {
        const list = byLocale.get(place.locale) ?? [];
        list.push(revision);
        byLocale.set(place.locale, list);
        continue;
      }
      if (place.detail === "id") {
        const created = revision.before.state === "absent";
        events.push({ kind: "detail", id: revision.id, field: created ? "created" : "removed", at: revision.at, user: revision.user, change: revision.kind, before: null, after: null });
        continue;
      }
      events.push({
        kind: "detail",
        id: revision.id,
        field: place.detail,
        at: revision.at,
        user: revision.user,
        change: revision.kind,
        before: textOfSide(revision, "before"),
        after: textOfSide(revision, "after"),
      });
    }
    for (const [locale, changes] of byLocale) {
      const textChange = changes.find((revision) => revision.segments[4] === "text");
      const returnedChange = changes.find((revision) => revision.segments[4] === "returned");
      const older = changes.some((revision) => !revision.restorable);
      const text = entryAfter !== undefined && Object.hasOwn(entryAfter.texts, locale) ? entryAfter.texts[locale] : undefined;
      events.push({
        kind: "text",
        id: changes[0]?.id ?? moment[0]?.id ?? "",
        locale,
        at: changes[0]?.at ?? "",
        user: changes[0]?.user ?? null,
        change: changes[0]?.kind ?? "edit",
        before: textOfSide(textChange, "before"),
        after: textChange === undefined ? (text?.text ?? null) : textOfSide(textChange, "after"),
        textChanged: textChange !== undefined,
        state: after === null ? null : stateIn(after, entryAfter, locale),
        returned: textOfSide(returnedChange, "after"),
        restore: after === null || older ? undefined : text === undefined ? null : text,
        older,
      });
    }
    // Undo the moment to reach the table as it was before it.
    if (snapshot !== null) {
      try {
        for (const revision of moment) {
          snapshot = restoreRevision(snapshot, revision, "before");
        }
      } catch {
        snapshot = null;
      }
    }
  }
  return events;
}

/**
 * Picks the events a history shows.
 *
 * @param events - every event of the entry, newest first
 * @param scope - which events
 * @param sourceLocale - the table's source language
 * @returns the events to show, newest first, with a flag on the source changes shown beside one language's
 */
export function eventsIn(events: readonly EntryEvent[], scope: HistoryScope, sourceLocale: string): readonly { readonly event: EntryEvent; readonly aside: boolean }[] {
  const result: { readonly event: EntryEvent; readonly aside: boolean }[] = [];
  for (const event of events) {
    if (scope.kind === "all") {
      result.push({ event, aside: false });
    } else if (scope.kind === "source") {
      if (event.kind === "detail" || event.locale === sourceLocale) {
        result.push({ event, aside: false });
      }
    } else if (event.kind === "text" && event.locale === scope.locale) {
      result.push({ event, aside: false });
    } else if (event.kind === "text" && event.locale === sourceLocale && event.textChanged && scope.locale !== sourceLocale) {
      result.push({ event, aside: true });
    }
  }
  return result;
}

/**
 * Returns the table with one language's text of an entry set back to what an event left.
 *
 * @remarks
 * The text, its basis, its draft mark and its dismissed warnings come back; an approval and a reviewer's reason do
 * not, because a restore is an edit and an approval always means "this exact text, checked now". An entry that no
 * longer exists is left alone.
 *
 * @param table - the current table
 * @param entryId - the entry
 * @param locale - the language
 * @param text - what the event left, or `null` for no text
 * @returns the changed table, or the same table when nothing changes
 */
export function restoreText(table: TranslationTable, entryId: string, locale: string, text: TranslationText | null): TranslationTable {
  const index = table.entries.findIndex((each) => each.id === entryId);
  const entry = table.entries[index];
  if (entry === undefined) {
    return table;
  }
  let texts: Record<string, TranslationText>;
  if (text === null) {
    if (!Object.hasOwn(entry.texts, locale)) {
      return table;
    }
    texts = Object.fromEntries(Object.entries(entry.texts).filter(([tag]) => tag !== locale));
  } else {
    const restored = Object.fromEntries(Object.entries(text).filter(([field]) => field !== "approved" && field !== "returned"));
    texts = { ...entry.texts, [locale]: restored as TranslationText };
  }
  const entries = [...table.entries];
  entries[index] = { ...entry, texts };
  return { ...table, entries };
}

/**
 * Counts the changes of one language's text, for the History button.
 *
 * @param events - every event of the entry
 * @param locale - the language
 * @returns the number of text events of the language
 */
export function countFor(events: readonly EntryEvent[], locale: string): number {
  return events.filter((event) => event.kind === "text" && event.locale === locale).length;
}
