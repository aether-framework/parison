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
 * Tests the rig editor's edits, its guard and its problems one by one: each edit keeps the rig storable, refuses what
 * the server would refuse, and takes away only what it names; the guard asks before work goes.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import type { RigJson } from "../../appearance/compose/compose.ts";
import { PART, TOWN_RIG } from "../../appearance/studio/model/fixtures.ts";
import { parseRig, rigMatchArray } from "../document.ts";

import { commitRig, lostPlaces } from "./guard.ts";
import { placeOfPath, rigProblems, sheetColumns, sheetProblem } from "./problems.ts";
import {
  addAnimation,
  addPart,
  addSlot,
  hasStandard,
  hiddenBy,
  keyFrom,
  nextFreeFrame,
  removeDirection,
  removePart,
  removeSlot,
  renameSlot,
  setAnimation,
  setColumns,
  setFoot,
  setFrameSize,
  setHides,
  startStandard,
  toggleAnimationDirection,
  violation,
  wholeNumber,
} from "./rig.ts";

/** A rig as the server makes a new one. */
const FRESH: RigJson = parseRig({ frameWidth: 32, frameHeight: 32, columns: 1, foot: { x: 16, y: 31, width: 1, height: 1 } });

/** The standard names, in English. */
const NAMES = { directions: { down: "Down", left: "Left", right: "Right", up: "Up" }, animations: { idle: "Idle", walk: "Walk" } } as const;

/** A stable id for new rules and parts. */
const ID = "01900000-0000-7000-8000-0000000000ff";

/** A second stable id. */
const ID2 = "01900000-0000-7000-8000-0000000000fe";

/** No place is aimed at. */
const NONE = new Set<never>();

test("the town rig and a fresh rig are storable", () => {
  assert.equal(violation(TOWN_RIG), null);
  assert.equal(violation(FRESH), null);
});

test("keys come from names, stay distinct and fall back for names without Latin letters", () => {
  assert.equal(keyFrom("Walk", [], "animation"), "walk");
  assert.equal(keyFrom("Straße links", [], "direction"), "strasse_links");
  assert.equal(keyFrom("Walk", ["walk"], "animation"), "walk_2");
  assert.equal(keyFrom("歩く", [], "animation"), "animation_1");
  assert.equal(keyFrom("歩く", ["animation_1"], "animation"), "animation_2");
  assert.equal(keyFrom("3 Hüte", [], "slot"), "hute");
});

test("whole numbers are read in their range only", () => {
  assert.equal(wholeNumber(" 48 ", 1, 4096), 48);
  assert.equal(wholeNumber("0", 1, 4096), undefined);
  assert.equal(wholeNumber("4.5", 1, 4096), undefined);
  assert.equal(wholeNumber("-1", 0, 10), undefined);
  assert.equal(wholeNumber("", 0, 10), undefined);
});

test("the standard start adds four directions, Idle and Walk, and only what is missing", () => {
  const rig = startStandard(FRESH, NAMES);
  assert.deepEqual(rig.directions.map((each) => each.key), ["down", "left", "right", "up"]);
  assert.deepEqual(rig.animations.map((each) => [each.key, each.first, each.frames, each.directions.length]), [
    ["idle", 0, 4, 4],
    ["walk", 16, 4, 4],
  ]);
  assert.ok(hasStandard(rig));
  assert.equal(startStandard(rig, NAMES), rig);
  assert.equal(violation(rig), null);
});

test("a resized frame moves a foot at its default place and keeps one that was placed", () => {
  const moved = setFrameSize(FRESH, 48, 48);
  assert.deepEqual(moved.foot, { x: 24, y: 47, width: 1, height: 1 });
  const placed = setFrameSize(setFoot(FRESH, { x: 10, y: 20 }), 48, 48);
  assert.deepEqual(placed.foot, { x: 10, y: 20, width: 1, height: 1 });
  assert.equal(setFrameSize(FRESH, 0, 48), FRESH);
  assert.equal(setFrameSize(FRESH, 5000, 48), FRESH);
});

test("animations refuse what the server refuses and keep the timings of frames that stay", () => {
  let rig = startStandard(FRESH, NAMES);
  rig = setAnimation(rig, "walk", { duration: 90 });
  rig = setAnimation(rig, "walk", { frames: 6 });
  const walk = rig.animations.find((each) => each.key === "walk");
  assert.deepEqual(walk?.durations, [90, 90, 90, 90, 90, 90]);
  assert.equal(setAnimation(rig, "walk", { frames: 0 }), rig);
  assert.equal(setAnimation(rig, "walk", { first: 65_535 }), rig);
  assert.equal(setAnimation(rig, "walk", { name: "  " }), rig);
  assert.equal(violation(rig), null);
  assert.equal(addAnimation(FRESH, "Run"), FRESH, "no direction yet, nothing to face");
  assert.equal(addAnimation(rig, "Walk", "walk"), rig, "the key is taken");
});

test("an animation keeps its last direction", () => {
  const rig = removeDirection(removeDirection(removeDirection(startStandard(FRESH, NAMES), "left"), "right"), "up");
  assert.equal(toggleAnimationDirection(rig, "idle", "down"), rig);
});

test("a new animation starts after the frames every other one uses", () => {
  const rig = startStandard(FRESH, NAMES);
  assert.equal(nextFreeFrame(rig), 32);
  const run = addAnimation(rig, "Run").animations.at(-1);
  assert.equal(run?.first, 32);
});

test("removing a direction takes it from the animations and the animations facing only it", () => {
  const one = removeDirection(removeDirection(removeDirection(startStandard(FRESH, NAMES), "left"), "right"), "up");
  const none = removeDirection(one, "down");
  assert.deepEqual(none.animations, []);
  assert.equal(violation(none), null);
});

test("the first slot brings a body, and a renamed slot keeps its key", () => {
  const rig = addSlot(FRESH, "Hair", "Everyone");
  assert.deepEqual(rig.bodyTypes, [{ key: "standard", name: "Everyone", drawOrder: [] }]);
  assert.deepEqual(rig.slots, [{ key: "hair", name: "Hair", required: false }]);
  assert.deepEqual(renameSlot(rig, "hair", "Haare").slots, [{ key: "hair", name: "Haare", required: false }]);
  assert.equal(addSlot(addSlot(rig, "Hat", "x"), "Hut", "x").bodyTypes.length, 1);
});

test("removing a part never turns a rule for that part into one for any part", () => {
  const rig = removePart(TOWN_RIG, PART.hood);
  assert.ok(!rig.rules.some((each) => each.name === "A hood covers the hair"));
  const noLong = removePart(TOWN_RIG, PART.longHair);
  assert.ok(!noLong.rules.some((each) => each.parts.length === 0 && Object.keys(each.swaps).length === 0 && each.hides.length === 0));
  assert.ok(!JSON.stringify(noLong.rules).includes(PART.longHair));
  assert.equal(violation(noLong), null);
});

test("removing a slot takes its parts, its rules and every mention of it", () => {
  const rig = setHides(TOWN_RIG, "hat", ["hair"], ID, "Hat hides Hair");
  const gone = removeSlot(rig, "hair");
  assert.ok(!gone.parts.some((each) => each.slot === "hair"));
  assert.ok(gone.rules.every((each) => !each.hides.includes("hair")));
  assert.ok(gone.bodyTypes.every((each) => !each.drawOrder.includes("hair")));
  assert.equal(violation(gone), null);
});

test("a slot's hide rule is made with the first hidden slot and goes with the last, other rules untouched", () => {
  const made = setHides(TOWN_RIG, "coat", ["hair"], ID, "Coat hides Hair");
  assert.deepEqual(hiddenBy(made, "coat"), ["hair"]);
  assert.equal(made.rules.length, TOWN_RIG.rules.length + 1);
  const cleared = setHides(made, "coat", [], ID2, "x");
  assert.deepEqual(cleared.rules, TOWN_RIG.rules);
  assert.equal(setHides(TOWN_RIG, "coat", ["coat"], ID, "x"), TOWN_RIG, "a slot never hides itself");
});

test("a part is added only to a slot that is there, with a stable id", () => {
  const sheet = { asset: "a0000000-0000-4000-8000-000000000009" };
  assert.equal(addPart(TOWN_RIG, "boots", { id: ID, name: "Boots", sheet }), TOWN_RIG);
  assert.equal(addPart(TOWN_RIG, "hat", { id: "nope", name: "Cap", sheet }), TOWN_RIG);
  assert.equal(addPart(TOWN_RIG, "hat", { id: PART.hood, name: "Cap", sheet }), TOWN_RIG);
  assert.equal(addPart(TOWN_RIG, "hat", { id: ID, name: "Cap", sheet }).parts.length, TOWN_RIG.parts.length + 1);
});

test("the guard asks before a part, an animation or a slot with parts goes, and not before what was aimed at", () => {
  const ask = commitRig(TOWN_RIG, removePart(TOWN_RIG, PART.coat), NONE, false);
  assert.deepEqual(ask, { kind: "ask", lost: [`part:${PART.coat}`] });
  const done = commitRig(TOWN_RIG, removePart(TOWN_RIG, PART.coat), NONE, new Set([`part:${PART.coat}` as const]));
  assert.equal(done.kind, "done");
  const bare = addSlot(TOWN_RIG, "Boots", "x");
  assert.equal(commitRig(bare, removeSlot(bare, "boots"), NONE, false).kind, "done", "a slot without parts goes without a question");
  const walking = startStandard(FRESH, NAMES);
  const drop = commitRig(walking, removeDirection(walking, "left"), new Set(["direction:left" as const]), false);
  assert.equal(drop.kind, "ask", "the animations facing it lose frames");
});

test("the guard drops an edit that would take more than was agreed", () => {
  const agreed = new Set([`part:${PART.coat}` as const]);
  const both = removePart(removePart(TOWN_RIG, PART.coat), PART.scarf);
  assert.deepEqual(commitRig(TOWN_RIG, both, NONE, agreed), { kind: "unchanged" });
  assert.deepEqual(lostPlaces(TOWN_RIG, both), [`part:${PART.coat}`, `part:${PART.scarf}`]);
});

test("the guard never lets an unstorable rig through", () => {
  const broken = { ...TOWN_RIG, frameWidth: 0 };
  assert.deepEqual(commitRig(TOWN_RIG, broken, NONE, false), { kind: "unchanged" });
});

test("problems sit at their element", () => {
  const rig: RigJson = { ...startStandard(FRESH, NAMES), foot: { x: 40, y: 0, width: 1, height: 1 } };
  const found = rigProblems(rig);
  assert.deepEqual(found.map((each) => [each.place, each.code]), [["foot", "footOutside"]]);
  const overlap = setAnimation(rig, "walk", { first: 2 });
  assert.ok(rigProblems(overlap).some((each) => each.place === "animation:walk" && each.code === "sharedFrames"));
  const required = { ...TOWN_RIG, parts: TOWN_RIG.parts.filter((each) => each.slot !== "body") };
  assert.ok(rigProblems(required).some((each) => each.place === "slot:body" && each.code === "requiredEmpty"));
});

test("a part's sheet is checked against the frames the animations use", () => {
  const part = TOWN_RIG.parts[0];
  assert.ok(part !== undefined);
  assert.equal(sheetProblem(TOWN_RIG, part, undefined), undefined);
  assert.equal(sheetProblem(TOWN_RIG, part, null)?.code, "sheetMissing");
  assert.equal(sheetProblem(TOWN_RIG, part, { width: 16, height: 16 }), undefined);
  assert.equal(sheetProblem(TOWN_RIG, part, { width: 8, height: 8 })?.code, "sheetSmall");
  assert.equal(sheetProblem(TOWN_RIG, part, { width: 18, height: 16 })?.code, "sheetUneven");
});

test("a sheet drawn with more frames per row than the rig reads is recognized, and only when every frame fits that way", () => {
  const part = TOWN_RIG.parts[0];
  assert.ok(part !== undefined);
  const oneWide = { ...TOWN_RIG, columns: 1 };
  // Sixteen 4 × 4 frames drawn four across: too short for one per row, whole when read four per row.
  assert.equal(sheetColumns(oneWide, { width: 16, height: 16 }), 4);
  const layout = sheetProblem(oneWide, part, { width: 16, height: 16 });
  assert.equal(layout?.code, "sheetLayout");
  assert.equal(layout?.severity, "problem");
  assert.deepEqual(layout?.params, { width: 16, height: 16, columns: 4, rows: 4, current: 1 });
  // Read as drawn, the same sheet fits.
  assert.equal(sheetProblem(setColumns(oneWide, 4), part, { width: 16, height: 16 }), undefined);
  // Wider than the rig reads but tall enough either way: worth a look, not a block.
  const wide = sheetProblem(TOWN_RIG, part, { width: 32, height: 16 });
  assert.equal(wide?.code, "sheetLayout");
  assert.equal(wide?.severity, "notice");
  assert.equal(wide?.params["columns"], 8);
  // No whole number of frames across, or still too short when read as drawn: no offer, the plain problem stays.
  assert.equal(sheetColumns(oneWide, { width: 18, height: 16 }), undefined);
  assert.equal(sheetColumns(oneWide, { width: 8, height: 8 }), undefined);
  const small = sheetProblem(oneWide, part, { width: 8, height: 8 });
  assert.equal(small?.code, "sheetSmall");
  assert.deepEqual(small?.params, { width: 8, height: 8, neededWidth: 4, neededHeight: 56, columns: 1, frameWidth: 4, frameHeight: 4 });
  // More frames across than a rig can read is never offered.
  assert.equal(sheetColumns(oneWide, { width: 4 * 257, height: 4 }), undefined);
});

test("a server problem's path finds its field", () => {
  assert.equal(placeOfPath("/foot"), "foot");
  assert.equal(placeOfPath(`/parts/{${PART.coat}}/sheet`), `part:${PART.coat}`);
  assert.equal(placeOfPath("/rules/{x}"), "rules");
  assert.equal(placeOfPath("/whatever"), undefined);
});

test("reading a rig fills missing lists and keeps what it does not know", () => {
  const read = parseRig({ frameWidth: 8, frameHeight: 8, columns: 2, foot: { x: 4, y: 7, width: 1, height: 1 }, future: { a: 1 } });
  assert.deepEqual(read.slots, []);
  assert.deepEqual((read as unknown as { future: unknown }).future, { a: 1 });
  assert.throws(() => parseRig([]));
  assert.deepEqual(rigMatchArray(["slots"]), { key: "key" });
  assert.equal(rigMatchArray(["parts"]), undefined);
  assert.equal(rigMatchArray(["animations", { id: "walk" }, "directions"]), undefined);
});
