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
 * The deleted entries of a controlled editor's list that wait for the person's answer.
 *
 * @packageDocumentation
 */

import type { DocumentStore } from "../contracts/host.ts";
import type { RemovedEntry } from "../contracts/keptEntries.ts";

/** A deleted entry that waits for the person's answer. */
export interface Waiting<E> {
  /** Its key. */
  readonly key: string;
  /** The entry with what the person typed since. */
  readonly entry: E;
  /** The entry as it was deleted. */
  readonly deleted: E;
  /** The version in which someone else brought it back, or `null` while the list has none. */
  readonly returned: E | null;
  /** The id of the document's conflict about it, when a change of it was not saved yet; otherwise `null`. */
  readonly conflict: string | null;
  /** The keys of the entries that were before it. */
  readonly ahead: ReadonlySet<string>;
  /** Who deleted it or brought it back, or `null` while that is not known. */
  readonly by: RemovedEntry["by"];
  /** Whether the person chose to keep it and the editor has not answered yet. */
  readonly asked: boolean;
}

/** The deleted entries of one list that wait, apart from the component, so that leaving the page keeps them. */
export class WaitingList<E> {
  /** The entries. */
  private entries: readonly Waiting<E>[] = [];
  /** Who shows them. */
  private readonly listeners = new Set<() => void>();

  /**
   * Returns the entries.
   *
   * @returns the entries, the same array until one changes
   */
  readonly get = (): readonly Waiting<E>[] => this.entries;

  /**
   * Tells a listener about every change.
   *
   * @param listener - the listener
   * @returns a function that ends it
   */
  readonly subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  };

  /**
   * Adds an entry.
   *
   * @param entry - the entry
   */
  add(entry: Waiting<E>): void {
    this.set([...this.entries.filter((each) => each.key !== entry.key), entry]);
  }

  /**
   * Changes an entry, or lets it go.
   *
   * @param key - its key
   * @param change - its new values, or `null` to let it go
   */
  update(key: string, change: Partial<Waiting<E>> | null): void {
    this.set(change === null ? this.entries.filter((each) => each.key !== key) : this.entries.map((each) => (each.key === key ? { ...each, ...change } : each)));
  }

  /**
   * Replaces the entries and tells the listeners.
   *
   * @param entries - the entries
   */
  private set(entries: readonly Waiting<E>[]): void {
    this.entries = entries;
    for (const listener of this.listeners) {
      listener();
    }
  }
}

/** The lists with a place, by the document's store and the place. */
const PLACED = new WeakMap<DocumentStore, Map<string, WaitingList<never>>>();

/**
 * Finds the waiting entries of a list, or starts with none.
 *
 * @param store - the document's store, or `null` outside a module view
 * @param place - the list's place, or `undefined` for a list without one
 * @returns the waiting entries
 */
export function waitingAt<E>(store: DocumentStore | null, place: string | undefined): WaitingList<E> {
  if (store === null || place === undefined) {
    return new WaitingList<E>();
  }
  const places = PLACED.get(store) ?? new Map<string, WaitingList<never>>();
  PLACED.set(store, places);
  const known = places.get(place) ?? new WaitingList<never>();
  places.set(place, known);
  return known as unknown as WaitingList<E>;
}
