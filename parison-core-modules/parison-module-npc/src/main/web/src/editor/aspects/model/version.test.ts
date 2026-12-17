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
 * A seeded, model-based run of a module's section writing its aspect while the module is updated and rolled back on
 * the server, the server's migration of stored data runs or fails, and the browser runs whichever bundle it loaded.
 *
 * Invariants after every step:
 * - the stored data is in the shape of the version it is stored under, so the server's fixes from that version on
 *   read it as what it is;
 * - the stored value is the one the last applied write gave, carried through every migration;
 * - a write the editor refuses leaves the document exactly as it was.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { CharacterJson, JsonValue, StoredAspect } from "../../inherit/model/inheritance.ts";

import { aspectPath, aspectProblems, changeAspectField, replaceAspectData, setAspectData, speaksStored, spokenAspects } from "./aspects.ts";

/** Seeds 1 to 300; an ordinary run takes 100. */
const SEEDS = seedRange(1, 300, 100);

/** Steps per seed. */
const STEPS = 120;

/** The aspect's payload type. */
const TYPE = "acme.quests:giver";

/** The newest version the module reaches. */
const TOP = 5;

/**
 * A deterministic random source.
 *
 * @param seed - the seed
 * @returns a function answering a number below its bound
 */
function randomOf(seed: number): (bound: number) => number {
  let state = seed >>> 0 || 1;
  return (bound) => {
    state ^= state << 13;
    state ^= state >>> 17;
    state ^= state << 5;
    return (state >>> 0) % bound;
  };
}

/**
 * The key a version of the module keeps its value under; each version renames it.
 *
 * @param version - the data version
 * @returns the key
 */
function keyOf(version: number): string {
  return `quest${version}`;
}

/**
 * The module's fix from one version to the next, as a data fixer writes it: the new shape is built from the old one,
 * and what the old shape does not hold is not carried.
 *
 * @param data - data in the shape of `from`
 * @param from - its version
 * @returns data in the shape of `from + 1`
 */
function fix(data: JsonValue, from: number): JsonValue {
  const old = typeof data === "object" && data !== null && !Array.isArray(data) ? (data as Readonly<Record<string, JsonValue>>) : {};
  const value = old[keyOf(from)];
  return value === undefined ? {} : { [keyOf(from + 1)]: value };
}

/**
 * The server reading the document: brings the aspect to the module's version when it is older.
 *
 * @param aspect - the stored aspect
 * @param current - the module's version on the server
 * @returns the migrated aspect
 */
function migrate(aspect: StoredAspect, current: number): StoredAspect {
  let { version, data } = aspect;
  while (version < current) {
    data = fix(data, version);
    version += 1;
  }
  return { ...aspect, version, data };
}

/**
 * Reads the one stored aspect.
 *
 * @param content - the document
 * @returns the aspect
 */
function aspectOf(content: CharacterJson): StoredAspect {
  const found = content.aspects?.find((aspect) => aspect.$payload === TYPE);
  assert.ok(found !== undefined, "the aspect is there");
  return found;
}

test(`a section's writes keep the stored data in the shape of its version, ${seedsTitle(SEEDS, 300)}`, () => {
  for (const seed of SEEDS) {
    const random = randomOf(seed);
    let server = 1;
    let bundle = 1;
    let content: CharacterJson = { key: "mira", aspects: [{ $payload: TYPE, version: 1, data: { [keyOf(1)]: "start" } }] };
    let expected = "start";
    for (let step = 0; step < STEPS; step++) {
      const context = `seed ${seed}, step ${step}`;
      const before = content;
      const value = `v${seed}-${step}`;
      const roll = random(8);
      let refused = false;
      if (roll === 0) {
        server = Math.min(TOP, server + 1);
      } else if (roll === 1) {
        server = Math.max(1, server - 1);
      } else if (roll === 2) {
        // The server reads the document; a failing fix leaves the aspect as it was.
        if (random(3) !== 0) content = { ...content, aspects: [migrate(aspectOf(content), server)] };
      } else if (roll === 3) {
        // The browser loads the module's bundle as the server has it now.
        bundle = server;
      } else if (roll <= 5) {
        // The section replaces its data whole, in the shape of its bundle's version.
        content = setAspectData(content, TYPE, bundle, { [keyOf(bundle)]: value });
        refused = content === before;
      } else if (roll === 6) {
        content = replaceAspectData(content, TYPE, bundle, (data) => ({ ...(data as Readonly<Record<string, JsonValue>>), [keyOf(bundle)]: value }));
        refused = content === before;
      } else {
        content = changeAspectField(content, TYPE, bundle, { path: [keyOf(bundle)], value });
        refused = content === before;
      }
      if (roll >= 4 && !refused) expected = value;
      const stored = aspectOf(content);
      assert.deepEqual(Object.keys(stored.data as object), [keyOf(stored.version)], `${context}: data in the shape of version ${stored.version}: ${JSON.stringify(stored)}`);
      assert.equal((stored.data as Readonly<Record<string, JsonValue>>)[keyOf(stored.version)], expected, `${context}: the last write's value`);
      if (refused) assert.equal(JSON.stringify(content), JSON.stringify(before), `${context}: a refused write changes nothing`);
    }
  }
});

test("a whole write stamps the module's version over older stored data and refuses newer data", () => {
  const older: CharacterJson = { key: "mira", aspects: [{ $payload: TYPE, version: 1, data: { quest1: "a" } }] };
  assert.deepEqual(aspectOf(setAspectData(older, TYPE, 2, { quest2: "b" })), { $payload: TYPE, version: 2, data: { quest2: "b" } });
  const newer: CharacterJson = { key: "mira", aspects: [{ $payload: TYPE, version: 3, data: { quest3: "a" } }] };
  assert.equal(setAspectData(newer, TYPE, 2, { quest2: "b" }), newer);
  assert.equal(replaceAspectData(older, TYPE, 2, () => ({ quest2: "b" })), older);
  const without = { key: "mira" };
  assert.equal(setAspectData(without, TYPE, 1, {}), without);
});

test("a section is shown only for data in its module's version", () => {
  assert.equal(speaksStored({ $payload: TYPE, version: 2, data: {} }, { version: 2 }), true);
  assert.equal(speaksStored({ $payload: TYPE, version: 1, data: {} }, {}), true);
  assert.equal(speaksStored({ $payload: TYPE, version: 1, data: {} }, { version: 2 }), false);
  assert.equal(speaksStored({ $payload: TYPE, version: 3, data: {} }, { version: 2 }), false);
});

test("the problems on a character's aspects are the ones its checks place there", () => {
  assert.equal(aspectPath(TYPE), "/aspects");
  const at = (documentId: string, path: string): { readonly documentId: string; readonly path: string; readonly part: string | null } => ({ documentId, path, part: null });
  const listed = [at("c1", "/aspects"), at("c1", "/aspects/0/data"), at("c1", "/name"), at("c2", "/aspects"), at("c1", "/aspectsMore")];
  assert.deepEqual(aspectProblems(listed, "c1", TYPE), [listed[0], listed[1]]);
});

test("a preview reads only the aspects whose module is on and speaks their stored version", () => {
  const aspects: StoredAspect[] = [
    { $payload: "a.engine:engine", version: 2, data: { foot: 4 } },
    { $payload: "b.quests:giver", version: 1, data: { quest1: "x" } },
    { $payload: "c.off:mood", version: 1, data: "grumpy" },
    { $payload: "a.engine:engine", version: 2, data: { foot: 9 } },
  ];
  const described = [
    { type: "a.engine:engine", version: 2 },
    { type: "b.quests:giver", version: 3 },
  ];
  assert.deepEqual(spokenAspects(aspects, described), { "a.engine:engine": { foot: 4 } });
  assert.deepEqual(spokenAspects(aspects, []), {});
  assert.deepEqual(spokenAspects([{ $payload: "d.x:y", version: 1, data: 1 }], [{ type: "d.x:y" }]), { "d.x:y": 1 });
});
