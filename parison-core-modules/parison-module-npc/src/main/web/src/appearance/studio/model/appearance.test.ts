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
 * Checks the studio's changes one by one: each touches only what it names, "Try another look" keeps what is locked,
 * switching kinds or rigs and back restores the parts, and variants never change the usual look. The preview's frames,
 * composition and rules in words are checked against the shared draw list.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { drawList } from "../../compose/compose.ts";
import type { LayeredJson, LookJson, RigJson } from "../../compose/compose.ts";

import { applyStudio, canTryAnother, draftVariant, startAppearance, studioState } from "./appearance.ts";
import type { AppearanceJson, StudioAction, StudioEnv, StudioState } from "./appearance.ts";
import { PART, RIG_ID, SMALL_RIG, SMALL_RIG_ID, TOWN_RIG } from "./fixtures.ts";
import { argbOf, bytesOf, composeFrame, cut, framesOf, previewLook, rulesAtWork } from "./preview.ts";

/**
 * Makes an environment over the two fixture rigs with a fixed sequence of chance.
 *
 * @param rolls - the numbers chance gives, repeated
 * @returns the environment
 */
function env(rolls: readonly number[] = [0.5]): StudioEnv {
  let next = 0;
  const rigs: Record<string, RigJson> = { [RIG_ID]: TOWN_RIG, [SMALL_RIG_ID]: SMALL_RIG };
  return { rig: (id) => rigs[id], random: () => rolls[next++ % rolls.length] ?? 0 };
}

/**
 * Applies changes in order.
 *
 * @param state - the start
 * @param actions - the changes
 * @returns the end
 */
function run(state: StudioState, ...actions: StudioAction[]): StudioState {
  return actions.reduce((current, action) => applyStudio(current, action, env()), state);
}

/**
 * Returns the usual look's parts as slot to part id.
 *
 * @param appearance - the appearance
 * @returns the parts
 */
function parts(appearance: AppearanceJson): Record<string, string> {
  return partIds(appearance.look);
}

/**
 * Returns a look's parts as slot to part id.
 *
 * @param look - the look
 * @returns the parts, empty for a sheet
 */
function partIds(look: LookJson): Record<string, string> {
  return "layered" in look ? Object.fromEntries(Object.entries(look.layered.parts).map(([slot, choice]) => [slot, choice.part.part])) : {};
}

/**
 * A first look: the slim body, long hair.
 *
 * @returns the state
 */
function mira(): StudioState {
  return run(studioState(startAppearance(RIG_ID, TOWN_RIG)), { kind: "part", target: null, slot: "hair", part: PART.longHair });
}

test("a first look fills the required body with the first part that fits", () => {
  assert.deepEqual(parts(startAppearance(RIG_ID, TOWN_RIG)), { body: PART.body });
});

test("choosing a part changes that slot only and keeps a slot the rig no longer has", () => {
  const stored: AppearanceJson = {
    look: {
      layered: {
        rig: { rig: { document: RIG_ID } },
        bodyType: "slim",
        parts: { body: { part: { rig: { document: RIG_ID }, part: PART.body } }, cape: { part: { rig: { document: RIG_ID }, part: "gone" } } },
        locked: false,
        recolors: {},
      },
    },
    variants: [],
  };
  const after = run(studioState(stored), { kind: "part", target: null, slot: "hat", part: PART.hood });
  assert.deepEqual(parts(after.appearance), { body: PART.body, cape: "gone", hat: PART.hood });
});

test("a part of another slot, an unknown part or one that does not fit the body is refused", () => {
  const before = mira();
  assert.equal(run(before, { kind: "part", target: null, slot: "hat", part: PART.coat }), before);
  assert.equal(run(before, { kind: "part", target: null, slot: "hat", part: "nope" }), before);
  assert.equal(run(before, { kind: "part", target: null, slot: "body", part: PART.broadBody }), before);
});

test("another body type keeps every part, also one that no longer fits", () => {
  const after = run(mira(), { kind: "body", target: null, body: "broad" });
  assert.deepEqual(parts(after.appearance), { body: PART.body, hair: PART.longHair });
});

test("try another look keeps a locked hat, a locked body type and a locked palette", () => {
  let state = run(
    mira(),
    { kind: "part", target: null, slot: "hat", part: PART.strawHat },
    { kind: "recolor", target: null, palette: "hair", ramp: "ash" },
    { kind: "lock", target: null, subject: "slot:hat" },
    { kind: "lock", target: null, subject: "body" },
    { kind: "lock", target: null, subject: "palette:hair" },
  );
  for (let round = 0; round < 30; round++) {
    state = applyStudio(state, { kind: "another", target: null }, env([round / 30, 0.99, 0.01, 0.7]));
    const look = (state.appearance.look as { layered: LayeredJson }).layered;
    assert.equal(look.parts["hat"]?.part.part, PART.strawHat);
    assert.equal(look.bodyType, "slim");
    assert.equal(look.recolors["hair"], "ash");
    assert.ok(look.parts["body"] !== undefined, "the required body always has a part");
    for (const [slot, choice] of Object.entries(look.parts)) {
      const part = TOWN_RIG.parts.find((each) => each.id === choice.part.part);
      assert.equal(part?.slot, slot);
      assert.ok(part.bodyTypes.length === 0 || part.bodyTypes.includes(look.bodyType));
    }
  }
});

test("try another look draws a body type every locked part fits", () => {
  let state = run(mira(), { kind: "part", target: null, slot: "coat", part: PART.scarf }, { kind: "lock", target: null, subject: "slot:coat" });
  for (let round = 0; round < 20; round++) {
    state = applyStudio(state, { kind: "another", target: null }, env([round / 20]));
    assert.equal((state.appearance.look as { layered: LayeredJson }).layered.bodyType, "slim");
  }
});

test("try another look on a variant changes only the slots the variant changes", () => {
  const variant = draftVariant(mira().appearance, "019a4f6e-0000-7000-8000-0000000000a1", "Winter");
  let state = run(mira(), { kind: "addVariant", variant });
  assert.equal(canTryAnother(state, variant.id, env()), false);
  state = run(state, { kind: "part", target: variant.id, slot: "coat", part: PART.coat });
  assert.equal(canTryAnother(state, variant.id, env()), true);
  for (let round = 0; round < 10; round++) {
    state = applyStudio(state, { kind: "another", target: variant.id }, env([round / 10]));
    assert.deepEqual(Object.keys(partIds(state.appearance.variants[0]?.look ?? state.appearance.look)), ["coat"]);
  }
  assert.deepEqual(parts(state.appearance), { body: PART.body, hair: PART.longHair });
});

test("switching to one drawn sheet and back restores the parts", () => {
  const before = mira();
  const sheet = run(before, { kind: "toSheet", target: null, sheet: { asset: "a0000000-0000-4000-8000-0000000000ff" } });
  assert.ok("sheet" in sheet.appearance.look);
  const back = run(sheet, { kind: "toLayered", target: null });
  assert.deepEqual(back.appearance.look, before.appearance.look);
  const again = run(back, { kind: "toSheet", target: null, sheet: null });
  assert.deepEqual(again.appearance.look, sheet.appearance.look);
});

test("switching to a sheet without a file and without a remembered sheet changes nothing", () => {
  const before = mira();
  assert.equal(run(before, { kind: "toSheet", target: null, sheet: null }), before);
});

test("switching the rig and back restores the parts", () => {
  const before = mira();
  const small = run(before, { kind: "rig", target: null, rig: SMALL_RIG_ID });
  assert.deepEqual(parts(small.appearance), { body: SMALL_RIG.parts[0]?.id });
  const back = run(small, { kind: "rig", target: null, rig: RIG_ID });
  assert.deepEqual(back.appearance.look, before.appearance.look);
});

test("variants are added, changed and removed without touching the usual look", () => {
  const before = mira();
  const variant = draftVariant(before.appearance, "019a4f6e-0000-7000-8000-0000000000a1", "Winter");
  let state = run(before, { kind: "addVariant", variant });
  state = run(state, { kind: "variant", id: variant.id, precedence: 2, weight: 3, name: "Deep winter" });
  assert.deepEqual(state.appearance.variants[0], { ...variant, precedence: 2, weight: 3, name: "Deep winter" });
  assert.equal(run(state, { kind: "variant", id: variant.id, weight: 0 }), state);
  assert.equal(run(state, { kind: "variant", id: variant.id, name: "  " }), state);
  assert.equal(run(state, { kind: "addVariant", variant }), state, "the same id is not added twice");
  state = run(state, { kind: "removeVariant", id: variant.id });
  assert.deepEqual(state.appearance.variants, []);
  assert.deepEqual(state.appearance.look, before.appearance.look);
});

test("a variant's slot set back to the usual look is no longer its own", () => {
  const variant = draftVariant(mira().appearance, "019a4f6e-0000-7000-8000-0000000000a1", "Winter");
  let state = run(mira(), { kind: "addVariant", variant }, { kind: "part", target: variant.id, slot: "hat", part: PART.hood });
  assert.deepEqual(partIds(state.appearance.variants[0]?.look ?? mira().appearance.look), { hat: PART.hood });
  state = run(state, { kind: "part", target: variant.id, slot: "hat", part: null });
  assert.deepEqual(partIds(state.appearance.variants[0]?.look ?? mira().appearance.look), {});
});

test("the preview of a variant lays its parts over the usual look", () => {
  const variant = draftVariant(mira().appearance, "019a4f6e-0000-7000-8000-0000000000a1", "Winter");
  const state = run(mira(), { kind: "addVariant", variant }, { kind: "part", target: variant.id, slot: "coat", part: PART.coat });
  assert.deepEqual(partIds(previewLook(state.appearance, variant.id)), { body: PART.body, hair: PART.longHair, coat: PART.coat });
  assert.deepEqual(previewLook(state.appearance, null), state.appearance.look);
});

test("every frame of every direction comes with its duration", () => {
  assert.deepEqual(
    framesOf(TOWN_RIG, "idle", "left").map((frame) => [frame.index, frame.rect.x, frame.rect.y, frame.duration]),
    [
      [0, 8, 0, 500],
      [1, 12, 0, 250],
    ],
  );
  assert.deepEqual(framesOf(TOWN_RIG, "walk", "left"), []);
  assert.deepEqual(framesOf(TOWN_RIG, "walk", "up").map((frame) => frame.duration), [100, 120, 140]);
});

test("a composed frame follows the shared draw list: the hood hides the hair", () => {
  const state = run(mira(), { kind: "part", target: null, slot: "hat", part: PART.hood });
  const layers = drawList(TOWN_RIG, state.appearance.look);
  const read: string[] = [];
  const rect = { x: 0, y: 0, width: 1, height: 1 };
  const frame = composeFrame(rect, layers, (layer) => {
    read.push(layer.slot ?? "sheet");
    return Uint32Array.of(layer.slot === "hat" ? 0xff0000ff : 0xffff0000);
  });
  assert.deepEqual(read, ["body", "hat"]);
  assert.equal(frame[0], 0xff0000ff);
});

test("a composed frame recolors before laying over", () => {
  const state = run(mira(), { kind: "recolor", target: null, palette: "hair", ramp: "auburn" });
  const layers = drawList(TOWN_RIG, state.appearance.look).filter((layer) => layer.slot === "hair");
  const frame = composeFrame({ x: 0, y: 0, width: 1, height: 1 }, layers, () => Uint32Array.of(0xff101010));
  assert.equal(frame[0], 0xff7a2e12);
});

test("rules at work are told in words", () => {
  const hood = run(mira(), { kind: "part", target: null, slot: "hat", part: PART.hood });
  assert.deepEqual(
    rulesAtWork(TOWN_RIG, (hood.appearance.look as { layered: LayeredJson }).layered).map((rule) => [rule.by, rule.hides, rule.swaps]),
    [["Hood", ["Hair"], []]],
  );
  const straw = run(mira(), { kind: "part", target: null, slot: "hat", part: PART.strawHat });
  assert.deepEqual(
    rulesAtWork(TOWN_RIG, (straw.appearance.look as { layered: LayeredJson }).layered).map((rule) => [rule.by, rule.hides, rule.swaps]),
    [["Straw hat", [], [{ from: "Long hair", to: "Short hair" }]]],
  );
  assert.deepEqual(rulesAtWork(TOWN_RIG, (mira().appearance.look as { layered: LayeredJson }).layered), []);
});

test("canvas bytes and compositor words convert both ways without loss", () => {
  const bytes = new Uint8ClampedArray([0x11, 0x22, 0x33, 0x44, 0xff, 0x00, 0x80, 0xff]);
  const words = argbOf(bytes);
  assert.deepEqual([...words], [0x44112233, 0xffff0080]);
  assert.deepEqual([...bytesOf(words)], [...bytes]);
});

test("a frame is cut out of the sheet, and what lies outside the sheet stays transparent", () => {
  const sheet = Uint32Array.from([1, 2, 3, 4, 5, 6]);
  assert.deepEqual([...cut(sheet, 3, { x: 1, y: 0, width: 2, height: 2 })], [2, 3, 5, 6]);
  assert.deepEqual([...cut(sheet, 3, { x: 2, y: 1, width: 2, height: 2 })], [6, 0, 0, 0]);
});
