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
 * The hook that keeps an entry of a list on the page while a person works in it and someone else deletes it.
 *
 * @packageDocumentation
 */

import { createElement, useEffect, useLayoutEffect, useState } from "react";

import type { ChangeOutcome, DocumentConflict, DocumentHandle, JsonPath } from "../contracts/document.ts";
import type { EntryList, KeptEntry, RemovedEntry } from "../contracts/keptEntries.ts";
import { EntryScope, Rows, isAbout, type Seen } from "./keptRows.ts";
import { deepEqual, samePath, valueAt } from "./store/diff.ts";
import { isStoreHandle, originOf, putAt, versionsTakenIn } from "./store/store.ts";

/**
 * Returns the entries of a list to show, so that nothing a person types in one is lost when someone else deletes it.
 *
 * @remarks
 * An entry the person is typing in stays in the list when someone else deletes it, at its place and with their text,
 * and carries the question whether to keep it: {@link KeptEntry.removed}. So does one whose deletion met changes of
 * the person that were not saved yet. The person types on meanwhile, and what they type is kept with the document as
 * any {@link DocumentConflict} is, also over a reload. When someone else brings the entry back before the person answered,
 * the row goes on showing the person's version and asks which of the two stays ({@link RemovedEntry.returned}). An entry nobody types in, and one the person deletes or undoes
 * themselves, goes as usual.
 *
 * `KeptEntries` of `@parison/ui` shows a list with the question, in the interface language; use the hook itself for a
 * list that looks different. Write every change of an entry's fields through its {@link KeptEntry.change}, with the
 * same update that would go to `DocumentHandle.change`: a change that names a deleted entry by its id otherwise
 * finds nothing to change.
 *
 * @example
 * ```tsx
 * const rows = useKeptEntries(document, { path: ["flags"], read: (world) => world.flags });
 * return rows.map((row) => (
 *   <li key={row.key} ref={row.ref}>
 *     {row.scope(<FlagFields flag={row.entry} onChange={row.change} />)}
 *     {row.removed === null ? null : <Question {...row.removed} />}
 *   </li>
 * ));
 * ```
 *
 * @typeParam T - the content of the document
 * @typeParam E - an entry of the list
 * @param document - the document, the handle of `useDocument` itself: a copy of it (`{ ...handle }`) keeps no entry, and
 *   the hook says so on the console
 * @param list - the list
 * @returns the entries in their order, the kept ones among them
 * @category Document
 */
export function useKeptEntries<T, E extends object>(document: DocumentHandle<T>, list: EntryList<T, E>): readonly KeptEntry<T, E>[] {
  const { content } = document;
  useEffect(() => {
    if (!isStoreHandle(document)) {
      console.error("useKeptEntries needs the handle of useDocument as it is: a copy of it ({ ...handle }) cannot tell which versions came from someone else, so no entry would be kept. Pass the handle itself.");
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps -- said once, when the hook is first used with the handle
  }, []);
  const [rows] = useState(() => new Rows<T>());
  const idOf = (entry: E): unknown => (entry as Readonly<Record<string, unknown>>)[list.idKey ?? "id"];
  const keyOf = list.rowKey ?? ((entry: E): string => String(idOf(entry)));
  const pathOf = (entry: E): JsonPath => [...list.path, { id: idOf(entry) as string, key: list.idKey ?? "id" }];
  const takenIn = versionsTakenIn(document);
  const [seen, setSeen] = useState<Seen<T, E>>({ content, takenIn, gone: [], from: content });
  let gone = seen.gone;
  if (seen.content !== content || seen.takenIn !== takenIn) {
    const there = new Set(list.read(content).map(idOf));
    gone = seen.takenIn === takenIn ? [] : list.read(seen.content).filter((entry) => !there.has(idOf(entry)));
    setSeen({ content, takenIn, gone, from: seen.content });
  }
  // An entry that left stays for this one render, so its fields are still there to tell whether the person types in
  // them; before anything is painted it is held as a conflict, or goes.
  useLayoutEffect(() => {
    if (seen.gone.length === 0) {
      return;
    }
    const typed = seen.gone.filter((entry) => rows.isTypedIn(keyOf(entry)));
    if (typed.length > 0 && valueAt(document.content, list.path) === undefined) {
      // The whole list went (a reset): nothing is left to put an entry into, so the list is the place that is asked about.
      const whole = document.conflicts.find((conflict) => samePath(conflict.path, list.path));
      if (whole === undefined) {
        document.hold(list.path, valueAt(seen.from, list.path), seen.from);
      } else {
        // The question about the list is open already: entries someone stated since and the person is typing in join it.
        const mine = (whole.mine ?? []) as readonly E[];
        const joined = typed.filter((entry) => !mine.some((each) => idOf(each) === idOf(entry)));
        if (joined.length > 0) {
          whole.setMine([...mine, ...joined]);
        }
      }
    } else {
      // An open question about the whole list may hold the person's version already, which the row shows: what left the
      // content is the other person's, and holding that would replace it.
      const whole = document.conflicts.find((conflict) => samePath(conflict.path, list.path));
      const mine = new Set(((whole?.mine ?? []) as readonly E[]).map(idOf));
      for (const entry of typed) {
        if (!mine.has(idOf(entry)) && !document.conflicts.some((conflict) => samePath(conflict.path, pathOf(entry)))) {
          document.hold(pathOf(entry), entry, seen.from);
        }
      }
    }
    // eslint-disable-next-line react-hooks/set-state-in-effect -- whether the person types in a row is known only from its fields on the page; the second render is the one that is painted
    setSeen((current) => (current.gone === seen.gone ? { ...current, gone: [] } : current));
    // eslint-disable-next-line react-hooks/exhaustive-deps -- only entries that left are anything to decide about
  }, [seen.gone]);
  const changeKept = (conflict: DocumentConflict, index: number, update: (content: T) => T): ChangeOutcome => {
    if (!document.canEdit) {
      return "readOnly";
    }
    const before = rows.heldNow(document.held);
    const now = update(before);
    if (now === before) {
      return "unchanged";
    }
    const whole = conflict.path.length <= list.path.length;
    const entries = list.read(now);
    if (!whole && entries.length < list.read(before).length) {
      if (conflict.theirs !== undefined) {
        // The document has the entry again: removing it is refused like any change of a place with two versions.
        return document.change(update);
      }
      conflict.takeTheirs();
      return "applied";
    }
    rows.changeHeld(document.held, now);
    conflict.setMine(whole ? valueAt(now, conflict.path) : entries[index]);
    return "applied";
  };
  // The whole list was reset and someone has started a new one. Keeping adds the entries the new list lacks and letting
  // go adds none; either leaves the entries of the new list as they are. An entry both lists have that the person's
  // version differs in is asked about on its own, so that neither answer takes the person's text with it; who lets go
  // is asked only about entries they changed or are typing in.
  const answerAboutNewList = (conflict: DocumentConflict, keep: boolean, answered?: E): void => {
    // Nothing can be held while the document is read-only: the answer waits, so that no typed text goes with it.
    if (!document.canEdit) {
      return;
    }
    const mine = list.read(document.held);
    const theirs = list.read(document.content);
    const before = new Map(((originOf(conflict) ?? []) as readonly E[]).map((entry) => [idOf(entry), entry]));
    const differs = (entry: E, other: E): boolean => !deepEqual(other, entry) && (keep || !deepEqual(before.get(idOf(entry)), entry));
    const changedOrTyped = (entry: E): boolean => rows.isTypedIn(keyOf(entry)) || !deepEqual(before.get(idOf(entry)), entry);
    const asked = mine.filter((entry) => {
      const other = theirs.find((each) => idOf(each) === idOf(entry));
      if (!keep) {
        // Only the entry answered lets go: the others the person changed or is typing in keep their question.
        return (answered === undefined || idOf(entry) !== idOf(answered)) && changedOrTyped(entry) && (other === undefined || rows.isTypedIn(keyOf(entry)) || differs(entry, other));
      }
      return other !== undefined && (rows.isTypedIn(keyOf(entry)) || differs(entry, other));
    });
    conflict.takeTheirs();
    if (keep) {
      document.change((content) => {
        const present = new Set(list.read(content).map(idOf));
        return mine.filter((entry) => !present.has(idOf(entry))).reduce((now, entry) => putAt(now, pathOf(entry), entry) as T, content);
      });
    }
    asked.forEach((entry) => document.hold(pathOf(entry), entry, document.content));
  };
  // One answer lets one entry go: the question stays for the others the person changed or is typing in, and for what
  // else the person changed in what held the list.
  const letGoOne = (conflict: DocumentConflict, gone: E): void => {
    if (!document.canEdit) {
      return;
    }
    const above = conflict.path.length < list.path.length;
    const before = new Map(((valueAt(originOf(conflict), list.path.slice(conflict.path.length)) ?? []) as readonly E[]).map((entry) => [idOf(entry), entry]));
    const rest = list.read(document.held).filter((entry) => idOf(entry) !== idOf(gone));
    if (!above && !rest.some((entry) => rows.isTypedIn(keyOf(entry)) || !deepEqual(before.get(idOf(entry)), entry))) {
      conflict.takeTheirs();
      return;
    }
    conflict.setMine(putAt(conflict.mine, list.path.slice(conflict.path.length), rest));
  };
  // What holds the list went as well and was stated anew: the person's version of all of it comes back, with the entries
  // only the new list has.
  const keepWithHolder = (conflict: DocumentConflict): void => {
    if (!document.canEdit) {
      return;
    }
    const mine = list.read(document.held);
    const added = list.read(document.content).filter((other) => !mine.some((entry) => idOf(entry) === idOf(other)));
    conflict.setMine(valueAt(added.reduce<unknown>((now, entry) => putAt(now, pathOf(entry), entry), document.held), conflict.path));
    conflict.keepMine();
  };
  const shown = (entry: E, removed: RemovedEntry | null, change: KeptEntry<T, E>["change"]): KeptEntry<T, E> => {
    const key = keyOf(entry);
    const row = rows.at(key);
    return { key, entry, removed, change, ref: row.ref, scope: (fields) => createElement(EntryScope, { key: row.round, drafts: row.drafts }, fields) };
  };
  const stored = list.read(content);
  const waiting = new Map(stored.map((entry) => [idOf(entry), entry]));
  const result: KeptEntry<T, E>[] = [];
  list.read(document.held).forEach((entry, index) => {
    const present = waiting.get(idOf(entry));
    waiting.delete(idOf(entry));
    // The content has the entry too when someone else brought it back meanwhile: the person's version stays shown until
    // they choose, as nothing else on the page would show it.
    const conflict = present === entry || (present !== undefined && deepEqual(present, entry)) ? undefined : document.conflicts.findLast((each) => isAbout(each, list, idOf, entry));
    if (conflict !== undefined) {
      const reset = conflict.path.length <= list.path.length && valueAt(content, list.path) !== undefined;
      const above = conflict.path.length < list.path.length;
      const answer = reset && !above ? () => answerAboutNewList(conflict, false, entry) : conflict.path.length <= list.path.length ? () => letGoOne(conflict, entry) : conflict.takeTheirs;
      const removed = {
        by: conflict.by,
        returned: present !== undefined,
        keep: !reset ? conflict.keepMine : above ? () => keepWithHolder(conflict) : () => answerAboutNewList(conflict, true),
        letGo: () => {
          // An answer about the whole list does nothing while the document is read-only, so the typing stays as well.
          if (document.canEdit || conflict.path.length > list.path.length) {
            rows.dropDrafts(keyOf(entry));
          }
          answer();
        },
      };
      result.push(shown(entry, removed, (update) => changeKept(conflict, index, update)));
    } else if (present !== undefined) {
      result.push(shown(present, null, document.change));
    }
  });
  result.push(...[...waiting.values()].map((entry) => shown(entry, null, document.change)));
  return withGone(result, gone, list.read(seen.from), keyOf, shown);
}

/**
 * Puts the entries that left back into the rows, each after the last row that stood before it, in one pass over the
 * list they left.
 *
 * @param result - the rows to show
 * @param gone - the entries that left, in their old order
 * @param before - the entries as they were before
 * @param keyOf - reads an entry's React key
 * @param shown - makes the row of an entry that left
 * @returns the rows with the entries that left among them
 */
function withGone<T, E extends object>(result: readonly KeptEntry<T, E>[], gone: readonly E[], before: readonly E[], keyOf: (entry: E) => string, shown: (entry: E, removed: RemovedEntry | null, change: KeptEntry<T, E>["change"]) => KeptEntry<T, E>): readonly KeptEntry<T, E>[] {
  if (gone.length === 0) {
    return result;
  }
  const at = new Map(result.map((row, index) => [row.key, index]));
  const leaving = new Map<string, E>();
  for (const entry of gone) {
    const key = keyOf(entry);
    if (!at.has(key) && !leaving.has(key)) {
      leaving.set(key, entry);
    }
  }
  // Each entry that left goes before the row at its slot: after the last row among those that stood before it.
  const slots = new Map<number, KeptEntry<T, E>[]>();
  let last = -1;
  for (const entry of before) {
    const key = keyOf(entry);
    const row = at.get(key);
    if (row !== undefined) {
      last = Math.max(last, row);
    } else if (leaving.get(key) === entry) {
      const slot = slots.get(last + 1) ?? [];
      slot.push(shown(entry, null, () => "unchanged"));
      slots.set(last + 1, slot);
    }
  }
  const merged: KeptEntry<T, E>[] = [];
  for (let index = 0; index <= result.length; index++) {
    merged.push(...(slots.get(index) ?? []));
    const row = result[index];
    if (row !== undefined) {
      merged.push(row);
    }
  }
  return merged;
}

