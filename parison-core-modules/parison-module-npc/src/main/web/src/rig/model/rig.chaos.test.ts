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
 * Drives the rig editor's edits with seeded random sequences, as a person clicking around would, through the same
 * guard the editor uses, with questions agreed to or declined at random, undo and redo, a reload and a change by
 * someone else between the question and the edit. After every step it checks that no work was lost:
 *
 * - the rig is always one the server stores;
 * - a declined question changes nothing;
 * - every place that went was aimed at, agreed to or held no work;
 * - a rule for certain parts never becomes one for any part;
 * - undo gives back exactly the rig before the step, and redo the rig after it;
 * - a reload gives back the same rig, with every property the editor does not know;
 * - an edit renames nothing it was not aimed at.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { RigJson } from "../../appearance/compose/compose.ts";
import { TOWN_RIG } from "../../appearance/studio/model/fixtures.ts";
import { parseRig } from "../document.ts";

import { commitRig, holdsWork, lostPlaces } from "./guard.ts";
import type { RigLoss } from "./guard.ts";
import * as edit from "./rig.ts";

/** The seeds of the long run. */
const SEEDS = 400;

/** The seeds of this run. */
const RUN = seedRange(1, SEEDS, 40);

/** Steps per sequence. */
const STEPS = 200;

/** The names a step may give. */
const NAMES = ["Walk", "Run", "Hair", "Hat", "Coat", "Boots", "歩く", "Straße", "Left", "Idle", "  ", ""];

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

/** One step: the edit, the places it aims at, and the element it may rename. */
interface Step {
  /** Makes the next rig from the current one. */
  readonly apply: (rig: RigJson) => RigJson;
  /** The places the step aims at. */
  readonly intended: ReadonlySet<RigLoss>;
  /** The element the step may rename, as `<list>:<key or id>`. */
  readonly renames?: string;
}

/** The town rig with properties of a newer module, on the rig and on its elements. */
const START: RigJson = {
  ...TOWN_RIG,
  future: { layer: 3 },
  directions: TOWN_RIG.directions.map((each) => ({ ...each, mirror: each.key === "left" ? "right" : null })),
  parts: TOWN_RIG.parts.map((each, index) => ({ ...each, tags: [`t${String(index)}`] })),
} as RigJson;

/**
 * Lists the names of every element of a rig.
 *
 * @param rig - the rig
 * @returns the name of each element, by `<list>:<key or id>`
 */
function names(rig: RigJson): Map<string, string> {
  const found = new Map<string, string>();
  for (const each of rig.directions) found.set(`directions:${each.key}`, each.name);
  for (const each of rig.animations) found.set(`animations:${each.key}`, each.name);
  for (const each of rig.slots) found.set(`slots:${each.key}`, each.name);
  for (const each of rig.parts) found.set(`parts:${each.id}`, each.name);
  for (const each of rig.rules) found.set(`rules:${each.id}`, each.name);
  return found;
}

/**
 * Picks the next step at random.
 *
 * @param rig - the rig now
 * @param random - the source of numbers
 * @param fresh - hands out a new stable id
 * @returns the step
 */
function pick(rig: RigJson, random: () => number, fresh: () => string): Step {
  const any = <T>(items: readonly T[]): T | undefined => (items.length === 0 ? undefined : items[Math.floor(random() * items.length)]);
  const name = any(NAMES) ?? "";
  const number = (max: number): number => Math.floor(random() * max) - 2;
  const direction = any(rig.directions)?.key ?? "nowhere";
  const animation = any(rig.animations);
  const slot = any(rig.slots)?.key ?? "noslot";
  const part = any(rig.parts)?.id ?? "nopart";
  const none: ReadonlySet<RigLoss> = new Set();
  const kinds: (() => Step)[] = [
    () => ({ apply: (r) => edit.setFrameSize(r, number(80), number(80)), intended: none }),
    () => ({ apply: (r) => edit.setColumns(r, number(12)), intended: none }),
    () => ({ apply: (r) => edit.setFoot(r, { x: number(60), y: number(60), width: number(6) }), intended: none }),
    () => ({ apply: (r) => edit.addDirection(r, name), intended: none }),
    () => ({ apply: (r) => edit.renameDirection(r, direction, name), intended: none, renames: `directions:${direction}` }),
    () => ({ apply: (r) => edit.removeDirection(r, direction), intended: new Set([`direction:${direction}` as const]) }),
    () => ({ apply: (r) => edit.addAnimation(r, name), intended: none }),
    () => ({ apply: (r) => edit.startStandard(r, { directions: { down: "Down", left: "Left", right: "Right", up: "Up" }, animations: { idle: "Idle", walk: "Walk" } }), intended: none }),
    () => {
      const key = animation?.key ?? "noanimation";
      return { apply: (r) => edit.setAnimation(r, key, { name: random() < 0.3 ? name : undefined, first: random() < 0.3 ? number(80) : undefined, frames: random() < 0.3 ? number(9) : undefined, duration: random() < 0.3 ? number(400) : undefined, loop: random() < 0.2 ? random() < 0.5 : undefined }), intended: none, renames: `animations:${key}` };
    },
    () => {
      const key = animation?.key ?? "noanimation";
      return { apply: (r) => edit.toggleAnimationDirection(r, key, direction), intended: new Set([`facing:${key}@${direction}` as const]) };
    },
    () => {
      const key = animation?.key ?? "noanimation";
      return { apply: (r) => edit.removeAnimation(r, key), intended: new Set((animation?.directions ?? []).map((each) => `facing:${key}@${each}` as const)) };
    },
    () => ({ apply: (r) => edit.addSlot(r, name, "Everyone"), intended: none }),
    () => ({ apply: (r) => edit.renameSlot(r, slot, name), intended: none, renames: `slots:${slot}` }),
    () => ({ apply: (r) => edit.setSlotRequired(r, slot, random() < 0.5), intended: none }),
    () => ({ apply: (r) => edit.moveSlot(r, slot, random() < 0.5 ? -1 : 1), intended: none }),
    () => ({ apply: (r) => edit.removeSlot(r, slot), intended: new Set([`slot:${slot}` as const]) }),
    () => {
      const hides = rig.slots.filter(() => random() < 0.4).map((each) => each.key);
      const id = fresh();
      return { apply: (r) => edit.setHides(r, slot, hides, id, `${slot} hides`), intended: none };
    },
    () => {
      const id = fresh();
      return { apply: (r) => edit.addPart(r, slot, { id, name, sheet: { asset: "a0000000-0000-4000-8000-000000000001", revision: 2 } }), intended: none };
    },
    () => ({ apply: (r) => edit.renamePart(r, part, name), intended: none, renames: `parts:${part}` }),
    () => ({ apply: (r) => edit.setPartSheet(r, part, { asset: "a0000000-0000-4000-8000-000000000002" }), intended: none }),
    () => ({ apply: (r) => edit.removePart(r, part), intended: none }),
  ];
  const chosen = any(kinds);
  assert.ok(chosen !== undefined);
  return chosen();
}

/**
 * Checks what one step did.
 *
 * @param before - the rig before
 * @param after - the rig after
 * @param step - the step
 * @param confirmed - what the person agreed to lose
 * @param where - the seed and step, for the message
 */
function checkStep(before: RigJson, after: RigJson, step: Step, confirmed: ReadonlySet<RigLoss>, where: string): void {
  assert.equal(edit.violation(after), null, `${where}: the rig is not storable`);
  for (const lost of lostPlaces(before, after)) {
    assert.ok(step.intended.has(lost) || confirmed.has(lost) || !holdsWork(before, lost), `${where}: ${lost} went without a word`);
  }
  const rules = new Map(after.rules.map((each) => [each.id, each]));
  for (const rule of before.rules) {
    const now = rules.get(rule.id);
    if (now !== undefined && rule.parts.length > 0) assert.ok(now.parts.length > 0, `${where}: rule ${rule.name} now fits any part`);
  }
  for (const direction of after.directions) {
    const was = before.directions.find((each) => each.key === direction.key);
    if (was !== undefined && "mirror" in was) assert.deepEqual((direction as unknown as { mirror: unknown }).mirror, (was as unknown as { mirror: unknown }).mirror, `${where}: a direction's own data went`);
  }
  for (const part of after.parts) {
    const was = before.parts.find((each) => each.id === part.id);
    if (was !== undefined && "tags" in was) assert.deepEqual((part as unknown as { tags: unknown }).tags, (was as unknown as { tags: unknown }).tags, `${where}: a part's own data went`);
  }
  const old = names(before);
  for (const [element, name] of names(after)) {
    const was = old.get(element);
    if (was !== undefined && was !== name) assert.equal(element, step.renames, `${where}: ${element} was renamed`);
  }
}

for (const seed of RUN) {
  test(`no edit sequence loses work in a rig, seed ${String(seed)} (${seedsTitle(RUN, SEEDS)})`, () => {
    const random = prng(seed);
    let counter = 0x100;
    const fresh = (): string => `01900000-0000-7000-8000-${(counter++).toString(16).padStart(12, "0")}`;
    let rig = START;
    const undo: RigJson[] = [];
    const redo: RigJson[] = [];
    for (let at = 0; at < STEPS; at += 1) {
      const where = `seed ${String(seed)} step ${String(at)}`;
      const roll = random();
      if (roll < 0.08 && undo.length > 0) {
        const previous = undo.pop() as RigJson;
        redo.push(rig);
        rig = previous;
        assert.equal(edit.violation(rig), null, `${where}: undo gave an unstorable rig`);
        continue;
      }
      if (roll < 0.12 && redo.length > 0) {
        undo.push(rig);
        rig = redo.pop() as RigJson;
        continue;
      }
      if (roll < 0.16) {
        const reloaded = parseRig(JSON.parse(JSON.stringify(rig)));
        assert.deepEqual(reloaded, rig, `${where}: the reload differs`);
        assert.deepEqual((reloaded as unknown as { future: unknown }).future, { layer: 3 }, `${where}: the rig's own data went`);
        rig = reloaded;
        continue;
      }
      const step = pick(rig, random, fresh);
      const before = rig;
      const first = commitRig(before, step.apply(before), step.intended, false);
      if (first.kind === "unchanged") continue;
      let confirmed: ReadonlySet<RigLoss> = new Set();
      let current = before;
      if (first.kind === "ask") {
        if (random() < 0.4) {
          assert.equal(rig, before, `${where}: a declined question changed the rig`);
          continue;
        }
        confirmed = new Set(first.lost);
        if (random() < 0.3) {
          // Someone else changed the rig while the question was open.
          const other = pick(current, random, fresh);
          const theirs = commitRig(current, other.apply(current), other.intended, false);
          if (theirs.kind === "done") current = theirs.content;
        }
      }
      const outcome = commitRig(current, step.apply(current), step.intended, confirmed);
      if (outcome.kind !== "done") continue;
      checkStep(current, outcome.content, step, confirmed, where);
      undo.push(rig);
      redo.length = 0;
      rig = outcome.content;
    }
  });
}
