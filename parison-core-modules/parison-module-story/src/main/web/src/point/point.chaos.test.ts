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
 * Seeded runs of two people who say at the same time who appears in a moment, what it needs, and which thread it
 * belongs to. Nobody disappears from it unless somebody took them out, also what this version does not know.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { PointJson, StoryJson } from "../api.ts";
import { addFlag, addPerson, EMPTY_POINT, removeFlag, removePerson, setAgreement, setPointSlot, setPointText } from "../model/points.ts";
import { addThread, editThread, EMPTY_STORY, removeThread } from "../model/story.ts";
import { POINT_DOCUMENT, STORY_DOCUMENT } from "../service/documents.ts";
import { TwoPeople } from "../testing/twoPeople.ts";
import { nextColor, THREAD_COLORS } from "../threads/palette.ts";

import { changeFlag } from "./flagUse.ts";

/** How many steps a run takes before both finish. */
const STEPS = 40;

/** A moment with fields this version does not know. */
const MOMENT: PointJson = {
  ...EMPTY_POINT,
  people: [{ id: "a", character: { character: { document: "t901" } }, newer: "t902" }],
  flags: [{ id: "f", flag: { world: { document: "w" }, flag: "t903" }, meaning: "needs", newer: "t904" }],
} as unknown as PointJson;

/**
 * Plays two people in the sections of one moment.
 *
 * @param seed - the seed
 * @param change - the change of a flag under test
 * @returns a promise that settles after the run
 */
async function playMoment(seed: number, change: typeof changeFlag): Promise<void> {
  const run = new TwoPeople<PointJson>(seed, POINT_DOCUMENT, MOMENT);
  let ids = 0;
  for (let step = 0; step < STEPS; step += 1) {
    const person = run.choices.pick(run.people);
    const { held } = person.handle();
    const action = run.choices.pick(["add", "add", "leave", "flag", "meaning", "meaning", "unflag", "title", "state", "part", "save", "save", "read", "decide", "connect"]);
    ids += 1;
    const id = `id-${String(ids)}`;
    const someone = held.people.length === 0 ? undefined : run.choices.pick(held.people);
    const use = held.flags.length === 0 ? undefined : run.choices.pick(held.flags);
    if (action === "add") {
      const token = run.token();
      run.change(person, `adds the character ${token}`, (content) => addPerson(content, id, { character: { document: token } }), [], token);
    } else if (action === "leave" && someone !== undefined) {
      run.change(person, `takes ${someone.id} out`, (content) => removePerson(content, someone.character.character.document), [someone]);
    } else if (action === "flag") {
      const token = run.token();
      run.change(person, `adds the flag ${token}`, (content) => addFlag(content, id, { world: { document: "w" }, flag: token }, "sets"), [], token);
    } else if (action === "meaning" && use !== undefined) {
      run.change(person, `changes what ${use.id} means`, (content) => change(content, use.id, { flag: use.flag, meaning: use.meaning === "sets" ? "needs" : "sets" }));
    } else if (action === "unflag" && use !== undefined) {
      run.change(person, `removes ${use.id}`, (content) => removeFlag(content, use.id), [use]);
    } else if (action === "title") {
      run.type(person, ["title"], held.title, (content, text) => setPointText(content, "title", text));
    } else if (action === "state") {
      const state = run.choices.pick(["idea", "drafted", "agreed"] as const);
      run.change(person, `says ${state}`, (content) => setAgreement(content, state));
    } else if (action === "part") {
      const part = run.choices.pick(["", "one", "two"]);
      run.change(person, `puts it into "${part}"`, (content) => setPointSlot(content, part));
    } else if (action === "save" || action === "read") await run[action](person);
    else if (action === "decide") run.decide(person, run.choices.chance(0.5));
    else if (action === "connect") run.connect(person);
  }
  await run.settle();
}

/**
 * Plays two people in the list of threads, each thread begun without a name as the screen does it.
 *
 * @param seed - the seed
 * @returns a promise that settles after the run
 */
async function playThreads(seed: number): Promise<void> {
  const run = new TwoPeople<StoryJson>(seed, STORY_DOCUMENT, EMPTY_STORY);
  let ids = 0;
  for (let step = 0; step < STEPS; step += 1) {
    const person = run.choices.pick(run.people);
    const { held } = person.handle();
    const thread = held.threads.length === 0 ? undefined : run.choices.pick(held.threads);
    const action = run.choices.pick(["begin", "name", "name", "question", "color", "delete", "save", "save", "read", "decide", "connect"]);
    if (action === "begin") {
      ids += 1;
      const begun = { id: `id-${String(ids)}`, name: "", color: nextColor(held.threads.map((entry) => entry.color)), question: "" };
      run.change(person, `begins ${begun.id}`, (content) => addThread(content, begun));
      run.type(person, ["threads", { id: begun.id }, "name"], "", (content, text) => editThread(content, begun.id, { name: text }));
    } else if ((action === "name" || action === "question") && thread !== undefined) {
      run.type(person, ["threads", { id: thread.id }, action], thread[action], (content, text) => editThread(content, thread.id, { [action]: text }));
    } else if (action === "color" && thread !== undefined) {
      const color = run.choices.pick(THREAD_COLORS);
      run.change(person, `colors ${thread.id} ${color}`, (content) => editThread(content, thread.id, { color }));
    } else if (action === "delete" && thread !== undefined) {
      run.change(person, `deletes ${thread.id}`, (content) => {
        const removal = removeThread(content, thread.id, []);
        return removal.kind === "removed" ? removal.story : content;
      }, [thread]);
    } else if (action === "save" || action === "read") await run[action](person);
    else if (action === "decide") run.decide(person, run.choices.chance(0.5));
    else if (action === "connect") run.connect(person);
  }
  await run.settle();
}

const SEEDS = seedRange(1, 400, 60);

test(`two people who fill the sections of one moment lose nobody and no flag, ${seedsTitle(SEEDS, 400)}`, async () => {
  for (const seed of SEEDS) await playMoment(seed, changeFlag);
});

test(`two people in the list of threads lose no name and no question, ${seedsTitle(SEEDS, 400)}`, async () => {
  for (const seed of SEEDS) await playThreads(seed);
});

test("the runs notice a flag that is taken out and put in again to change what it means", async () => {
  const faulty: typeof changeFlag = (point, id, { flag, meaning }) => addFlag(removeFlag(point, id), id, flag, meaning);

  await assert.rejects(async () => {
    for (const seed of SEEDS) await playMoment(seed, faulty);
  }, /a text is gone that nobody gave up/u);
});

test("an entry that says what another one says already goes, an entry that is gone stays gone", () => {
  const flag = { world: { document: "w" }, flag: "bridge" };
  const point: PointJson = { ...EMPTY_POINT, flags: [{ id: "a", flag, meaning: "sets" }, { id: "b", flag, meaning: "needs" }] };

  assert.deepEqual(changeFlag(point, "b", { flag, meaning: "sets" }).flags, [{ id: "a", flag, meaning: "sets" }]);
  assert.equal(changeFlag(point, "gone", { flag: { ...flag, flag: "door" }, meaning: "sets" }), point);
});
