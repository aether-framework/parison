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
 * Keeps small texts in a person's storage, each under a key of its own, so that they outlive the page.
 *
 * @packageDocumentation
 */

/** Where texts are kept across a reload, each by itself. */
export interface KeptTexts {
  /**
   * Reads what is kept.
   *
   * @returns the kept texts by their ids
   */
  read(): ReadonlyMap<string, string>;
  /**
   * Keeps a text in place of the one before.
   *
   * @param id - what the text belongs to
   * @param value - the text, or `null` to keep nothing
   * @throws DOMException if the browser does not take it, such as when its storage is full
   */
  write(id: string, value: string | null): void;
}

/**
 * Returns the place in a storage where texts wait under keys with a prefix.
 *
 * @param prefix - what the keys start with
 * @param place - the storage; `null` where the browser has none
 * @returns the place; one in memory where the browser keeps nothing
 */
export function keptTexts(prefix: string, place: Storage | null): KeptTexts {
  if (place === null) return textsInMemory();
  return {
    read: () => {
      const kept = new Map<string, string>();
      for (let at = 0; at < place.length; at += 1) {
        const key = place.key(at);
        const text = key?.startsWith(prefix) === true ? place.getItem(key) : null;
        if (key !== null && text !== null) kept.set(key.slice(prefix.length), text);
      }
      return kept;
    },
    write: (id, value) => (value === null ? place.removeItem(`${prefix}${id}`) : place.setItem(`${prefix}${id}`, value)),
  };
}

/**
 * Makes a place that lasts as long as the page.
 *
 * @returns the place, empty
 */
export function textsInMemory(): KeptTexts {
  const kept = new Map<string, string>();
  return {
    read: () => new Map(kept),
    write: (id, value) => {
      if (value === null) kept.delete(id);
      else kept.set(id, value);
    },
  };
}
