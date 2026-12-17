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
 * Seeded runs of two people who work on the story at the same time: in its head, in one point and in one list of
 * notes. No text disappears unless somebody who read it gave it up, and whoever is written over finds it again.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { NoteJson, PointJson, StoryJson } from "./api.ts";
import { ENDINGS, QUESTIONS, SHAPES } from "./catalog.ts";
import { addNote, editNote, EMPTY_POINT, removeNote, setPointText, setPointThread, setRank } from "./model/points.ts";
import { rankBetween } from "./model/rank.ts";
import { addThread, answerOf, answerSlot, askSlotLater, chooseShape, editThread, EMPTY_STORY, removeSlot, removeThread, setAnswer } from "./model/story.ts";
import type { Removal } from "./model/story.ts";
import { POINT_DOCUMENT, STORY_DOCUMENT } from "./service/documents.ts";
import { typeText } from "./service/place.ts";
import { answerPath } from "./start/answerPath.ts";
import { TwoPeople } from "./testing/twoPeople.ts";
import type { Person } from "./testing/twoPeople.ts";

/** A point. */
type Point = typeof EMPTY_POINT;

/** The edits a run uses, so that a faulty one can take the place of a right one. */
interface Edits {
  /** Chooses the shape of the story. */
  readonly chooseShape: typeof chooseShape;
  /** Changes a thread. */
  readonly editThread: typeof editThread;
  /** Adds a note, from the point as it is now and as it was when the person opened it. */
  readonly addNote: (now: Point, seen: Point, id: string, text: string) => Point;
  /** Moves the point, from the point as it is now and as it was when the person opened it. */
  readonly move: (now: Point, seen: Point, rank: string) => Point;
  /** What a screen does after every step with the versions that wait for a choice. */
  readonly afterStep: (run: TwoPeople<Point>) => void;
  /** What a field does with what is typed. */
  readonly typing: typeof typeText;
}

/** The edits the module makes. A screen only shows the versions that wait. */
const EDITS: Edits = {
  chooseShape,
  editThread,
  addNote: (now, _seen, id, text) => addNote(now, id, text),
  move: (now, _seen, rank) => setRank(now, rank),
  afterStep: () => undefined,
  typing: typeText,
};

/**
 * What a rough day adds to a run: lines that break, tabs that are closed, steps taken back, and content with fields
 * this version of the module does not know.
 */
const ROUGH = ["connect", "reopen", "undo", "undo", "redo"] as const;

/** A story in which every element has a field this version does not know, with a text nobody may lose. */
const STORY_OF_A_NEWER_VERSION: StoryJson = {
  ...EMPTY_STORY,
  newer: "t901",
  threads: [{ id: "first", name: "", color: "", question: "", newer: "t902" }],
  slots: [{ id: "opening", shapeSlot: SHAPES[0]?.slots[0]?.id ?? "", answer: "", state: "open", newer: "t903" }],
} as unknown as StoryJson;

/** A point in which every element has a field this version does not know. */
const POINT_OF_A_NEWER_VERSION: PointJson = {
  ...EMPTY_POINT,
  newer: "t901",
  threads: [{ id: "key", newer: "t902" }],
  people: [{ id: "juno", character: { character: { document: "c1", newer: "t903" }, newer: "t904" }, newer: "t905" }],
  flags: [{ id: "lit", flag: { world: { document: "w1", newer: "t906" }, flag: "f1", newer: "t907" }, meaning: "needs", newer: "t908" }],
  serves: [{ id: "scene", target: { document: "s1", newer: "t909" }, newer: "t910" }],
} as unknown as PointJson;

/**
 * Takes a step of a rough day.
 *
 * @param run - the run
 * @param person - who takes it
 * @param action - the step
 * @returns a promise that settles after the step
 */
async function stepRoughly<T>(run: TwoPeople<T>, person: Person<T>, action: (typeof ROUGH)[number]): Promise<void> {
  if (action === "connect") run.connect(person);
  else if (action === "reopen") await run.reopen(person, run.choices.chance(0.5));
  else run.travel(person, action);
}

/**
 * Tells whether a step is one of a rough day.
 *
 * @param action - the step
 * @returns whether it is
 */
function isRough(action: string): action is (typeof ROUGH)[number] {
  return (ROUGH as readonly string[]).includes(action);
}

/**
 * Returns the story after something was removed, or as it was if that is still in use.
 *
 * @param removal - what came of it
 * @param story - the story before
 * @returns the story
 */
function left(removal: Removal, story: StoryJson): StoryJson {
  return removal.kind === "removed" ? removal.story : story;
}

/** How many steps a run takes before both finish. */
const STEPS = 40;

/**
 * Plays two people in the head of the story: choosing shapes, answering questions and slots, naming threads.
 *
 * @param seed - the seed
 * @param edits - the edits under test
 * @param rough - whether it is a rough day, see {@link ROUGH}
 * @returns a promise that settles after the run
 */
async function playStory(seed: number, edits: Edits, rough = false): Promise<void> {
  const run = new TwoPeople<StoryJson>(seed, STORY_DOCUMENT, rough ? STORY_OF_A_NEWER_VERSION : EMPTY_STORY, edits.typing);
  let ids = 0;
  const newId = (): string => `id-${String((ids += 1))}`;
  for (let step = 0; step < STEPS; step += 1) {
    const person = run.choices.pick(run.people);
    const { held } = person.handle();
    const slot = held.slots.length === 0 ? undefined : run.choices.pick(held.slots);
    const thread = held.threads.length === 0 ? undefined : run.choices.pick(held.threads);
    const action = run.choices.pick(["shape", "answer", "answer", "slot", "slot", "slot", "thread", "name", "save", "save", "read", "decide", ...(rough ? [...ROUGH, "ending", "later", "removeSlot", "removeThread", "question"] as const : [])]);
    if (action === "shape") {
      const shape = run.choices.pick(SHAPES);
      run.change(person, `chooses ${shape.id}`, (content) => edits.chooseShape(content, shape, newId));
    } else if (action === "answer") {
      const question = run.choices.pick(QUESTIONS.filter((entry) => entry.kind !== "ending")).id;
      run.type(person, answerPath(question), answerOf(held, question), (content, text) => setAnswer(content, question, text));
    } else if (action === "slot" && slot !== undefined) {
      run.type(person, ["slots", { id: slot.id }, "answer"], slot.answer, (content, text) => answerSlot(content, slot.id, text));
    } else if (action === "thread") {
      const name = run.token();
      const id = newId();
      run.change(person, `adds the thread ${name}`, (content) => addThread(content, { id, name, color: "", question: "" }), [], name);
    } else if (action === "name" && thread !== undefined) {
      run.type(person, ["threads", { id: thread.id }, "name"], thread.name, (content, text) => edits.editThread(content, thread.id, { name: text }));
    } else if (action === "question" && thread !== undefined) {
      run.type(person, ["threads", { id: thread.id }, "question"], thread.question, (content, text) => edits.editThread(content, thread.id, { question: text }));
    } else if (action === "ending") {
      const ending = run.choices.pick(ENDINGS).id;
      run.change(person, `chooses the ending ${ending}`, (content) => setAnswer(content, "ending", ending));
    } else if (action === "later" && slot !== undefined) {
      const later = run.choices.chance(0.7);
      run.change(person, `${later ? "leaves" : "takes up"} the slot ${slot.id}`, (content) => askSlotLater(content, slot.id, later));
    } else if (action === "removeSlot" && slot !== undefined) {
      run.change(person, `removes the slot ${slot.id}`, (content) => left(removeSlot(content, slot.id, []), content), [slot]);
    } else if (action === "removeThread" && thread !== undefined) {
      run.change(person, `removes the thread ${thread.id}`, (content) => left(removeThread(content, thread.id, []), content), [thread]);
    } else if (action === "save" || action === "read") {
      await run[action](person);
      const gone = rough ? held.threads.find((entry) => !person.handle().held.threads.some((now) => now.id === entry.id)) : undefined;
      if (gone !== undefined) run.type(person, ["threads", { id: gone.id }, "question"], gone.question, (content, text) => edits.editThread(content, gone.id, { question: text }), held);
    } else if (action === "decide") run.decide(person, run.choices.chance(0.5));
    else if (isRough(action)) await stepRoughly(run, person, action);
  }
  await run.settle();
  // On a rough day slots are removed and the choice of a shape is taken back, so a shape may lack some.
  if (rough) return;
  const shape = SHAPES.find((entry) => entry.id === run.saved.shape);
  for (const slot of shape?.slots ?? []) assert.ok(run.saved.slots.some((entry) => entry.shapeSlot === slot.id), run.report(`the shape has its slot ${slot.id}`));
}

/**
 * Plays two people in one point: both write its texts and its one list of notes, one of them moves it.
 *
 * @param seed - the seed
 * @param edits - the edits under test
 * @param rough - whether it is a rough day, see {@link ROUGH}
 * @returns a promise that settles after the run
 */
async function playPoint(seed: number, edits: Edits, rough = false): Promise<void> {
  const note0 = { id: "n-first", text: "t0" };
  const run = new TwoPeople<PointJson>(seed, POINT_DOCUMENT, rough ? { ...POINT_OF_A_NEWER_VERSION, notes: [{ ...note0, newer: "t900" } as NoteJson] } : { ...EMPTY_POINT, notes: [note0] }, edits.typing);
  const opened = run.people.map((person) => person.handle().content);
  let rank = EMPTY_POINT.rank;
  let ids = 0;
  for (let step = 0; step < STEPS; step += 1) {
    const person = run.choices.pick(run.people);
    const { held } = person.handle();
    const seen = opened[run.people.indexOf(person)] ?? EMPTY_POINT;
    const note = held.notes.length === 0 ? undefined : run.choices.pick(held.notes);
    const action = run.choices.pick(["text", "text", "add", "add", "note", "note", "note", "remove", "thread", "move", "save", "save", "read", "decide", ...(rough ? ROUGH : [])]);
    if (action === "text") {
      const key = run.choices.pick(["title", "summary"] as const);
      run.type(person, [key], held[key], (content, text) => setPointText(content, key, text));
    } else if (action === "add") {
      const token = run.token();
      ids += 1;
      const id = `n${String(ids)}`;
      run.change(person, `adds the note ${token}`, (content) => edits.addNote(content, seen, id, token), [], token);
    } else if (action === "note" && note !== undefined) {
      run.type(person, ["notes", { id: note.id }, "text"], note.text, (content, text) => editNote(content, note.id, text));
    } else if (action === "remove" && note !== undefined) {
      run.change(person, `removes the note ${note.text}`, (content) => removeNote(content, note.id), [note]);
    } else if (action === "thread") {
      const id = run.choices.pick(["key", "debt"]);
      const on = run.choices.chance(0.5);
      run.change(person, `${on ? "adds" : "leaves"} the thread ${id}`, (content) => setPointThread(content, id, on), on ? [] : [held.threads.filter((entry) => entry.id === id)]);
    } else if (action === "move") {
      // Mira alone moves the point, while both write in it.
      rank = run.choices.chance(0.5) ? rankBetween(rank, null) : rankBetween(null, rank);
      const to = rank;
      run.change(run.mira, `moves the point to ${to}`, (content) => edits.move(content, opened[0] ?? EMPTY_POINT, to));
    } else if (action === "save" || action === "read") {
      await run[action](person);
      const gone = rough ? held.notes.find((entry) => !person.handle().held.notes.some((now) => now.id === entry.id)) : undefined;
      if (gone !== undefined) run.type(person, ["notes", { id: gone.id }, "text"], gone.text, (content, text) => editNote(content, gone.id, text), held);
    } else if (action === "decide") run.decide(person, run.choices.chance(0.5));
    else if (isRough(action)) await stepRoughly(run, person, action);
    edits.afterStep(run);
  }
  await run.settle();
  // On a rough day Mira takes moves back.
  if (!rough) assert.equal(run.saved.rank, rank, run.report("the point stands where Mira put it last"));
}

/** A run of two people. */
type Play = (seed: number, edits: Edits, rough?: boolean) => Promise<void>;

/**
 * Plays seeds until one fails.
 *
 * @param play - the run
 * @param seeds - the seeds
 * @param edits - the edits
 * @param rough - whether it is a rough day
 * @returns a promise that settles after the last one
 */
async function playAll(play: Play, seeds: readonly number[], edits: Edits, rough = false): Promise<void> {
  for (const seed of seeds) await play(seed, edits, rough);
}

const SEEDS = seedRange(1, 400, 60);

test(`two people in the head of the story lose no answer, also while one changes its shape, ${seedsTitle(SEEDS, 400)}`, async () => {
  await playAll(playStory, SEEDS, EDITS);
});

test(`two people in one point and one list of notes lose no text, also while one moves it, ${seedsTitle(SEEDS, 400)}`, async () => {
  await playAll(playPoint, SEEDS, EDITS);
});

test(`two people in the head of the story lose nothing on a rough day, ${seedsTitle(SEEDS, 400)}`, async () => {
  await playAll(playStory, SEEDS, EDITS, true);
});

test(`two people in one point lose nothing on a rough day, ${seedsTitle(SEEDS, 400)}`, async () => {
  await playAll(playPoint, SEEDS, EDITS, true);
});

test("the runs notice a thread that is written without the fields this version does not know", async () => {
  const faulty: Edits = { ...EDITS, editThread: (story, id, change) => ({ ...story, threads: story.threads.map((thread) => (thread.id === id ? { id, name: thread.name, color: thread.color, question: thread.question, ...change } : thread)) }) };

  await assert.rejects(playAll(playStory, SEEDS, faulty, true), /a text is gone that nobody gave up/u);
});

test("the runs notice a thread that loses its question when its name changes", async () => {
  const faulty: Edits = { ...EDITS, editThread: (story, id, change) => ({ ...story, threads: story.threads.map((thread) => (thread.id === id ? { ...thread, question: "", ...change } : thread)) }) };

  await assert.rejects(playAll(playStory, SEEDS, faulty, true), /a text is gone that nobody gave up|every saved text of somebody else/u);
});

test("the runs notice a shape that starts with empty slots", async () => {
  const faulty = { ...EDITS, chooseShape: ((story, shape, newId) => chooseShape({ ...story, slots: [] }, shape, newId)) satisfies typeof chooseShape };

  await assert.rejects(playAll(playStory, SEEDS, faulty), /a text is gone that nobody gave up/u);
});

test("the runs notice a list of notes written back as it was when the point was opened", async () => {
  const faulty: Edits = { ...EDITS, addNote: (now, seen, id, text) => ({ ...now, notes: addNote(seen, id, text).notes }) };

  await assert.rejects(playAll(playPoint, SEEDS, faulty), /a text is gone that nobody gave up/u);
});

test("the runs notice a move that writes the whole point as it was when it was opened", async () => {
  const faulty: Edits = { ...EDITS, move: (_now, seen, rank) => setRank(seen, rank) };

  await assert.rejects(playAll(playPoint, SEEDS, faulty), /a text is gone that nobody gave up/u);
});

test("the runs notice a screen that lets the later save win without asking", async () => {
  const faulty: Edits = {
    ...EDITS,
    afterStep: (run) => {
      for (const person of run.people) for (const conflict of person.handle().conflicts) conflict.takeTheirs();
    },
  };

  await assert.rejects(playAll(playPoint, SEEDS, faulty), /a text is gone that nobody gave up|is saved/u);
});

test("the runs notice a field that does not see that a colleague removed what it is in", async () => {
  const typing: typeof typeText = (document, { path, write }, next, options) => {
    const exact = document.conflicts.find((conflict) => JSON.stringify(conflict.path) === JSON.stringify(path));
    if (exact === undefined) return document.change((content) => write(content, next), options) === "applied";
    exact.setMine(next);
    return true;
  };

  await assert.rejects(playAll(playPoint, SEEDS, { ...EDITS, typing }), /a typed text was not taken and nobody was told/u);
});

/**
 * Lets both write the same text: Ada saves first, then Mira meets her version.
 *
 * @returns the two, with Mira's choice open
 */
async function meet() {
  const run = new TwoPeople(1, POINT_DOCUMENT, EMPTY_POINT);
  run.change(run.ada, "writes", (content) => setPointText(content, "summary", "The gate opens"), [], undefined);
  run.change(run.mira, "writes", (content) => setPointText(content, "summary", "The gate stays shut"), [], undefined);
  await run.save(run.ada);
  await run.save(run.mira);
  return run;
}

test("who saves second is asked, and who is written over is told, with a way back and the text in the history", async () => {
  const run = await meet();
  const [conflict] = run.mira.handle().conflicts;

  assert.equal(run.saved.summary, "The gate opens", "nothing is written over before the choice");
  assert.deepEqual([conflict?.place, conflict?.by?.displayName, conflict?.mine, conflict?.theirs], ["What happens", "Ada", "The gate stays shut", "The gate opens"]);
  conflict?.keepMine();
  await run.save(run.mira);
  await run.read(run.ada);

  assert.equal(run.ada.handle().content.summary, "The gate stays shut");
  assert.ok(JSON.stringify(run.ada.host.server.history("d1")).includes("The gate opens"));
  const [told] = run.ada.host.toasts;
  assert.match(told?.message ?? "", /Mira.*What happens.*The gate opens.*The gate stays shut|Mira.*The gate stays shut/su);
  told?.action?.run();
  assert.equal(run.ada.handle().content.summary, "The gate opens", "one click puts it back");
});

/**
 * Deletes the point while Mira writes in it, and saves what she wrote.
 *
 * @param shows - the text her screen shows
 * @returns a promise that settles after the checks
 */
async function writeInDeleted(shows: (run: TwoPeople<Point>) => string | undefined): Promise<void> {
  const run = new TwoPeople(1, POINT_DOCUMENT, EMPTY_POINT);
  run.change(run.mira, "writes", (content) => setPointText(content, "summary", "The gate opens"));
  run.ada.host.server.remove("d1");
  await run.mira.handle().flush();

  const handle = run.mira.handle();
  assert.equal(shows(run), "The gate opens", "her text stays on the screen");
  assert.equal(handle.dirty, true, "and does not count as saved");
  assert.deepEqual([handle.saveState.status, "reason" in handle.saveState && handle.saveState.reason], ["readOnly", "gone"]);
}

test("a point deleted while a colleague writes in it keeps the text on the colleague's screen and says why it is not saved", async () => {
  await writeInDeleted((run) => run.mira.handle().held.summary);

  await assert.rejects(writeInDeleted((run) => (run.saved as Point | undefined)?.summary), /her text stays on the screen/u, "a screen that shows only what the server has is noticed");
});
