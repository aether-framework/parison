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
 * Checks the cast's role and activity edits against what must never happen: a key the server refuses, two entries
 * with one key, a part of the cast lost to an edit of another part, an entry gone that nobody removed, or a
 * character changed by a cast edit. Drives the edits with seeded random sequences, undo included, against a model.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { CastJson } from "../../../service/documents.ts";

import {
  activityUses,
  addActivity,
  addRole,
  isKey,
  keyFromName,
  rekeyActivity,
  removeActivity,
  removeRole,
  renameActivity,
  renameRole,
  roleUses,
  uniqueKey,
} from "./castEdits.ts";
import type { CastMember } from "./castEdits.ts";

/** The seeds of the long run. */
const SEEDS = 400;

/** The seeds this run covers. */
const RUN = seedRange(1, SEEDS, 40);

/** The edits per seed. */
const STEPS = 80;

/** A cast with every part the editors must leave alone. */
const CAST = {
  roles: [{ key: "baker", name: "Baker" }],
  activities: [{ id: "019a0000-0000-7000-8000-000000000001", key: "bake", name: "Baking" }],
  expressions: [{ id: "019a0000-0000-7000-8000-0000000000e1", key: "happy", name: "Happy" }],
  relationTypes: [{ id: "019a0000-0000-7000-8000-0000000000f1", key: "friend", name: "Friend" }],
  fields: { fields: [{ key: "voice", kind: "text", label: "Voice actor" }] },
  social: { enabled: true },
} as unknown as CastJson;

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

/**
 * Returns the parts of a cast no role or activity edit may change.
 *
 * @param cast - the cast
 * @returns the other parts
 */
function others(cast: CastJson): Record<string, unknown> {
  return Object.fromEntries(Object.entries(cast).filter(([key]) => key !== "roles" && key !== "activities"));
}

test("keys are made from names the way the server makes them", () => {
  assert.equal(keyFromName("Mira"), "mira");
  assert.equal(keyFromName("Jörg Müller"), "jorg_muller");
  assert.equal(keyFromName("Straße 7"), "strasse_7");
  assert.equal(keyFromName("7 Seas"), "c_7_seas");
  assert.equal(keyFromName("!!"), "entry");
  assert.equal(keyFromName("x".repeat(80)).length, 64);
  assert.equal(uniqueKey("baker", (key) => key === "baker" || key === "baker_2"), "baker_3");
  assert.equal(uniqueKey("y".repeat(64), (key) => key === "y".repeat(64)), `${"y".repeat(62)}_2`);
});

test("a role is renamed under its key, and removing it leaves the characters that play it alone", () => {
  const added = addRole(CAST, "Night watch");
  assert.ok(added !== null);
  assert.deepEqual(added.roles?.at(-1), { key: "night_watch", name: "Night watch" });
  assert.equal(addRole(CAST, "   "), null);
  const twice = addRole(CAST, "Baker");
  assert.equal(twice?.roles?.at(-1)?.key, "baker_2");

  const renamed = renameRole(added, "night_watch", "Night guard");
  assert.deepEqual(renamed.roles?.at(-1), { key: "night_watch", name: "Night guard" });
  assert.equal(renameRole(renamed, "night_watch", "  "), renamed);

  const mira: CastMember = { id: "c-mira", name: "Mira", content: { key: "mira", values: { role: "baker" } } };
  const tom: CastMember = { id: "c-tom", name: "Tom", content: { key: "tom", values: { role: "night_watch" } } };
  assert.deepEqual(roleUses("baker", [mira, tom]), [mira]);
  const removed = removeRole(renamed, "baker");
  assert.deepEqual(removed.roles?.map((role) => role.key), ["night_watch"]);
  assert.deepEqual(mira.content, { key: "mira", values: { role: "baker" } });
  assert.deepEqual(others(removed), others(CAST));
});

test("an activity keeps its id through renames and new keys, and its uses are counted in every stop", () => {
  const id = "019a0000-0000-7000-8000-000000000002";
  const added = addActivity(CAST, "Sweeping", id);
  assert.ok(added !== null);
  assert.equal(addActivity(added, "Again", id), null);
  assert.deepEqual(added.activities?.at(-1), { id, key: "sweeping", name: "Sweeping" });
  assert.equal(rekeyActivity(added, id, "bake"), "taken");
  assert.equal(rekeyActivity(added, id, "Sweep!"), "invalid");
  const rekeyed = rekeyActivity(added, id, "sweep");
  assert.ok(typeof rekeyed !== "string");
  assert.deepEqual(renameActivity(rekeyed, id, "Sweeping up").activities?.at(-1), { id, key: "sweep", name: "Sweeping up" });

  const ref = { cast: { document: "cast" }, activity: id };
  const mira: CastMember = {
    id: "c-mira",
    name: "Mira",
    content: { values: { schedule: { sets: [{ plans: [{ body: { stops: [{ activity: ref }, { activity: ref }, {}] } }] }] } } },
  };
  assert.deepEqual(activityUses(id, [mira]), [{ member: mira, stops: 2 }]);
  assert.deepEqual(activityUses("019a0000-0000-7000-8000-000000000001", [mira]), []);
  assert.deepEqual(removeActivity(rekeyed, id).activities, CAST.activities);
});

test(`no sequence of cast edits and undos breaks a key, loses a part or an entry, or changes a character (${seedsTitle(RUN, SEEDS)})`, () => {
  let removals = 0;
  let declined = 0;
  for (const seed of RUN) {
    const random = prng(seed);
    const pick = <T,>(list: readonly T[]): T | undefined => list[Math.floor(random() * list.length)];
    const names = ["Baker", "Night watch", "Jörg", "7 Seas", "!!", "Baker ", "Guard", "x".repeat(70)];
    const members: CastMember[] = [
      { id: "c-mira", name: "Mira", content: { values: { role: "baker" } } },
      { id: "c-tom", name: "Tom", content: { values: { role: "guard" } } },
    ];
    const frozen = JSON.stringify(members);
    let cast = CAST;
    const history: CastJson[] = [];
    let next = 2;
    for (let step = 0; step < STEPS; step++) {
      const before = cast;
      const roll = random();
      const role = pick(cast.roles ?? []);
      const activity = pick(cast.activities ?? []);
      let after: CastJson = cast;
      let removed: { readonly kind: "role" | "activity"; readonly key: string } | null = null;
      if (roll < 0.2) {
        after = addRole(cast, pick(names) ?? "") ?? cast;
      } else if (roll < 0.3 && role !== undefined) {
        after = renameRole(cast, role.key, pick(names) ?? "");
      } else if (roll < 0.4 && role !== undefined) {
        const uses = roleUses(role.key, members);
        const agreed = uses.length === 0 || random() < 0.5;
        if (agreed) {
          after = removeRole(cast, role.key);
          removed = { kind: "role", key: role.key };
          removals++;
        } else {
          declined++;
        }
      } else if (roll < 0.6) {
        after = addActivity(cast, pick(names) ?? "", `019a0000-0000-7000-8000-${String(next++).padStart(12, "0")}`) ?? cast;
      } else if (roll < 0.7 && activity !== undefined) {
        after = renameActivity(cast, activity.id, pick(names) ?? "");
      } else if (roll < 0.8 && activity !== undefined) {
        const outcome = rekeyActivity(cast, activity.id, pick(["bake", "sweep", "Bad Key", "a".repeat(65), keyFromName(pick(names) ?? "")]) ?? "");
        after = typeof outcome === "string" ? cast : outcome;
      } else if (roll < 0.88 && activity !== undefined) {
        after = removeActivity(cast, activity.id);
        removed = { kind: "activity", key: activity.id };
        removals++;
      } else if (history.length > 0) {
        const previous = history.pop();
        if (previous !== undefined) cast = previous;
        continue;
      }
      if (after !== before) history.push(before);
      cast = after;

      const roleKeys = (cast.roles ?? []).map((entry) => entry.key);
      const activityKeys = (cast.activities ?? []).map((entry) => entry.key);
      const activityIds = (cast.activities ?? []).map((entry) => entry.id);
      assert.equal(new Set(roleKeys).size, roleKeys.length, `seed ${String(seed)}: two roles share a key`);
      assert.equal(new Set(activityKeys).size, activityKeys.length, `seed ${String(seed)}: two activities share a key`);
      assert.equal(new Set(activityIds).size, activityIds.length, `seed ${String(seed)}: two activities share an id`);
      assert.ok([...roleKeys, ...activityKeys].every(isKey), `seed ${String(seed)}: a key the server refuses`);
      assert.ok((cast.roles ?? []).every((entry) => entry.name.trim() !== ""), `seed ${String(seed)}: a blank role name`);
      assert.deepEqual(others(cast), others(CAST), `seed ${String(seed)}: another part of the cast changed`);
      for (const entry of before.roles ?? []) {
        if (removed?.kind === "role" && removed.key === entry.key) continue;
        assert.ok(roleKeys.includes(entry.key), `seed ${String(seed)}: role ${entry.key} went without being removed`);
      }
      for (const entry of before.activities ?? []) {
        if (removed?.kind === "activity" && removed.key === entry.id) continue;
        assert.ok(activityIds.includes(entry.id), `seed ${String(seed)}: activity ${entry.id} went without being removed`);
      }
    }
    while (history.length > 0) cast = history.pop() ?? cast;
    assert.deepEqual(cast, CAST, `seed ${String(seed)}: undoing every edit does not give the cast back`);
    assert.equal(JSON.stringify(members), frozen, `seed ${String(seed)}: a cast edit changed a character`);
  }
  assert.ok(removals > 0 && declined > 0, "the run never removed or never declined");
});
