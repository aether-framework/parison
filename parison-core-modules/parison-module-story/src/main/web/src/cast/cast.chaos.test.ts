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
 * Seeded runs of two people at once in the first answers with picked characters, in copied parts, and in the arc of one
 * character. The runs are shown to notice a fault by three planted ones.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { ArcJson, StoryJson } from "../api.ts";
import { SHAPES } from "../catalog.ts";
import { answerArc, ARC_QUESTIONS, EMPTY_ARC, setArcRole } from "../model/arcs.ts";
import { answerOf, answerSlot, chooseShape, EMPTY_STORY, setAnswer } from "../model/story.ts";
import { ARC_DOCUMENT, STORY_DOCUMENT } from "../service/documents.ts";
import { typeText } from "../service/place.ts";
import { copyAnswer, slotPath } from "../shape/parts.ts";
import { answerPath } from "../start/answerPath.ts";
import { withName } from "../start/withName.ts";
import { TwoPeople } from "../testing/twoPeople.ts";

import { ROLES } from "./people.ts";

/** How many steps a run takes before both finish. */
const STEPS = 40;

/** An arc with a field this version does not know. */
const ARC = { ...EMPTY_ARC, character: { character: { document: "c1", newer: "t901" } }, newer: "t902" } as unknown as ArcJson;

/**
 * Plays two people in the first answers and the parts of the shape: typing, picking characters, changing the shape,
 * and copying earlier answers.
 *
 * @param seed - the seed
 * @param add - how a picked name gets into an answer
 * @param copy - how an answer gets into another part
 * @returns a promise that settles after the run
 */
async function playIdea(seed: number, add: typeof withName, copy: typeof copyAnswer): Promise<void> {
  let picking = false;
  const run = new TwoPeople<StoryJson>(seed, STORY_DOCUMENT, EMPTY_STORY, (document, place, next, options) => {
    const question = JSON.stringify(place.path) === JSON.stringify(answerPath("lead")) ? "lead" : "opposition";
    return typeText(document, place, picking ? add(answerOf(document.held as StoryJson, question), next) : next, options);
  });
  let ids = 0;
  for (let step = 0; step < STEPS; step += 1) {
    const person = run.choices.pick(run.people);
    const { held } = person.handle();
    const action = run.choices.pick(["type", "type", "pick", "pick", "shape", "part", "part", "copy", "save", "save", "read", "decide", "connect", "reopen"]);
    const question = run.choices.pick(["lead", "opposition"]);
    const slot = held.slots.length === 0 ? undefined : run.choices.pick(held.slots);
    if (action === "type" || action === "pick") {
      picking = action === "pick";
      run.type(person, answerPath(question), picking ? "" : answerOf(held, question), (content, text) => setAnswer(content, question, text));
      picking = false;
    } else if (action === "shape") {
      const shape = run.choices.pick(SHAPES);
      run.change(person, `chooses ${shape.id}`, (content) => chooseShape(content, shape, () => `id-${String((ids += 1))}`));
    } else if (action === "part" && slot !== undefined) {
      run.type(person, slotPath(slot.id), slot.answer, (content, text) => answerSlot(content, slot.id, text));
    } else if (action === "copy" && slot !== undefined) {
      const target = run.choices.pick(held.slots);
      if (target.id !== slot.id) run.change(person, `copies ${slot.id} into ${target.id}`, (content) => copy(content, slot.id, target.id));
    } else if (action === "save" || action === "read") await run[action](person);
    else if (action === "decide") run.decide(person, run.choices.chance(0.5));
    else if (action === "connect") run.connect(person);
    else if (action === "reopen") await run.reopen(person, run.choices.chance(0.5));
  }
  await run.settle();
}

/**
 * Plays two people in the arc of one character, also with steps taken back and pages that are closed.
 *
 * @param seed - the seed
 * @param answer - how an answer is written, from the arc as it is now and as it was when the person opened it
 * @returns a promise that settles after the run
 */
async function playArc(seed: number, answer: (now: ArcJson, opened: ArcJson, question: (typeof ARC_QUESTIONS)[number], text: string) => ArcJson): Promise<void> {
  const run = new TwoPeople<ArcJson>(seed, ARC_DOCUMENT, ARC);
  for (let step = 0; step < STEPS; step += 1) {
    const person = run.choices.pick(run.people);
    const { held } = person.handle();
    const action = run.choices.pick(["type", "type", "type", "type", "role", "save", "save", "read", "decide", "connect", "reopen", "undo", "redo"]);
    if (action === "type") {
      const question = run.choices.pick(ARC_QUESTIONS);
      run.type(person, [question], held[question], (content, text) => answer(content, ARC, question, text));
    } else if (action === "role") {
      const role = run.choices.pick(ROLES);
      run.change(person, `says ${role}`, (content) => setArcRole(content, role));
    } else if (action === "save" || action === "read") await run[action](person);
    else if (action === "decide") run.decide(person, run.choices.chance(0.5));
    else if (action === "connect") run.connect(person);
    else if (action === "reopen") await run.reopen(person, run.choices.chance(0.5));
    else if (action === "undo" || action === "redo") run.travel(person, action);
  }
  await run.settle();
}

const SEEDS = seedRange(1, 400, 60);

/** What the runs say when a text is gone. */
const GONE = /a text is gone that nobody gave up/u;

test(`two people who pick characters, change the shape and copy answers lose no text, ${seedsTitle(SEEDS, 400)}`, async () => {
  for (const seed of SEEDS) await playIdea(seed, withName, copyAnswer);
});

test(`two people in the arc of one character lose no answer, ${seedsTitle(SEEDS, 400)}`, async () => {
  for (const seed of SEEDS) await playArc(seed, (now, _opened, question, text) => answerArc(now, question, text));
});

test("the runs notice a picked character that replaces what was typed", async () => {
  await assert.rejects(async () => {
    for (const seed of SEEDS) await playIdea(seed, (_text, name) => name, copyAnswer);
  }, GONE);
});

test("the runs notice a copied answer that takes the place of the one that was there", async () => {
  await assert.rejects(async () => {
    for (const seed of SEEDS) await playIdea(seed, withName, (story, from, to) => answerSlot(story, to, story.slots.find((slot) => slot.id === from)?.answer ?? ""));
  }, GONE);
});

test("the runs notice an arc that is written as it was when the page was opened", async () => {
  await assert.rejects(async () => {
    for (const seed of SEEDS) await playArc(seed, (_now, opened, question, text) => answerArc(opened, question, text));
  }, GONE);
});
