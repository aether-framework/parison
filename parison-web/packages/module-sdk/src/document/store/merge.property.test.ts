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
 * Property tests of the three-way merge over random documents and random concurrent edits: no value of either side
 * is lost or invented, conflicts name places that hold what they say, deciding conflicts gives what was decided, and
 * arrays are matched by what identifies their elements.
 *
 * @remarks
 * Every property runs over the same fixed seeds; a failure names the seeds and the smallest case found. Each kind of
 * failure the properties found also has a test of its own with that smallest case, under "found by the properties".
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { DocumentConflict, JsonPath } from "../../contracts/document.ts";
import { attempt, check, report, seedList, type Failure, type Property } from "../../testing/property/check.ts";
import { seedShare } from "../../testing/seeds.ts";
import { heldPlace, holdAll, keepAll, keepMine, sameKeyOrder } from "../../testing/property/held.ts";
import {
  canon,
  canonUnordered,
  clone,
  countToken,
  genAnyTriple,
  getRaw,
  hasRepeatedKey,
  isObject,
  keyOfKind,
  kindOfName,
  nodes,
  nonJson,
  showTriple,
  shrinkTriple,
  testMatchArray,
  testMatchArrayWithoutRenumber,
  toJsonPath,
  tokenPlaces,
  tokensOf,
  type RawPath,
  type Triple,
} from "../../testing/property/json.ts";
import { conflictsAt } from "./conflicts.ts";
import { diff, valueAt } from "./diff.ts";
import { merge, type MergeOptions, type MergeResult } from "./merge.ts";

/** The seeds every property runs over: seeds 1 to 4000 in the long run, the first 1000 of them in the gate. */
const SEEDS = seedShare(seedList(4000), 1000);

/** The merge as the store runs it when a read meets unsaved changes. */
const STORE: MergeOptions = { prefer: "theirs", removalWins: false, matchArray: testMatchArray };

/** The merge as the store runs it when its own save comes back while the person went on typing. */
const AFTER_SAVE: MergeOptions = { prefer: "mine", removalWins: false, matchArray: testMatchArray };

/** Every combination of the preferred side and the removal rule. */
const ALL_OPTIONS: readonly MergeOptions[] = [
  STORE,
  { prefer: "mine", removalWins: false, matchArray: testMatchArray },
  { prefer: "theirs", removalWins: true, matchArray: testMatchArray },
  { prefer: "mine", removalWins: true, matchArray: testMatchArray },
];

/**
 * Names merge options in a test's title.
 *
 * @param options - the options
 * @returns the text
 */
function named(options: MergeOptions): string {
  return `prefer ${options.prefer}, removal ${options.removalWins === false ? "no stronger than an edit" : "wins"}`;
}

/**
 * Runs a property over the seeds and fails with every kind of failure and its smallest case.
 *
 * @param property - the check of one triple
 */
function holds(property: Property<Triple>): void {
  // Repeated keys are a class of their own: their failures are told apart, so they hide no other.
  const labeled: Property<Triple> = (triple) => {
    const failure = attempt(property, triple);
    const repeated = hasRepeatedKey(triple.base) || hasRepeatedKey(triple.mine) || hasRepeatedKey(triple.theirs);
    return failure === null || !repeated ? failure : { label: `${failure.label} [a key repeats]`, detail: failure.detail };
  };
  const findings = check({ seeds: SEEDS, generate: genAnyTriple, property: labeled, shrink: shrinkTriple });
  assert.ok(findings.length === 0, `\n${report(findings, SEEDS.length, showTriple)}`);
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
 * Writes a merge's conflicts for a message.
 *
 * @param result - the merge's result
 * @returns the text
 */
function showConflicts(result: MergeResult<unknown>): string {
  return `merged: ${JSON.stringify(result.value)} conflicts: ${JSON.stringify(result.conflicts)}`;
}

/**
 * Lists the arrays of a document that lie below property names only, so the same path names the same place in every
 * version.
 *
 * @param document - the document
 * @returns the paths of the arrays
 */
function arraysByName(document: unknown): RawPath[] {
  const found: RawPath[] = [];
  const walk = (value: unknown, path: RawPath): void => {
    if (Array.isArray(value)) {
      found.push(path);
    } else if (isObject(value)) {
      for (const key of Object.keys(value)) {
        walk(value[key], [...path, key]);
      }
    }
  };
  walk(document, []);
  return found;
}

/**
 * Tells whether a path lies strictly inside another.
 *
 * @param path - the path
 * @param outer - the other path
 * @returns `true` when `outer` is a proper beginning of `path`
 */
function inside(path: JsonPath, outer: JsonPath): boolean {
  return outer.length < path.length && canon(path.slice(0, outer.length)) === canon(outer);
}

/**
 * The identity laws: a merge with a side that did not change is the other side, and a merge of two equal sides is
 * that side, each time without a conflict, whether or not the unchanged side is the same object as the base.
 *
 * @param triple - the case; its base and mine are used
 * @returns the failure, or `null`
 */
const identity: Property<Triple> = ({ base, mine }) => {
  for (const options of ALL_OPTIONS) {
    for (const copied of [false, true]) {
      const same = copied ? clone(base) : base;
      const onlyMine = merge(base, mine, same, options);
      if (canon(onlyMine.value) !== canon(mine) || onlyMine.conflicts.length > 0) {
        return fail("merge(base, x, base) is not x without conflicts", `${named(options)}, base ${copied ? "copied" : "shared"}: ${showConflicts(onlyMine)}`);
      }
      const onlyTheirs = merge(base, same, mine, options);
      if (canon(onlyTheirs.value) !== canon(mine) || onlyTheirs.conflicts.length > 0) {
        return fail("merge(base, base, x) is not x without conflicts", `${named(options)}, base ${copied ? "copied" : "shared"}: ${showConflicts(onlyTheirs)}`);
      }
      const both = merge(base, mine, copied ? clone(mine) : mine, options);
      if (canon(both.value) !== canon(mine) || both.conflicts.length > 0) {
        return fail("merge(base, x, x) is not x without conflicts", `${named(options)}, x ${copied ? "copied" : "shared"}: ${showConflicts(both)}`);
      }
    }
  }
  return null;
};

/**
 * No loss and no invention: the result is JSON, holds no value neither side has, and every value one side added or
 * removed is in the result, or at a reported conflict whose path finds that side's value.
 *
 * @param options - the merge options
 * @returns the property
 */
function noLoss(options: MergeOptions): Property<Triple> {
  return ({ base, mine, theirs }) => {
    const result = merge(base, mine, theirs, options);
    const shown = showConflicts(result);
    const broken = nonJson(result.value);
    if (broken !== null) {
      return fail("the merged content is not JSON", `at ${JSON.stringify(broken)}: ${shown}`);
    }
    const merged = tokensOf(result.value);
    const inBase = tokensOf(base);
    const inMine = tokensOf(mine);
    const inTheirs = tokensOf(theirs);
    for (const value of merged) {
      if (!inBase.has(value) && !inMine.has(value) && !inTheirs.has(value)) {
        return fail("the merged content has a value no side has", `${value}: ${shown}`);
      }
      if (inBase.has(value) && !inMine.has(value) && !inTheirs.has(value)) {
        return fail("the merged content has a value both sides removed", `${value}: ${shown}`);
      }
    }
    // Conflicts are read as a store reads them: at their path, or at the array on the way in which a key repeats.
    const reported = result.conflicts.filter((conflict) => conflict.kind !== "order");
    const edits = reported.map((conflict) => ({ ...conflict, ...heldPlace(conflict, base, mine, result.value) }));
    const sides = [
      { name: "mine", content: mine, tokens: inMine, other: inTheirs, otherContent: theirs },
      { name: "theirs", content: theirs, tokens: inTheirs, other: inMine, otherContent: mine },
    ];
    const otherPlaces = (side: { readonly otherContent: unknown }): Map<string, string> => tokenPlaces(side.otherContent);
    const basePlaces = tokenPlaces(base);
    const mergedPlaces = tokenPlaces(result.value);
    for (const side of sides) {
      for (const value of side.tokens) {
        if (!inBase.has(value) && !merged.has(value) && !edits.some((conflict) => tokensOf(valueAt(side.content, conflict.path)).has(value))) {
          return fail(`a value ${side.name} added is neither merged nor at a conflict that finds it`, `${value}: ${shown}`);
        }
      }
      for (const value of inBase) {
        // A value the other side moved or copied is that side's addition, not the value this side removed.
        const stayed = merged.has(value) && mergedPlaces.get(value) === basePlaces.get(value) && otherPlaces(side).get(value) === basePlaces.get(value) && countToken(side.otherContent, value) === 1;
        if (!side.tokens.has(value) && side.other.has(value) && stayed && !edits.some((conflict) => tokensOf(valueAt(result.value, conflict.path)).has(value))) {
          return fail(`a value ${side.name} removed is still there and no conflict says so`, `${value}: ${shown}`);
        }
      }
    }
    if (options.removalWins === false) {
      // Whoever is preferred loses nothing at all: their additions are in the content, with or without a conflict.
      const preferred = options.prefer === "mine" ? inMine : inTheirs;
      for (const value of preferred) {
        if (!inBase.has(value) && !merged.has(value)) {
          return fail(`a value the preferred side (${options.prefer}) added is missing from the merged content`, `${value}: ${shown}`);
        }
      }
    }
    for (const conflict of edits) {
      if (!conflict.own) {
        // Held at the array, which is a mixture of both sides by design.
        continue;
      }
      const winner: unknown = valueAt(conflict.winner === "mine" ? mine : theirs, conflict.path);
      const loser: unknown = valueAt(conflict.winner === "mine" ? theirs : mine, conflict.path);
      const now: unknown = valueAt(result.value, conflict.path);
      if (canon(now) !== canon(winner)) {
        return fail("a conflict's path does not find the winner's value in the merged content", `${JSON.stringify(conflict)} finds ${canon(now)}, the winner has ${canon(winner)}: ${shown}`);
      }
      if (canon(loser) === canon(winner)) {
        return fail("a conflict's path finds the same value on both sides", `${JSON.stringify(conflict)} finds ${canon(winner)} on both: ${shown}`);
      }
    }
    for (const conflict of result.conflicts) {
      if (conflict.kind === "order") {
        const now: unknown = valueAt(result.value, conflict.path);
        const winner: unknown = valueAt(conflict.winner === "mine" ? mine : theirs, conflict.path);
        if (!Array.isArray(now) || !sameKeyOrder(now, winner, conflict.key ?? null)) {
          return fail("an order conflict's array is not in the winner's order", `${JSON.stringify(conflict)}: ${shown}`);
        }
      }
      if (reported.some((outer) => outer !== conflict && conflict.kind !== "order" && (inside(conflict.path, outer.path) || canon(conflict.path) === canon(outer.path)))) {
        return fail("a conflict lies inside or at another conflict", `${JSON.stringify(conflict)}: ${shown}`);
      }
    }
    return null;
  };
}

/**
 * Deciding conflicts, as a store does with the merge it runs: "keep mine" puts my value at the conflict's place,
 * keeping mine everywhere leaves every change of mine in the content and drops nothing a merge that prefers mine
 * keeps, and the order of the decisions does not matter.
 *
 * @param triple - the case
 * @returns the failure, or `null`
 */
const deciding: Property<Triple> = ({ base, mine, theirs }) => {
  const result = merge(base, mine, theirs, STORE);
  const shown = showConflicts(result);
  const held = holdAll(base, mine, result.value, result.conflicts);
  for (const each of held) {
    const after = keepMine(result.value, each);
    const now: unknown = valueAt(after, each.path);
    if (each.added !== undefined) {
      // Both added an element under this key: keeping mine keeps both, mine under a key of its own.
      const before = tokensOf(result.value);
      const then = tokensOf(after);
      if (canon(now) !== canon(each.theirs) || [...before, ...tokensOf(each.mine)].some((value) => !then.has(value))) {
        return fail("keep mine on an element both sides added does not keep both elements", `${JSON.stringify(each)} gives ${JSON.stringify(after)}: ${shown}`);
      }
      continue;
    }
    if (each.order === undefined ? canon(now) !== canon(each.mine) : !sameKeyOrder(now, each.mine, each.order)) {
      return fail("keep mine does not put my value at the conflict's path", `${JSON.stringify(each)} gives ${JSON.stringify(after)}: ${shown}`);
    }
  }
  const outerFirst = [...held].sort((left, right) => left.path.length - right.path.length);
  const kept = keepAll(result.value, outerFirst);
  const keptTokens = tokensOf(kept);
  const inBase = tokensOf(base);
  const inMine = tokensOf(mine);
  for (const value of inMine) {
    if (!inBase.has(value) && !keptTokens.has(value)) {
      return fail("a value I added is missing after keep mine on every conflict", `${value}, kept: ${JSON.stringify(kept)}: ${shown}`);
    }
  }
  const basePlaces = tokenPlaces(base);
  const keptPlaces = tokenPlaces(kept);
  for (const value of inBase) {
    const theirsOwn = tokenPlaces(theirs).get(value) !== basePlaces.get(value) || countToken(theirs, value) !== 1;
    if (!inMine.has(value) && keptTokens.has(value) && keptPlaces.get(value) === basePlaces.get(value) && !theirsOwn) {
      return fail("a value I removed is still there after keep mine on every conflict", `${value}, kept: ${JSON.stringify(kept)}: ${shown}`);
    }
  }
  // A conflict held at a whole array, because a key repeats in it, is decided for the whole array on purpose.
  const wholeArray = result.conflicts.some((conflict) => !heldPlace(conflict, base, mine, result.value).own);
  // Keeping mine where both added an element keeps both, which no merge does by itself.
  const keptBoth = held.filter((each) => each.added !== undefined).length;
  const preferred = wholeArray || keptBoth > 0 ? keptTokens : tokensOf(merge(base, mine, theirs, { ...STORE, prefer: "mine" }).value);
  for (const value of preferred) {
    if (!keptTokens.has(value)) {
      return fail("keep mine on every conflict drops a value that a merge preferring mine keeps", `${value}, kept: ${JSON.stringify(kept)}: ${shown}`);
    }
  }
  for (const value of keptTokens) {
    if (!preferred.has(value)) {
      return fail("keep mine on every conflict keeps a value that a merge preferring mine drops", `${value}, kept: ${JSON.stringify(kept)}: ${shown}`);
    }
  }
  const forward = keepAll(result.value, held);
  if (keptBoth > 1) {
    // Which of two renumbered elements gets which new key depends on which is decided first, as it must.
    return null;
  }
  for (const order of [[...held].reverse(), [...held.slice(1), ...held.slice(0, 1)]]) {
    const other = keepAll(result.value, order);
    if (canonUnordered(other) !== canonUnordered(forward)) {
      return fail("the order of the decisions changes which values the content has", `${JSON.stringify(forward)} against ${JSON.stringify(other)}: ${shown}`);
    }
    if (canon(other) !== canon(forward)) {
      return fail("the order of the decisions changes the order of elements", `${JSON.stringify(forward)} against ${JSON.stringify(other)}: ${shown}`);
    }
  }
  return null;
};

/**
 * Mixed decisions: mine kept at some conflicts and theirs taken at the others, in every choice of which (up to a
 * bound) and in two orders. A value of mine at a conflict I kept is in the content; a value of theirs that is not at
 * a conflict I kept stays; and what was merged without a conflict is never touched by a decision.
 *
 * @param triple - the case
 * @returns the failure, or `null`
 */
const mixed: Property<Triple> = ({ base, mine, theirs }) => {
  const result = merge(base, mine, theirs, STORE);
  const held = holdAll(base, mine, result.value, result.conflicts);
  if (held.length === 0 || held.length > 6) {
    return null;
  }
  const shown = showConflicts(result);
  const inBase = tokensOf(base);
  const merged = tokensOf(result.value);
  for (let choice = 0; choice < 2 ** held.length; choice++) {
    const mineAt = held.filter((_each, index) => (choice & (2 ** index)) !== 0);
    const theirsAt = held.filter((_each, index) => (choice & (2 ** index)) === 0);
    const decided = keepAll(result.value, mineAt);
    const now = tokensOf(decided);
    const said = `keeping mine at ${JSON.stringify(mineAt.map((each) => each.path))} gives ${JSON.stringify(decided)}: ${shown}`;
    const broken = nonJson(decided);
    if (broken !== null) {
      return fail("the content after mixed decisions is not JSON", `at ${JSON.stringify(broken)}: ${said}`);
    }
    // A conflict inside or around a kept one is decided with it; only conflicts apart from every kept one count.
    const apart = (each: (typeof held)[number]): boolean => mineAt.every((kept) => !inside(each.path, kept.path) && !inside(kept.path, each.path) && canon(each.path) !== canon(kept.path));
    for (const each of mineAt) {
      for (const value of tokensOf(each.mine)) {
        const elsewhere = theirsAt.some((other) => !apart(other) || tokensOf(other.mine).has(value));
        if (each.order === undefined && !inBase.has(value) && !now.has(value) && !elsewhere && countToken(mine, value) === 1) {
          return fail("a value of mine at a conflict I kept is missing", `${value}: ${said}`);
        }
      }
    }
    for (const value of merged) {
      const atKept = mineAt.some((each) => tokensOf(each.theirs).has(value));
      if (!now.has(value) && !atKept) {
        return fail("a decision removes a merged value that is at no conflict I kept", `${value}: ${said}`);
      }
    }
    for (const value of now) {
      if (!merged.has(value) && !mineAt.some((each) => tokensOf(each.mine).has(value))) {
        return fail("a decision brings in a value that is at no conflict I kept", `${value}: ${said}`);
      }
    }
    for (const each of theirsAt) {
      if (apart(each) && each.order === undefined && canon(valueAt(decided, each.path)) !== canon(each.theirs)) {
        return fail("a conflict I did not keep mine at no longer holds the other value", `${JSON.stringify(each.path)}: ${said}`);
      }
    }
    const backwards = keepAll(result.value, [...mineAt].reverse());
    if (canonUnordered(backwards) !== canonUnordered(decided) && mineAt.filter((each) => each.added !== undefined).length < 2) {
      return fail("the order of mixed decisions changes which values the content has", `${JSON.stringify(backwards)} against ${said}`);
    }
  }
  return null;
};

/**
 * Order: the elements all three versions of a keyed array or a set have keep the order of the side that moved them
 * against each other; when both sides moved them into different orders, the preferred side's order is in the content
 * and an `order` conflict at the array says so; and no `order` conflict is reported otherwise. An order is a value a
 * person made, though no token shows it.
 *
 * @param triple - the case
 * @returns the failure, or `null`
 */
const orders: Property<Triple> = ({ base, mine, theirs }) => {
  for (const options of [STORE, AFTER_SAVE]) {
    const result = merge(base, mine, theirs, options);
    const shown = showConflicts(result);
    for (const path of arraysByName(result.value)) {
      const kind = kindOfName(path.at(-1) as string);
      if (kind !== "ids" && kind !== "keyed" && kind !== "shared" && kind !== "renum" && kind !== "set") {
        continue;
      }
      const key = keyOfKind(kind);
      const keysOf = (document: unknown): string[] | null => {
        const array = getRaw(document, path);
        if (!Array.isArray(array)) {
          return null;
        }
        const keys = array.map((element: unknown) => canon(key === null ? element : isObject(element) ? element[key] : undefined));
        const matched = array.every((element: unknown) => (key === null ? ["string", "number", "boolean"].includes(typeof element) : isObject(element) && (typeof element[key] === "string" || typeof element[key] === "number")));
        return matched && new Set(keys).size === keys.length ? keys : null;
      };
      const [inBase, inMine, inTheirs, inMerged] = [keysOf(base), keysOf(mine), keysOf(theirs), keysOf(result.value)];
      if (inBase === null || inMine === null || inTheirs === null || inMerged === null) {
        continue;
      }
      const everywhere = inBase.filter((each) => inMine.includes(each) && inTheirs.includes(each));
      const among = (keys: readonly string[]): string => keys.filter((each) => everywhere.includes(each)).join(" ");
      const mineMoved = among(inMine) !== among(inBase);
      const theirsMoved = among(inTheirs) !== among(inBase);
      const disputed = mineMoved && theirsMoved && among(inMine) !== among(inTheirs);
      const reported = result.conflicts.filter((conflict) => conflict.kind === "order" && canon(conflict.path) === canon(path));
      const place = `${JSON.stringify(path)} (${named(options)})`;
      // Elements that are gone from the content, by a removal that won, are not in its order.
      const left = (keys: readonly string[]): string => keys.filter((each) => everywhere.includes(each) && inMerged.includes(each)).join(" ");
      const expected = disputed ? (options.prefer === "mine" ? inMine : inTheirs) : mineMoved ? inMine : theirsMoved ? inTheirs : inBase;
      if (left(inMerged) !== left(expected)) {
        return fail("the elements all sides have are not in the order of the side that moved them", `${place}: ${left(inMerged)} against ${left(expected)}: ${shown}`);
      }
      if (disputed && reported.length !== 1) {
        return fail("two different orders of the same elements are not reported as one order conflict", `${place}: ${shown}`);
      }
      if (!disputed && reported.length > 0 && among(inMine) === among(inTheirs)) {
        return fail("an order conflict is reported though both sides have the same order", `${place}: ${shown}`);
      }
      if (reported.some((conflict) => (conflict.key ?? null) !== key || conflict.winner !== options.prefer)) {
        return fail("an order conflict names another key or winner than the array's and the preferred side", `${place}: ${shown}`);
      }
    }
  }
  return null;
};

/**
 * Other roots: the laws of a merge hold when the content itself is an array of any kind or a scalar, not an object.
 * The root of each generated document is replaced by one of its properties, the same one on every side.
 *
 * @param triple - the case
 * @returns the failure, or `null`
 */
const roots: Property<Triple> = (triple) => {
  if (!isObject(triple.base)) {
    return null;
  }
  for (const name of Object.keys(triple.base)) {
    const at = (document: unknown): unknown => (isObject(document) && Object.hasOwn(document, name) ? document[name] : null);
    const [base, mine, theirs] = [at(triple.base), at(triple.mine), at(triple.theirs)];
    // The array rule is read from the property name on the way, which a root has none of: the default rule applies.
    for (const prefer of ["mine", "theirs"] as const) {
      const options: MergeOptions = { prefer, removalWins: false };
      const result = merge(base, mine, theirs, options);
      const said = `root ${JSON.stringify(name)}, prefer ${prefer}: base ${JSON.stringify(base)} mine ${JSON.stringify(mine)} theirs ${JSON.stringify(theirs)} -> ${showConflicts(result)}`;
      if (nonJson(result.value) !== null) {
        return fail("the merged root is not JSON", said);
      }
      if (canon(merge(base, mine, clone(base), options).value) !== canon(mine) || canon(merge(base, clone(base), theirs, options).value) !== canon(theirs)) {
        return fail("a root merged with an unchanged side is not the changed side", said);
      }
      const inBase = tokensOf(base);
      const merged = tokensOf(result.value);
      for (const value of tokensOf(prefer === "mine" ? mine : theirs)) {
        if (!inBase.has(value) && !merged.has(value)) {
          return fail("a value the preferred side added to a root is missing", `${value}: ${said}`);
        }
      }
      for (const value of tokensOf(prefer === "mine" ? theirs : mine)) {
        const found = result.conflicts.some((conflict) => tokensOf(valueAt(prefer === "mine" ? theirs : mine, conflict.path)).has(value));
        if (!inBase.has(value) && !merged.has(value) && !found) {
          return fail("a value the other side added to a root is neither merged nor at a conflict", `${value}: ${said}`);
        }
      }
      for (const value of merged) {
        if (!tokensOf(mine).has(value) && !tokensOf(theirs).has(value)) {
          return fail("a merged root has a value neither side has", `${value}: ${said}`);
        }
      }
      const again = merge(base, mine, result.value, options);
      if (prefer === "theirs" && canon(again.value) !== canon(result.value)) {
        return fail("merging a root again changes it", `${JSON.stringify(again.value)}: ${said}`);
      }
      const listed = diff(mine, theirs);
      if ((listed.length === 0) !== (canon(mine) === canon(theirs)) || listed.some((place) => canon(valueAt(mine, place)) === canon(valueAt(theirs, place)))) {
        return fail("the diff of two roots lists a place that does not differ, or none though they differ", `${JSON.stringify(listed)}: ${said}`);
      }
    }
  }
  return null;
};

/**
 * Symmetry: with the sides swapped and the preference swapped with them, the same places conflict with the other
 * winner and the merged content has the same values. The order of elements may differ, since elements both sides
 * inserted at one position are placed by a fixed rule; renumbering, which treats the sides differently on purpose, is
 * left out.
 *
 * @param triple - the case
 * @returns the failure, or `null`
 */
const symmetry: Property<Triple> = ({ base, mine, theirs }) => {
  for (const removalWins of [false, true]) {
    const forward = merge(base, mine, theirs, { prefer: "mine", removalWins, matchArray: testMatchArrayWithoutRenumber });
    const swapped = merge(base, theirs, mine, { prefer: "theirs", removalWins, matchArray: testMatchArrayWithoutRenumber });
    const places = (result: MergeResult<unknown>, flip: boolean): string =>
      result.conflicts
        .map((conflict) => `${canon(conflict.path)} ${conflict.kind} ${(conflict.winner === "mine") !== flip ? "mine" : "theirs"}`)
        .sort()
        .join("; ");
    if (places(forward, false) !== places(swapped, true)) {
      return fail("swapping the sides changes which places conflict or who wins", `removalWins ${String(removalWins)}: ${places(forward, false)} against ${places(swapped, true)}`);
    }
    if (canonUnordered(forward.value) !== canonUnordered(swapped.value)) {
      return fail("swapping the sides changes the merged values", `removalWins ${String(removalWins)}: ${JSON.stringify(forward.value)} against ${JSON.stringify(swapped.value)}`);
    }
  }
  return null;
};

/**
 * Tells whether an array must merge as one value under the default rule: it has an element that is no object with a
 * key and no primitive, or a primitive twice.
 *
 * @param array - the array
 * @returns `true` when the default rule cannot match its elements
 */
function unmatchable(array: readonly unknown[]): boolean {
  const seen = new Set<unknown>();
  for (const element of array) {
    if (isObject(element)) {
      continue;
    }
    if (element === null || typeof element === "object" || seen.has(element)) {
      return true;
    }
    seen.add(element);
  }
  return false;
}

/**
 * Array matching: an element of a keyed array only ever holds values of the element with its key; an array that is
 * one value is one side's array, never a mixture; and a position-matched array holds at each position only values of
 * that position.
 *
 * @param options - the merge options
 * @returns the property
 */
function arrays(options: MergeOptions): Property<Triple> {
  return ({ base, mine, theirs }) => {
    const result = merge(base, mine, theirs, { ...options, matchArray: testMatchArrayWithoutRenumber });
    const shown = showConflicts(result);
    for (const path of arraysByName(result.value)) {
      const merged = getRaw(result.value, path) as readonly unknown[];
      const versions = [getRaw(base, path), getRaw(mine, path), getRaw(theirs, path)];
      const kind = kindOfName(path.at(-1) as string);
      const key = kind === "whole" ? null : keyOfKind(kind);
      const sideArrays = versions.filter((version): version is readonly unknown[] => Array.isArray(version));
      const mineArray = versions[1];
      const theirsArray = versions[2];
      if (!Array.isArray(mineArray) || !Array.isArray(theirsArray)) {
        continue;
      }
      const keyed = key !== null && sideArrays.every((array) => array.every((element) => isObject(element) && (typeof element[key] === "string" || typeof element[key] === "number")));
      if (keyed) {
        for (const element of merged) {
          const own: unknown = isObject(element) ? element[key] : undefined;
          const allowed = new Set<string>();
          for (const array of sideArrays) {
            for (const candidate of array) {
              if (isObject(candidate) && candidate[key] === own) {
                tokensOf(candidate).forEach((value) => allowed.add(value));
              }
            }
          }
          for (const value of tokensOf(element)) {
            if (!allowed.has(value)) {
              return fail("an element of a keyed array holds a value of an element with another key", `${value} in ${JSON.stringify(element)} at ${JSON.stringify(path)}: ${shown}`);
            }
          }
        }
        continue;
      }
      const sameLength = sideArrays.length === 3 && sideArrays.every((array) => array.length === merged.length);
      if (kind === "index" && sameLength) {
        for (let index = 0; index < merged.length; index++) {
          const allowed = new Set<string>();
          sideArrays.forEach((array) => tokensOf(array[index]).forEach((value) => allowed.add(value)));
          for (const value of tokensOf(merged[index])) {
            if (!allowed.has(value)) {
              return fail("a position of a position-matched array holds a value of another position", `${value} at ${JSON.stringify([...path, index])}: ${shown}`);
            }
          }
        }
        continue;
      }
      const oneValue = kind === "whole" || kind === "index" || key !== null || sideArrays.some((array) => unmatchable(array));
      if (oneValue && canon(merged) !== canon(mineArray) && canon(merged) !== canon(theirsArray)) {
        return fail("an array that is one value is neither side's array", `${JSON.stringify(merged)} at ${JSON.stringify(path)}: ${shown}`);
      }
    }
    return null;
  };
}

/**
 * Merging again: my content merged a second time into the merged content changes nothing and meets the same
 * conflicts, as restoring a backup onto content that already took the other side's changes must.
 *
 * @param triple - the case
 * @returns the failure, or `null`
 */
const again: Property<Triple> = ({ base, mine, theirs }) => {
  const first = merge(base, mine, theirs, STORE);
  const second = merge(base, mine, first.value, STORE);
  if (canon(second.value) !== canon(first.value)) {
    return fail("merging my content again into the merged content changes it", `${JSON.stringify(first.value)} becomes ${JSON.stringify(second.value)}`);
  }
  const places = (result: MergeResult<unknown>): string => result.conflicts.map((conflict) => `${canon(conflict.path)} ${conflict.kind}`).sort().join("; ");
  if (places(first) !== places(second)) {
    return fail("merging my content again into the merged content meets other conflicts", `${places(first)} against ${places(second)}; merged ${JSON.stringify(first.value)}`);
  }
  return null;
};

/**
 * The merge a store runs when its own save comes back while the person went on typing: what was sent is the base,
 * the content with the newer edits is mine, the server's canonical form of what was sent is theirs, mine is
 * preferred, a removal is no stronger than an edit and the conflicts are not looked at. Every value typed since the
 * save was sent must be in the result, since nothing else keeps it.
 *
 * @param triple - the case
 * @returns the failure, or `null`
 */
const afterSave: Property<Triple> = ({ base, mine, theirs }) => {
  const result = merge(base, mine, theirs, AFTER_SAVE);
  const merged = tokensOf(result.value);
  const inBase = tokensOf(base);
  for (const value of tokensOf(mine)) {
    if (!inBase.has(value) && !merged.has(value)) {
      return fail("a value typed while a save was in flight is dropped when the canonical form comes back", `${value}: ${showConflicts(result)}`);
    }
  }
  return null;
};

/**
 * Finding the conflicts of a place: `conflictsAt` returns exactly the conflicts at the place, inside it or around
 * it, for every place of the merged content, in their order.
 *
 * @param triple - the case
 * @returns the failure, or `null`
 */
const finding: Property<Triple> = ({ base, mine, theirs }) => {
  const result = merge(base, mine, theirs, STORE);
  const conflicts = result.conflicts.map((conflict, index) => ({ id: String(index), path: conflict.path }) as unknown as DocumentConflict);
  const places: JsonPath[] = [[], ...nodes(result.value).map((raw) => toJsonPath(result.value, raw)), ...result.conflicts.map((conflict) => conflict.path)];
  for (const place of places) {
    const expected = conflicts.filter((conflict) => inside(conflict.path, place) || inside(place, conflict.path) || canon(conflict.path) === canon(place));
    const found = conflictsAt(conflicts, place);
    if (found.length !== expected.length || found.some((conflict, index) => conflict !== expected[index])) {
      return fail("conflictsAt does not return the conflicts at, inside and around a place", `${JSON.stringify(place)}: ${JSON.stringify(found.map((conflict) => conflict.path))} against ${JSON.stringify(expected.map((conflict) => conflict.path))}`);
    }
  }
  return null;
};

describe("merge, over random documents and edits", () => {
  test("a merge with an unchanged side, or of two equal sides, is the changed side without conflicts", () => {
    holds(identity);
  });

  for (const options of ALL_OPTIONS) {
    test(`loses and invents no value, and reports conflicts at paths that find their values (${named(options)})`, () => {
      holds(noLoss(options));
    });
  }

  test("deciding conflicts puts my values where the conflicts are, whatever the order of the decisions", () => {
    holds(deciding);
  });

  test("mixed decisions keep mine exactly where I kept it and the other value everywhere else", () => {
    holds(mixed);
  });

  test("elements all sides have keep the order of who moved them, and two different orders are an order conflict", () => {
    holds(orders);
  });

  test("a content whose root is an array or a scalar merges by the same laws", () => {
    holds(roots);
  });

  test("swapping the sides swaps the winners and keeps the merged values", () => {
    holds(symmetry);
  });

  for (const options of [STORE, ALL_OPTIONS[3] as MergeOptions]) {
    test(`matches array elements by key or position and never mixes an array that is one value (${named(options)})`, () => {
      holds(arrays(options));
    });
  }

  test("merging my content again into the merged content changes nothing and meets the same conflicts", () => {
    holds(again);
  });

  test("conflictsAt finds the conflicts at, inside and around every place", () => {
    holds(finding);
  });

  test("the merge after a save keeps every value typed since, without anyone reading its conflicts", () => {
    holds(afterSave);
  });
});

describe("merge, found by the properties", () => {
  test("a conflict in the second element with a repeated key is found at that element (seed 3588)", () => {
    const base = { ids: [{ id: 1, v: "a" }, { id: 1, v: "b" }] };
    const mine = { ids: [{ id: 1, v: "a" }, { id: 1, v: "m" }] };
    const theirs = { ids: [{ id: 1, v: "a" }, { id: 1, v: "t" }] };
    const result = merge(base, mine, theirs, STORE);
    // The content took "t"; "m" must wait in a held conflict, or it is gone without a decision.
    assert.deepEqual(result.value, theirs);
    const held = holdAll(base, mine, result.value, result.conflicts);
    assert.ok(held.some((each) => textOf(each.mine).includes("m")), `no held conflict has "m": ${JSON.stringify(held)}`);
    assert.deepEqual(keepAll(result.value, held), mine);
  });

  test("a conflict in the second element with a repeated key has a path that finds the values that conflict (seed 3588)", () => {
    const base = { ids: [{ id: 1, v: "a" }, { id: 1, v: "b" }] };
    const mine = { ids: [{ id: 1, v: "a" }, { id: 1, v: "m" }] };
    const theirs = { ids: [{ id: 1, v: "a" }, { id: 1, v: "t" }] };
    const result = merge(base, mine, theirs, STORE);
    // Whoever reads the merge's paths with valueAt must find the values that conflict. A key that repeats names no
    // single element, so the place is the array: no path may lead to the first element when the second one changed.
    assert.deepEqual(result.conflicts, [{ path: ["ids"], kind: "edit", winner: "theirs" }]);
    assert.deepEqual(result.conflicts.map((conflict) => [valueAt(mine, conflict.path), valueAt(theirs, conflict.path)]), [[mine.ids, theirs.ids]]);
    assert.deepEqual(valueAt(result.value, ["ids"]), theirs.ids);
  });

  test("an array in which a key repeats on one side only is one value, and elements of the other sides are not mixed into it", () => {
    const base = { ids: [{ id: 1, v: "a" }, { id: 2, v: "b" }] };
    const mine = { ids: [{ id: 1, v: "a" }, { id: 1, v: "a" }, { id: 2, v: "b" }] };
    const theirs = { ids: [{ id: 1, v: "t" }, { id: 2, v: "b" }] };
    for (const options of ALL_OPTIONS) {
      const result = merge(base, mine, theirs, options);
      assert.deepEqual(result.conflicts, [{ path: ["ids"], kind: "edit", winner: options.prefer }]);
      assert.deepEqual(result.value, options.prefer === "mine" ? mine : theirs);
    }
    // Only one side changed the array: it is taken whole, without a conflict.
    assert.deepEqual(merge(base, mine, base, STORE), { value: mine, conflicts: [] });
    assert.deepEqual(merge(base, base, mine, STORE), { value: mine, conflicts: [] });
  });

  test("keep mine at a repeated key writes over the element the conflict is about, not over another one (seed 2673)", () => {
    const mine = { keyed: [{ k: 6 }, { k: 7 }, { k: 6, w: "m10" }] };
    const theirs = { keyed: [{ k: 7 }, { k: 6, v: "t12" }] };
    const result = merge<unknown>({}, mine, theirs, STORE);
    const kept = keepAll(result.value, holdAll({}, mine, result.value, result.conflicts));
    assert.ok(tokensOf(kept).has("m10"), `keep mine removed my own added value: ${JSON.stringify(kept)}`);
  });

  test("merging again with a repeated key changes nothing (seed 78)", () => {
    const base = { keyed: [{ k: 4 }] };
    const mine = { keyed: [] };
    const theirs = { keyed: [{ k: 4 }, { k: 4 }] };
    const first = merge(base, mine, theirs, STORE);
    assert.deepEqual(merge(base, mine, first.value, STORE).value, first.value);
  });

  test("a conflict about the order of a set does not put the other side's additions and removals at stake (seeds 227, 701)", () => {
    const base = { set: ["a", "b", "c"] };
    const mine = { set: ["b", "a", "c"] };
    const added = { set: ["a", "c", "b", "t"] };
    const first = merge(base, mine, added, STORE);
    assert.deepEqual(first.value, added);
    // Only the order is disputed; keeping my order must not take away the value the other side added.
    const keptAdded = keepAll(first.value, holdAll(base, mine, first.value, first.conflicts));
    assert.ok(tokensOfSet(keptAdded).includes("t"), `keep mine dropped the other side's "t": ${JSON.stringify(keptAdded)}`);
    const removed = { set: ["c", "b"] };
    const second = merge(base, mine, removed, STORE);
    const keptRemoved = keepAll(second.value, holdAll(base, mine, second.value, second.conflicts));
    assert.ok(!tokensOfSet(keptRemoved).includes("a"), `keep mine brought back "a", which the other side removed: ${JSON.stringify(keptRemoved)}`);
  });

  test("a set whose values merged one by one is not reported as the winner's array (seed 227)", () => {
    const base = { set: ["b1", "b2", "b3"] };
    const mine = { set: ["m6", "b1", "b3", "b2"] };
    const theirs = { set: ["b2", "b1"] };
    const result = merge(base, mine, theirs, STORE);
    // Mine added "m6" and moved "b3", which theirs removed; theirs swapped the two that are left. Nothing is
    // disputed, and no conflict may say the place took theirs as one value while it holds values of both.
    assert.deepEqual(result, { value: { set: ["m6", "b2", "b1"] }, conflicts: [] });
  });

  test("a set conflict says what the merged content holds: the winner's order, not the winner's array", () => {
    const base = { set: ["b1", "b2", "b3"] };
    const mine = { set: ["m6", "b3", "b1", "b2"] };
    const theirs = { set: ["b2", "b1", "b3", "t7"] };
    const result = merge(base, mine, theirs, STORE);
    // Both moved values all three have. Only that order is disputed, and the conflict claims no more.
    assert.deepEqual(result.conflicts, [{ path: ["set"], kind: "order", winner: "theirs" }]);
    assert.deepEqual(valueAt(result.value, ["set"]), ["m6", "b2", "b1", "b3", "t7"]);
    const kept = keepAll(result.value, holdAll(base, mine, result.value, result.conflicts));
    assert.deepEqual(kept, { set: ["m6", "b3", "b1", "b2", "t7"] });
    // With mine preferred the content is in my order from the start, with the other side's value in it.
    const preferred = merge(base, mine, theirs, { ...STORE, prefer: "mine" });
    assert.deepEqual(preferred.conflicts, [{ path: ["set"], kind: "order", winner: "mine" }]);
    assert.deepEqual(tokensOfSet(preferred.value).toSorted(), ["b1", "b2", "b3", "m6", "t7"]);
  });

  test("a set both sides reordered alike, or only one side reordered, has no conflict", () => {
    const base = { set: ["a", "b", "c"] };
    assert.deepEqual(merge(base, { set: ["c", "b", "a"] }, { set: ["c", "b", "a", "t"] }, STORE), { value: { set: ["c", "b", "a", "t"] }, conflicts: [] });
    // The other side's new value stays after everything it followed there, wherever my order put those values.
    assert.deepEqual(merge(base, { set: ["c", "b", "a"] }, { set: ["a", "b", "c", "t"] }, STORE), { value: { set: ["c", "b", "a", "t"] }, conflicts: [] });
  });

  test("moving an element the other side removed is no reordering of the rest (seed 738)", () => {
    const base = { renum: [{ k: 4, v: "b9" }, { k: 5 }, { k: 1 }] };
    const mine = { renum: [{ k: 1 }, { k: 5 }] };
    const theirs = { renum: [{ k: 5 }, { k: 1 }, { k: 4, v: "b9" }] };
    const first = merge(base, mine, theirs, STORE);
    // Theirs only moved the element I removed; of the two that are left, I alone changed the order.
    assert.deepEqual(first, { value: mine, conflicts: [] });
    assert.deepEqual(merge(base, mine, first.value, STORE), { value: mine, conflicts: [] });
  });

  test("an element both sides added alike to an array that can renumber is one element, without a conflict", () => {
    const mine: unknown = { renum: [{ k: "a", w: "m" }] };
    const theirs: unknown = { renum: [{ w: "m", k: "a" }] };
    // The same thing reached the merge twice, as a stored save whose answer was lost does: it must not stand twice.
    assert.deepEqual(merge<unknown>({}, mine, theirs, STORE), { value: theirs, conflicts: [] });
  });

  test("keep mine on an element both sides added to an array that can renumber keeps both, mine under a new key", () => {
    const mine: unknown = { renum: [{ k: 1, w: "m" }, { k: 2, w: "n" }] };
    const theirs: unknown = { renum: [{ k: 1, w: "t" }, { k: 2, w: "u" }, { k: 3 }] };
    const result = merge<unknown>({}, mine, theirs, STORE);
    assert.deepEqual(result.value, theirs);
    const held = holdAll({}, mine, result.value, result.conflicts);
    assert.deepEqual(held.map((each) => [each.added, each.mine]), [[true, { k: 1, w: "m" }], [true, { k: 2, w: "n" }]]);
    // Each of mine comes right after the element it met, and the other side's elements are untouched.
    assert.deepEqual(keepAll(result.value, held), { renum: [{ k: 1, w: "t" }, { w: "m", k: 100 }, { k: 2, w: "u" }, { w: "n", k: 101 }, { k: 3 }] });
    assert.deepEqual(keepMine(result.value, held[1] as (typeof held)[number]), { renum: [{ k: 1, w: "t" }, { k: 2, w: "u" }, { w: "n", k: 100 }, { k: 3 }] });
    // With mine preferred the content has my elements and the conflict says who won; nothing is renumbered either.
    const preferred = merge<unknown>({}, mine, theirs, { ...STORE, prefer: "mine" });
    assert.deepEqual(preferred.value, { renum: [{ k: 1, w: "m" }, { k: 2, w: "n" }, { k: 3 }] });
    assert.deepEqual(preferred.conflicts.map((conflict) => [conflict.kind, conflict.winner]), [["added", "mine"], ["added", "mine"]]);
  });

  test("keeping two elements the other side removed gives my order, whichever is decided first (seed 560)", () => {
    const base = { ids: [{ id: 5 }, { id: 2, w: "b" }] };
    const mine = { ids: [{ id: 2, w: "m" }, { id: 5, w: "n" }] };
    const theirs = { ids: [] };
    const result = merge(base, mine, theirs, STORE);
    const held = holdAll(base, mine, result.value, result.conflicts);
    assert.equal(held.length, 2);
    assert.deepEqual(keepAll(result.value, held), mine);
    assert.deepEqual(keepAll(result.value, [...held].reverse()), mine);
  });

  test("merging again does not renumber my element a second time (seed 413)", () => {
    const mine: unknown = { renum: [{ k: "a", w: "m" }] };
    const theirs: unknown = { renum: [{ k: "a" }] };
    const first = merge<unknown>({}, mine, theirs, STORE);
    // The merge keeps nothing twice by itself: the other element stays, mine waits at a conflict that says both
    // were added, and merging again meets the same conflict and adds nothing.
    assert.deepEqual(first, { value: theirs, conflicts: [{ path: ["renum", { id: "a", key: "k" }], kind: "added", winner: "theirs" }] });
    assert.deepEqual(merge<unknown>({}, mine, first.value, STORE), first);
    // Whoever decides can keep both.
    assert.deepEqual(keepAll(first.value, holdAll({}, mine, first.value, first.conflicts)), { renum: [{ k: "a" }, { w: "m", k: 100 }] });
  });

  test("the merge after a save keeps what was typed inside a container the canonical form dropped", () => {
    const sent = { o: { a: 1 } };
    const typedSince = { o: { a: 1, b: "typed" } };
    const canonical = {};
    const result = merge(sent, typedSince, canonical, AFTER_SAVE);
    assert.ok(canon(result.value).includes("typed"), `"typed" is gone: ${JSON.stringify(result.value)}, conflicts ${JSON.stringify(result.conflicts)}`);
    // With the default removal rule the removal wins, and only a conflict that nobody reads there says so.
    assert.deepEqual(merge(sent, typedSince, canonical, { prefer: "mine" }).conflicts, [{ path: ["o"], kind: "removed", winner: "theirs" }]);
  });
});

/**
 * Reads the `set` array of a document.
 *
 * @param document - the document
 * @returns the array's elements
 */
function tokensOfSet(document: unknown): readonly unknown[] {
  return (document as { readonly set: readonly unknown[] }).set;
}

/**
 * Writes a value as text, to look for a value in it.
 *
 * @param value - the value
 * @returns its JSON text, or the empty text for `undefined`
 */
function textOf(value: unknown): string {
  return JSON.stringify(value) ?? "";
}
