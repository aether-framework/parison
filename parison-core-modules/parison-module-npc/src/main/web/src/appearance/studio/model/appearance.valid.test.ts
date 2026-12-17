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
 * Drives the studio with seeded random edit sequences over random rigs - with no, one or many body types, slots, parts
 * and palettes, and rigs that are still being read - and checks after every change that every look it holds is one
 * the server accepts: a body type is either left out or a valid key, never empty; slot, palette and ramp keys are keys;
 * variants have distinct ids, a name and a weight of at least one. A look stored before this held (an empty body type)
 * is repaired when read.
 *
 * The same sequences, for a fixed set of seeds, write the looks they produce to a shared corpus that the server's test
 * decodes with the real character codec, so the rules mirrored here cannot drift from the server's without a red test.
 * Set `PARISON_WRITE_LOOK_CORPUS=1` to write the corpus again after a deliberate change to the studio.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync, writeFileSync } from "node:fs";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { LookJson, PartJson, RigJson } from "../../compose/compose.ts";

import { applyStudio, draftVariant, isKey, lookOf, rigIdOf, repairAppearance, startAppearance, studioState } from "./appearance.ts";
import type { AppearanceJson, LockSubject, LookTarget, StudioAction, StudioEnv, StudioState } from "./appearance.ts";
import { TOWN_RIG } from "./fixtures.ts";

/** The seeds of the long run. */
const SEEDS = 400;

/** The seeds of this run. */
const RUN = seedRange(1, SEEDS, 40);

/** Changes per sequence. */
const STEPS = 80;

/** The seeds whose looks make up the shared corpus; fixed, so the corpus does not depend on the run's seeds. */
const CORPUS_SEEDS = 12;

/** The shared corpus the server's test reads. */
const CORPUS = new URL("../../../../../../test/resources/appearance/editor-looks.json", import.meta.url);

/** The canonical form of a document or asset id. */
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;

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
 * Picks one item.
 *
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
 * Picks a random subset.
 *
 * @param items - the items
 * @param random - the source
 * @param chance - the chance of each item
 * @returns the subset, in order
 */
function some<T>(items: readonly T[], random: () => number, chance: number): T[] {
  return items.filter(() => random() < chance);
}

/**
 * Makes an id in canonical form from a number.
 *
 * @param prefix - the first group, eight hex digits
 * @param n - the number
 * @returns the id
 */
function id(prefix: string, n: number): string {
  return `${prefix}-0000-7000-8000-${n.toString(16).padStart(12, "0")}`;
}

/**
 * Makes a random rig: 0 to 3 body types, 0 to 4 slots, up to 8 parts (some only for some bodies), 0 to 2 palettes.
 *
 * @param random - the source
 * @param n - the rig's number, for its ids
 * @returns the rig
 */
function randomRig(random: () => number, n: number): RigJson {
  const bodies = ["slim", "broad", "tall"].slice(0, Math.floor(random() * 4)).map((key) => ({ key, name: key, drawOrder: [] as string[] }));
  const slots = ["body", "hair", "hat", "coat"].slice(0, Math.floor(random() * 5)).map((key, at) => ({ key, name: key, required: at === 0 && random() < 0.5 }));
  const palettes = ["hair", "skin"].slice(0, Math.floor(random() * 3)).map((key) => ({
    key,
    name: key,
    source: ["#000000", "#ffffff"],
    ramps: [{ key: `${key}_a`, name: "A", colors: ["#111111", "#eeeeee"] }, { key: `${key}_b`, name: "B", colors: ["#222222", "#dddddd"] }],
  }));
  const parts: PartJson[] = [];
  const count = slots.length === 0 ? 0 : Math.floor(random() * 9);
  for (let at = 0; at < count; at++) {
    parts.push({
      id: id("01900000", n * 100 + at + 1),
      slot: one(slots, random).key,
      name: `Part ${String(at)}`,
      sheet: { asset: id("a0000000", n * 100 + at + 1) },
      bodyTypes: some(bodies.map((each) => each.key), random, 0.4),
      palettes: some(palettes.map((each) => each.key), random, 0.5),
    });
  }
  return { ...TOWN_RIG, bodyTypes: bodies, slots, parts, palettes, rules: [] };
}

/**
 * Lists the problems the server would find in a look; empty when it accepts it.
 *
 * @param look - the look
 * @returns the problems
 */
function lookProblems(look: LookJson): string[] {
  const problems: string[] = [];
  const recolors = "layered" in look ? look.layered.recolors : look.sheet.recolors;
  for (const [palette, ramp] of Object.entries(recolors)) {
    if (!isKey(palette) || !isKey(ramp)) problems.push(`recolor ${palette} -> ${ramp}`);
  }
  if ("layered" in look) {
    const layered = look.layered;
    if (!UUID.test(layered.rig.rig.document)) problems.push(`rig ${layered.rig.rig.document}`);
    if ("bodyType" in layered && (typeof layered.bodyType !== "string" || !isKey(layered.bodyType))) problems.push(`body ${JSON.stringify(layered.bodyType)}`);
    for (const [slot, choice] of Object.entries(layered.parts)) {
      if (!isKey(slot)) problems.push(`slot ${slot}`);
      if (!UUID.test(choice.part.part) || !UUID.test(choice.part.rig.document)) problems.push(`part ${JSON.stringify(choice)}`);
    }
  } else if (!UUID.test(look.sheet.sheet.asset) || !UUID.test(look.sheet.rig.rig.document)) {
    problems.push(`sheet ${JSON.stringify(look.sheet)}`);
  }
  return problems;
}

/**
 * Lists the problems the server would find in an appearance; empty when it accepts it.
 *
 * @param appearance - the appearance
 * @returns the problems
 */
function appearanceProblems(appearance: AppearanceJson): string[] {
  const problems = lookProblems(appearance.look);
  const ids = new Set<string>();
  for (const variant of appearance.variants) {
    if (!UUID.test(variant.id) || ids.has(variant.id)) problems.push(`variant id ${variant.id}`);
    ids.add(variant.id);
    if (variant.name.trim() === "") problems.push(`variant ${variant.id} has no name`);
    if (!Number.isInteger(variant.weight) || variant.weight < 1) problems.push(`variant ${variant.id} weight ${String(variant.weight)}`);
    problems.push(...lookProblems(variant.look).map((each) => `variant ${variant.id}: ${each}`));
  }
  return problems;
}

/**
 * Draws a random change, sometimes one that the studio must refuse.
 *
 * @param state - the state
 * @param rigs - the rigs by id
 * @param random - the source
 * @param counter - a counter for new ids
 * @returns the change
 */
function draw(state: StudioState, rigs: Readonly<Record<string, RigJson>>, random: () => number, counter: { n: number }): StudioAction {
  const targets: LookTarget[] = [null, ...state.appearance.variants.map((variant) => variant.id)];
  const target = one(targets, random);
  const look = lookOf(state.appearance, target);
  const rig = (look === undefined ? undefined : rigs[rigIdOf(look)]) ?? TOWN_RIG;
  const roll = random();
  if (roll < 0.28) {
    const slot = one([...rig.slots.map((each) => each.key), "cape"], random);
    const part = random() < 0.15 || rig.parts.length === 0 ? null : one(rig.parts, random).id;
    return { kind: "part", target, slot, part };
  }
  if (roll < 0.4) return { kind: "another", target };
  if (roll < 0.48) {
    const subject = one<LockSubject>(["body", ...rig.palettes.map((each) => `palette:${each.key}` as const), ...rig.slots.map((each) => `slot:${each.key}` as const)], random);
    return { kind: "lock", target, subject };
  }
  if (roll < 0.56) return { kind: "body", target, body: one([...rig.bodyTypes.map((each) => each.key), "giant", ""], random) };
  if (roll < 0.62) {
    const palette = rig.palettes.length === 0 ? "none" : one(rig.palettes, random).key;
    return { kind: "recolor", target, palette, ramp: random() < 0.3 ? null : `${palette}_${one(["a", "b"], random)}` };
  }
  if (roll < 0.66) return { kind: "toSheet", target, sheet: random() < 0.5 ? null : { asset: id("a1000000", counter.n++) } };
  if (roll < 0.7) return { kind: "toLayered", target };
  if (roll < 0.76) return { kind: "rig", target, rig: one(Object.keys(rigs), random) };
  if (roll < 0.8) return { kind: "keepUnderVariants", locked: random() < 0.5 };
  if (roll < 0.88) return { kind: "addVariant", variant: draftVariant(state.appearance, id("019a4f6e", counter.n++), random() < 0.1 ? " " : `Variant ${String(counter.n)}`) };
  if (roll < 0.95) return { kind: "variant", id: target ?? "none", name: random() < 0.2 ? "" : "Renamed", weight: Math.floor(random() * 4) };
  return { kind: "removeVariant", id: target ?? "none" };
}

/**
 * Runs one seeded sequence and checks every state against the server's rules.
 *
 * @param seed - the seed
 * @returns the appearances along the way, for the corpus
 */
function run(seed: number): AppearanceJson[] {
  const random = prng(seed);
  const count = 1 + Math.floor(random() * 3);
  const rigs: Record<string, RigJson> = {};
  for (let at = 0; at < count; at++) rigs[id("019a4f6f", seed * 10 + at)] = randomRig(random, seed * 10 + at);
  const ids = Object.keys(rigs);
  const first = one(ids, random);
  // Sometimes the rig is still being read when the person starts, and sometimes the look was stored before the body
  // rule held, with an empty body type: the studio must still only ever write valid looks.
  const starting = random() < 0.25 ? undefined : rigs[first];
  let appearance = startAppearance(first, starting);
  if (random() < 0.2) appearance = repairAppearance({ ...appearance, look: { layered: { ...("layered" in appearance.look ? appearance.look.layered : { rig: { rig: { document: first } }, parts: {}, locked: false, recolors: {} }), bodyType: "" } } });
  assert.deepEqual(appearanceProblems(appearance), [], `seed ${String(seed)}: the start is valid`);
  // The rig becomes known after the start for the sequences that started without it.
  const env: StudioEnv = { rig: (rig) => rigs[rig], random };
  let state = studioState(appearance);
  const seen: AppearanceJson[] = [state.appearance];
  const counter = { n: 1 };
  for (let step = 0; step < STEPS; step++) {
    const action = draw(state, rigs, random, counter);
    state = applyStudio(state, action, env);
    assert.deepEqual(appearanceProblems(state.appearance), [], `seed ${String(seed)}, step ${String(step)}: ${JSON.stringify(action)}`);
    // What is written is the JSON form: a property set to undefined must not survive as anything.
    assert.deepEqual(appearanceProblems(JSON.parse(JSON.stringify(state.appearance)) as AppearanceJson), []);
    if (step % 20 === 19) seen.push(state.appearance);
  }
  return seen;
}

for (const seed of RUN) {
  test(`every look the studio writes is one the server accepts, seed ${String(seed)} (${seedsTitle(RUN, SEEDS)})`, () => {
    run(seed);
  });
}

test("a look that names an empty body type is repaired when read, and the rest of it is kept", () => {
  const stored = {
    look: { layered: { rig: { rig: { document: id("019a4f6f", 1) } }, bodyType: "", parts: { body: { part: { rig: { document: id("019a4f6f", 1) }, part: id("01900000", 1) } } }, locked: true, recolors: { hair: "hair_a" } } },
    variants: [
      { id: id("019a4f6e", 1), name: "Winter", when: { all: [] }, precedence: 0, weight: 2, look: { layered: { rig: { rig: { document: id("019a4f6f", 1) } }, bodyType: "", parts: {}, locked: false, recolors: {} } } },
    ],
  } as unknown as AppearanceJson;
  const repaired = repairAppearance(stored);
  assert.deepEqual(appearanceProblems(repaired), []);
  assert.ok("layered" in repaired.look && !("bodyType" in repaired.look.layered));
  assert.deepEqual("layered" in repaired.look ? repaired.look.layered.parts : undefined, "layered" in stored.look ? stored.look.layered.parts : undefined);
  assert.equal("layered" in repaired.look ? repaired.look.layered.locked : undefined, true);
  assert.equal(repaired.variants[0]?.weight, 2);
  assert.equal(repaired.variants[0]?.name, "Winter");
  const valid = repairAppearance(repaired);
  assert.equal(valid, repaired, "a valid appearance comes back unchanged, as the same object");
});

test("a rig without body types gives a look without one, and the look editor's body choice never writes an empty one", () => {
  const rigId = id("019a4f6f", 2);
  const empty: RigJson = { ...TOWN_RIG, bodyTypes: [], slots: [], parts: [], palettes: [], rules: [] };
  const appearance = startAppearance(rigId, empty);
  assert.ok("layered" in appearance.look && !("bodyType" in appearance.look.layered));
  const unread = startAppearance(rigId, undefined);
  assert.ok("layered" in unread.look && !("bodyType" in unread.look.layered));
  const env: StudioEnv = { rig: () => empty, random: () => 0.5 };
  const after = applyStudio(studioState(appearance), { kind: "body", target: null, body: "" }, env);
  assert.deepEqual(appearanceProblems(after.appearance), []);
});

test("the looks of the shared corpus are the ones the studio writes now", () => {
  const corpus = { looks: [] as AppearanceJson[] };
  for (let seed = 1; seed <= CORPUS_SEEDS; seed++) corpus.looks.push(...run(seed));
  const text = `${JSON.stringify(corpus, null, 1)}\n`;
  if (process.env["PARISON_WRITE_LOOK_CORPUS"] === "1") writeFileSync(CORPUS, text);
  assert.equal(readFileSync(CORPUS, "utf8"), text, "the corpus is out of date: run this test with PARISON_WRITE_LOOK_CORPUS=1");
});
