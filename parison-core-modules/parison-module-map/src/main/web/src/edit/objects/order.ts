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
 * The order keys of a layer's objects, as the server's `OrderKeys` makes them: fractional keys of the digits 0-9, A-Z
 * and a-z compared as plain text, so an object is put between two others without renumbering any; and the reorder
 * moves of the object tools (raise, lower, to the top, to the bottom).
 *
 * @packageDocumentation
 */

/** The digits, in the order they compare. */
const DIGITS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

/**
 * Returns the value of the digit at a position, or 0 beyond the key's end.
 *
 * @param key - the key
 * @param position - the position
 * @returns the digit's value
 */
function digitAt(key: string, position: number): number {
  return position < key.length ? DIGITS.indexOf(key.charAt(position)) : 0;
}

/**
 * Returns a key between two, digit by digit, as the server does.
 *
 * @param low - the lower key, possibly empty
 * @param high - the higher key, or `null` for no bound
 * @returns the key between
 */
function middle(low: string, high: string | null): string {
  if (high !== null) {
    let common = 0;
    while (common < high.length && digitAt(low, common) === DIGITS.indexOf(high.charAt(common))) {
      common++;
    }
    if (common > 0) {
      return high.slice(0, common) + middle(low.length > common ? low.slice(common) : "", high.slice(common));
    }
  }
  const lowDigit = digitAt(low, 0);
  const highDigit = high === null ? DIGITS.length : DIGITS.indexOf(high.charAt(0));
  if (highDigit - lowDigit > 1) {
    return DIGITS.charAt(Math.floor((lowDigit + highDigit) / 2));
  }
  if (high !== null && high.length > 1) {
    return high.slice(0, 1);
  }
  return DIGITS.charAt(lowDigit) + middle(low.length > 1 ? low.slice(1) : "", null);
}

/**
 * Tells whether a text is an order key: non-empty, of the digits only.
 *
 * @param key - the text
 * @returns `true` for a key
 */
export function isOrderKey(key: string): boolean {
  return /^[0-9A-Za-z]+$/.test(key);
}

/**
 * Returns a key that compares after one key and before another.
 *
 * @example
 * ```ts
 * between("00000", "00001"); // "00000V"
 * between("00001", "");      // a key after "00001"
 * ```
 *
 * @param before - the key to come after; empty for the start
 * @param after - the key to come before; empty for the end
 * @returns a new key strictly between the two
 * @throws Error if a key holds another character, `before` does not compare before `after`, or no key lies between
 */
export function between(before: string, after: string): string {
  if ((before !== "" && !isOrderKey(before)) || (after !== "" && !isOrderKey(after))) {
    throw new Error(`An order key holds the digits 0-9, A-Z and a-z only, not "${before}" or "${after}"`);
  }
  if (after !== "" && before >= after) {
    throw new Error(`The key "${before}" does not compare before "${after}"`);
  }
  if (after !== "" && after.startsWith(before) && /^0*$/.test(after.slice(before.length))) {
    throw new Error(`No key lies between "${before}" and "${after}"`);
  }
  return middle(before, after === "" ? null : after);
}

/** An object as the order needs it: its id and its key. */
export interface Ordered {
  /** The object's id. */
  readonly id: string;
  /** Its order key; an object without one sorts first. */
  readonly order?: string;
}

/** How the reorder moves a selection. */
export type ReorderMove = "raise" | "lower" | "top" | "bottom";

/**
 * Sorts objects by their order key, then by id, as the renderer draws a layer drawn by index.
 *
 * @param objects - the objects
 * @returns a new array, bottom first
 */
export function byOrder<T extends Ordered>(objects: Iterable<T>): T[] {
  return [...objects].sort((left, right) => {
    const a = left.order ?? "";
    const b = right.order ?? "";
    return a < b ? -1 : a > b ? 1 : left.id < right.id ? -1 : left.id > right.id ? 1 : 0;
  });
}

/**
 * Returns a key above every object of a layer, for a new object that goes on top.
 *
 * @param objects - the layer's objects
 * @returns the key
 */
export function keyOnTop(objects: Iterable<Ordered>): string {
  let top = "";
  for (const object of objects) {
    const key = object.order ?? "";
    if (isOrderKey(key) && key > top) {
      top = key;
    }
  }
  return between(top, "");
}
/**
 * Returns the new order keys after a reorder move of the selected objects of one layer, as Tiled moves them: raise
 * puts each selected object above the next unselected one above it, lower below the next one below it, top above
 * every other, bottom below every other. The selected objects keep their order among themselves.
 *
 * @remarks
 * Only the moved objects get new keys, with one exception: where no key lies below the one above a moved run (the
 * lowest key a file's import gives, `00000`, has none below it), that object gets a new key above its own first, so
 * the run fits below it.
 *
 * @param objects - every loaded object of the layer
 * @param selected - the ids of the selected objects
 * @param move - the move
 * @returns the new key per changed object id; objects already where the move would put them are left out
 */
export function reorder(objects: Iterable<Ordered>, selected: ReadonlySet<string>, move: ReorderMove): Map<string, string> {
  const sorted = byOrder(objects);
  const result = new Map<string, string>();
  const picked = sorted.filter((object) => selected.has(object.id));
  const others = sorted.filter((object) => !selected.has(object.id));
  if (picked.length === 0 || others.length === 0) {
    return result;
  }
  let order: Ordered[];
  if (move === "top") {
    order = [...others, ...picked];
  } else if (move === "bottom") {
    order = [...picked, ...others];
  } else {
    order = [...sorted];
    if (move === "raise") {
      for (let index = order.length - 2; index >= 0; index--) {
        const object = order[index] as Ordered;
        const next = order[index + 1] as Ordered;
        if (selected.has(object.id) && !selected.has(next.id)) {
          order[index] = next;
          order[index + 1] = object;
        }
      }
    } else {
      for (let index = 1; index < order.length; index++) {
        const object = order[index] as Ordered;
        const previous = order[index - 1] as Ordered;
        if (selected.has(object.id) && !selected.has(previous.id)) {
          order[index] = previous;
          order[index - 1] = object;
        }
      }
    }
  }
  const keyOf = (object: Ordered | undefined): string => (object === undefined ? "" : (result.get(object.id) ?? object.order ?? ""));
  const moved = (index: number): boolean => {
    const object = order[index];
    return object !== undefined && selected.has(object.id) && object !== sorted[index];
  };
  // Each run of selected objects that moved takes keys between the objects below and above the run.
  for (let index = 0; index < order.length; index++) {
    if (!moved(index)) {
      continue;
    }
    let end = index;
    while (moved(end + 1)) {
      end++;
    }
    let low = keyOf(order[index - 1]);
    let high = keyOf(order[end + 1]);
    const above = order[end + 1];
    if (above !== undefined && !fits(low, high, end - index + 1)) {
      // No room below the object above the run: it moves up within its own room first.
      const next = keyOf(order[end + 2]);
      high = fits(high, next, 1) ? between(high, next) : between(high, "");
      result.set(above.id, high);
    }
    for (let at = index; at <= end; at++) {
      const key = fits(low, high, 1) ? between(low, high) : between(low, "");
      result.set((order[at] as Ordered).id, key);
      low = key;
    }
    index = end;
  }
  return result;
}

/**
 * Tells whether a number of keys fit between two, one after another.
 *
 * @param low - the lower key
 * @param high - the higher key, empty for none
 * @param count - how many keys
 * @returns `true` when they fit
 */
function fits(low: string, high: string, count: number): boolean {
  let at = low;
  try {
    for (let index = 0; index < count; index++) {
      at = between(at, high);
    }
    return true;
  } catch {
    return false;
  }
}
