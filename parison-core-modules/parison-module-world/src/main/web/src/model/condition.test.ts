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
 * Tests the edits of conditions against a model of the terms a person added: random edits never lose a term the
 * person did not remove, never make a tree the server refuses, and never nest deeper than storage allows.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { ConditionJson } from "../api.ts";
import {
  conditionAt,
  depthOf,
  insertAt,
  isCondition,
  isGroup,
  issuePath,
  MAX_CONDITION_DEPTH,
  moveAt,
  partsOf,
  removeAt,
  rootGroup,
  setGroupKind,
  toggleNot,
  type ConditionPath,
} from "./condition.ts";

/**
 * A small seeded random generator (mulberry32).
 *
 * @param seed - the seed
 * @returns a function returning numbers in [0, 1)
 */
function random(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let t = state;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/**
 * Lists the markers of the terms in a condition, in order.
 *
 * @param condition - the condition
 * @returns the markers
 */
function markers(condition: ConditionJson | null): number[] {
  if (condition === null) {
    return [];
  }
  if (isGroup(condition)) {
    return partsOf(condition).flatMap(markers);
  }
  if ("not" in condition) {
    return markers(condition.not);
  }
  return [(condition.params as { readonly n: number }).n];
}

/**
 * Lists every place in a condition.
 *
 * @param condition - the condition
 * @param path - the place of `condition`
 * @returns the places, the root first
 */
function places(condition: ConditionJson, path: ConditionPath = []): ConditionPath[] {
  if (isGroup(condition)) {
    return [path, ...partsOf(condition).flatMap((part, index) => places(part, [...path, index]))];
  }
  if ("not" in condition) {
    return [path, ...places(condition.not, [...path, "not"])];
  }
  return [path];
}

const SEEDS = seedRange(1, 500, 40);

test(`edits keep every term the person did not remove, ${seedsTitle(SEEDS, 500)}`, () => {
  for (const seed of SEEDS) {
    const next = random(seed);
    const pick = <T>(items: readonly T[]): T => items[Math.floor(next() * items.length)] as T;
    let root: ConditionJson = rootGroup(undefined);
    let present: number[] = [];
    let counter = 0;
    for (let step = 0; step < 120; step++) {
      const all = places(root);
      const groups = all.filter((place) => {
        const here = conditionAt(root, place);
        return here !== null && isGroup(here);
      });
      const parts = all.filter((place) => place.length > 0 && typeof place[place.length - 1] === "number");
      const action = Math.floor(next() * 8);
      const context = `seed ${seed}, step ${step}, action ${action}`;
      const before: ConditionJson = root;
      switch (action) {
        case 0:
        case 1: {
          const n = ++counter;
          const term: ConditionJson = { term: "core.world/flag", subject: "here", params: { n } };
          const group = pick(groups);
          const nested = next() < 0.3 ? { any: [term] } : term;
          root = insertAt(root, group, nested, Math.floor(next() * 4));
          if (root !== before) {
            present.push(n);
          } else {
            assert.ok(group.length + (nested === term ? 1 : 2) > MAX_CONDITION_DEPTH, `${context}: an insert is refused only past the depth limit`);
          }
          break;
        }
        case 2: {
          if (parts.length === 0) {
            break;
          }
          const place = pick(parts);
          const gone = markers(conditionAt(root, place));
          root = removeAt(root, place);
          assert.notEqual(root, before, `${context}: a part of a group can be removed`);
          present = present.filter((n) => !gone.includes(n));
          break;
        }
        case 3:
          root = toggleNot(root, pick(all));
          break;
        case 4:
          root = setGroupKind(root, pick(groups), pick(["all", "any"] as const));
          break;
        case 5:
          if (parts.length > 0) {
            root = moveAt(root, pick(parts), pick([-1, 1] as const));
          }
          break;
        case 6: {
          // Places that do not exist change nothing.
          root = removeAt(root, [99, "not", 3]);
          root = toggleNot(root, [42]);
          root = insertAt(root, [7, 7], { all: [] });
          assert.equal(root, before, `${context}: a missing place changes nothing`);
          break;
        }
        default: {
          // A deep chain of groups stops at the limit and loses nothing.
          let deep: ConditionPath = [];
          for (let level = 0; level < 40; level++) {
            const grown = insertAt(root, deep, { all: [] });
            if (grown === root) {
              break;
            }
            root = grown;
            const here = conditionAt(root, deep);
            deep = [...deep, here !== null && isGroup(here) ? partsOf(here).length - 1 : 0];
          }
          break;
        }
      }
      assert.ok(isCondition(root), `${context}: the server reads the tree`);
      assert.ok(depthOf(root) <= MAX_CONDITION_DEPTH, `${context}: within the depth limit`);
      assert.deepEqual([...markers(root)].sort((a, b) => a - b), [...present].sort((a, b) => a - b), `${context}: exactly the terms not removed`);
    }
  }
});

test("the server's issue paths name the editor's places", () => {
  const condition: ConditionJson = { all: [{ term: "a/b", subject: "here" }, { not: { any: [{ term: "a/b", subject: "here" }] } }] };
  assert.equal(issuePath(condition, []), "");
  assert.equal(issuePath(condition, [1, "not", 0]), "all[1].not.any[0]");
});

test("stored values the server would refuse are not conditions", () => {
  for (const value of [null, [], {}, { all: {} }, { term: "x", subject: "here" }, { term: "a/b" }, { term: "a/b", subject: "me" }, { term: "a/b", subject: "here", extra: 1 }, { not: null }, { all: [], any: [] }]) {
    assert.equal(isCondition(value), false, JSON.stringify(value));
  }
  assert.equal(isCondition({ term: "a/b", subject: { character: { document: "c" } }, params: { x: 1 } }), true);
});
