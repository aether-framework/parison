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
 * Tests the list of points and the edits of one point: no point vanishes or appears twice, a move puts it where it was
 * put, and an edit keeps what it does not know.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { PointJson } from "../api.ts";
import { choicesOf } from "../testing/random.ts";

import { RANK_LIMIT } from "./limits.ts";
import { addFlag, addNote, addPerson, editNote, EMPTY_POINT, movePoint, orderPoints, placeAt, removeFlag, removeNote, removePerson, setAgreement, setPointSlot, setPointText, setPointThread, setRank } from "./points.ts";
import type { RankChange, StoryPoint } from "./points.ts";

/**
 * Stores ranks, as the documents would.
 *
 * @param points - the points
 * @param changes - the ranks
 * @returns the points
 */
function store(points: readonly StoryPoint[], changes: readonly RankChange[]): readonly StoryPoint[] {
  const ranks = new Map(changes.map((change) => [change.id, change.rank]));
  return points.map((point) => ({ id: point.id, content: setRank(point.content, ranks.get(point.id) ?? point.content.rank) }));
}

/**
 * Plays a seeded run of adding, moving and removing points, and checks the list against a plain list of ids.
 *
 * @param seed - the seed
 * @param move - the move under test
 * @throws AssertionError if the list and the plain one differ
 */
function play(seed: number, move: typeof movePoint): void {
  const choices = choicesOf(seed);
  let points: readonly StoryPoint[] = [];
  let ids: string[] = [];
  const check = (step: string): void => {
    assert.deepEqual(orderPoints(points).map((point) => point.id), ids, `seed ${String(seed)}: ${step}`);
  };
  for (let step = 0; step < 60; step += 1) {
    const at = choices.below(ids.length + 1);
    const action = ids.length === 0 ? "add" : choices.pick(["add", "add", "remove", "double", "move", "move", "move"]);
    if (action === "add") {
      const id = `p${String(step)}`;
      const place = placeAt(points, at);
      points = [...store(points, place.moved), { id, content: { ...EMPTY_POINT, rank: place.rank } }];
      ids.splice(at, 0, id);
      check(`added ${id} at ${String(at)}`);
    } else if (action === "remove") {
      const gone = choices.pick(ids);
      points = points.filter((point) => point.id !== gone);
      ids = ids.filter((id) => id !== gone);
      check(`removed ${gone}`);
    } else if (action === "double") {
      // Colleagues who made points at the same moment: both got the same rank.
      const rank = choices.pick(points).content.rank;
      points = [...points, { id: `q${String(step)}`, content: { ...EMPTY_POINT, rank } }];
      ids = orderPoints(points).map((point) => point.id);
    } else {
      const moved = choices.pick(ids);
      const to = choices.below(ids.length);
      points = store(points, move(points, moved, to));
      ids = ids.filter((id) => id !== moved);
      ids.splice(to, 0, moved);
      check(`moved ${moved} to ${String(to)}`);
    }
  }
}

const SEEDS = seedRange(1, 500, 80);

test(`every point is in the list once and stands where it was put, ${seedsTitle(SEEDS, 500)}`, () => {
  for (const seed of SEEDS) play(seed, movePoint);
});

test("the run above notices a move that leaves points with equal ranks alone", () => {
  const careless: typeof movePoint = (points, id, index) => movePoint(points, id, index).slice(0, 1);

  assert.throws(() => {
    for (const seed of SEEDS) play(seed, careless);
  }, assert.AssertionError);
});

test("moving a point between two different ranks changes that point alone", () => {
  const points = ["B", "M", "T", "k"].map((rank) => ({ id: rank, content: { ...EMPTY_POINT, rank } }));

  for (const point of points) for (let to = 0; to < 4; to += 1) assert.ok(movePoint(points, point.id, to).every((change) => change.id === point.id));
  assert.deepEqual(movePoint(points, "M", 1), [], "where it is");
  assert.deepEqual(movePoint(points, "gone", 1), [], "a point that is gone");
});

test("a point that only fits behind a rank too long to be saved gives all points short ranks in the same order", () => {
  const crowded = "V".repeat(RANK_LIMIT);
  for (const after of [`${crowded.slice(1)}W`, crowded]) {
    const points = ["B", crowded, after, "k"].map((rank, at) => ({ id: `p${String(at)}`, content: { ...EMPTY_POINT, rank } }));
    const moved = store(points, movePoint(points, "p3", 2));

    assert.deepEqual(orderPoints(moved).map((point) => point.id), ["p0", "p1", "p3", "p2"]);
    for (const point of moved) assert.ok(point.content.rank.length <= RANK_LIMIT && !point.content.rank.endsWith("0"), point.id);
  }
});

/** A point as a newer version stores it: with fields, and fields of elements, this one does not know. */
const NEWER = {
  ...EMPTY_POINT,
  mood: "grim",
  notes: [{ id: "n1", text: "Gate creaks", pinned: true }, { id: "n2", text: "Rain" }],
  threads: [{ id: "t1", weight: 2 }],
} as unknown as PointJson;

test("an edit changes its own place and keeps fields of a newer version", () => {
  const edited = [
    (point: PointJson) => setPointText(point, "title", "The gate"),
    (point: PointJson) => setPointText(point, "summary", "It opens.\nOnce."),
    (point: PointJson) => setPointSlot(point, "s1"),
    (point: PointJson) => setAgreement(point, "agreed"),
    (point: PointJson) => addNote(point, "n3", "Who has the key?"),
    (point: PointJson) => editNote(point, "n1", "The gate creaks"),
    (point: PointJson) => removeNote(point, "n2"),
    (point: PointJson) => setPointThread(point, "t2", true),
    (point: PointJson) => addPerson(point, "c1", { character: { document: "mira" } }),
    (point: PointJson) => addFlag(point, "f1", { world: { document: "w" }, flag: "key" }, "needs"),
  ].reduce((point, edit) => edit(point), NEWER);

  assert.deepEqual(edited, {
    ...NEWER,
    title: "The gate",
    summary: "It opens.\nOnce.",
    slotId: "s1",
    state: "agreed",
    notes: [{ id: "n1", text: "The gate creaks", pinned: true }, { id: "n3", text: "Who has the key?" }],
    threads: [{ id: "t1", weight: 2 }, { id: "t2" }],
    people: [{ id: "c1", character: { character: { document: "mira" } } }],
    flags: [{ id: "f1", flag: { world: { document: "w" }, flag: "key" }, meaning: "needs" }],
  });
});

test("an edit with nothing to do returns the same point", () => {
  const point = addFlag(addPerson(NEWER, "c1", { character: { document: "mira" } }), "f1", { world: { document: "w" }, flag: "key" }, "needs");

  for (const same of [
    setRank(point, point.rank),
    setPointText(point, "title", ""),
    setPointSlot(point, ""),
    setAgreement(point, "idea"),
    editNote(point, "n1", "Gate creaks"),
    editNote(point, "gone", "x"),
    removeNote(point, "gone"),
    setPointThread(point, "t1", true),
    setPointThread(point, "t9", false),
    addPerson(point, "c2", { character: { document: "mira" } }),
    removePerson(point, "nobody"),
    addFlag(point, "f2", { world: { document: "w" }, flag: "key" }, "needs"),
    removeFlag(point, "gone"),
  ]) assert.equal(same, point);
});

test("a person added twice by two people at once leaves with one click", () => {
  const twice = { ...EMPTY_POINT, people: ["c1", "c2"].map((id) => ({ id, character: { character: { document: "mira" } } })) };

  assert.deepEqual(removePerson(twice, "mira").people, []);
});
