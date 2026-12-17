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
 * What modules keep in the browser for one person: every entry under a key that names the person, the module and
 * whether it still waits for the server, so that the host can count and delete it without knowing the module.
 *
 * @packageDocumentation
 */

import type { PersonalStorageOptions } from "../contracts/person.ts";

/** The beginning of every key. */
const PREFIX = "parison.personal.";

/** The part of a key that marks an entry that waits for the server. */
const WAITING = "waiting";

/** The part of a key that marks every other entry. */
const NOTE = "note";

/**
 * Returns the beginning of the keys of a person.
 *
 * @param username - the person
 * @returns the beginning
 */
function personPrefix(username: string): string {
  return `${PREFIX}${encodeURIComponent(username)}/`;
}

/**
 * Lists the keys of a storage with a beginning.
 *
 * @param area - the storage
 * @param prefix - the beginning
 * @returns the keys; none when the browser refuses to read them
 */
function keysOf(area: Storage | null, prefix: string): string[] {
  const keys: string[] = [];
  try {
    for (let index = 0; index < (area?.length ?? 0); index++) {
      const key = area?.key(index) ?? null;
      if (key?.startsWith(prefix) === true) {
        keys.push(key);
      }
    }
  } catch {
    // Only what could be read.
  }
  return keys;
}

/**
 * Lists what a person wrote in modules and the server does not have yet.
 *
 * @param area - the storage the browser's tabs share; `null` when there is none
 * @param username - the person
 * @returns the full keys, one per text
 */
export function waitingPersonalKeys(area: Storage | null, username: string): readonly string[] {
  return keysOf(area, `${personPrefix(username)}${WAITING}/`);
}

/**
 * Deletes what a person agreed to discard, and everything modules kept for them that waits for nothing.
 *
 * @remarks
 * A text that began to wait after the person was asked stays, since nobody asked them about it.
 *
 * @param area - the storage the browser's tabs share; `null` when there is none
 * @param username - the person
 * @param discarded - the keys {@link waitingPersonalKeys} listed when the person was asked
 */
export function forgetPersonalEntries(area: Storage | null, username: string, discarded: readonly string[]): void {
  for (const key of [...discarded, ...keysOf(area, `${personPrefix(username)}${NOTE}/`)]) {
    try {
      area?.removeItem(key);
    } catch {
      // A storage that refuses to delete kept nothing either.
    }
  }
}

/** Counts the writes of every {@link PersonalStorage}, so that each knows when its list of keys is old. */
let writes = 0;

/**
 * A module's entries of one person in a storage, with the methods of the browser's `Storage`.
 */
class PersonalStorage {
  /** The storage of the browser. */
  readonly #area: Storage;
  /** Tells whether the person is not gone. */
  readonly #open: () => boolean;
  /** Tells which entries wait. */
  readonly #waits: (key: string) => boolean;
  /** The beginnings of the keys of entries that wait and of the others. */
  readonly #prefixes: readonly [string, string];
  /** The keys as last listed; kept only until the running code ends, since another tab may write after that. */
  #listed: { readonly keys: string[]; readonly writes: number; readonly length: number } | null = null;

  /**
   * Opens the module's entries.
   *
   * @param area - the storage of the browser
   * @param username - the person
   * @param module - the module's id
   * @param open - tells whether the person is not gone
   * @param waits - tells which entries wait
   */
  constructor(area: Storage, username: string, module: string, open: () => boolean, waits: (key: string) => boolean) {
    this.#area = area;
    this.#open = open;
    this.#waits = waits;
    const person = personPrefix(username);
    this.#prefixes = [`${person}${WAITING}/${module}/`, `${person}${NOTE}/${module}/`];
  }

  /**
   * Lists the module's keys. Who reads all entries asks for the list once per entry, so it is not made anew each time.
   *
   * @returns the keys without the part the host adds
   */
  #keys(): string[] {
    if (!this.#open()) {
      return [];
    }
    const { length } = this.#area;
    if (this.#listed?.writes !== writes || this.#listed.length !== length) {
      const keys = this.#prefixes.flatMap((prefix) => keysOf(this.#area, prefix).map((key) => key.slice(prefix.length)));
      this.#listed = { keys, writes, length };
      queueMicrotask(() => {
        this.#listed = null;
      });
    }
    return this.#listed.keys;
  }

  /**
   * Returns the full key of an entry.
   *
   * @param key - the module's key
   * @returns the key in the browser's storage
   */
  #full(key: string): string {
    return this.#prefixes[this.#waits(key) ? 0 : 1] + key;
  }

  /**
   * Counts the entries.
   *
   * @returns how many the module keeps
   */
  get length(): number {
    return this.#keys().length;
  }

  /**
   * Returns the key at a position.
   *
   * @param index - the position
   * @returns the key, or `null` beyond the last one
   */
  key(index: number): string | null {
    return this.#keys()[index] ?? null;
  }

  /**
   * Reads an entry.
   *
   * @param key - the key
   * @returns the value, or `null`
   */
  getItem(key: string): string | null {
    return this.#open() ? this.#area.getItem(this.#full(key)) : null;
  }

  /**
   * Keeps an entry.
   *
   * @param key - the key
   * @param value - the value
   * @throws DOMException when the storage is full, or the person is gone
   */
  setItem(key: string, value: string): void {
    if (!this.#open()) {
      throw new DOMException("The person signed out", "InvalidStateError");
    }
    writes += 1;
    this.#area.setItem(this.#full(key), value);
  }

  /**
   * Deletes an entry. Nothing happens once the person is gone: a late answer takes no text that was kept since.
   *
   * @param key - the key
   */
  removeItem(key: string): void {
    if (!this.#open()) {
      return;
    }
    writes += 1;
    this.#area.removeItem(this.#full(key));
  }

  /** Deletes every entry of the module. */
  clear(): void {
    for (const key of [...this.#keys()]) {
      this.removeItem(key);
    }
  }
}

/**
 * Opens what a module keeps in a storage for one person.
 *
 * @param area - the storage of the browser
 * @param username - the person
 * @param module - the module's id
 * @param open - tells whether the person is not gone; after that the entries are neither read nor written
 * @param options - which entries wait for the server
 * @returns the module's entries, with the methods of the browser's `Storage`
 */
export function openPersonalStorage(area: Storage, username: string, module: string, open: () => boolean, options: PersonalStorageOptions = {}): Storage {
  // `Storage` also answers to its keys as properties, which nothing in Parison uses.
  return new PersonalStorage(area, username, module, open, options.waits ?? ((): boolean => true)) as unknown as Storage;
}
