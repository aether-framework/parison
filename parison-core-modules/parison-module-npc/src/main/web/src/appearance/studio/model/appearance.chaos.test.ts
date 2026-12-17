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
 * Drives the studio with seeded random edit sequences, as a person clicking around would, and checks after every
 * change that no stored part choice was lost: a slot's choice changes only when the change names that slot, when
 * "Try another look" draws it and it is not locked, or when the person switches the look's kind or rig, and switching
 * back restores exactly what was there. A half-made variant that is canceled leaves nothing behind.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { LookJson, RigJson } from "../../compose/compose.ts";

import { applyStudio, draftVariant, fits, isLocked, lookOf, rigIdOf, startAppearance, studioState } from "./appearance.ts";
import type { LockSubject, LookTarget, StudioAction, StudioEnv, StudioState } from "./appearance.ts";
import { RIG_ID, SMALL_RIG, SMALL_RIG_ID, TOWN_RIG } from "./fixtures.ts";

/** The seeds of the long run. */
const SEEDS = 400;

/** The seeds of this run. */
const RUN = seedRange(1, SEEDS, 40);

/** Changes per sequence. */
const STEPS = 160;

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

/** The rigs by id. */
const RIGS: Readonly<Record<string, RigJson>> = { [RIG_ID]: TOWN_RIG, [SMALL_RIG_ID]: SMALL_RIG };

/**
 * Returns every look's part choices, by look and slot.
 *
 * @param state - the state
 * @returns `target|slot` to `rig/part`
 */
function choices(state: StudioState): Map<string, string> {
  const result = new Map<string, string>();
  const add = (target: LookTarget, look: LookJson): void => {
    if (!("layered" in look)) return;
    for (const [slot, choice] of Object.entries(look.layered.parts)) result.set(`${target ?? ""}|${slot}`, `${choice.part.rig.document}/${choice.part.part}`);
  };
  add(null, state.appearance.look);
  for (const variant of state.appearance.variants) add(variant.id, variant.look);
  return result;
}

/**
 * Returns a look's part choices as slot to `rig/part`.
 *
 * @param look - the look
 * @returns the choices; `undefined` for a sheet
 */
function snapshot(look: LookJson | undefined): string | undefined {
  if (look === undefined || !("layered" in look)) return undefined;
  return JSON.stringify(Object.entries(look.layered.parts).sort(([a], [b]) => (a < b ? -1 : 1)));
}

/**
 * Picks one item.
 *
 * @typeParam T - the items' type
 * @param items - the items, at least one
 * @param random - the source
 * @returns the item
 */
function one<T>(items: readonly T[], random: () => number): T {
  const item = items[Math.floor(random() * items.length)];
  if (item === undefined) throw new Error("no items");
  return item;
}

/**
 * Draws a random change, sometimes one that the studio must refuse.
 *
 * @param state - the state
 * @param random - the source
 * @param counter - a counter for new variant ids
 * @returns the change, or `cancel` for a half-made variant the person cancels
 */
function draw(state: StudioState, random: () => number, counter: { n: number }): StudioAction | "cancel" {
  const targets: LookTarget[] = [null, ...state.appearance.variants.map((variant) => variant.id), "019a4f6e-0000-7000-8000-00000000dead"];
  const target = one(targets, random);
  const look = lookOf(state.appearance, target);
  const rig = RIGS[look === undefined ? RIG_ID : rigIdOf(look)] ?? TOWN_RIG;
  const roll = random();
  if (roll < 0.3) {
    const slot = one([...rig.slots.map((each) => each.key), "cape"], random);
    const part = random() < 0.15 ? null : one([...TOWN_RIG.parts.map((each) => each.id), ...SMALL_RIG.parts.map((each) => each.id), "nope"], random);
    return { kind: "part", target, slot, part };
  }
  if (roll < 0.42) return { kind: "another", target };
  if (roll < 0.52) {
    const subject: LockSubject = one<LockSubject>(["body", "palette:hair", ...rig.slots.map((each) => `slot:${each.key}` as const)], random);
    return { kind: "lock", target, subject };
  }
  if (roll < 0.58) return { kind: "body", target, body: one(["slim", "broad", "any", "giant"], random) };
  if (roll < 0.62) return { kind: "recolor", target, palette: one(["hair", "none"], random), ramp: one([null, "auburn", "ash", "x"], random) };
  if (roll < 0.67) return { kind: "toSheet", target, sheet: random() < 0.5 ? null : { asset: `a0000000-0000-4000-8000-${String(counter.n++).padStart(12, "0")}` } };
  if (roll < 0.72) return { kind: "toLayered", target };
  if (roll < 0.76) return { kind: "rig", target, rig: one([RIG_ID, SMALL_RIG_ID], random) };
  if (roll < 0.8) return { kind: "keepUnderVariants", locked: random() < 0.5 };
  if (roll < 0.87) {
    const id = `019a4f6e-0000-7000-8000-${String(counter.n++).padStart(12, "0")}`;
    return { kind: "addVariant", variant: draftVariant(state.appearance, id, random() < 0.1 ? " " : `Variant ${id.slice(-3)}`) };
  }
  if (roll < 0.91) return "cancel";
  if (roll < 0.96) return { kind: "variant", id: target ?? "none", precedence: Math.floor(random() * 5) - 2, weight: Math.floor(random() * 4) };
  return { kind: "removeVariant", id: target ?? "none" };
}

for (const seed of RUN) {
  test(`no edit sequence loses a stored part choice, seed ${String(seed)} (${seedsTitle(RUN, SEEDS)})`, () => {
    const random = prng(seed);
    const env: StudioEnv = { rig: (id) => RIGS[id], random };
    let state = studioState(startAppearance(RIG_ID, TOWN_RIG));
    // What the person switched away from: look and kind/rig to the part choices then.
    const away = new Map<string, string | undefined>();
    const counter = { n: 1 };
    for (let step = 0; step < STEPS; step++) {
      const action = draw(state, random, counter);
      const where = `seed ${String(seed)}, step ${String(step)}: ${JSON.stringify(action)}`;
      if (action === "cancel") {
        // A half-made variant lives only in the form; canceling it stores nothing.
        draftVariant(state.appearance, "019a4f6e-0000-7000-8000-00000000beef", "Half made");
        continue;
      }
      const before = state;
      const beforeChoices = choices(before);
      const target = "target" in action ? action.target : null;
      const lookBefore = "target" in action ? lookOf(before.appearance, action.target) : undefined;
      state = applyStudio(state, action, env);
      const afterChoices = choices(state);
      const lookAfter = "target" in action ? lookOf(state.appearance, action.target) : undefined;
      const switched =
        (action.kind === "toSheet" || action.kind === "toLayered" || action.kind === "rig") && lookBefore !== undefined && lookAfter !== lookBefore;
      if (switched && lookBefore !== undefined && lookAfter !== undefined) {
        const keyOf = (look: LookJson): string => `${target ?? ""}|${"layered" in look ? `layered/${rigIdOf(look)}` : "sheet"}`;
        away.set(keyOf(lookBefore), snapshot(lookBefore));
        const remembered = away.get(keyOf(lookAfter));
        if (remembered !== undefined && action.kind !== "toSheet") {
          assert.equal(snapshot(lookAfter), remembered, `switching back restores the parts (${where})`);
        }
      }
      for (const [key, value] of beforeChoices) {
        const [owner = "", slot = ""] = key.split("|");
        const ownerTarget: LookTarget = owner === "" ? null : owner;
        const after = afterChoices.get(key);
        if (after === value) continue;
        const named: boolean = "target" in action && ownerTarget === target;
        const allowed: boolean =
          (action.kind === "part" && named && action.slot === slot) ||
          (action.kind === "another" && named && !isLocked(before, target, `slot:${slot}`) && RIGS[rigIdOf(lookBefore ?? before.appearance.look)]?.slots.some((each) => each.key === slot) === true) ||
          (switched && named) ||
          (action.kind === "removeVariant" && action.id === owner);
        assert.ok(allowed, `the choice ${key} = ${value} became ${String(after)} (${where})`);
      }
      if (action.kind === "part" && action.part !== null && "target" in action) {
        const changed = afterChoices.get(`${target ?? ""}|${action.slot}`);
        const look = lookBefore;
        if (look !== undefined && "layered" in look && changed !== beforeChoices.get(`${target ?? ""}|${action.slot}`)) {
          assert.equal(changed, `${look.layered.rig.rig.document}/${action.part}`, `a part change stores what was asked (${where})`);
          const part = RIGS[look.layered.rig.rig.document]?.parts.find((each) => each.id === action.part);
          assert.equal(part?.slot, action.slot, `only a part of the slot is stored (${where})`);
          if (target === null) assert.ok(part !== undefined && fits(part, look.layered.bodyType), `the usual look stores only fitting parts (${where})`);
        }
      }
      if (action.kind === "another" && lookBefore !== undefined && "layered" in lookBefore && target !== null) {
        const ownBefore = Object.keys(lookBefore.layered.parts).sort();
        const ownAfter = lookAfter !== undefined && "layered" in lookAfter ? Object.keys(lookAfter.layered.parts).sort() : [];
        assert.deepEqual(ownAfter, ownBefore, `a variant keeps exactly the slots it changes (${where})`);
      }
      if (action.kind === "another" && target === null && "layered" in state.appearance.look) {
        const look = state.appearance.look.layered;
        const rig = RIGS[look.rig.rig.document];
        for (const slot of rig?.slots ?? []) {
          if (slot.required && !isLocked(before, null, `slot:${slot.key}`) && rig !== undefined && rig.parts.some((part) => part.slot === slot.key && fits(part, look.bodyType))) {
            assert.ok(Object.hasOwn(look.parts, slot.key), `a required slot keeps a part (${where})`);
          }
        }
      }
    }
  });
}
