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
 * The story points as a list, and the edits of one point.
 *
 * @remarks
 * Every edit is a pure function of the content it changes and keeps every field it does not know. Where an edit has
 * nothing to do, it returns the very same content, so the document is not saved for nothing. New elements get their id
 * from the caller (`stableId()`), never from a position or a shared key, so two people who add at once both keep
 * theirs.
 *
 * @packageDocumentation
 */

import type { CharacterRef } from "@parison-api/core.npc";
import type { FlagRef } from "@parison-api/core.world";

import type { AgreementKey, FlagMeaningKey, PointJson } from "../api.ts";

import { RANK_LIMIT } from "./limits.ts";
import { compareRanks, FIRST_RANK, rankBetween, ranksBetween } from "./rank.ts";

/** A point with the id of its document. */
export interface StoryPoint {
  /** The document id. */
  readonly id: string;
  /** The content. */
  readonly content: PointJson;
}

/** A point's new rank. */
export interface RankChange {
  /** The document id of the point. */
  readonly id: string;
  /** The rank to store in it. */
  readonly rank: string;
}

/** A place in the list for a new point, and what has to move for it. */
export interface PointPlace {
  /** The rank of the new point. */
  readonly rank: string;
  /** The points that need another rank; empty unless points beside the place share one rank. */
  readonly moved: readonly RankChange[];
}

/** A point nobody has written anything about yet. */
export const EMPTY_POINT: PointJson = {
  title: "",
  summary: "",
  slotId: "",
  rank: FIRST_RANK,
  threads: [],
  people: [],
  flags: [],
  state: "idea",
  notes: [],
  serves: [],
};

/**
 * Puts the points in order: by rank, and by document id where two ranks are equal. The order is the same on every
 * machine.
 *
 * @typeParam P - the type of the points
 * @param points - the points, in any order
 * @returns the points in order, every one of them once
 */
export function orderPoints<P extends StoryPoint>(points: readonly P[]): readonly P[] {
  return [...points].sort((a, b) => compareRanks(a.content.rank, b.content.rank) || compareRanks(a.id, b.id));
}

/**
 * Finds the place for a point at a position of the list.
 *
 * @remarks
 * Points made at the same moment can share a rank. Nothing fits between two of them, so the ones after the place move
 * along; everywhere else no other point changes. Only where a rank would get too long to be saved, all points get new,
 * short ones.
 *
 * @param points - the other points, in any order
 * @param index - the position among them, counted from zero; past the end is the end
 * @returns the rank to take and the points to move with it
 */
export function placeAt(points: readonly StoryPoint[], index: number): PointPlace {
  const order = orderPoints(points);
  const at = Math.min(Math.max(0, Math.trunc(index)), order.length);
  const before = order[at - 1]?.content.rank ?? null;
  const after = order[at]?.content.rank ?? null;
  if (before === null || after === null || before !== after) return fitting({ rank: rankBetween(before, after), moved: [] }, order, at);
  const ties = order.slice(at).filter((point) => point.content.rank === before);
  const beyond = order[at + ties.length]?.content.rank ?? null;
  const [rank, ...rest] = ranksBetween(before, beyond, ties.length + 1);
  return fitting({ rank: rank ?? FIRST_RANK, moved: ties.map((point, tie) => ({ id: point.id, rank: rest[tie] ?? point.content.rank })) }, order, at);
}

/**
 * Keeps a place whose ranks can be saved, and otherwise gives every point a short rank in the same order.
 *
 * @param place - the place
 * @param order - the other points, in order
 * @param at - the position of the place among them
 * @returns the place to take
 */
function fitting(place: PointPlace, order: readonly StoryPoint[], at: number): PointPlace {
  if ([place, ...place.moved].every((entry) => entry.rank.length <= RANK_LIMIT)) return place;
  const ranks = ranksBetween(null, null, order.length + 1);
  return { rank: ranks[at] ?? FIRST_RANK, moved: order.map((point, index) => ({ id: point.id, rank: ranks[index < at ? index : index + 1] ?? point.content.rank })) };
}

/**
 * Moves a point to a position of the list.
 *
 * @param points - the points, in any order
 * @param id - the document id of the point to move
 * @param index - its new position, counted from zero among all points; past the end is the end
 * @returns the ranks to store, the moved point's first; empty if it is there already or not in the list
 */
export function movePoint(points: readonly StoryPoint[], id: string, index: number): readonly RankChange[] {
  const order = orderPoints(points);
  const from = order.findIndex((point) => point.id === id);
  const to = Math.min(Math.max(0, Math.trunc(index)), order.length - 1);
  if (from === -1 || from === to) return [];
  const { rank, moved } = placeAt(order.filter((point) => point.id !== id), to);
  return [{ id, rank }, ...moved];
}

/**
 * Gives a point another rank.
 *
 * @param point - the point
 * @param rank - the rank
 * @returns the point
 */
export function setRank(point: PointJson, rank: string): PointJson {
  return point.rank === rank ? point : { ...point, rank };
}

/**
 * Writes the title or what happens.
 *
 * @param point - the point
 * @param field - the text to write
 * @param text - the text, as typed
 * @returns the point
 */
export function setPointText(point: PointJson, field: "title" | "summary", text: string): PointJson {
  return point[field] === text ? point : { ...point, [field]: text };
}

/**
 * Puts a point into a slot of the story or takes it out.
 *
 * @param point - the point
 * @param slotId - the slot's id, or empty for a loose point
 * @returns the point
 */
export function setPointSlot(point: PointJson, slotId: string): PointJson {
  return point.slotId === slotId ? point : { ...point, slotId };
}

/**
 * Says how settled a point is.
 *
 * @param point - the point
 * @param state - the state
 * @returns the point
 */
export function setAgreement(point: PointJson, state: AgreementKey): PointJson {
  return point.state === state ? point : { ...point, state };
}

/**
 * Adds a note at the end.
 *
 * @param point - the point
 * @param id - a new stable id
 * @param text - the text, as typed
 * @returns the point
 */
export function addNote(point: PointJson, id: string, text: string): PointJson {
  return { ...point, notes: [...point.notes, { id, text }] };
}

/**
 * Writes a note.
 *
 * @param point - the point
 * @param id - the note's id
 * @param text - the text, as typed
 * @returns the point, unchanged if the note is gone
 */
export function editNote(point: PointJson, id: string, text: string): PointJson {
  if (!point.notes.some((note) => note.id === id && note.text !== text)) return point;
  return { ...point, notes: point.notes.map((note) => (note.id === id ? { ...note, text } : note)) };
}

/**
 * Removes a note.
 *
 * @param point - the point
 * @param id - the note's id
 * @returns the point
 */
export function removeNote(point: PointJson, id: string): PointJson {
  return point.notes.some((note) => note.id === id) ? { ...point, notes: point.notes.filter((note) => note.id !== id) } : point;
}

/**
 * Puts a point on a thread or takes it off.
 *
 * @param point - the point
 * @param threadId - the thread's id in the story
 * @param on - whether the point belongs to it
 * @returns the point
 */
export function setPointThread(point: PointJson, threadId: string, on: boolean): PointJson {
  if (point.threads.some((thread) => thread.id === threadId) === on) return point;
  return { ...point, threads: on ? [...point.threads, { id: threadId }] : point.threads.filter((thread) => thread.id !== threadId) };
}

/**
 * Adds a character who takes part, once.
 *
 * @param point - the point
 * @param id - a new stable id
 * @param character - the character
 * @returns the point, unchanged if the character takes part already
 */
export function addPerson(point: PointJson, id: string, character: CharacterRef): PointJson {
  if (point.people.some((person) => person.character.character.document === character.character.document)) return point;
  return { ...point, people: [...point.people, { id, character }] };
}

/**
 * Removes a character from a point, also where two people added the same one at once.
 *
 * @param point - the point
 * @param characterId - the character's document id
 * @returns the point
 */
export function removePerson(point: PointJson, characterId: string): PointJson {
  const people = point.people.filter((person) => person.character.character.document !== characterId);
  return people.length === point.people.length ? point : { ...point, people };
}

/**
 * Adds a flag the point sets or needs.
 *
 * @param point - the point
 * @param id - a new stable id
 * @param flag - the flag
 * @param meaning - whether the point sets or needs it
 * @returns the point, unchanged if it does that with the flag already
 */
export function addFlag(point: PointJson, id: string, flag: FlagRef, meaning: FlagMeaningKey): PointJson {
  const there = point.flags.some((use) => use.meaning === meaning && use.flag.flag === flag.flag && use.flag.world.document === flag.world.document);
  return there ? point : { ...point, flags: [...point.flags, { id, flag, meaning }] };
}

/**
 * Removes a flag from a point.
 *
 * @param point - the point
 * @param id - the id of the point's entry, not of the flag
 * @returns the point
 */
export function removeFlag(point: PointJson, id: string): PointJson {
  return point.flags.some((use) => use.id === id) ? { ...point, flags: point.flags.filter((use) => use.id !== id) } : point;
}
