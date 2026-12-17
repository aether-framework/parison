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
 * Rows of a list whose elements carry no id of their own (the items of a list value, the terrains of a terrain set,
 * the terrain sets of a tileset): each row keeps one token for as long as its element can be followed, so what a
 * person types in a row stays with that element when another person removes, adds or moves the ones around it.
 *
 * @remarks
 * A list editor that keys its rows by position hands a row, and the text being typed in it, to whichever element
 * slides into that position. Elements with an id are keyed by it. Elements without one are followed by a key the
 * caller takes from what makes an element recognizable (its text, its look, its place among equals), and found again
 * by that key in the list as it is now; a row whose element cannot be found ends, and a new element gets a new
 * token. The same key finds the element again in the stored document when the row's edit is applied.
 *
 * @packageDocumentation
 */

import { useState } from "react";

/**
 * One row of a followed list.
 *
 * @typeParam K - what an element is recognized by
 */
export interface FollowedRow<K> {
  /** The row's token, the same for as long as its element is followed; the row's React key. */
  readonly token: string;
  /** The key of the element as it is now, to find it again later. */
  readonly key: K;
}

/** What the hook remembers between renders. */
interface Followed<K> {
  /** What the rows belong to; another scope starts fresh rows. */
  readonly scope: string;
  /** The list the rows were made for, as one comparable text. */
  readonly signature: string;
  /** The rows, in the list's order. */
  readonly rows: readonly FollowedRow<K>[];
  /** The number of the next new token. */
  readonly next: number;
}

/**
 * Makes the rows of a list as it is now from the rows of the list as it was.
 *
 * @typeParam K - what an element is recognized by
 * @param before - the rows of the list as it was; none for a fresh list
 * @param first - the number of the next new token
 * @param count - how many elements the list has now
 * @param take - takes the key of the element at a position of the list as it is now
 * @param find - finds the position of a key's element in the list as it is now, or `null` when it is gone
 * @returns the rows and the number of the next new token
 */
export function followRows<K>(
  before: readonly FollowedRow<K>[],
  first: number,
  count: number,
  take: (index: number) => K,
  find: (key: K) => number | null,
): { readonly rows: readonly FollowedRow<K>[]; readonly next: number } {
  const claimed = new Map<number, string>();
  for (const row of before) {
    const at = find(row.key);
    // Two rows never follow the same element: the first one keeps it, the other one ends.
    if (at !== null && at >= 0 && at < count && !claimed.has(at)) {
      claimed.set(at, row.token);
    }
  }
  let next = first;
  const rows: FollowedRow<K>[] = [];
  for (let index = 0; index < count; index++) {
    rows.push({ token: claimed.get(index) ?? `row-${String(next++)}`, key: take(index) });
  }
  return { rows, next };
}

/**
 * What an element without an id or a look of its own is recognized by: its value as text, and its place among the
 * elements with the same value.
 */
export interface ValueKey {
  /** The element's position when the key was taken. */
  readonly index: number;
  /** The element as one comparable text when the key was taken. */
  readonly text: string;
  /** How many elements with the same text stood before it. */
  readonly nth: number;
  /** How many elements the list had. */
  readonly size: number;
}

/**
 * Takes the key of the element at a position of a list of values.
 *
 * @param texts - the list, each element as one comparable text
 * @param index - the position
 * @returns the key
 */
export function valueKeyOf(texts: readonly string[], index: number): ValueKey {
  const text = texts[index] ?? "";
  return { index, text, nth: texts.slice(0, index).filter((other) => other === text).length, size: texts.length };
}

/**
 * Finds the element a key means in a list of values as it is now.
 *
 * @remarks
 * - An element with the key's text is it: the one at the key's place among its equals, or the last of them when
 *   fewer are left, since equal elements cannot be told apart and changing either gives the same list.
 * - Without one, a list of the same size had the element changed in place, and it is the one at the key's position.
 * - Anything else means the element is gone.
 *
 * @param texts - the list, each element as one comparable text
 * @param key - the key
 * @returns the element's position now, or `null` when it is gone
 */
export function findValue(texts: readonly string[], key: ValueKey): number | null {
  if (texts.length === key.size && texts[key.index] === key.text) {
    return key.index;
  }
  const equals = texts.map((text, index) => (text === key.text ? index : -1)).filter((index) => index >= 0);
  if (equals.length > 0) {
    return equals[Math.min(key.nth, equals.length - 1)] as number;
  }
  return texts.length === key.size && key.index < texts.length ? key.index : null;
}

/**
 * Returns the rows of a list of elements without ids, each with a token that stays with its element.
 *
 * @example
 * ```tsx
 * const rows = useFollowedRows(String(set.index), JSON.stringify(set.names), set.names.length, (at) => terrainKeyOf(set, at + 1), (key) => { const found = findTerrain(set, key); return found === null ? null : found - 1; });
 * return rows.map((row, at) => <TerrainRow key={row.token} terrain={row.key} name={set.names[at]} />);
 * ```
 *
 * @typeParam K - what an element is recognized by
 * @param scope - what the list belongs to; rows are never followed from one scope into another
 * @param signature - the list as one comparable text; the rows are made again only when it changes
 * @param count - how many elements the list has
 * @param take - takes the key of the element at a position
 * @param find - finds the position of a key's element in the list, or `null` when it is gone or cannot be told apart
 * @returns the rows, in the list's order
 */
export function useFollowedRows<K>(scope: string, signature: string, count: number, take: (index: number) => K, find: (key: K) => number | null): readonly FollowedRow<K>[] {
  const [followed, setFollowed] = useState<Followed<K>>(() => ({ scope, signature, ...followRows<K>([], 0, count, take, find) }));
  if (followed.scope === scope && followed.signature === signature) {
    return followed.rows;
  }
  // The list changed under the rows: they are made again during this render, so no render shows a row with another
  // element's text.
  const now: Followed<K> = { scope, signature, ...followRows(followed.scope === scope ? followed.rows : [], followed.next, count, take, find) };
  setFollowed(now);
  return now.rows;
}
