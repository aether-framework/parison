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
 * Tests the moves shown before the server's answer: the list never jumps back to the old place, never keeps a place a
 * colleague changed since, and loses no moment.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { EMPTY_POINT, movePoint, orderPoints, setRank } from "../model/points.ts";
import type { RankChange } from "../model/points.ts";
import { choicesOf } from "../testing/random.ts";

import { addMoves, pendingMoves, settleMoves, withMoves } from "./moves.ts";
import type { Moves, VersionedPoint } from "./moves.ts";

/**
 * Stores ranks and raises the versions of what changed.
 *
 * @param points - the points
 * @param changes - the ranks
 * @returns the points
 */
function store(points: readonly VersionedPoint[], changes: readonly RankChange[]): readonly VersionedPoint[] {
  return points.map((point) => {
    const rank = changes.find((change) => change.id === point.id)?.rank;
    return rank === undefined || rank === point.content.rank ? point : { ...point, version: point.version + 1, content: setRank(point.content, rank) };
  });
}

/**
 * Plays two people who move moments at once, with refused moves and late reads.
 *
 * @param seed - the seed
 * @throws AssertionError if a moment is missing, or the two end with different lists
 */
function play(seed: number): void {
  const choices = choicesOf(seed);
  let server: readonly VersionedPoint[] = ["B", "F", "M", "T", "b", "k"].map((rank, at) => ({ id: `p${String(at)}`, version: 1, content: { ...EMPTY_POINT, rank } }));
  const people = [0, 1].map(() => ({ stored: server, moves: new Map() as Moves, sent: [] as (readonly RankChange[])[] }));
  for (let step = 0; step < 60; step += 1) {
    const person = choices.pick(people);
    const action = choices.pick(["move", "move", "answer", "refuse", "read", "read"]);
    if (action === "move") {
      const shown = orderPoints(withMoves(person.stored, person.moves));
      const moved = choices.pick(shown);
      const to = choices.below(shown.length);
      const changes = movePoint(shown, moved.id, to);
      if (changes.length === 0) continue;
      person.moves = addMoves(person.moves, person.stored, changes);
      person.sent.push(changes);
      assert.equal(orderPoints(withMoves(person.stored, person.moves))[to]?.id, moved.id, `seed ${String(seed)}: the moment stands where it was put at once`);
    } else if (action === "answer" || action === "refuse") {
      const changes = person.sent.shift();
      if (changes === undefined) continue;
      if (action === "answer") server = store(server, changes);
      person.moves = settleMoves(person.moves, changes, action === "answer");
    } else {
      person.stored = server;
      person.moves = pendingMoves(person.moves, person.stored);
    }
    assert.equal(new Set(withMoves(person.stored, person.moves).map((point) => point.id)).size, 6, `seed ${String(seed)}: every moment is there once`);
  }
  for (const person of people) {
    for (const changes of person.sent.splice(0)) {
      server = store(server, changes);
      person.moves = settleMoves(person.moves, changes, true);
    }
  }
  for (const person of people) {
    person.stored = server;
    person.moves = pendingMoves(person.moves, person.stored);
    assert.deepEqual([...person.moves.keys()], [], `seed ${String(seed)}: no place is shown that the server does not have`);
    assert.deepEqual(orderPoints(withMoves(person.stored, person.moves)), orderPoints(server));
  }
}

const SEEDS = seedRange(1, 500, 80);

test(`two people who move moments at once end with the same list and every moment, ${seedsTitle(SEEDS, 500)}`, () => {
  for (const seed of SEEDS) play(seed);
});

test("an answer that comes after another move of the same moment leaves the later one", () => {
  const points: readonly VersionedPoint[] = [{ id: "a", version: 1, content: { ...EMPTY_POINT, rank: "B" } }];
  const first = [{ id: "a", rank: "M" }];
  const moves = addMoves(addMoves(new Map(), points, first), points, [{ id: "a", rank: "T" }]);

  assert.equal(settleMoves(moves, first, false).get("a")?.rank, "T");
  assert.equal(withMoves(points, settleMoves(moves, first, true))[0]?.content.rank, "T");
});

test("a move of a moment that is gone is forgotten", () => {
  const points: readonly VersionedPoint[] = [{ id: "a", version: 1, content: { ...EMPTY_POINT, rank: "B" } }];
  const moves = addMoves(new Map(), points, [{ id: "a", rank: "M" }]);

  assert.equal(pendingMoves(moves, points), moves);
  assert.equal(pendingMoves(moves, []).size, 0);
});
