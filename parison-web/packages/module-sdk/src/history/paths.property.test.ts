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
 * Property tests of history paths and leaf changes over random places and random documents: a path reads back as
 * the place it was written from, different places never share a path, the changed leaves of two contents turn the
 * leaves of the one into the leaves of the other, and writing one leaf back changes that leaf only.
 *
 * @remarks
 * Every property runs over the same fixed seeds; a failure names the seeds and the smallest case found. Each kind of
 * failure the properties found also has a test of its own with that smallest case, under "found by the properties".
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { JsonPath, JsonPathSegment } from "../contracts/document.ts";
import { Rng } from "../document/chaos/rng.ts";
import { valueAt } from "../document/store/diff.ts";
import { attempt, check, report, seedList, type Failure, type Property } from "../testing/property/check.ts";
import { seedShare } from "../testing/seeds.ts";
import { canon, clone, genPair, showPair, shrinkPair, type Pair } from "../testing/property/json.ts";
import { historyPath, isWithinPath, leafChanges, parseHistoryPath, type LeafChange } from "./paths.ts";
import { restoreRevision } from "./restore.ts";
import type { ContentRevision, HistoryValue } from "./types.ts";

/** The seeds every property runs over: seeds 1 to 3000 in the long run, the first 750 of them in the gate. */
const SEEDS = seedShare(seedList(3000), 750);

/** Property names, among them every character a history path gives a meaning. */
const NAMES: readonly string[] = ["a", "entries", "a/b", "~", "~0", "~1", "~2", "{", "}", "{x}", "{=k:n1}", "", "é", "a{b", "x}", "/"];

/** String ids, among them texts that look like the typed form of an element segment. */
const STRING_IDS: readonly string[] = ["a", "019a", "a/b", "~", "}", "{", "=k:n1", "=id:sx", "=name:sspeed", "", "x}", "n1", "~1"];

/** Numeric ids. */
const NUMBER_IDS: readonly number[] = [0, 1, 12, -3, 1.5, 1e21];

/** The key properties an element segment names. */
const KEYS: readonly (string | undefined)[] = [undefined, undefined, "id", "k", "tileId", "name"];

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
 * Generates a path segment: a property name or an element of a keyed array.
 *
 * @param rng - the random choices
 * @returns the segment
 */
function genSegment(rng: Rng): JsonPathSegment {
  if (rng.chance(0.55)) {
    return rng.pick(NAMES);
  }
  const id = rng.chance(0.6) ? rng.pick(STRING_IDS) : rng.pick(NUMBER_IDS);
  const key = rng.pick(KEYS);
  return key === undefined ? { id } : { id, key };
}

/**
 * Generates a few places that are related: each next one is the one before with a segment added, changed or removed,
 * so that prefixes and near misses are frequent.
 *
 * @param rng - the random choices
 * @returns the places
 */
function genPlaces(rng: Rng): readonly JsonPath[] {
  const places: JsonPath[] = [Array.from({ length: rng.int(4) }, () => genSegment(rng))];
  for (let count = 0; count < 4; count++) {
    const from = [...rng.pick(places)];
    const roll = rng.next();
    if (roll < 0.45 || from.length === 0) {
      from.push(genSegment(rng));
    } else if (roll < 0.8) {
      from[rng.int(from.length)] = genSegment(rng);
    } else {
      from.pop();
    }
    places.push(from);
  }
  return places;
}

/**
 * Writes a place with every element segment in its shortest form, in which the key `id` is not named.
 *
 * @param place - the place
 * @returns the canonical text
 */
function normal(place: JsonPath): string {
  return canon(place.map((segment) => (typeof segment === "object" && (segment.key ?? "id") === "id" ? { id: segment.id } : segment)));
}

/**
 * Paths: a path reads back as its place, two different places have different paths, and one path lies within another
 * exactly when its place begins with the other's.
 *
 * @param places - the case
 * @returns the failure, or `null`
 */
const paths: Property<readonly JsonPath[]> = (places) => {
  for (const place of places) {
    const path = historyPath(place);
    if (normal(parseHistoryPath(path)) !== normal(place)) {
      return fail("a history path does not read back as the place it was written from", `${JSON.stringify(place)} -> ${JSON.stringify(path)} -> ${JSON.stringify(parseHistoryPath(path))}`);
    }
    for (const other of places) {
      const otherPath = historyPath(other);
      if (normal(other) !== normal(place) && otherPath === path) {
        return fail("two different places have the same history path", `${JSON.stringify(place)} and ${JSON.stringify(other)} are both ${JSON.stringify(path)}`);
      }
      const begins = other.length <= place.length && normal(place.slice(0, other.length)) === normal(other);
      if (isWithinPath(path, otherPath) !== begins) {
        return fail("isWithinPath disagrees with the places", `${JSON.stringify(path)} within ${JSON.stringify(otherPath)} is ${String(!begins)}`);
      }
    }
  }
  return null;
};

/**
 * Lists the leaves of a content by their paths.
 *
 * @param content - the content
 * @returns the leaves, or the path that occurs twice
 */
function leavesOf(content: unknown): { readonly leaves: Map<string, string>; readonly twice: string | null } {
  const leaves = new Map<string, string>();
  let twice: string | null = null;
  for (const change of leafChanges(undefined, content)) {
    if (leaves.has(change.path)) {
      twice = change.path;
    }
    leaves.set(change.path, canon(change.after));
  }
  return { leaves, twice };
}

/**
 * Writes leaves as sorted text.
 *
 * @param leaves - the leaves
 * @returns the text
 */
function shownLeaves(leaves: ReadonlyMap<string, string>): string {
  return [...leaves].map(([path, value]) => `${path}=${value}`).sort().join(" ");
}

/**
 * Leaf changes: none between equal contents; the changes of two contents turn the leaves of the earlier into the
 * leaves of the later; every change names a path that parses, differs between its sides, and finds its later value in
 * the later content.
 *
 * @param pair - the case
 * @returns the failure, or `null`
 */
const leaves: Property<Pair> = ({ before, after }) => {
  if (leafChanges(before, clone(before)).length > 0) {
    return fail("a copy of a content has changed leaves", JSON.stringify(leafChanges(before, clone(before))));
  }
  const earlier = leavesOf(before);
  const later = leavesOf(after);
  if (earlier.twice !== null || later.twice !== null) {
    return fail("two leaves of one content have the same path", String(earlier.twice ?? later.twice));
  }
  const changes = leafChanges(before, after);
  const patched = new Map(earlier.leaves);
  for (const change of changes) {
    if (historyPath(parseHistoryPath(change.path)) !== change.path) {
      return fail("a changed leaf's path does not read back", change.path);
    }
    if (change.hadBefore === change.hasAfter && canon(change.before) === canon(change.after)) {
      return fail("a changed leaf has the same value on both sides", JSON.stringify(change));
    }
    if (change.hadBefore !== earlier.leaves.has(change.path) || (change.hadBefore && canon(change.before) !== earlier.leaves.get(change.path))) {
      return fail("a changed leaf's earlier side is not the earlier content's leaf", JSON.stringify(change));
    }
    if (change.hasAfter && canon(valueAt(after, parseHistoryPath(change.path))) !== canon(change.after)) {
      return fail("a changed leaf's path does not find its value in the later content", JSON.stringify(change));
    }
    if (change.hasAfter) {
      patched.set(change.path, canon(change.after));
    } else {
      patched.delete(change.path);
    }
  }
  if (shownLeaves(patched) !== shownLeaves(later.leaves)) {
    return fail("the changed leaves do not turn the earlier content's leaves into the later one's", `${shownLeaves(patched)} against ${shownLeaves(later.leaves)}`);
  }
  return null;
};

/**
 * Builds the history's record of one changed leaf.
 *
 * @param change - the changed leaf
 * @returns the record, restorable
 */
function revisionOf(change: LeafChange): ContentRevision {
  const side = (has: boolean, value: unknown): HistoryValue => (has ? { state: "present", value } : { state: "absent" });
  return {
    id: "r1",
    path: change.path,
    segments: parseHistoryPath(change.path),
    kind: "edit",
    revision: 1,
    dataVersion: 1,
    at: "2026-01-01T00:00:00Z",
    before: side(change.hadBefore, change.before),
    after: side(change.hasAfter, change.after),
    restorable: true,
  } as unknown as ContentRevision;
}

/**
 * Writing one leaf back: restoring the earlier value of one changed leaf into the later content sets that leaf, and
 * changes no other leaf except the ids of elements it had to add on the way. Content whose shape no longer has the
 * way may be refused with a `TypeError`.
 *
 * @param pair - the case
 * @returns the failure, or `null`
 */
const restoring: Property<Pair> = ({ before, after }) => {
  const now = leavesOf(after).leaves;
  for (const change of leafChanges(before, after)) {
    if (/\/\{[^/]*\}\/id$/.test(change.path)) {
      // An element's id is what its path is made of; writing it back is not writing a value back.
      continue;
    }
    let restored: unknown;
    try {
      restored = restoreRevision(after, revisionOf(change), "before");
    } catch (error: unknown) {
      if (error instanceof TypeError) {
        continue;
      }
      throw error;
    }
    const then = leavesOf(restored).leaves;
    const shown = `${JSON.stringify(change)} gives ${JSON.stringify(restored)}`;
    if (change.hadBefore ? then.get(change.path) !== canon(change.before) : then.has(change.path)) {
      return fail("restoring a leaf does not set it to the value asked for", shown);
    }
    for (const [path, value] of now) {
      if (!isWithinPath(path, change.path) && !isWithinPath(change.path, path) && then.get(path) !== value) {
        return fail("restoring a leaf changes or removes another leaf", `${path}: ${shown}`);
      }
    }
    for (const path of then.keys()) {
      if (!now.has(path) && !isWithinPath(path, change.path) && !(path.endsWith("/id") && isWithinPath(change.path, path.slice(0, -3)))) {
        return fail("restoring a leaf adds another leaf", `${path}: ${shown}`);
      }
    }
  }
  return null;
};

/**
 * Runs a property over random pairs of contents and fails with every kind of failure and its smallest case.
 *
 * @param property - the check of one pair
 */
function holds(property: Property<Pair>): void {
  // Keys named like members of Object.prototype are a class of their own: told apart, they hide no other failure.
  const labeled: Property<Pair> = (pair) => {
    const failure = attempt(property, pair);
    const text = `${canon(pair.before)}${canon(pair.after)}`;
    const inherited = text.includes('"constructor":') || text.includes('"__proto__":');
    return failure === null || !inherited ? failure : { label: `${failure.label} [a key is named like a member of Object.prototype]`, detail: failure.detail };
  };
  const findings = check({ seeds: SEEDS, generate: genPair, property: labeled, shrink: shrinkPair });
  assert.ok(findings.length === 0, `\n${report(findings, SEEDS.length, showPair)}`);
}

describe("history paths, over random places and documents", () => {
  test("a path reads back as its place, different places have different paths, and prefixes are told by the path", () => {
    const findings = check({ seeds: SEEDS, generate: genPlaces, property: paths });
    assert.ok(findings.length === 0, `\n${report(findings, SEEDS.length, (places) => `  ${JSON.stringify(places)}`)}`);
  });

  test("the changed leaves of two contents turn the leaves of the earlier into the leaves of the later", () => {
    holds(leaves);
  });

  test("restoring one leaf sets that leaf and leaves every other alone", () => {
    holds(restoring);
  });
});

/**
 * Builds the history's record of a leaf that had a value and has none now.
 *
 * @param path - the leaf's history path
 * @param value - the value it had
 * @returns the record, restorable
 */
function removed(path: string, value: unknown): ContentRevision {
  return revisionOf({ path, hadBefore: true, before: value, hasAfter: false, after: undefined });
}

describe("history paths, found by the properties", () => {
  test("a string id that looks like a typed element segment has a path of its own (seeds 1, 72)", () => {
    const named: JsonPath = [{ id: "=k:n1" }];
    const numbered: JsonPath = [{ id: 1, key: "k" }];
    assert.notEqual(historyPath(named), historyPath(numbered));
    assert.deepEqual(parseHistoryPath(historyPath(named)), named);
  });

  test("a property named like a member of Object.prototype is new when the earlier content does not have it (seed 87)", () => {
    assert.deepEqual(leafChanges({}, { constructor: "x" }), [{ path: "/constructor", hadBefore: false, before: undefined, hasAfter: true, after: "x" }]);
    assert.deepEqual(leafChanges({ constructor: "x" }, {}), [{ path: "/constructor", hadBefore: true, before: "x", hasAfter: false, after: undefined }]);
  });

  test("restoring a leaf below a missing property named like a member of Object.prototype adds the property", () => {
    assert.deepEqual(restoreRevision({}, removed("/toString/text", "x"), "before"), { toString: { text: "x" } });
  });

  test("restoring a leaf of an element refuses a list whose elements are not all identified any more (seed 32)", () => {
    // The list is one leaf now; appending an element to it writes a value nobody asked for.
    assert.throws(() => restoreRevision({ list: [[]] }, removed("/list/{a}/v", "x"), "before"), TypeError);
  });
});
