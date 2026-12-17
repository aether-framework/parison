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
 * Tests the edits of the story's head: an answer is stored once and never lost by choosing a shape, and nothing in use
 * is removed.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { StoryJson } from "../api.ts";
import { QUESTIONS, SHAPES } from "../catalog.ts";
import { choicesOf } from "../testing/random.ts";

import { EMPTY_POINT } from "./points.ts";
import type { StoryPoint } from "./points.ts";
import { addThread, answerOf, answerSlot, askSlotLater, chooseShape, earlierSlots, editThread, EMPTY_STORY, isAnswered, openQuestions, removeSlot, removeThread, setAnswer, slotsOf, slotState } from "./story.ts";

/**
 * Makes ids that never repeat within a test.
 *
 * @returns the maker
 */
function ids(): () => string {
  let next = 0;
  return () => `s${String((next += 1))}`;
}

/**
 * Lists every text a person wrote, sorted, doubles included.
 *
 * @param story - the story
 * @returns the texts
 */
function written(story: StoryJson): readonly string[] {
  return [...story.slots.map((slot) => slot.answer), ...QUESTIONS.map((question) => answerOf(story, question.id))].filter((text) => text !== "").sort();
}

/**
 * Plays a seeded run of choosing shapes and answering, and checks that choosing loses nothing.
 *
 * @param seed - the seed
 * @param choose - the choice under test
 * @throws AssertionError if a text is gone after choosing a shape
 */
function play(seed: number, choose: typeof chooseShape): void {
  const choices = choicesOf(seed);
  const newId = ids();
  let story: StoryJson = EMPTY_STORY;
  for (let step = 0; step < 40; step += 1) {
    const label = `seed ${String(seed)}, step ${String(step)}`;
    if (story.slots.length === 0 || choices.chance(0.4)) {
      const shape = choices.pick(SHAPES);
      const before = written(story);
      story = choose(story, shape, newId);
      assert.deepEqual(written(story), before, `${label}: ${shape.id} keeps every text`);
      assert.equal(slotsOf(story, shape).length, shape.slots.length, `${label}: every slot of ${shape.id} is there`);
    } else if (choices.chance(0.7)) {
      story = answerSlot(story, choices.pick(story.slots).id, `answer ${String(step)}`);
    } else {
      story = setAnswer(story, choices.pick(QUESTIONS).id, `first ${String(step)}`);
    }
    const visible = [...SHAPES.filter((shape) => shape.id === story.shape).flatMap((shape) => slotsOf(story, shape)), ...earlierSlots(story, SHAPES, [])];
    for (const slot of story.slots) {
      assert.equal(visible.filter((entry) => entry.slot.id === slot.id && slot.answer !== "").length, slot.answer === "" ? 0 : 1, `${label}: the answer of ${slot.shapeSlot} is shown once`);
    }
  }
}

const SEEDS = seedRange(1, 500, 80);

test(`choosing a shape never loses an answer, ${seedsTitle(SEEDS, 500)}`, () => {
  for (const seed of SEEDS) play(seed, chooseShape);
});

test("the run above notices a choice that begins with empty slots", () => {
  const clearing: typeof chooseShape = (story, shape, newId) => chooseShape({ ...story, slots: [] }, shape, newId);

  assert.throws(() => {
    for (const seed of SEEDS) play(seed, clearing);
  }, assert.AssertionError);
});

test("the answer to a first question is stored in one place only", () => {
  for (const question of QUESTIONS) {
    const story = setAnswer(EMPTY_STORY, question.id, "a lighthouse");

    assert.equal(answerOf(story, question.id), "a lighthouse");
    assert.equal(JSON.stringify(story).split("a lighthouse").length, 2, question.id);
    assert.equal(setAnswer(story, question.id, "a lighthouse"), story, "the same again changes nothing");
  }
  assert.equal(setAnswer(EMPTY_STORY, "setting", "a lighthouse").setting, "a lighthouse");
  assert.equal(setAnswer(EMPTY_STORY, "lead", "Juno").answers["lead"], "Juno");
  assert.equal(answerOf(EMPTY_STORY, "constructor"), "", "a key every object has is no answer");
});

test("a question counts as answered once there is more than white space", () => {
  const story = setAnswer(setAnswer(EMPTY_STORY, "setting", " \n"), "lead", "Juno");

  assert.equal(isAnswered(story, "setting"), false);
  assert.deepEqual(openQuestions(story, QUESTIONS).map((question) => question.id), ["setting", "opposition", "logline", "change", "ending"]);
});

test("an edit keeps what a newer version wrote", () => {
  const newer = { ...EMPTY_STORY, tone: "dry", answers: { genre: "Rätsel" }, slots: [{ id: "x", shapeSlot: "act-9", answer: "", state: "parked", color: 3 }] } as unknown as StoryJson;
  const [spine] = SHAPES;
  assert.ok(spine);
  const story = answerSlot(chooseShape(setAnswer(newer, "lead", "Juno"), spine, ids()), "x", "kept");

  assert.equal((story as StoryJson & { tone: string }).tone, "dry");
  assert.deepEqual(story.answers, { genre: "Rätsel", lead: "Juno" });
  assert.deepEqual(story.slots[0], { id: "x", shapeSlot: "act-9", answer: "kept", state: "parked", color: 3 });
  assert.equal(slotState({ id: "x", shapeSlot: "act-9", answer: " ", state: "parked" }), "parked");
});

test("a slot with an answer is filled, whatever was put off at the same moment", () => {
  const [spine] = SHAPES;
  assert.ok(spine);
  const story = chooseShape(EMPTY_STORY, spine, ids());
  const id = story.slots[0]?.id ?? "";
  const states = (changed: StoryJson): string | undefined => changed.slots.map(slotState)[0];

  assert.equal(states(story), "open");
  assert.equal(states(askSlotLater(story, id, true)), "ask-later");
  assert.equal(states(askSlotLater(askSlotLater(story, id, true), id, false)), "open");
  assert.equal(states(answerSlot(askSlotLater(story, id, true), id, "The bell rings")), "filled");
  assert.equal(states(askSlotLater(answerSlot(story, id, "The bell rings"), id, true)), "filled");
  assert.equal(answerSlot(story, "gone", "x"), story);
});

test("a slot chosen twice at once is shown twice, each with its answer", () => {
  const [spine] = SHAPES;
  assert.ok(spine);
  const mine = chooseShape(EMPTY_STORY, spine, ids());
  const both = { ...mine, slots: [...mine.slots, { id: "theirs", shapeSlot: spine.slots[0]?.id ?? "", answer: "The bell", state: "open" as const }] };

  assert.equal(slotsOf(both, spine).length, spine.slots.length + 1);
  assert.equal(slotsOf(both, spine)[1]?.slot.answer, "The bell");
});

/**
 * Makes a point in a slot and on a thread.
 *
 * @param id - its document id
 * @param slotId - the slot
 * @param threads - the threads
 * @returns the point
 */
function pointIn(id: string, slotId: string, ...threads: string[]): StoryPoint {
  return { id, content: { ...EMPTY_POINT, title: id, slotId, threads: threads.map((thread) => ({ id: thread })) } };
}

test("a slot or a thread in use stays, and the points that use it are named in order", () => {
  const [spine] = SHAPES;
  assert.ok(spine);
  const thread = { id: "t1", name: "The key", color: "", question: "" };
  const story = answerSlot(addThread(chooseShape(EMPTY_STORY, spine, ids()), thread), "s2", "The bell");
  const points = [pointIn("p2", "s1", "t1"), pointIn("p1", "", "t1"), pointIn("p3", "s1")];

  assert.deepEqual(removeSlot(story, "s1", points), { kind: "inUse", points: [points[0], points[2]], answered: false });
  assert.deepEqual(removeSlot(story, "s2", points), { kind: "inUse", points: [], answered: true });
  assert.deepEqual(removeThread(story, "t1", points), { kind: "inUse", points: [points[1], points[0]], answered: false });
  const slot = removeSlot(story, "s3", points);
  assert.ok(slot.kind === "removed" && slot.story.slots.length === story.slots.length - 1);
  const gone = removeThread(story, "t1", []);
  assert.ok(gone.kind === "removed" && gone.story.threads.length === 0);
});

test("a slot of an earlier shape is listed while a point stands in it", () => {
  const [spine, acts] = SHAPES;
  assert.ok(spine && acts);
  const story = chooseShape(chooseShape(EMPTY_STORY, spine, ids()), acts, ids());

  assert.deepEqual(earlierSlots(story, SHAPES, []), []);
  assert.deepEqual(earlierSlots(story, SHAPES, [pointIn("p1", story.slots[0]?.id ?? "")]).map((entry) => entry.entry?.id), [spine.slots[0]?.id]);
});

test("editing a thread changes it alone", () => {
  const story = addThread(addThread(EMPTY_STORY, { id: "t1", name: "", color: "", question: "" }), { id: "t2", name: "Debt", color: "", question: "" });

  assert.deepEqual(editThread(story, "t1", { name: "The key" }).threads.map((thread) => thread.name), ["The key", "Debt"]);
  assert.equal(editThread(story, "t2", { name: "Debt" }), story);
  assert.equal(editThread(story, "gone", { name: "x" }), story);
});
