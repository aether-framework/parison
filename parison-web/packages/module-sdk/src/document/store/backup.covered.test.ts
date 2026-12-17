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
 * Tests of whether a decision about one backup decides about other changes too: only about changes it held, place by
 * place and with the same value, however they were merged since.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { coveredBy, type BackedUpChanges } from "./backup.ts";

/**
 * Makes a list of rows.
 *
 * @param ids - the ids
 * @returns a row for each id
 */
const rows = (...ids: readonly string[]): readonly { readonly id: string }[] => ids.map((id) => ({ id }));

/** What the document held when the changes began. */
const BASE = { title: "Menu", tags: ["a", "b"], rows: rows("r1", "r2") };

/** The backup the person decided about: another title and a row in front. */
const DECIDED = { base: BASE, mine: { ...BASE, title: "Start", rows: rows("r3", "r1", "r2") } };

describe("coveredBy", () => {
  const cases: readonly (readonly [name: string, later: BackedUpChanges, covered: boolean])[] = [
    ["the same changes", DECIDED, true],
    ["no changes at all", { base: BASE, mine: BASE }, true],
    ["a part of the changes", { base: BASE, mine: { ...BASE, title: "Start" } }, true],
    ["the changes merged with others'", { base: { ...BASE, tags: ["c"] }, mine: { ...DECIDED.mine, tags: ["c"] } }, true],
    ["a change that waits at a conflict now", { base: BASE, mine: BASE, held: [{ path: ["title"], mine: "Start", by: null }] }, true],
    ["another value at a decided place", { base: BASE, mine: { ...BASE, title: "Starting" } }, false],
    ["a change at another place", { base: BASE, mine: { ...DECIDED.mine, tags: [] } }, false],
    ["another row", { base: BASE, mine: { ...DECIDED.mine, rows: rows("r3", "r1", "r2", "r4") } }, false],
    ["the added row moved", { base: BASE, mine: { ...DECIDED.mine, rows: rows("r1", "r3", "r2") } }, false],
    ["the other rows moved", { base: BASE, mine: { ...DECIDED.mine, rows: rows("r3", "r2", "r1") } }, false],
    ["a removed row", { base: BASE, mine: { ...DECIDED.mine, rows: rows("r3", "r1") } }, false],
    ["a value put back over someone else's", { base: { ...BASE, tags: ["c"] }, mine: BASE }, false],
    ["another value at a conflict", { base: BASE, mine: BASE, held: [{ path: ["tags"], mine: [], by: null }] }, false],
  ];
  for (const [name, later, covered] of cases) {
    test(`${name}: ${covered ? "decided" : "still to be offered"}`, () => {
      assert.equal(coveredBy(later, DECIDED), covered);
    });
  }

  for (const [name, list] of [["absent", undefined], ["null", null], ["ambiguous", [{ id: "r1", x: 1 }, { id: "r1", x: 2 }]]] as const) {
    test(`a list that was ${name} before is decided as it was offered only`, () => {
      const base = { title: "Menu", ...(list === undefined ? {} : { rows: list }) };
      const decided = { base, mine: { ...base, rows: [{ id: "r1", x: 1 }, { id: "r2", x: 2 }] } };
      assert.equal(coveredBy(decided, decided), true);
      for (const other of [[{ id: "r1", x: 1 }, { id: "r2", x: 3 }], [...decided.mine.rows, { id: "r3", x: 3 }], rows("r1"), rows("r3"), []]) {
        assert.equal(coveredBy({ base, mine: { ...base, rows: other } }, decided), false, JSON.stringify(other));
      }
    });
  }

  test("a list counts as a whole where its order or a new element is decided about", () => {
    const moved = { base: BASE, mine: { ...BASE, rows: rows("r2", "r1") } };
    assert.equal(coveredBy(moved, moved), true);
    const beside = (...ids: readonly string[]): object => ({ ...BASE, rows: rows(...ids) });
    assert.equal(coveredBy({ base: beside("r1", "r2", "r4"), mine: beside("r2", "r1", "r4") }, moved), false);
    assert.equal(coveredBy({ base: beside("r1", "r2", "r4"), mine: { ...DECIDED.mine, rows: rows("r3", "r1", "r2", "r4") } }, DECIDED), false);
  });

  test("what was taken back stays decided once its save is stored after all", () => {
    const saved = { ...BASE, title: "Start" };
    assert.equal(coveredBy({ base: saved, mine: BASE }, { base: BASE, mine: BASE, unanswered: [{ id: "s1", content: saved }] }), true);
    assert.equal(coveredBy({ base: { ...BASE, title: "Other" }, mine: BASE }, { base: BASE, mine: BASE, unanswered: [{ id: "s1", content: saved }] }), false);
  });

  test("a conflict a backup held is decided with it, whatever the storage holds beside it", () => {
    const held = [{ path: ["title"], mine: "Start", by: null }];
    assert.equal(coveredBy({ base: BASE, mine: BASE, held }, { base: BASE, mine: BASE, held: [null, ...held] as never }), true);
    assert.equal(coveredBy({ base: BASE, mine: { ...BASE, title: "Start" } }, { base: BASE, mine: BASE, held }), true);
  });
});
