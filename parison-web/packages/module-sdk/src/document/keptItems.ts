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
 * The hook that keeps an entry of a controlled editor's list on the page while a person types in it and someone else
 * deletes it.
 *
 * @packageDocumentation
 */

import { createElement, useCallback, useContext, useId, useLayoutEffect, useState, useSyncExternalStore } from "react";

import type { DocumentConflict } from "../contracts/document.ts";
import type { RemovedEntry } from "../contracts/keptEntries.ts";
import type { KeptItem, KeptItemOptions } from "../contracts/keptItems.ts";
import { ViewScopeContext } from "../host/bridge-helpers.ts";
import { deepEqual } from "./store/diff.ts";
import { EntryScope, Rows, type Seen } from "./keptRows.ts";
import { waitingAt, type Waiting } from "./keptWaiting.ts";
import { lastEditorOf, versionsTakenIn } from "./store/store.ts";
import { useDraft } from "./useDraft.ts";

/**
 * Returns the entries a controlled editor shows, so that nothing a person types in one is lost when someone else
 * deletes it.
 *
 * @remarks
 * It is `useKeptEntries` for an editor that gets its list as a value and hands changes to its embedder, so it knows no
 * place in a document: an entry the person types in stays at its place when someone else deletes it, goes on taking
 * what they type, and carries the question in {@link KeptItem.removed}, also when
 * someone else brings it back in another version before the person answered. An entry nobody types in, and one the person
 * removes or undoes themselves, goes as usual. Whose removal it was is read from the document of the view around, so
 * outside a module view every entry goes as usual.
 *
 * The person types in an entry while a field inside {@link KeptItem.scope} holds an open {@link useDraft | draft}, or
 * the keyboard is in a text field of the element {@link KeptItem.ref} is given to; leave the ref out where only drafts
 * should count. Draw the question with `KeptEntryItem` of `@parison/ui`.
 *
 * @example
 * ```tsx
 * const rows = useKeptItems(props.stops, { restore: (stop, at) => props.onChange(props.stops.toSpliced(at, 0, stop)), place: "stops" });
 * return rows.map((row) => (
 *   <KeptEntryItem key={row.key} row={row} canEdit={!props.readOnly} onGone={focusList}>
 *     <StopFields stop={row.entry} onChange={row.change ?? storeStop} />
 *   </KeptEntryItem>
 * ));
 * ```
 *
 * @typeParam E - an entry of the list
 * @param items - the entries the editor is given
 * @param options - how to tell them apart and bring one back
 * @returns the entries in their order, the kept ones among them
 * @see useKeptEntries
 * @category Document
 */
export function useKeptItems<E extends object>(items: readonly E[], options: KeptItemOptions<E>): readonly KeptItem<E>[] {
  const { restore, place } = options;
  const keyOf = options.keyOf ?? ((entry: E): string => String((entry as { readonly id?: unknown }).id));
  const store = useContext(ViewScopeContext)?.store ?? null;
  const id = useId();
  const [rows] = useState(() => new Rows<never>());
  const [list] = useState(() => waitingAt<E>(store, place));
  const waiting = useSyncExternalStore(list.subscribe, list.get);
  const subscribe = useCallback((listener: () => void) => store?.subscribe(listener) ?? (() => undefined), [store]);
  const handle = useSyncExternalStore(subscribe, () => store?.getSnapshot().handle ?? null);
  const takenIn = handle === null ? 0 : versionsTakenIn(handle);
  const [seen, setSeen] = useState<Seen<readonly E[], E>>({ content: items, takenIn, gone: [], from: items });
  const there = new Set(items.map(keyOf));
  let gone = seen.gone;
  // An editor without a value often hands over a new empty list in every render: that is no change.
  const same = seen.content === items || (items.length === 0 && seen.content.length === 0);
  if (!same || seen.takenIn !== takenIn) {
    gone = seen.takenIn === takenIn ? [] : seen.content.filter((entry) => !there.has(keyOf(entry)));
    setSeen({ content: items, takenIn, gone, from: seen.content });
  }
  useDraft(place ?? `keptItems:${id}`, waiting.length === 0 ? null : { flush: () => false, ...(place === undefined ? {} : { text: place }) });
  // A change of the entry the document had not saved yet is a conflict there already: one answer decides both.
  const conflictOf = (entry: E): string | null =>
    handle?.conflicts.find(({ path, mine, theirs, refused }) => typeof path.at(-1) === "object" && theirs === undefined && refused !== true && deepEqual(mine, entry))?.id ?? null;
  const openOf = (each: Waiting<E>): DocumentConflict | undefined => handle?.conflicts.find((conflict) => conflict.id === each.conflict);
  // An entry that left stays for this one render, so its fields are still there to tell whether the person types in
  // them; before anything is painted it waits for an answer, or goes.
  useLayoutEffect(() => {
    if (seen.gone.length === 0) {
      return;
    }
    for (const entry of seen.gone) {
      if (rows.isTypedIn(keyOf(entry))) {
        const ahead = new Set(seen.from.slice(0, seen.from.indexOf(entry)).map(keyOf));
        list.add({ key: keyOf(entry), entry, deleted: entry, ahead, returned: null, conflict: conflictOf(entry), by: handle === null ? null : lastEditorOf(handle), asked: false });
      }
    }
    // eslint-disable-next-line react-hooks/set-state-in-effect -- whether the person types in a row is known only from its fields on the page; the second render is the one that is painted
    setSeen((current) => (current.gone === seen.gone ? { ...current, gone: [] } : current));
    // eslint-disable-next-line react-hooks/exhaustive-deps -- only entries that left are anything to decide about
  }, [seen.gone]);
  // A deleted entry that came back as it was, such as by an undo, is the list's again, with what was typed since. One
  // that came back in another version waits on, as the person has to choose between the two.
  useLayoutEffect(() => {
    for (const each of waiting) {
      if (each.conflict !== null && openOf(each) === undefined) {
        list.update(each.key, null);
        continue;
      }
      const at = items.findIndex((entry) => keyOf(entry) === each.key);
      const now = items[at];
      if (now === undefined || each.asked) {
        continue;
      }
      if (each.conflict === null && (each.entry === each.deleted || deepEqual(now, each.entry))) {
        list.update(each.key, null);
      } else if (each.conflict === null && deepEqual(now, each.deleted)) {
        list.update(each.key, null);
        restore(each.entry, at);
      } else if (each.returned !== now) {
        list.update(each.key, { returned: now, by: handle === null ? null : lastEditorOf(handle) });
      }
    }
  });
  const shown = (key: string, entry: E, removed: RemovedEntry | null, change: KeptItem<E>["change"]): KeptItem<E> => {
    const row = rows.at(key);
    return { key, entry, removed, change, ref: row.ref, scope: (fields) => createElement(EntryScope, { key: row.round, drafts: row.drafts }, fields) };
  };
  const keep = (each: Waiting<E>): void => {
    const conflict = openOf(each);
    if (conflict !== undefined) {
      conflict.keepMine();
      return;
    }
    const again = items.findIndex((entry) => keyOf(entry) === each.key);
    const at = again >= 0 ? again : items.findLastIndex((entry) => each.ahead.has(keyOf(entry))) + 1;
    const answer = restore(each.entry, at);
    if (answer === false) {
      return;
    }
    if (!(answer instanceof Promise)) {
      list.update(each.key, null);
      return;
    }
    list.update(each.key, { asked: true });
    const settle = (stored: unknown): void => list.update(each.key, stored === false ? { asked: false } : null);
    answer.then(settle, () => settle(false));
  };
  const letGo = (each: Waiting<E>): void => {
    rows.dropDrafts(each.key);
    openOf(each)?.takeTheirs();
    list.update(each.key, null);
  };
  const questionOf = (each: Waiting<E>): RemovedEntry | null =>
    each.asked ? null : { by: each.by, returned: there.has(each.key), keep: () => keep(each), letGo: () => letGo(each) };
  const typed = new Map(waiting.map((each) => [each.key, each]));
  const changeOf = (each: Waiting<E>) => (next: E): void => {
    openOf(each)?.setMine(next);
    list.update(each.key, { entry: next });
  };
  const result = items.map((entry) => {
    const each = typed.get(keyOf(entry));
    return each === undefined || each.returned === null ? shown(keyOf(entry), entry, null, null) : shown(each.key, each.entry, questionOf(each), changeOf(each));
  });
  const insert = (item: KeptItem<E>, ahead: ReadonlySet<string>): void => {
    result.splice(result.findLastIndex((row) => ahead.has(row.key)) + 1, 0, item);
  };
  for (const each of waiting) {
    if (!there.has(each.key)) {
      insert(shown(each.key, each.entry, questionOf(each), changeOf(each)), each.ahead);
    }
  }
  for (const entry of gone) {
    const key = keyOf(entry);
    if (!result.some((row) => row.key === key)) {
      insert(shown(key, entry, null, null), new Set(seen.from.slice(0, seen.from.indexOf(entry)).map(keyOf)));
    }
  }
  return result;
}
