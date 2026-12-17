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
 * Tests of the slot registry's resolution rules, with a map editor sketch, a cast module and a quest module.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { RegistryModule } from "../contracts/host.ts";
import type { Contribution, SlotDefinition } from "../contracts/slots.ts";
import { parseSlotId, SLOT_ID_PATTERN } from "../contracts/slots.ts";
import { CONTRIBUTION_CIRCUIT, createSlotRegistry, SHELL_SLOTS } from "./slots.ts";

/**
 * Builds a loaded module for the registry.
 *
 * @param id - the module id
 * @param displayName - its name
 * @param slots - the slots it opens
 * @param contributions - what it contributes
 * @returns the module
 */
function loaded(id: string, displayName: string, slots: readonly SlotDefinition[], contributions: readonly Contribution[]): RegistryModule {
  return { id, version: "1.0.0", displayName, state: "loaded", definition: { id, views: [], slots, contributions } };
}

/** The map editor, which opens object types (many) and a brush (one). */
const TILEMAP = loaded("acme.tilemap", "Maps", [{ id: "acme.tilemap/object-types@1" }, { id: "acme.tilemap/brush@1", cardinality: "one" }], []);

describe("parseSlotId", () => {
  test("takes slot ids apart and refuses what is not one", () => {
    assert.deepEqual(parseSlotId("acme.tilemap/object-types@12"), { owner: "acme.tilemap", name: "object-types", major: 12 });
    assert.deepEqual(parseSlotId("shell/places@1"), { owner: "shell", name: "places", major: 1 });
    for (const bad of ["tilemap/object-types@1", "acme.tilemap/object-types", "acme.tilemap/object-types@0", "acme.tilemap/Object@1",
      "acme.tilemap/object-types@01", "shells/places@1", `a.${"b".repeat(63)}/x@1`]) {
      assert.equal(parseSlotId(bad), null, bad);
      assert.equal(SLOT_ID_PATTERN.test(bad), false, bad);
    }
  });
});

describe("createSlotRegistry", () => {
  test("is empty and settled with no project", () => {
    const snapshot = createSlotRegistry().snapshot();
    assert.equal(snapshot.projectId, null);
    assert.equal(snapshot.settled, true);
    assert.deepEqual(snapshot.contributions("acme.tilemap/object-types@1"), []);
    assert.equal(snapshot.presence("acme.tilemap"), null);
  });

  test("orders by order, then display name, then module id, then contribution id", () => {
    const registry = createSlotRegistry();
    registry.update("p1", [
      TILEMAP,
      loaded("acme.zeta", "Cast", [], [
        { slot: "acme.tilemap/object-types@1", id: "b", value: 1 },
        { slot: "acme.tilemap/object-types@1", id: "a", value: 2 },
      ]),
      loaded("acme.alpha", "Cast", [], [{ slot: "acme.tilemap/object-types@1", id: "z", value: 3 }]),
      loaded("acme.quests", "Adventures", [], [{ slot: "acme.tilemap/object-types@1", id: "late", value: 4, order: 5 }]),
      loaded("acme.zones", "Zones", [], [{ slot: "acme.tilemap/object-types@1", id: "early", value: 5, order: -1 }]),
    ]);
    assert.deepEqual(registry.snapshot().contributions("acme.tilemap/object-types@1").map((entry) => entry.key), [
      "acme.zones:early",
      "acme.alpha:z",
      "acme.zeta:a",
      "acme.zeta:b",
      "acme.quests:late",
    ]);
  });

  test("keeps contributions to an absent owner inert, without a refusal, and accepts them once it is present", () => {
    const registry = createSlotRegistry();
    const cast = loaded("acme.npc", "Cast", [], [{ slot: "acme.tilemap/object-types@1", id: "spawn", value: 1 }]);
    registry.update("p1", [cast]);
    assert.deepEqual(registry.snapshot().refused, []);
    registry.update("p1", [cast, { ...TILEMAP, state: "loading" }]);
    assert.deepEqual(registry.snapshot().contributions("acme.tilemap/object-types@1"), []);
    assert.equal(registry.snapshot().settled, false);
    registry.update("p1", [cast, TILEMAP]);
    assert.deepEqual(registry.snapshot().contributions("acme.tilemap/object-types@1").map((entry) => entry.key), ["acme.npc:spawn"]);
    assert.equal(registry.snapshot().settled, true);
  });

  test("refuses unknown slots, other majors, foreign internal contributions, losers of a single slot and duplicates", () => {
    const registry = createSlotRegistry({ shellSlots: SHELL_SLOTS });
    registry.update("p1", [
      loaded("acme.tilemap", "Maps", [
        { id: "acme.tilemap/object-types@2" },
        { id: "acme.tilemap/object-types@3" },
        { id: "acme.tilemap/layers@1", internal: true },
        { id: "acme.tilemap/brush@1", cardinality: "one" },
      ], [{ slot: "acme.tilemap/layers@1", id: "ground", value: "own" }]),
      loaded("acme.npc", "Cast", [], [
        { slot: "acme.tilemap/object-types@1", id: "spawn", value: 1 },
        { slot: "acme.tilemap/tiles@1", id: "spawn", value: 2 },
        { slot: "acme.tilemap/layers@1", id: "spawn", value: 3 },
        { slot: "acme.tilemap/brush@1", id: "stamp", value: 4 },
        { slot: "acme.tilemap/brush@1", id: "stamp", value: 5 },
        { slot: "shell/places@2", id: "cast", value: 6 },
        { slot: "shell/places@1", id: "cast", value: 7 },
        { slot: "nothing", id: "x", value: 8 } as unknown as Contribution,
      ]),
      loaded("acme.quests", "Quests", [], [{ slot: "acme.tilemap/brush@1", id: "flag", value: 9, order: -1 }]),
    ]);
    const snapshot = registry.snapshot();
    assert.deepEqual(snapshot.refused.map((refusal) => [refusal.key, refusal.slot, refusal.reason, refusal.offered]), [
      ["acme.npc:spawn", "acme.tilemap/object-types@1", "unsupportedMajor", [2, 3]],
      ["acme.npc:spawn", "acme.tilemap/tiles@1", "unknownSlot", []],
      ["acme.npc:spawn", "acme.tilemap/layers@1", "internal", []],
      ["acme.npc:stamp", "acme.tilemap/brush@1", "cardinality", []],
      ["acme.npc:stamp", "acme.tilemap/brush@1", "duplicate", []],
      ["acme.npc:cast", "shell/places@2", "unsupportedMajor", [1]],
      ["acme.npc:x", "nothing", "invalid", []],
    ]);
    assert.equal(
      snapshot.refused[0]?.detail,
      'Cast (acme.npc) contributes "spawn" to acme.tilemap/object-types@1, but Maps (acme.tilemap) 1.0.0 offers object-types@2, object-types@3.',
    );
    assert.equal(snapshot.refused[5]?.owner, null);
    assert.deepEqual(snapshot.contributions("acme.tilemap/layers@1").map((entry) => entry.key), ["acme.tilemap:ground"]);
    assert.deepEqual(snapshot.contributions("acme.tilemap/brush@1").map((entry) => entry.key), ["acme.quests:flag"]);
    assert.deepEqual(snapshot.contributions("shell/places@1").map((entry) => entry.value), [7]);
  });

  test("leaves out failed and loading modules, lists failures, and counts a module listed twice once", () => {
    const registry = createSlotRegistry();
    const error = new Error("gone");
    registry.update("p1", [TILEMAP, { ...TILEMAP, displayName: "Second" }, { id: "acme.npc", version: "1", displayName: "Cast", state: "failed", error }]);
    const snapshot = registry.snapshot();
    assert.equal(snapshot.presence("acme.tilemap")?.displayName, "Maps");
    assert.equal(snapshot.presence("acme.npc"), null);
    assert.deepEqual(snapshot.failedModules, [{ id: "acme.npc", error }]);
    assert.deepEqual(snapshot.presence("acme.tilemap")?.slots, ["acme.tilemap/brush@1", "acme.tilemap/object-types@1"]);
  });

  test("a module without a UI is present and declares nothing", () => {
    const registry = createSlotRegistry();
    registry.update("p1", [{ id: "acme.audio", version: "2.0.0", displayName: "Audio", state: "none" }]);
    assert.deepEqual(registry.snapshot().presence("acme.audio"), { id: "acme.audio", version: "2.0.0", displayName: "Audio", slots: [] });
  });

  test("keeps arrays and presences the same while they do not change", () => {
    const registry = createSlotRegistry();
    const cast = loaded("acme.npc", "Cast", [], [{ slot: "acme.tilemap/object-types@1", id: "spawn", value: 1 }]);
    registry.update("p1", [TILEMAP, cast]);
    const before = registry.snapshot();
    registry.update("p1", [TILEMAP, cast, loaded("acme.quests", "Quests", [], [{ slot: "acme.tilemap/brush@1", id: "flag", value: 2 }])]);
    const after = registry.snapshot();
    assert.notEqual(before, after);
    assert.equal(after.contributions("acme.tilemap/object-types@1"), before.contributions("acme.tilemap/object-types@1"));
    assert.equal(after.presence("acme.npc"), before.presence("acme.npc"));
    assert.equal(after.contributions("acme.tilemap/brush@1").length, 1);
  });

  test("switches a contribution off after five failures within a minute, once, and reports each failure", () => {
    let now = 1_000_000;
    const failures: string[] = [];
    const switched: string[] = [];
    const registry = createSlotRegistry({
      now: () => now,
      onFailure: (failure) => failures.push(failure.module),
      onSwitchedOff: (failure) => switched.push(failure.key),
    });
    registry.update("p1", [TILEMAP, loaded("acme.npc", "Cast", [], [{ slot: "acme.tilemap/object-types@1", id: "spawn", value: 1 }])]);
    let notified = 0;
    registry.subscribe(() => notified++);
    const [spawn] = registry.snapshot().contributions("acme.tilemap/object-types@1");
    assert.ok(spawn !== undefined);
    for (let index = 0; index < CONTRIBUTION_CIRCUIT.failures - 1; index++) {
      registry.report(spawn, new Error("cell"));
      now += 10_000;
    }
    assert.equal(registry.snapshot().contributions("acme.tilemap/object-types@1").length, 1);
    registry.report(spawn, new Error("cell"));
    assert.deepEqual(registry.snapshot().contributions("acme.tilemap/object-types@1"), []);
    assert.deepEqual(registry.snapshot().switchedOff, ["acme.npc:spawn acme.tilemap/object-types@1"]);
    registry.report(spawn, new Error("cell"));
    assert.deepEqual(switched, ["acme.npc:spawn"]);
    assert.equal(failures.length, 6);
    assert.equal(registry.snapshot().failures.length, 6);
    assert.equal(notified, 6);
    assert.deepEqual(registry.snapshot().refused, []);
  });

  test("forgets failures older than the window", () => {
    let now = 0;
    const registry = createSlotRegistry({ now: () => now });
    registry.update("p1", [TILEMAP, loaded("acme.npc", "Cast", [], [{ slot: "acme.tilemap/object-types@1", id: "spawn", value: 1 }])]);
    const [spawn] = registry.snapshot().contributions("acme.tilemap/object-types@1");
    assert.ok(spawn !== undefined);
    for (let index = 0; index < 10; index++) {
      registry.report(spawn, new Error("cell"));
      now += CONTRIBUTION_CIRCUIT.windowMs / 4;
    }
    assert.deepEqual(registry.snapshot().switchedOff, []);
  });

  test("refuses a shell slot that the shell does not own", () => {
    assert.throws(() => createSlotRegistry({ shellSlots: [{ id: "acme.tilemap/object-types@1" }] }), /not a slot id owned by shell/);
  });
});
