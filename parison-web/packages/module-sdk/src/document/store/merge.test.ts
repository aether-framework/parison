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
 * Tests of the comparison and the three-way merge: canonical equality, the places a diff lists, structure sharing,
 * the merge rules, and property tests over random documents and concurrent edits.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { ArrayMatch, JsonPath } from "../../contracts/document.ts";
import { arrayKind, deepEqual, diff, shareStructure, valueAt } from "./diff.ts";
import { merge } from "./merge.ts";

describe("deepEqual", () => {
  test("treats a property set to undefined as absent", () => {
    assert.equal(deepEqual({ a: 1, note: undefined }, { a: 1 }), true);
    assert.equal(deepEqual({ a: 1 }, { a: 1, note: undefined }), true);
  });

  test("ignores property order and respects array order", () => {
    assert.equal(deepEqual({ a: 1, b: [1, 2] }, { b: [1, 2], a: 1 }), true);
    assert.equal(deepEqual([1, 2], [2, 1]), false);
  });

  test("tells arrays, objects, null and primitives apart", () => {
    assert.equal(deepEqual([], {}), false);
    assert.equal(deepEqual(null, {}), false);
    assert.equal(deepEqual("1", 1), false);
    assert.equal(deepEqual(Number.NaN, Number.NaN), true);
  });
});

describe("arrayKind", () => {
  test("classifies arrays", () => {
    assert.equal(arrayKind([]), "empty");
    assert.equal(arrayKind([{ id: "a" }, { id: "b" }]), "id");
    // An id that repeats names no single element: such an array is one value.
    assert.equal(arrayKind([{ id: "a" }, { id: "a" }]), "plain");
    assert.equal(arrayKind([{ id: 1 }, { id: "1" }]), "id");
    assert.equal(arrayKind([{ id: "a" }, { name: "b" }]), "plain");
    assert.equal(arrayKind(["de", "en"]), "set");
    assert.equal(arrayKind(["de", "de"]), "plain");
    assert.equal(arrayKind([[1], [2]]), "plain");
  });
});

describe("diff", () => {
  test("lists changed, added and removed places", () => {
    assert.deepEqual(diff({ a: 1, b: 2, c: 3 }, { a: 1, b: 5, d: 4 }), [["b"], ["c"], ["d"]]);
  });

  test("names elements of id arrays by id and reports a move as the array", () => {
    const before = { entries: [{ id: "x", key: "a" }, { id: "y", key: "b" }] };
    const edited = { entries: [{ id: "x", key: "a" }, { id: "y", key: "c" }] };
    assert.deepEqual(diff(before, edited), [["entries", { id: "y" }, "key"]]);
    const moved = { entries: [before.entries[1], before.entries[0]] };
    assert.deepEqual(diff(before, moved), [["entries"]]);
    const inserted = { entries: [...before.entries, { id: "z", key: "d" }] };
    assert.deepEqual(diff(before, inserted), [["entries", { id: "z" }]]);
  });

  test("is empty for equal contents", () => {
    assert.deepEqual(diff({ a: [1, 2] }, { a: [1, 2] }), []);
  });
});

describe("shareStructure", () => {
  test("keeps the earlier objects where the later content equals them", () => {
    const previous = { entries: [{ id: "a", key: "x" }, { id: "b", key: "y" }], title: "t" };
    const next = { entries: [{ id: "a", key: "x" }, { id: "b", key: "z" }], title: "t" };
    const shared = shareStructure(previous, next);
    assert.deepEqual(shared, next);
    assert.equal(shared.entries[0], previous.entries[0]);
    assert.notEqual(shared.entries[1], previous.entries[1]);
  });

  test("returns the earlier content itself when both are equal", () => {
    const previous = { a: [1, 2], b: { c: "d" } };
    assert.equal(shareStructure(previous, structuredClone(previous)), previous);
  });
});

describe("valueAt", () => {
  test("follows id segments", () => {
    const content = { entries: [{ id: "a", texts: { de: "Hallo" } }] };
    assert.equal(valueAt(content, ["entries", { id: "a" }, "texts", "de"]), "Hallo");
    assert.equal(valueAt(content, ["entries", { id: "b" }, "texts", "de"]), undefined);
  });
});

describe("merge", () => {
  test("takes each side's changes to different properties", () => {
    const result = merge({ a: 1, b: 1 }, { a: 2, b: 1 }, { a: 1, b: 3 }, { prefer: "mine" });
    assert.deepEqual(result.value, { a: 2, b: 3 });
    assert.deepEqual(result.conflicts, []);
  });

  test("lets the preferred side win a property both changed, and reports it", () => {
    const mine = merge({ a: 1 }, { a: 2 }, { a: 3 }, { prefer: "mine" });
    assert.deepEqual(mine.value, { a: 2 });
    assert.deepEqual(mine.conflicts, [{ path: ["a"], kind: "edit", winner: "mine" }]);
    const theirs = merge({ a: 1 }, { a: 2 }, { a: 3 }, { prefer: "theirs" });
    assert.deepEqual(theirs.value, { a: 3 });
    assert.deepEqual(theirs.conflicts, [{ path: ["a"], kind: "edit", winner: "theirs" }]);
  });

  test("takes the same change from both sides without a conflict", () => {
    const result = merge({ a: 1 }, { a: 2 }, { a: 2 }, { prefer: "theirs" });
    assert.deepEqual(result.value, { a: 2 });
    assert.deepEqual(result.conflicts, []);
  });

  test("lets the removal of an element beat an edit inside it, whoever is preferred", () => {
    const base = { entries: [{ id: "a", key: "x" }, { id: "b", key: "y" }] };
    const mine = { entries: [{ id: "a", key: "changed" }, { id: "b", key: "y" }] };
    const theirs = { entries: [{ id: "b", key: "y" }] };
    const result = merge(base, mine, theirs, { prefer: "mine" });
    assert.deepEqual(result.value, { entries: [{ id: "b", key: "y" }] });
    assert.deepEqual(result.conflicts, [{ path: ["entries", { id: "a" }], kind: "removed", winner: "theirs" }]);
  });

  test("keeps an edit over a removal when removals do not win", () => {
    const base = { entries: [{ id: "a", key: "x" }] };
    const result = merge(base, { entries: [] }, { entries: [{ id: "a", key: "y" }] }, { prefer: "theirs", removalWins: false });
    assert.deepEqual(result.value, { entries: [{ id: "a", key: "y" }] });
    assert.deepEqual(result.conflicts, [{ path: ["entries", { id: "a" }], kind: "edit", winner: "theirs" }]);
  });

  test("treats a removed primitive property as an edit", () => {
    const result = merge({ note: "a" }, {}, { note: "b" }, { prefer: "mine" });
    assert.deepEqual(result.value, {});
    assert.deepEqual(result.conflicts, [{ path: ["note"], kind: "edit", winner: "mine" }]);
  });

  test("places insertions after their predecessor on their side", () => {
    const base = { entries: [{ id: "a" }, { id: "c" }] };
    const mine = { entries: [{ id: "a" }, { id: "b" }, { id: "c" }] };
    const theirs = { entries: [{ id: "a" }, { id: "c" }, { id: "d" }] };
    const result = merge(base, mine, theirs, { prefer: "mine" });
    assert.deepEqual(result.value, { entries: [{ id: "a" }, { id: "b" }, { id: "c" }, { id: "d" }] });
    assert.deepEqual(result.conflicts, []);
  });

  test("keeps the order of the side that moved elements", () => {
    const base = { entries: [{ id: "a" }, { id: "b" }, { id: "c" }] };
    const mine = { entries: [{ id: "c" }, { id: "a" }, { id: "b" }] };
    const theirs = { entries: [{ id: "a" }, { id: "b", key: "x" }, { id: "c" }] };
    const result = merge(base, mine, theirs, { prefer: "theirs" });
    assert.deepEqual(result.value, { entries: [{ id: "c" }, { id: "a" }, { id: "b", key: "x" }] });
  });

  test("merges arrays of unique primitives as ordered sets", () => {
    const result = merge({ locales: ["en", "de"] }, { locales: ["en", "de", "ja"] }, { locales: ["en"] }, { prefer: "mine" });
    assert.deepEqual(result.value, { locales: ["en", "ja"] });
  });

  test("treats other arrays as one value", () => {
    const result = merge({ m: [[1]] }, { m: [[2]] }, { m: [[3]] }, { prefer: "theirs" });
    assert.deepEqual(result.value, { m: [[3]] });
    assert.deepEqual(result.conflicts, [{ path: ["m"], kind: "edit", winner: "theirs" }]);
  });

  test("compares in canonical form", () => {
    const result = merge({ a: 1, note: undefined }, { a: 1 }, { a: 2, note: undefined }, { prefer: "mine" });
    assert.ok(deepEqual(result.value, { a: 2 }));
    assert.deepEqual(result.conflicts, []);
  });

  test("keeps the identity of mine where a structure-shared theirs did not change", () => {
    const base = { entries: [{ id: "a", key: "x" }, { id: "b", key: "y" }], title: "t" };
    const mine = { ...base, title: "u" };
    const fresh = structuredClone(base);
    const theirs = shareStructure(base, { ...fresh, entries: [fresh.entries[0], { id: "b", key: "z" }] });
    const result = merge(base, mine, theirs, { prefer: "theirs" });
    assert.deepEqual(result.value, { entries: [{ id: "a", key: "x" }, { id: "b", key: "z" }], title: "u" });
    assert.equal(result.value.entries[0], base.entries[0]);
  });

  test("never modifies its inputs", () => {
    const base = { entries: [{ id: "a", key: "x" }] };
    const mine = { entries: [{ id: "a", key: "y" }, { id: "b", key: "z" }] };
    const theirs = { entries: [] };
    const copies = structuredClone([base, mine, theirs]);
    merge(base, mine, theirs, { prefer: "mine" });
    assert.deepEqual([base, mine, theirs], copies);
  });
});

/**
 * A seeded pseudo-random generator (mulberry32), so a failing property case can be replayed by its seed.
 *
 * @param seed - the seed
 * @returns a function that returns numbers in [0, 1)
 */
function random(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let t = state;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4_294_967_296;
  };
}

/** An entry of the random test documents. */
interface Entry {
  readonly id: string;
  readonly key: string;
  readonly texts: Readonly<Record<string, string>>;
  readonly note?: string;
}

/** The random test document: a small translation table. */
interface Table {
  readonly title: string;
  readonly locales: readonly string[];
  readonly entries: readonly Entry[];
}

/** The locales random documents draw from. */
const LOCALES = ["en", "de", "ja", "fr", "constructor", "__proto__", "toString"];

/**
 * Picks an element.
 *
 * @param next - the generator
 * @param values - the candidates
 * @returns one of them
 */
function pick<V>(next: () => number, values: readonly V[]): V {
  return values[Math.floor(next() * values.length)] as V;
}

/**
 * Creates a random table.
 *
 * @param next - the generator
 * @returns the table
 */
function randomTable(next: () => number): Table {
  const count = Math.floor(next() * 6);
  const entries: Entry[] = [];
  for (let index = 0; index < count; index++) {
    entries.push({ id: `e${index}`, key: `key.${index}`, texts: { en: `text ${index}` } });
  }
  return { title: "Table", locales: ["en"], entries };
}

/** Counts inserted ids so that every side's insertions are unique. */
let inserted = 0;

/**
 * Applies one random edit, with structural sharing as a view would.
 *
 * @param next - the generator
 * @param table - the table
 * @returns the edited table
 */
function randomEdit(next: () => number, table: Table): Table {
  const choice = Math.floor(next() * 8);
  const entry = table.entries.length > 0 ? pick(next, table.entries) : null;
  const replace = (changed: Entry): Table => ({
    ...table,
    entries: table.entries.map((candidate) => (candidate.id === changed.id ? changed : candidate)),
  });
  switch (choice) {
    case 0:
      return { ...table, title: `Title ${Math.floor(next() * 100)}` };
    case 1:
      return entry === null ? table : replace({ ...entry, key: `key.${Math.floor(next() * 1000)}` });
    case 2:
      return entry === null ? table : replace({ ...entry, texts: { ...entry.texts, [pick(next, LOCALES)]: `t${Math.floor(next() * 100)}` } });
    case 3:
      return entry === null ? table : { ...table, entries: table.entries.filter((candidate) => candidate.id !== entry.id) };
    case 4: {
      const position = Math.floor(next() * (table.entries.length + 1));
      const entries = [...table.entries];
      entries.splice(position, 0, { id: `n${inserted++}`, key: `new.${inserted}`, texts: {} });
      return { ...table, entries };
    }
    case 5: {
      const locale = pick(next, LOCALES);
      return table.locales.includes(locale) ? table : { ...table, locales: [...table.locales, locale] };
    }
    case 6: {
      // Moves an entry to another position.
      if (entry === null || table.entries.length < 2) {
        return table;
      }
      const entries = table.entries.filter((candidate) => candidate.id !== entry.id);
      entries.splice(Math.floor(next() * (entries.length + 1)), 0, entry);
      return { ...table, entries };
    }
    default:
      return entry === null ? table : replace(entry.note === undefined ? { ...entry, note: "n" } : { id: entry.id, key: entry.key, texts: entry.texts });
  }
}

/**
 * Applies several random edits.
 *
 * @param next - the generator
 * @param table - the table
 * @returns the edited table
 */
function randomEdits(next: () => number, table: Table): Table {
  let current = table;
  const count = 1 + Math.floor(next() * 4);
  for (let index = 0; index < count; index++) {
    current = randomEdit(next, current);
  }
  return current;
}

/**
 * Tells whether a table has the shape every edit keeps: unique entry ids, unique locales, string keys and texts.
 *
 * @param table - the table
 * @returns `true` when the table is valid
 */
function isValidTable(table: Table): boolean {
  const ids = new Set(table.entries.map((entry) => entry.id));
  return (
    typeof table.title === "string" &&
    ids.size === table.entries.length &&
    new Set(table.locales).size === table.locales.length &&
    table.entries.every((entry) => typeof entry.key === "string" && Object.values(entry.texts).every((text) => typeof text === "string"))
  );
}

describe("keys named like Object.prototype members", () => {
  test("survive a merge when only theirs added them", () => {
    const base = { items: { sword: "Sword" }, x: 1 };
    const mine = { items: { sword: "Sword" }, x: 2 };
    const theirs = { items: { sword: "Sword", constructor: "Constructor bot", toString: "t" }, x: 1 };
    const result = merge(base, mine, theirs, { prefer: "mine" });
    assert.deepEqual(result.value, { items: { sword: "Sword", constructor: "Constructor bot", toString: "t" }, x: 2 });
  });

  test("survive a merge when both sides changed the object", () => {
    const base = { items: { sword: "Sword" } };
    const mine = { items: { sword: "Blade" } };
    const theirs = { items: { sword: "Sword", constructor: "C" } };
    assert.deepEqual(merge(base, mine, theirs, { prefer: "theirs" }).value, { items: { sword: "Blade", constructor: "C" } });
  });

  test("keep __proto__ an own property through merge and shareStructure", () => {
    const base = JSON.parse('{"strings":{"a":"1"}}') as { strings: Record<string, unknown> };
    const mine = JSON.parse('{"strings":{"a":"2"}}') as { strings: Record<string, unknown> };
    const theirs = JSON.parse('{"strings":{"a":"1","__proto__":{"en":"x"}}}') as { strings: Record<string, unknown> };
    const merged = merge(base, mine, theirs, { prefer: "mine" }).value;
    assert.equal(Object.hasOwn(merged.strings, "__proto__"), true);
    assert.equal(Object.getPrototypeOf(merged.strings), Object.prototype);
    assert.deepEqual(JSON.parse(JSON.stringify(merged)), JSON.parse('{"strings":{"a":"2","__proto__":{"en":"x"}}}'));
    const shared = shareStructure(base, JSON.parse('{"strings":{"a":"2","__proto__":{"en":"x"}}}')) as { strings: object };
    assert.equal(Object.hasOwn(shared.strings, "__proto__"), true);
  });

  test("never read an inherited member as content", () => {
    const result = merge<Record<string, unknown>>({ constructor: "a", x: 1 }, { x: 1 }, { constructor: "b", x: 1 }, { prefer: "mine" });
    assert.equal(typeof (result.value as { constructor?: unknown }).constructor === "function" && Object.hasOwn(result.value, "constructor"), false);
    assert.equal(deepEqual({ toString: "x" }, {}), false);
    assert.equal(deepEqual({}, { toString: "x" }), false);
    assert.deepEqual(diff({}, { constructor: "x" }), [["constructor"]]);
    assert.equal(valueAt({}, ["constructor"]), undefined);
  });
});

describe("repeated ids", () => {
  test("make the array one value, so no place is ever named by an id that two elements have", () => {
    const base = { rows: [{ id: "a", v: 1 }, { id: "b", v: 1 }] };
    // A view duplicated row a and has not given the copy its own id yet.
    const mine = { rows: [{ id: "a", v: 1 }, { id: "a", v: 1 }, { id: "b", v: 1 }] };
    const theirs = { rows: [{ id: "a", v: 1 }, { id: "b", v: 2 }] };
    // Both changed the array: it is a conflict at the array, which whoever reads it holds whole for the loser.
    const preferMine = merge(base, mine, theirs, { prefer: "mine" });
    assert.deepEqual(preferMine.value, mine);
    assert.deepEqual(preferMine.conflicts, [{ path: ["rows"], kind: "edit", winner: "mine" }]);
    const preferTheirs = merge(base, mine, theirs, { prefer: "theirs" });
    assert.deepEqual(preferTheirs.value, theirs);
    assert.deepEqual(preferTheirs.conflicts, [{ path: ["rows"], kind: "edit", winner: "theirs" }]);
    // Only one side changed it: that side's array, without a conflict.
    assert.deepEqual(merge(base, mine, structuredClone(base), { prefer: "theirs" }), { value: mine, conflicts: [] });
    assert.deepEqual(diff(base, mine), [["rows"]]);
  });
});

describe("merge properties", () => {
  const runs = 500;

  test("merge(b, x, b) = x and merge(b, b, y) = y", () => {
    for (let seed = 1; seed <= runs; seed++) {
      const next = random(seed);
      const base = randomTable(next);
      const edited = randomEdits(next, base);
      for (const prefer of ["mine", "theirs"] as const) {
        const keepMine = merge(base, edited, structuredClone(base), { prefer });
        assert.ok(deepEqual(keepMine.value, edited), `seed ${seed}: merge(b, x, b) differs from x`);
        assert.deepEqual(keepMine.conflicts, [], `seed ${seed}`);
        const keepTheirs = merge(base, structuredClone(base), edited, { prefer });
        assert.ok(deepEqual(keepTheirs.value, edited), `seed ${seed}: merge(b, b, y) differs from y`);
        assert.deepEqual(keepTheirs.conflicts, [], `seed ${seed}`);
      }
    }
  });

  test("concurrent random edits always merge into a valid document that keeps every uncontested change", () => {
    for (let seed = 1; seed <= runs; seed++) {
      const next = random(seed * 7919);
      const base = randomTable(next);
      const mine = randomEdits(next, base);
      const theirs = structuredClone(randomEdits(next, base));
      for (const prefer of ["mine", "theirs"] as const) {
        const result = merge(base, mine, theirs, { prefer });
        const value = result.value;
        assert.ok(isValidTable(value), `seed ${seed} (${prefer}): invalid result ${JSON.stringify(value)}`);
        // Every place only one side changed carries that side's value, unless a removal around it won.
        for (const [side, other] of [
          [mine, theirs],
          [theirs, mine],
        ] as const) {
          for (const path of diff(base, side)) {
            const contested =
              diff(base, other).some((place) => overlaps(place, path)) ||
              result.conflicts.some((conflict) => overlaps(conflict.path, path));
            if (!contested && !(path.length === 1 && path[0] === "entries")) {
              assert.ok(deepEqual(valueAt(value, path), valueAt(side, path)), `seed ${seed} (${prefer}): lost ${JSON.stringify(path)}`);
            }
          }
        }
        // The entries all three have keep the order of the side that moved them, or the base's.
        const kept = (table: Table): string[] =>
          table.entries.map((entry) => entry.id).filter((id) => [base, mine, theirs].every((side) => side.entries.some((entry) => entry.id === id)));
        // A side moved entries when those all three have stand in another order than in the base; moving an entry
        // the other side removed is no reordering of the rest.
        const moved = (side: Table): boolean => kept(side).join() !== kept(base).join();
        const mineMoved = moved(mine);
        const theirsMoved = moved(theirs);
        const expected = mineMoved && theirsMoved ? (prefer === "mine" ? mine : theirs) : mineMoved ? mine : theirsMoved ? theirs : base;
        assert.deepEqual(kept(value), kept(expected), `seed ${seed} (${prefer}): order`);
        // Own keys only: a key named like a prototype member is content, never the prototype.
        for (const entry of value.entries) {
          assert.equal(Object.getPrototypeOf(entry.texts), Object.prototype, `seed ${seed} (${prefer}): prototype`);
        }
        // Merging is deterministic: the same inputs give the same result.
        assert.deepEqual(merge(base, mine, theirs, { prefer }).value, value);
      }
    }
  });
});

/**
 * Tells whether one path lies inside the other or equals it.
 *
 * @param left - one path
 * @param right - the other path
 * @returns `true` when the shorter is a prefix of the longer
 */
function overlaps(left: readonly unknown[], right: readonly unknown[]): boolean {
  const length = Math.min(left.length, right.length);
  for (let index = 0; index < length; index++) {
    if (JSON.stringify(left[index]) !== JSON.stringify(right[index])) {
      return false;
    }
  }
  return true;
}

describe("merging keyed arrays", () => {
  test("two people changing different elements of an array keyed by a numeric id keep both changes", () => {
    const base = { tiles: [{ id: 0, probability: 1 }, { id: 1, probability: 1 }, { id: 2, probability: 1 }] };
    const mine = { tiles: [{ id: 0, probability: 1 }, { id: 1, probability: 0.4 }, { id: 2, probability: 1 }] };
    const theirs = { tiles: [{ id: 0, probability: 1 }, { id: 1, probability: 1 }, { id: 2, probability: 0.6 }] };
    const result = merge(base, mine, theirs, { prefer: "mine" });
    assert.deepEqual(result.value.tiles.map((tile) => tile.probability), [1, 0.4, 0.6]);
    assert.deepEqual(result.conflicts, []);
  });

  test("a conflict inside a numerically keyed element names the element by its key", () => {
    const base = { tiles: [{ id: 3, probability: 1 }] };
    const result = merge(base, { tiles: [{ id: 3, probability: 2 }] }, { tiles: [{ id: 3, probability: 5 }] }, { prefer: "theirs" });
    assert.deepEqual(result.conflicts, [{ path: ["tiles", { id: 3 }, "probability"], kind: "edit", winner: "theirs" }]);
  });

  test("only id keys an array by default; a declared key such as tileId merges per key, and the place says which key", () => {
    const base = { marks: [{ tileId: 4, wangId: "0" }, { tileId: 9, wangId: "0" }] };
    const mine = { marks: [{ tileId: 4, wangId: "1" }, { tileId: 9, wangId: "0" }] };
    const theirs = { marks: [{ tileId: 4, wangId: "0" }, { tileId: 9, wangId: "2" }, { tileId: 11, wangId: "2" }] };
    const undeclared = merge(base, mine, theirs, { prefer: "mine" });
    assert.deepEqual(undeclared.conflicts, [{ path: ["marks"], kind: "edit", winner: "mine" }], "without a declaration the array is one value");
    const byTile = { prefer: "mine" as const, matchArray: () => ({ key: "tileId" }) };
    assert.deepEqual(merge(base, mine, theirs, byTile).value.marks, [{ tileId: 4, wangId: "1" }, { tileId: 9, wangId: "2" }, { tileId: 11, wangId: "2" }]);
    const clash = merge(base, mine, { marks: [{ tileId: 4, wangId: "3" }, { tileId: 9, wangId: "0" }] }, byTile);
    assert.deepEqual(clash.conflicts, [{ path: ["marks", { id: 4, key: "tileId" }, "wangId"], kind: "edit", winner: "mine" }]);
    assert.deepEqual(valueAt(clash.value, ["marks", { id: 4, key: "tileId" }, "wangId"]), "1");
  });

  test("the document type's matchArray names a key, merges by position, or keeps an array whole", () => {
    const base = { shapes: [{ n: 1, x: 0 }, { n: 2, x: 0 }], colors: [{ name: "a" }, { name: "b" }] };
    const mine = { shapes: [{ n: 1, x: 5 }, { n: 2, x: 0 }], colors: [{ name: "A" }, { name: "b" }] };
    const theirs = { shapes: [{ n: 1, x: 0 }, { n: 2, x: 7 }], colors: [{ name: "a" }, { name: "B" }] };
    const result = merge(base, mine, theirs, {
      prefer: "mine",
      matchArray: (path) => (path[0] === "shapes" ? { key: "n" } : path[0] === "colors" ? "index" : undefined),
    });
    assert.deepEqual(result.value.shapes, [{ n: 1, x: 5 }, { n: 2, x: 7 }]);
    assert.deepEqual(result.value.colors, [{ name: "A" }, { name: "B" }]);
    assert.deepEqual(result.conflicts, []);
    const whole = merge(base, mine, theirs, { prefer: "mine", matchArray: () => "whole" });
    assert.deepEqual(whole.value.shapes, mine.shapes);
    assert.deepEqual(whole.conflicts.map((conflict) => conflict.path), [["shapes"], ["colors"]]);
    const shorter = merge(base, mine, { ...theirs, colors: [{ name: "a" }] }, { prefer: "theirs", matchArray: (path) => (path[0] === "colors" ? "index" : undefined) });
    assert.deepEqual(shorter.value.colors, [{ name: "a" }], "a changed length makes the array one value");
  });

  test("an object that is one value is never mixed, and what lies beside it still merges", () => {
    const isOneValue = (path: JsonPath): boolean => path.at(-1) === "at";
    const base = { steps: [{ id: "a", at: { x: 5, y: 5 }, note: "" }] };
    const right = { steps: [{ id: "a", at: { x: 8, y: 5 }, note: "" }] };
    const down = { steps: [{ id: "a", at: { x: 5, y: 9 }, note: "lower" }] };
    assert.deepEqual(merge(base, right, down, { prefer: "mine" }).value.steps[0]?.at, { x: 8, y: 9 }, "a plain object merges by property");
    for (const [mine, theirs] of [[right, down], [down, right]] as const) {
      for (const prefer of ["mine", "theirs"] as const) {
        assert.deepEqual(merge(base, mine, theirs, { prefer, isOneValue }), {
          value: { steps: [{ id: "a", at: (prefer === "mine" ? mine : theirs).steps[0]?.at, note: "lower" }] },
          conflicts: [{ path: ["steps", { id: "a" }, "at"], kind: "edit", winner: prefer }],
        });
      }
    }
    const same = merge(base, right, { steps: [{ id: "a", at: { y: 5, x: 8 }, note: "" }] }, { prefer: "mine", isOneValue });
    assert.deepEqual(same, { value: right, conflicts: [] }, "the same change on both sides is no conflict");
    const noted = { steps: [{ id: "a", at: { y: 5, x: 5 }, note: "read" }] };
    assert.deepEqual(merge(base, noted, right, { prefer: "mine", isOneValue }).value.steps[0]?.at, { x: 8, y: 5 }, "a side that only wrote its properties in another order changed nothing");
  });

  test("isOneValue sees the place and all three sides, from the outside in, and nothing inside a whole value", () => {
    const seen: unknown[] = [];
    merge<unknown>({ b: 0 }, { a: { in: { x: 1 } }, b: { c: { x: 1 } } }, { a: { in: { x: 2 } }, b: { c: { x: 2 } } }, {
      prefer: "mine",
      isOneValue: (path, sides) => {
        seen.push([path, sides.base]);
        return path.at(-1) === "a" || path.at(-1) === "c";
      },
    });
    assert.deepEqual(seen, [[[], { b: 0 }], [["a"], undefined], [["b"], 0], [["b", "c"], undefined]]);
  });
});

describe("elements both sides added", () => {
  test("properties that are one value together are never mixed, and the rest of an element still merges", () => {
    const matchArray = (): ArrayMatch => ({ key: "id", together: [["type", "start"]] });
    const base = [{ id: "a", type: "INTEGER", start: { integer: 0 }, note: "" }, { id: "b", type: "TEXT", start: { text: "" }, note: "" }];
    const retyped = [{ id: "a", type: "TEXT", start: { text: "" }, note: "" }, { id: "b", type: "TEXT", start: { text: "" }, note: "mine" }];
    const started = [{ id: "a", type: "INTEGER", start: { integer: 5 }, note: "theirs" }, base[1]];
    for (const [mine, theirs] of [[retyped, started], [started, retyped]]) {
      for (const prefer of ["mine", "theirs"] as const) {
        const result = merge<unknown>(base, mine, theirs, { prefer, matchArray });
        assert.deepEqual(result.conflicts, [{ path: [{ id: "a" }], kind: "edit", winner: prefer }]);
        assert.deepEqual(result.value, [(prefer === "mine" ? mine : theirs)?.[0], retyped[1]]);
      }
    }
    const noted = [{ ...base[0], note: "noted" }, base[1]];
    assert.deepEqual(merge<unknown>(base, retyped, noted, { prefer: "theirs", matchArray }), { value: [{ ...retyped[0], note: "noted" }, retyped[1]], conflicts: [] });
    assert.deepEqual(merge<unknown>(base, retyped, structuredClone(retyped), { prefer: "theirs", matchArray }), { value: retyped, conflicts: [] });
  });

  test("an element both sides added under one key with different contents is never mixed: one wins whole, reported", () => {
    const base = { objects: [{ id: 1, x: 0 }] };
    const mine = { objects: [{ id: 1, x: 0 }, { id: 2, x: 5, shape: "rectangle" }] };
    const theirs = { objects: [{ id: 1, x: 0 }, { id: 2, x: 9, points: [1, 2] }] };
    const result = merge(base, mine, theirs, { prefer: "mine" });
    assert.deepEqual(result.value.objects, mine.objects);
    assert.deepEqual(result.conflicts, [{ path: ["objects", { id: 2 }], kind: "edit", winner: "mine" }]);
  });

  test("with a renumbering match the merge keeps neither twice: one wins, reported as added, for the reader to keep both", () => {
    const base = { objects: [{ n: 1, x: 0 }] };
    const mine = { objects: [{ n: 1, x: 0 }, { n: 2, x: 5 }] };
    const theirs = { objects: [{ n: 1, x: 0 }, { n: 2, x: 9, shape: "ellipse" }] };
    const renumber = (): unknown => assert.fail("the merge gives no element a new key by itself");
    const matchArray = (): { key: string; renumber: () => unknown } => ({ key: "n", renumber });
    const result = merge(base, mine, theirs, { prefer: "theirs", matchArray });
    assert.deepEqual(result.value, theirs);
    assert.deepEqual(result.conflicts, [{ path: ["objects", { id: 2, key: "n" }], kind: "added", winner: "theirs" }]);
    // The same element reaching the merge twice is one element, and a second merge changes nothing.
    assert.deepEqual(merge(base, mine, structuredClone(mine), { prefer: "theirs", matchArray }), { value: mine, conflicts: [] });
    assert.deepEqual(merge(base, mine, result.value, { prefer: "theirs", matchArray }), result);
    const preferMine = merge(base, mine, theirs, { prefer: "mine", matchArray });
    assert.deepEqual(preferMine.value, mine);
    assert.deepEqual(preferMine.conflicts, [{ path: ["objects", { id: 2, key: "n" }], kind: "added", winner: "mine" }]);
  });

  test("an element moved into one that left it is followed, and nothing is there twice", () => {
    const base = { layers: [{ id: "g", layers: [{ id: "b" }, { id: "h", layers: [{ id: "c" }] }] }] };
    const mine = { layers: [{ id: "h", layers: [{ id: "c" }, { id: "g", layers: [{ id: "b" }] }] }] };
    const theirs = { layers: [{ id: "g", layers: [{ id: "b" }, { id: "h", layers: [{ id: "c" }] }, { id: "new" }] }] };
    const result = merge<unknown>(base, mine, theirs, { prefer: "theirs", followMoves: true });
    assert.deepEqual(result.value, { layers: [{ id: "h", layers: [{ id: "c" }, { id: "g", layers: [{ id: "b" }, { id: "new" }] }] }] });
    assert.deepEqual(result.conflicts, []);
  });
});

describe("merge of ids that each list numbers on its own", () => {
  test("keeps the first steps two people gave two empty lists at once, each where it was made", () => {
    const base = { objects: [{ id: "o1", steps: [] }, { id: "o2", steps: [] }] };
    const mine = { objects: [{ id: "o1", steps: [{ id: 1, t: "ada" }] }, { id: "o2", steps: [] }] };
    const theirs = { objects: [{ id: "o1", steps: [] }, { id: "o2", steps: [{ id: 1, t: "bob" }] }] };
    for (const prefer of ["mine", "theirs"] as const) {
      const result = merge<unknown>(base, mine, theirs, { prefer, followMoves: true });
      assert.deepEqual(result.value, { objects: [{ id: "o1", steps: [{ id: 1, t: "ada" }] }, { id: "o2", steps: [{ id: 1, t: "bob" }] }] }, prefer);
      assert.deepEqual(result.conflicts, [], prefer);
    }
  });

  test("merges the lists of elements without an id as it does without following moves: the whole array is listed", () => {
    const base = { scenes: [{ lines: [] }, { lines: [] }] };
    const mine = { scenes: [{ lines: [{ id: 1, t: "ada" }] }, { lines: [] }] };
    const theirs = { scenes: [{ lines: [] }, { lines: [{ id: 1, t: "bob" }] }] };
    for (const prefer of ["mine", "theirs"] as const) {
      const result = merge<unknown>(base, mine, theirs, { prefer, followMoves: true });
      assert.deepEqual(result, merge<unknown>(base, mine, theirs, { prefer }), prefer);
      assert.deepEqual(result.conflicts, [{ path: ["scenes"], kind: "edit", winner: prefer }], prefer);
    }
  });

  test("keeps two new elements of one id in two lists, both sides' as they made them", () => {
    const base = { objects: [{ id: "o1", steps: [{ id: 1, t: "x" }, { id: 2, t: "y" }] }, { id: "o2", steps: [{ id: 1, t: "z" }] }] };
    const mine = { objects: [{ id: "o1", steps: [{ id: 1, t: "x" }, { id: 2, t: "y" }] }, { id: "o2", steps: [{ id: 1, t: "z" }, { id: 3, t: "mine" }] }] };
    const theirs = { objects: [{ id: "o1", steps: [{ id: 1, t: "x" }, { id: 2, t: "y" }, { id: 3, t: "theirs" }] }, { id: "o2", steps: [{ id: 1, t: "z" }] }] };
    for (const prefer of ["mine", "theirs"] as const) {
      const result = merge<unknown>(base, mine, theirs, { prefer, followMoves: true });
      assert.deepEqual(result.value, {
        objects: [
          { id: "o1", steps: [{ id: 1, t: "x" }, { id: 2, t: "y" }, { id: 3, t: "theirs" }] },
          { id: "o2", steps: [{ id: 1, t: "z" }, { id: 3, t: "mine" }] },
        ],
      });
      assert.deepEqual(result.conflicts, []);
    }
  });
});
