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
 * Tests how moments are written down: each sentence becomes one moment in its place, also when answers get lost, two
 * people write at once or a moment is sent twice.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { RANK_LIMIT } from "../model/limits.ts";
import { EMPTY_POINT, movePoint, orderPoints, setRank } from "../model/points.ts";
import type { RankChange, StoryPoint } from "../model/points.ts";
import type { Choices } from "../testing/random.ts";
import { choicesOf } from "../testing/random.ts";

import { asPoint, sentencesOf, writeDown } from "./newMoments.ts";
import type { Anchor, NewMoment } from "./keptMoments.ts";

/** A person who writes. */
interface Writer {
  /** What the person wrote and the list does not have yet. */
  queue: readonly NewMoment[];
  /** Where the next sentence goes. */
  after: Anchor | null;
  /** The points as the person's browser knows them; behind the server until it reads them. */
  seen: readonly StoryPoint[];
}

/** The server's points, and how it makes one: as the action does, one of every id. */
class Server {
  /** The points. */
  points: readonly StoryPoint[] = [];

  /**
   * Makes a point.
   *
   * @param entry - what is sent
   * @param again - whether an id that was used makes no second point
   */
  create(entry: NewMoment, again: boolean): void {
    const there = this.points.some((point) => point.id === entry.id);
    if (again && there) return;
    this.points = [...this.points, { id: there ? `${entry.id}-${String(this.points.length)}` : entry.id, content: { ...EMPTY_POINT, title: entry.title, rank: entry.rank, slotId: entry.slotId } }];
  }

  /**
   * Stores ranks.
   *
   * @param changes - the ranks
   */
  order(changes: readonly RankChange[]): void {
    this.points = this.points.map((point) => ({ id: point.id, content: setRank(point.content, changes.find((change) => change.id === point.id)?.rank ?? point.content.rank) }));
  }
}

/**
 * Makes the ids and tails of a run.
 *
 * @param choices - the run's choices
 * @returns what `writeDown` takes
 */
function makers(choices: Choices): { readonly newId: () => string; readonly newTail: () => string } {
  let ids = 0;
  return {
    newId: () => {
      ids += 1;
      return `k${String(ids)}`;
    },
    newTail: () => Array.from({ length: 6 }, () => choices.pick([..."123456789ABCabc"])).join(""),
  };
}

/**
 * Plays two people who write, move and lose answers, and checks that each sentence is there once and in its order.
 *
 * @param seed - the seed
 * @param again - whether the server finds a moment again
 * @throws AssertionError if a sentence is missing, there twice or out of its order
 */
function play(seed: number, again: boolean): void {
  const choices = choicesOf(seed);
  const server = new Server();
  const make = makers(choices);
  const people: readonly Writer[] = [0, 1].map(() => ({ queue: [], after: null, seen: [] }));
  const written: string[] = [];
  const runs: (readonly string[])[] = [];
  /**
   * Sends the first moment of a person.
   *
   * @param person - the person
   * @param answered - whether the answer comes back
   */
  const send = (person: Writer, answered: boolean): void => {
    const next = person.queue.find((entry) => entry.state !== "saved");
    if (next === undefined) return;
    server.order(next.moved);
    server.create(next, again);
    person.queue = person.queue.map((entry): NewMoment => (entry.id !== next.id ? entry : { ...entry, state: answered ? "saved" : "waiting" }));
  };
  const read = (person: Writer): void => {
    person.seen = server.points;
    person.queue = person.queue.filter((entry) => !person.seen.some((point) => point.id === entry.id));
  };
  for (let step = 0; step < 50; step += 1) {
    const person = choices.pick(people);
    const action = choices.pick(["write", "write", "write", "send", "send", "lose", "read", "anchor", "move"]);
    if (action === "write") {
      const sentences = Array.from({ length: 1 + choices.below(3) }, (_, at) => `s${String(written.length + at)}`);
      const next = writeDown(person.seen, person.queue, sentences, { after: person.after, ...make });
      assert.equal(next.written.length, sentences.length);
      person.queue = [...person.queue, ...next.written];
      person.after = next.after;
      written.push(...sentences);
      runs.push(sentences);
      const order = orderPoints([...person.seen, ...person.queue.filter((entry) => !person.seen.some((point) => point.id === entry.id)).map(asPoint)]).map((point) => point.content.title);
      const first = order.indexOf(sentences[0] ?? "");
      assert.deepEqual(order.slice(first, first + sentences.length), sentences, `seed ${String(seed)}: the sentences follow each other`);
    } else if (action === "send") send(person, true);
    else if (action === "lose") send(person, false);
    else if (action === "read") read(person);
    else if (action === "anchor") {
      const point = person.seen.length === 0 || choices.chance(0.3) ? null : choices.pick(person.seen);
      person.after = point === null ? null : { rank: point.content.rank, slotId: point.content.slotId, title: point.content.title };
    } else if (person.seen.length > 0) {
      const moved = choices.pick(person.seen);
      // A moved moment is no longer in the order it was written in.
      for (const [at, run] of runs.entries()) if (run.includes(moved.content.title)) runs[at] = run.filter((title) => title !== moved.content.title);
      server.order(movePoint(server.points, moved.id, choices.below(server.points.length)));
    }
  }
  for (const person of people) {
    while (person.queue.some((entry) => entry.state !== "saved")) {
      read(person);
      send(person, true);
    }
    read(person);
    assert.deepEqual(person.queue, [], `seed ${String(seed)}: nothing stays behind`);
  }
  const titles = orderPoints(server.points).map((point) => point.content.title);
  assert.deepEqual([...titles].sort(), [...written].sort(), `seed ${String(seed)}: every sentence once`);
  for (const run of runs) assert.deepEqual(titles.filter((title) => run.includes(title)), run, `seed ${String(seed)}: what was written together keeps its order`);
}

const SEEDS = seedRange(1, 500, 80);

test(`every sentence becomes one moment, ${seedsTitle(SEEDS, 500)}`, () => {
  for (const seed of SEEDS) play(seed, true);
});

test("the run above notices a server that makes a second moment after a lost answer", () => {
  assert.throws(() => {
    for (const seed of SEEDS) play(seed, false);
  }, assert.AssertionError);
});

test("each line that says something is a sentence of its own", () => {
  assert.deepEqual(sentencesOf("  A knock. \r\n\n\tNobody is there.\rThe lamp goes out.\n"), ["A knock.", "Nobody is there.", "The lamp goes out."]);
  assert.deepEqual(sentencesOf(" \n "), []);
});

test("a moment written after another one joins its part, and the next one follows it", () => {
  const points = ["B", "M", "T"].map((rank) => ({ id: rank, content: { ...EMPTY_POINT, title: rank, rank, slotId: rank === "M" ? "turn" : "" } }));
  const written = writeDown(points, [], ["one", "two"], { after: { rank: "M", slotId: "turn", title: "M" }, ...makers(choicesOf(1)) });

  assert.deepEqual(orderPoints([...points, ...written.written.map(asPoint)]).map((point) => point.content.title), ["B", "M", "one", "two", "T"]);
  assert.deepEqual(written.written.map((entry) => entry.slotId), ["turn", "turn"]);
  assert.equal(written.after?.title, "two");
});

test("a hundred moments after the same one keep ranks that can be saved", () => {
  const make = makers(choicesOf(2));
  const points = ["B", "C"].map((rank) => ({ id: rank, content: { ...EMPTY_POINT, rank } }));
  let queue: readonly NewMoment[] = [];
  for (let count = 0; count < 100; count += 1) queue = [...queue, ...writeDown(points, queue, [String(count)], { after: { rank: "B", slotId: "", title: "" }, ...make }).written];

  for (const entry of queue) assert.ok(entry.rank.length <= RANK_LIMIT && !entry.rank.endsWith("0"), entry.rank);
});
