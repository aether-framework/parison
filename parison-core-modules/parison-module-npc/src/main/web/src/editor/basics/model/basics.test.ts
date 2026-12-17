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
 * Checks the basics' edits: the one home that always applies is set, moved and cleared without touching the homes
 * that apply only under a condition; an archetype is offered only where it makes no loop; and seeded sequences of
 * home edits never lose or duplicate a conditional home.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { CharacterJson } from "../../inherit/model/inheritance.ts";

import { archetypeChoices, primaryHome, withArchetype, withHome } from "./basics.ts";

/** The seeds of the long run. */
const SEEDS = 300;

/** The seeds this run covers. */
const RUN = seedRange(1, SEEDS, 30);

/** The bakery door. */
const BAKERY = { map: { document: "map-town" }, object: "bakery" };

/** The inn's door. */
const INN = { map: { document: "map-town" }, object: "inn" };

/** A home for winter nights only. */
const WINTER = { id: "h-winter", when: { flag: "winter" }, at: INN };

/**
 * Makes a seeded source of numbers in [0, 1) (mulberry32).
 *
 * @param seed - the seed
 * @returns the source
 */
function prng(seed: number): () => number {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

test("the home that always applies is set, moved under its id and cleared; other homes stay", () => {
  let next = 0;
  const id = (): string => `h-${String(++next)}`;
  const first = withHome([WINTER], BAKERY, id);
  assert.deepEqual(first, [WINTER, { id: "h-1", when: { all: [] }, at: BAKERY }]);
  assert.deepEqual(primaryHome(first), { at: BAKERY, others: 1 });
  const moved = withHome(first, INN, id);
  assert.deepEqual(moved, [WINTER, { id: "h-1", when: { all: [] }, at: INN }]);
  assert.deepEqual(withHome(moved, null, id), [WINTER]);
  assert.deepEqual(withHome(undefined, BAKERY, id), [{ id: "h-2", when: { all: [] }, at: BAKERY }]);
  assert.deepEqual(primaryHome(undefined), { at: null, others: 0 });
  assert.deepEqual(primaryHome([WINTER]), { at: null, others: 1 });
});

test("an archetype is offered only where it closes no loop, and choosing none drops the link", () => {
  const guard: CharacterJson = { key: "guard" };
  const captain: CharacterJson = { key: "captain", inherits: { archetype: { document: "a-guard" } } };
  const lookup = (id: string): CharacterJson | undefined => (id === "a-guard" ? guard : id === "a-captain" ? captain : undefined);
  const list = [
    { id: "a-guard", name: "Guard", content: guard },
    { id: "a-captain", name: "Captain", content: captain },
  ];
  assert.deepEqual(archetypeChoices("a-guard", guard, list, lookup).map((entry) => entry.id), []);
  assert.deepEqual(archetypeChoices("c-mira", { key: "mira" }, list, lookup).map((entry) => entry.id), ["a-guard", "a-captain"]);
  assert.deepEqual(archetypeChoices("a-captain", captain, list, lookup).map((entry) => entry.id), ["a-guard"]);
  const linked = withArchetype({ key: "mira", values: { role: "baker" } }, "a-guard");
  assert.deepEqual(linked, { key: "mira", values: { role: "baker" }, inherits: { archetype: { document: "a-guard" } } });
  assert.deepEqual(withArchetype(linked, null), { key: "mira", values: { role: "baker" } });
});

test(`no sequence of home edits loses or duplicates a home that applies under a condition (${seedsTitle(RUN, SEEDS)})`, () => {
  for (const seed of RUN) {
    const random = prng(seed);
    let next = 0;
    const id = (): string => `h-${String(seed)}-${String(++next)}`;
    const conditional = Array.from({ length: Math.floor(random() * 3) }, (_unused, index) => ({ id: `c-${String(index)}`, when: { flag: `f${String(index)}` }, at: INN }));
    let homes: unknown = [...conditional];
    const history: unknown[] = [];
    for (let step = 0; step < 40; step++) {
      const roll = random();
      if (roll < 0.2 && history.length > 0) {
        homes = history.pop();
      } else {
        history.push(homes);
        homes = withHome(homes, roll < 0.5 ? null : random() < 0.5 ? BAKERY : INN, id);
      }
      const list = homes as readonly { readonly id: string; readonly when: unknown }[];
      for (const home of conditional) {
        assert.equal(list.filter((entry) => entry.id === home.id).length, 1, `seed ${String(seed)}: ${home.id} lost or doubled`);
      }
      assert.ok(list.filter((entry) => JSON.stringify(entry.when) === JSON.stringify({ all: [] })).length <= 1, `seed ${String(seed)}: two homes that always apply`);
      assert.equal(new Set(list.map((entry) => entry.id)).size, list.length, `seed ${String(seed)}: two homes share an id`);
    }
  }
});
