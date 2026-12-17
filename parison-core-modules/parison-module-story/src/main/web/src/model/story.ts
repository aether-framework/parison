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
 * The edits of the story's head: the first questions, the shape with its slots, and the threads.
 *
 * @remarks
 * Every edit is a pure function of the content and keeps every field it does not know; where it has nothing to do, it
 * returns the very same content. Choosing a shape only ever adds slots, and what is in use is not removed: the caller
 * gets the uses to show instead.
 *
 * @packageDocumentation
 */

import type { SlotJson, SlotStateKey, StoryJson, ThreadJson } from "../api.ts";
import type { Shape, ShapeSlot, StarterQuestion } from "../catalog.ts";

import { orderPoints } from "./points.ts";
import type { StoryPoint } from "./points.ts";

/** A story nobody has written anything about yet. */
export const EMPTY_STORY: StoryJson = { logline: "", setting: "", ending: "", shape: "", threads: [], slots: [], answers: {} };

/** The first questions whose answer is a field of the story; every other answer is in `answers`. */
const OWN_FIELDS = ["setting", "logline", "ending"] as const;

/**
 * Finds the field of the story that holds the answer to a first question.
 *
 * @param question - the key of the question
 * @returns the field, or `null` if the answer is in `answers`
 */
function ownField(question: string): (typeof OWN_FIELDS)[number] | null {
  return OWN_FIELDS.find((field) => field === question) ?? null;
}

/**
 * Reads the answer to a first question.
 *
 * @remarks
 * Every answer is stored in exactly one place: where the game takes place, the story in a sentence and the ending are
 * fields of the story, the others are in `answers`.
 *
 * @param story - the story
 * @param question - the key of the question
 * @returns the answer as typed, or the key of the ending; empty if there is none
 */
export function answerOf(story: StoryJson, question: string): string {
  const field = ownField(question);
  if (field !== null) return story[field];
  return Object.hasOwn(story.answers, question) ? (story.answers[question] ?? "") : "";
}

/**
 * Answers a first question.
 *
 * @param story - the story
 * @param question - the key of the question
 * @param answer - the answer as typed, or the key of the ending; empty to leave the question open again
 * @returns the story
 */
export function setAnswer(story: StoryJson, question: string, answer: string): StoryJson {
  if (answerOf(story, question) === answer) return story;
  const field = ownField(question);
  if (field !== null) return { ...story, [field]: answer };
  return { ...story, answers: { ...story.answers, [question]: answer } };
}

/**
 * Tells whether a first question has an answer.
 *
 * @param story - the story
 * @param question - the key of the question
 * @returns `true` if there is more than white space
 */
export function isAnswered(story: StoryJson, question: string): boolean {
  return answerOf(story, question).trim() !== "";
}

/**
 * Lists the first questions that have no answer yet.
 *
 * @param story - the story
 * @param questions - the first questions
 * @returns the open ones, in their order
 */
export function openQuestions(story: StoryJson, questions: readonly StarterQuestion[]): readonly StarterQuestion[] {
  return questions.filter((question) => !isAnswered(story, question.id));
}

/**
 * Chooses a shape. Slots it needs and the story does not have are added; every other slot stays as it is, with its
 * answer, also the slots of the shape before.
 *
 * @param story - the story
 * @param shape - the shape
 * @param newId - makes a stable id, called once per added slot
 * @returns the story
 */
export function chooseShape(story: StoryJson, shape: Shape, newId: () => string): StoryJson {
  const there = new Set(story.slots.map((slot) => slot.shapeSlot));
  const added = shape.slots.filter((slot) => !there.has(slot.id)).map((slot): SlotJson => ({ id: newId(), shapeSlot: slot.id, answer: "", state: "open" }));
  if (story.shape === shape.id && added.length === 0) return story;
  return { ...story, shape: shape.id, slots: added.length === 0 ? story.slots : [...story.slots, ...added] };
}

/** A slot of the story with its entry of the catalog. */
export interface FilledSlot {
  /** The slot of the story. */
  readonly slot: SlotJson;
  /** Its entry of the catalog: label, question and example; `null` for one this version does not know. */
  readonly entry: ShapeSlot | null;
}

/**
 * Lists the slots of the chosen shape, in the shape's order. Where two people chose the shape at the same moment, a
 * slot can be there twice; both are listed, because either may hold an answer.
 *
 * @param story - the story
 * @param shape - its shape
 * @returns the slots
 */
export function slotsOf(story: StoryJson, shape: Shape): readonly FilledSlot[] {
  return shape.slots.flatMap((entry) => story.slots.filter((slot) => slot.shapeSlot === entry.id).map((slot) => ({ slot, entry })));
}

/**
 * Lists the slots outside the chosen shape that still matter: the ones with an answer, and the ones points stand in.
 *
 * @param story - the story
 * @param shapes - every shape of the catalog
 * @param points - the points of the story
 * @returns the slots, in stored order
 */
export function earlierSlots(story: StoryJson, shapes: readonly Shape[], points: readonly StoryPoint[]): readonly FilledSlot[] {
  const current = new Set(shapes.find((shape) => shape.id === story.shape)?.slots.map((slot) => slot.id));
  const entries = new Map(shapes.flatMap((shape) => shape.slots.map((slot) => [slot.id, slot] as const)));
  const used = new Set(points.map((point) => point.content.slotId));
  return story.slots
    .filter((slot) => !current.has(slot.shapeSlot) && (slot.answer.trim() !== "" || used.has(slot.id)))
    .map((slot) => ({ slot, entry: entries.get(slot.shapeSlot) ?? null }));
}

/**
 * Tells how far a slot is. An answer counts whatever else is stored, so nobody has to change two fields to answer.
 *
 * @param slot - the slot
 * @returns `filled` with an answer; otherwise `ask-later` or `open`, or a key a newer version wrote
 */
export function slotState(slot: SlotJson): SlotStateKey {
  if (slot.answer.trim() !== "") return "filled";
  return slot.state === "filled" ? "open" : slot.state;
}

/**
 * Changes one slot.
 *
 * @param story - the story
 * @param id - the slot's id
 * @param change - the fields to change
 * @returns the story, unchanged if the slot is gone or holds that already
 */
function changeSlot(story: StoryJson, id: string, change: Partial<Pick<SlotJson, "answer" | "state">>): StoryJson {
  const slot = story.slots.find((entry) => entry.id === id);
  if (slot === undefined || ((change.answer ?? slot.answer) === slot.answer && (change.state ?? slot.state) === slot.state)) return story;
  return { ...story, slots: story.slots.map((entry) => (entry.id === id ? { ...entry, ...change } : entry)) };
}

/**
 * Answers a slot of the shape.
 *
 * @param story - the story
 * @param id - the slot's id
 * @param answer - the answer, as typed
 * @returns the story
 */
export function answerSlot(story: StoryJson, id: string, answer: string): StoryJson {
  return changeSlot(story, id, { answer });
}

/**
 * Puts a slot off, or takes that back. An answer stays.
 *
 * @param story - the story
 * @param id - the slot's id
 * @param later - whether the person wants to be asked later
 * @returns the story
 */
export function askSlotLater(story: StoryJson, id: string, later: boolean): StoryJson {
  return changeSlot(story, id, { state: later ? "ask-later" : "open" });
}

/** What came of removing something: the story without it, or what still uses it. */
export type Removal =
  | {
      /** Nothing used it. */
      readonly kind: "removed";
      /** The story without it. */
      readonly story: StoryJson;
    }
  | {
      /** It is in use and stays. */
      readonly kind: "inUse";
      /** The points that use it, in order, to name to the person. */
      readonly points: readonly StoryPoint[];
      /** Whether an answer would be lost. */
      readonly answered: boolean;
    };

/**
 * Removes a slot nobody uses.
 *
 * @param story - the story
 * @param id - the slot's id
 * @param points - every point of the story, loaded completely
 * @returns the story without the slot; or the points that stand in it and whether it has an answer
 */
export function removeSlot(story: StoryJson, id: string, points: readonly StoryPoint[]): Removal {
  const uses = orderPoints(points.filter((point) => point.content.slotId === id));
  const answered = story.slots.some((slot) => slot.id === id && slot.answer.trim() !== "");
  if (answered || uses.length > 0) return { kind: "inUse", points: uses, answered };
  return { kind: "removed", story: { ...story, slots: story.slots.filter((slot) => slot.id !== id) } };
}

/**
 * Adds a thread at the end.
 *
 * @param story - the story
 * @param thread - the thread, with a new stable id
 * @returns the story
 */
export function addThread(story: StoryJson, thread: ThreadJson): StoryJson {
  return { ...story, threads: [...story.threads, thread] };
}

/**
 * Changes a thread's name, color or question.
 *
 * @param story - the story
 * @param id - the thread's id
 * @param change - the fields to change
 * @returns the story, unchanged if the thread is gone or holds that already
 */
export function editThread(story: StoryJson, id: string, change: Partial<Omit<ThreadJson, "id">>): StoryJson {
  const thread = story.threads.find((entry) => entry.id === id);
  if (thread === undefined) return story;
  const next = { ...thread, ...change };
  if (next.name === thread.name && next.color === thread.color && next.question === thread.question) return story;
  return { ...story, threads: story.threads.map((entry) => (entry.id === id ? next : entry)) };
}

/**
 * Removes a thread no point belongs to.
 *
 * @param story - the story
 * @param id - the thread's id
 * @param points - every point of the story, loaded completely
 * @returns the story without the thread, or the points that belong to it
 */
export function removeThread(story: StoryJson, id: string, points: readonly StoryPoint[]): Removal {
  const uses = orderPoints(points.filter((point) => point.content.threads.some((thread) => thread.id === id)));
  if (uses.length > 0) return { kind: "inUse", points: uses, answered: false };
  return { kind: "removed", story: { ...story, threads: story.threads.filter((thread) => thread.id !== id) } };
}
