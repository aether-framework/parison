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
 * Stable ids for the elements of a document.
 *
 * @packageDocumentation
 */


/**
 * Creates a new stable id: a version 7 UUID in lower-case text, the form the server's `StableIds.isValid` accepts.
 *
 * @remarks
 * Give every element of a document that others may refer to, or that the merge should track across moves, such an
 * id. Ids never repeat. Within one page, an id created later sorts after an earlier one, also within the same
 * millisecond; ids created in different tabs or on different machines sort by their millisecond only, and those of
 * the same millisecond in no defined order.
 *
 * @example
 * ```ts
 * stableId(); // "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e9f"
 * ```
 *
 * @returns the id, 36 characters
 * @category Define
 */
export function stableId(): string {
  return defaultIds();
}

/**
 * Creates a generator of stable ids with its own clock and source of randomness.
 *
 * @remarks
 * Internal to the SDK; {@link stableId} is the generator with `Date.now` and `crypto.getRandomValues`, and tests use
 * this one with a fixed clock. The layout is that of RFC 9562: 48 bits of milliseconds, the version 7, 12 bits that
 * count up within a millisecond from a random start below 2048, the variant `10` and 62 random bits. A clock that
 * stands still or runs backwards keeps the last millisecond and counts on; once the 12 bits are used up, the id moves
 * to the next millisecond. So every id of one generator sorts after the one before it.
 *
 * @param clock - returns the current time in milliseconds since the epoch
 * @param random - fills an array with random bytes
 * @returns the generator
 * @throws Error from the generator if the clock's time is not an integer in `[0, 2^48)`
 */
export function createStableIds(clock: () => number, random: (bytes: Uint8Array<ArrayBuffer>) => void): () => string {
  let lastMillis = -1;
  let lastCounter = 0;
  return () => {
    const now = clock();
    if (!Number.isInteger(now) || now < 0 || now >= MILLIS_LIMIT) {
      throw new Error(`The clock time ${now} ms does not fit into 48 bits`);
    }
    const bytes = new Uint8Array(16);
    random(bytes);
    const start = (((bytes[6] ?? 0) << 8) | (bytes[7] ?? 0)) & 0x7ff;
    let millis = now;
    let counter = start;
    if (millis <= lastMillis) {
      millis = lastMillis;
      counter = lastCounter + 1;
      if (counter > 0xfff) {
        millis += 1;
        counter = start;
        if (millis >= MILLIS_LIMIT) {
          throw new Error(`The clock time ${millis} ms does not fit into 48 bits`);
        }
      }
    }
    lastMillis = millis;
    lastCounter = counter;
    let remaining = millis;
    for (let index = 5; index >= 0; index--) {
      bytes[index] = remaining % 256;
      remaining = Math.floor(remaining / 256);
    }
    bytes[6] = 0x70 | (counter >> 8);
    bytes[7] = counter & 0xff;
    bytes[8] = 0x80 | ((bytes[8] ?? 0) & 0x3f);
    const hex = Array.from(bytes, (byte) => byte.toString(16).padStart(2, "0")).join("");
    return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
  };
}

/**
 * Tells whether a text is a stable id, by the same rule as the server's `StableIds.isValid`: a version 7 UUID with the
 * variant `10`, in lower-case hexadecimal with dashes.
 *
 * @remarks
 * For code that checks ids it did not create, such as a module's `parse` of document content.
 *
 * @example
 * ```ts
 * isStableId(stableId()); // true
 * isStableId("e1");       // false
 * ```
 *
 * @param text - the text, or anything else
 * @returns `true` when the text is a valid stable id
 * @category Define
 */
export function isStableId(text: unknown): boolean {
  return typeof text === "string" && /^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(text);
}

/** The first millisecond that does not fit into the 48 bits of a version 7 UUID. */
const MILLIS_LIMIT = 2 ** 48;

/** The generator behind {@link stableId}. */
const defaultIds = createStableIds(
  () => Date.now(),
  (bytes) => {
    crypto.getRandomValues(bytes);
  },
);
