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
 * Property tests of the comparison of contents over random documents and edits: equality, the places a diff lists,
 * writing those places from one content into the other, reading and writing single places, and structure sharing.
 *
 * @remarks
 * Every property runs over the same fixed seeds; a failure names the seeds and the smallest case found. Each kind of
 * failure the properties found also has a test of its own with that smallest case, under "found by the properties".
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { JsonPath } from "../../contracts/document.ts";
import { attempt, check, report, seedList, type Failure, type Property } from "../../testing/property/check.ts";
import { seedShare } from "../../testing/seeds.ts";
import { putAt } from "../../testing/property/held.ts";
import {
  canon,
  canonUnordered,
  clone,
  genPair,
  getRaw,
  hasRepeatedKey,
  nodes,
  setRaw,
  showPair,
  shrinkPair,
  toJsonPath,
  tokensOf,
  type Pair,
} from "../../testing/property/json.ts";
import { deepEqual, diff, shareStructure, valueAt, withValueAt } from "./diff.ts";

/** The seeds every property runs over: seeds 1 to 4000 in the long run, the first 1000 of them in the gate. */
const SEEDS = seedShare(seedList(4000), 1000);

/**
 * Runs a property over the seeds and fails with every kind of failure and its smallest case.
 *
 * @param property - the check of one pair
 */
function holds(property: Property<Pair>): void {
  // Repeated keys are a class of their own: their failures are told apart, so they hide no other.
  const labeled: Property<Pair> = (pair) => {
    const failure = attempt(property, pair);
    const repeated = hasRepeatedKey(pair.before) || hasRepeatedKey(pair.after);
    return failure === null || !repeated ? failure : { label: `${failure.label} [a key repeats]`, detail: failure.detail };
  };
  const findings = check({ seeds: SEEDS, generate: genPair, property: labeled, shrink: shrinkPair });
  assert.ok(findings.length === 0, `\n${report(findings, SEEDS.length, showPair)}`);
}

/**
 * Builds a failure.
 *
 * @param label - what broke
 * @param detail - the details
 * @returns the failure
 */
function fail(label: string, detail: string): Failure {
  return { label, detail };
}

/**
 * Writes the listed places of one content into another, as a store does with a conflict's place: a place that ends
 * in an element of a keyed array adds or removes the element.
 *
 * @param target - the content to write into
 * @param places - the places
 * @param source - the content to read the values from
 * @returns the target with the source's value at every place
 */
function write(target: unknown, places: readonly JsonPath[], source: unknown): unknown {
  return places.reduce((content, place) => putAt(content, place, valueAt(source, place)), target);
}

/**
 * Equality: `deepEqual` agrees with the canonical text, a diff is empty exactly when the contents are equal, and a
 * copy without shared identity is equal.
 *
 * @param pair - the case
 * @returns the failure, or `null`
 */
const equality: Property<Pair> = ({ before, after }) => {
  const equal = canon(before) === canon(after);
  if (deepEqual(before, after) !== equal) {
    return fail("deepEqual disagrees with the canonical text", `deepEqual says ${String(!equal)}`);
  }
  if ((diff(before, after).length === 0) !== equal) {
    return fail("a diff is empty though the contents differ, or lists places though they are equal", JSON.stringify(diff(before, after)));
  }
  if (diff(before, clone(before)).length > 0 || !deepEqual(before, clone(before))) {
    return fail("a copy of a content is not equal to it", JSON.stringify(diff(before, clone(before))));
  }
  return null;
};

/**
 * The places of a diff: each holds different values in the two contents, the lists of both directions name the same
 * places, and every value only one content has lies at a listed place.
 *
 * @param pair - the case
 * @returns the failure, or `null`
 */
const places: Property<Pair> = ({ before, after }) => {
  const forward = diff(before, after);
  const shown = JSON.stringify(forward);
  for (const place of forward) {
    if (canon(valueAt(before, place)) === canon(valueAt(after, place))) {
      return fail("a place the diff lists holds the same value in both contents", `${JSON.stringify(place)} of ${shown}`);
    }
  }
  const sorted = (list: readonly JsonPath[]): string => list.map((place) => canon(place)).sort().join(" ");
  if (sorted(forward) !== sorted(diff(after, before))) {
    return fail("the diff of the other direction lists other places", `${shown} against ${JSON.stringify(diff(after, before))}`);
  }
  const inBefore = tokensOf(before);
  const inAfter = tokensOf(after);
  for (const value of inBefore) {
    if (!inAfter.has(value) && !forward.some((place) => tokensOf(valueAt(before, place)).has(value))) {
      return fail("a value only the earlier content has lies at no listed place", `${value}: ${shown}`);
    }
  }
  for (const value of inAfter) {
    if (!inBefore.has(value) && !forward.some((place) => tokensOf(valueAt(after, place)).has(value))) {
      return fail("a value only the later content has lies at no listed place", `${value}: ${shown}`);
    }
  }
  return null;
};

/**
 * The round trip: writing the later content's value at every listed place into the earlier content gives the later
 * content, and writing the earlier values into the later content gives the earlier one. The position of an element
 * that was only inserted is not a place of its own, so elements may come in another order.
 *
 * @param pair - the case
 * @returns the failure, or `null`
 */
const roundTrip: Property<Pair> = ({ before, after }) => {
  const listed = diff(before, after);
  const applied = write(before, listed, after);
  if (canonUnordered(applied) !== canonUnordered(after)) {
    return fail("writing the listed places into the earlier content does not give the later content", `${JSON.stringify(listed)} gives ${JSON.stringify(applied)}`);
  }
  const undone = write(after, listed, before);
  if (canonUnordered(undone) !== canonUnordered(before)) {
    return fail("writing the listed places back into the later content does not give the earlier content", `${JSON.stringify(listed)} gives ${JSON.stringify(undone)}`);
  }
  return null;
};

/**
 * Single places: `valueAt` reads what is at a place, and `withValueAt` changes that place and nothing else, without
 * modifying its input.
 *
 * @param pair - the case; its earlier content is used
 * @returns the failure, or `null`
 */
const singlePlaces: Property<Pair> = ({ before }) => {
  for (const raw of nodes(before)) {
    const place = toJsonPath(before, raw);
    const shown = `${JSON.stringify(place)} (${JSON.stringify(raw)})`;
    if (canon(valueAt(before, place)) !== canon(getRaw(before, raw))) {
      return fail("valueAt does not read the value at a place", `${shown} reads ${canon(valueAt(before, place))}`);
    }
    const written = withValueAt(before, place, "w0");
    if (canon(written) !== canon(setRaw(before, raw, "w0"))) {
      return fail("withValueAt does not change exactly the place", `${shown} gives ${JSON.stringify(written)}`);
    }
    if (typeof raw.at(-1) === "string") {
      const removed = withValueAt(before, place, undefined);
      if (canon(removed) !== canon(setRaw(before, raw, undefined))) {
        return fail("withValueAt does not remove exactly the property", `${shown} gives ${JSON.stringify(removed)}`);
      }
    }
  }
  return null;
};

/**
 * Structure sharing: the shared content equals the later one, and a later content that equals the earlier one is the
 * earlier one itself.
 *
 * @param pair - the case
 * @returns the failure, or `null`
 */
const sharing: Property<Pair> = ({ before, after }) => {
  const shared = shareStructure(before, after);
  if (canon(shared) !== canon(after)) {
    return fail("sharing structure changes the later content", JSON.stringify(shared));
  }
  if (shareStructure(before, clone(before)) !== before) {
    return fail("an equal later content is not replaced by the earlier one", "");
  }
  return null;
};

describe("diff, over random documents and edits", () => {
  test("deepEqual and an empty diff mean the same as equal canonical text", () => {
    holds(equality);
  });

  test("lists places that differ, the same in both directions, and misses no value only one content has", () => {
    holds(places);
  });

  test("writing the listed places from one content into the other gives the other content", () => {
    holds(roundTrip);
  });

  test("valueAt reads and withValueAt writes exactly the place a path names", () => {
    holds(singlePlaces);
  });

  test("sharing structure keeps the later content and returns the earlier one when both are equal", () => {
    holds(sharing);
  });
});

describe("diff, found by the properties", () => {
  test("the place of a change in the second element with a repeated key finds that change (seeds 6, 1397)", () => {
    const before = { ids: [{ id: 1, v: "a" }, { id: 1, v: "b" }] };
    const after = { ids: [{ id: 1, v: "a" }, { id: 1, v: "m" }] };
    const listed = diff(before, after);
    // The one listed place must lead to the value that changed, in both contents. A key that repeats names no
    // single element, so the place is the array; a place that reads the first element in both would hide the change.
    assert.deepEqual(listed, [["ids"]]);
    assert.deepEqual([valueAt(before, listed[0] as JsonPath), valueAt(after, listed[0] as JsonPath)], [before.ids, after.ids]);
  });

  test("a key that repeats on one side only makes the array one place in both directions", () => {
    const single = { ids: [{ id: 1, v: "a" }, { id: 2, v: "b" }] };
    const repeated = { ids: [{ id: 1, v: "a" }, { id: 1, v: "c" }, { id: 2, v: "b" }] };
    assert.deepEqual(diff(single, repeated), [["ids"]]);
    assert.deepEqual(diff(repeated, single), [["ids"]]);
    // The string "1" and the number 1 are different keys, so nothing repeats here.
    assert.deepEqual(diff({ ids: [{ id: 1 }, { id: "1" }] }, { ids: [{ id: 1 }, { id: "1", v: "x" }] }), [["ids", { id: "1" }, "v"]]);
  });

  test("writing the listed places removes the second of two elements with one key (seed 3)", () => {
    const before = { ids: [{ id: 4, v: "a" }, { id: 4, v: "b" }] };
    const after = { ids: [{ id: 4, v: "a" }] };
    assert.deepEqual(write(before, diff(before, after), after), after);
  });
});
