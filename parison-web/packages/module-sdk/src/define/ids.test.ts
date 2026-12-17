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
 * Tests of the stable ids, against the cases the server's ids are tested with.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { createStableIds, isStableId, stableId } from "./ids.ts";

/**
 * Fills the bytes with one value.
 *
 * @param value - the byte value
 * @returns the source of randomness
 */
function constant(value: number): (bytes: Uint8Array) => void {
  return (bytes) => {
    bytes.fill(value);
  };
}

describe("stableId", () => {
  test("creates version 7 UUIDs whose first 48 bits are the clock's milliseconds", () => {
    const id = createStableIds(() => 0x0123_4567_89ab, (bytes) => crypto.getRandomValues(bytes))();
    assert.ok(id.startsWith("01234567-89ab-7"), id);
    assert.equal(id.length, 36);
    assert.equal(id, id.toLowerCase());
    assert.match(id.charAt(19), /^[89ab]$/);
    assert.equal(isStableId(id), true);
  });

  test("creates distinct ids", () => {
    const ids = new Set<string>();
    for (let index = 0; index < 10_000; index++) {
      ids.add(stableId());
    }
    assert.equal(ids.size, 10_000);
    for (const id of ids) {
      assert.equal(isStableId(id), true, id);
    }
  });

  test("places the version, the variant and the random bits where RFC 9562 puts them", () => {
    assert.equal(createStableIds(() => 0, constant(0))(), "00000000-0000-7000-8000-000000000000");
    assert.equal(createStableIds(() => 0, constant(0xff))(), "00000000-0000-77ff-bfff-ffffffffffff");
    assert.equal(createStableIds(() => 2 ** 48 - 1, constant(0))(), "ffffffff-ffff-7000-8000-000000000000");
  });

  test("sorts every id after the one before it within one millisecond", () => {
    const next = createStableIds(() => 1_700_000_000_000, (bytes) => crypto.getRandomValues(bytes));
    const ids = Array.from({ length: 3000 }, () => next());
    assert.deepEqual([...ids].sort(), ids);
    assert.equal(new Set(ids).size, ids.length);
  });

  test("moves to the next millisecond once the counter of a millisecond is used up", () => {
    const next = createStableIds(() => 0, constant(0));
    const ids = Array.from({ length: 4097 }, () => next());
    assert.equal(ids[4095], "00000000-0000-7fff-8000-000000000000");
    assert.equal(ids[4096], "00000000-0001-7000-8000-000000000000");
  });

  test("keeps the order when the clock runs backwards", () => {
    const times = [5000, 4000, 4000, 6000];
    const next = createStableIds(() => times.shift() ?? 0, constant(0));
    assert.deepEqual(
      [next(), next(), next(), next()],
      [
        "00000000-1388-7000-8000-000000000000",
        "00000000-1388-7001-8000-000000000000",
        "00000000-1388-7002-8000-000000000000",
        "00000000-1770-7000-8000-000000000000",
      ],
    );
  });

  test("rejects clocks outside the 48-bit range", () => {
    assert.throws(() => createStableIds(() => -1, constant(0))(), { message: "The clock time -1 ms does not fit into 48 bits" });
    assert.throws(() => createStableIds(() => 2 ** 48, constant(0))(), {
      message: "The clock time 281474976710656 ms does not fit into 48 bits",
    });
    assert.throws(() => createStableIds(() => 1.5, constant(0))(), { message: "The clock time 1.5 ms does not fit into 48 bits" });
  });
});

describe("isStableId", () => {
  test("rejects other UUID versions and variants, upper case and malformed text", () => {
    for (const text of [
      "",
      "01234567-89ab-4def-8123-456789abcdef",
      "01234567-89ab-7def-c123-456789abcdef",
      "01234567-89AB-7def-8123-456789abcdef",
      "0123456789ab-7def-8123-456789abcdef0",
      "01234567-89ab-7def-8123-456789abcde",
    ]) {
      assert.equal(isStableId(text), false, text);
    }
  });

  test("rejects null and values that are not text", () => {
    assert.equal(isStableId(null), false);
    assert.equal(isStableId(undefined), false);
    assert.equal(isStableId(42), false);
  });

  test("accepts each variant", () => {
    for (const variant of ["8", "9", "a", "b"]) {
      assert.equal(isStableId(`01234567-89ab-7def-${variant}123-456789abcdef`), true, variant);
    }
  });
});
