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
 * Ranks: the texts that order the story points. Between two different ranks another one always fits, so moving a point
 * changes the point alone.
 *
 * @packageDocumentation
 */

/** The digits of a rank, ascending by character code, as the server compares them. */
const DIGITS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

/** The rank of a point that was not moved yet, as the server gives it. */
export const FIRST_RANK = "V";

/**
 * Compares two ranks by character code, as the server does.
 *
 * @param a - the one
 * @param b - the other
 * @returns below zero if `a` comes first, above zero if `b` does, zero if they are equal
 */
export function compareRanks(a: string, b: string): number {
  return a < b ? -1 : a > b ? 1 : 0;
}

/**
 * Returns the digit at a place of a rank as a number.
 *
 * @param rank - the rank
 * @param at - the place
 * @returns the digit, zero past the end
 */
function digitAt(rank: string, at: number): number {
  return at < rank.length ? DIGITS.indexOf(rank.charAt(at)) : 0;
}

/**
 * Finds a short rank after one, with room for many more behind it.
 *
 * @param rank - the rank
 * @returns the later rank
 */
function rankAfter(rank: string): string {
  for (let at = 0; at < rank.length; at += 1) {
    const digit = digitAt(rank, at);
    if (digit < DIGITS.length - 1) return rank.slice(0, at) + DIGITS.charAt(digit + 1);
  }
  return `${rank}1`;
}

/**
 * Finds a short rank before one, with room for many more in front of it.
 *
 * @param rank - the rank, not empty and not ending in `0`
 * @returns the earlier rank
 * @throws RangeError if the rank is empty or only zeros, so nothing comes before it
 */
function rankBefore(rank: string): string {
  let at = 0;
  while (at < rank.length && digitAt(rank, at) === 0) at += 1;
  if (at === rank.length) throw new RangeError(`No rank comes before "${rank}"`);
  const digit = digitAt(rank, at);
  return digit > 1 ? rank.slice(0, at) + DIGITS.charAt(digit - 1) : `${rank.slice(0, at)}0z`;
}

/**
 * Finds a rank between two.
 *
 * @param before - the rank it comes after, or `null` at the start
 * @param after - the rank it comes before, or `null` at the end
 * @returns a rank strictly between them, not ending in `0`
 * @throws RangeError if `before` does not come before `after`, so nothing fits between them, or `after` is empty or only zeros while `before` is `null`
 */
export function rankBetween(before: string | null, after: string | null): string {
  if (before === null) return after === null ? FIRST_RANK : rankBefore(after);
  if (after === null) return rankAfter(before);
  if (compareRanks(before, after) >= 0) throw new RangeError(`No rank fits between "${before}" and "${after}"`);
  let rank = "";
  let bounded = true;
  for (let at = 0; ; at += 1) {
    const low = digitAt(before, at);
    const high = bounded ? digitAt(after, at) : DIGITS.length;
    if (high - low > 1) return rank + DIGITS.charAt((low + high) >> 1);
    rank += DIGITS.charAt(low);
    // Once the digits differ, whatever follows stays below the upper rank.
    if (high !== low) bounded = false;
  }
}

/**
 * Finds several ranks between two, in ascending order and short.
 *
 * @param before - the rank they come after, or `null` at the start
 * @param after - the rank they come before, or `null` at the end
 * @param count - how many, zero or more
 * @returns the ranks, strictly ascending
 * @throws RangeError if `before` does not come before `after`
 */
export function ranksBetween(before: string | null, after: string | null, count: number): readonly string[] {
  if (count <= 0) return [];
  const half = count >> 1;
  const middle = rankBetween(before, after);
  return [...ranksBetween(before, middle, half), middle, ...ranksBetween(middle, after, count - half - 1)];
}
