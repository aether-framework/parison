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
 * Tests of the ways out for a moment the server does not take: nothing it may have is taken back unwarned, and nothing
 * that was taken back is made.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { stableId } from "@parison/module-sdk";

import { textsInMemory } from "../service/keptTexts.ts";
import { requestError } from "../testing/pointActions.ts";

import type { NewMoment } from "./keptMoments.ts";
import { MomentQueue } from "./momentQueue.ts";
import { fateOf } from "./requests.ts";

/**
 * Makes a moment that waits.
 *
 * @param title - its sentence
 * @param change - what else differs
 * @returns the moment
 */
const moment = (title: string, change: Partial<NewMoment> = {}): NewMoment => ({ id: stableId(), title, rank: "M", slotId: "", moved: [], open: [], state: "waiting", reason: "", ...change });

/**
 * Lets every answer through.
 *
 * @returns a promise that settles then
 */
const settle = (): Promise<void> => new Promise((resolve) => setTimeout(resolve, 0));

/**
 * Connects a queue with a server that gives one answer after the other.
 *
 * @param queue - the queue
 * @param answers - the status of each failure, zero for none; everything after them works
 * @returns the sentences of every request, and the clock's next turn
 */
function connect(queue: MomentQueue, answers: number[]) {
  const made: string[][] = [];
  const turns: (() => void)[] = [];
  queue.connect({
    create: async (points) => {
      made.push(points.map((point) => point.title));
      const status = answers.shift();
      if (status !== undefined) throw requestError("It failed.", status);
      return {};
    },
    order: async () => ({}),
    refresh: () => undefined,
    describe: (error) => (error as Error).message,
    later: (run) => {
      turns.push(run);
      return () => void turns.splice(turns.indexOf(run), 1);
    },
  });
  return { made, next: async () => { turns.shift()?.(); await settle(); } };
}

describe("a moment the server does not take", () => {
  test("whose answer got lost before a lasting refusal comes back only after the warning", async () => {
    const queue = new MomentQueue();
    const server = connect(queue, [0, 403]);
    const entry = moment("A knock.");
    queue.add([entry]);
    await settle();
    await server.next();
    assert.partialDeepStrictEqual(queue.list(), [{ state: "refused" }]);
    assert.notEqual(queue.list()[0]?.open.length, 0);

    queue.takeBack(entry.id, false);
    assert.equal(queue.list().length, 1);
    assert.equal(queue.typed().text, "");
    queue.takeBack(entry.id, true);
    assert.deepEqual(queue.list(), []);
    assert.equal(queue.typed().text, "A knock.");
  });

  test("that always breaks the server can be taken back, with its words kept beside what is in the field", async () => {
    const queue = new MomentQueue();
    const server = connect(queue, [500, 500, 500]);
    const entry = moment("A knock.");
    queue.add([entry]);
    await settle();
    await server.next();
    assert.partialDeepStrictEqual(queue.list(), [{ state: "waiting", reason: "It failed." }]);
    queue.type({ text: "The lamp." });
    queue.takeBack(entry.id, true);
    assert.equal(queue.typed().text, "The lamp.\nA knock.");
    assert.deepEqual(queue.list(), []);
    await server.next();
    assert.equal(server.made.length, 2);
  });

  test("because nobody is signed in stays, is certainly not stored, and goes out later", async () => {
    const queue = new MomentQueue();
    const server = connect(queue, [401]);
    queue.add([moment("A knock."), moment("The lamp.")]);
    await settle();
    assert.partialDeepStrictEqual(queue.list(), [{ state: "waiting", open: [] }, { state: "waiting", open: [] }]);
    assert.equal(server.made.length, 1);
    await server.next();
    assert.equal(queue.unsaved(), false);
  });

  test("that is taken back in another tab while others get their places is not made", async () => {
    const kept = textsInMemory();
    const queue = new MomentQueue(kept);
    const entry = moment("A knock.", { moved: [{ id: "p1", rank: "T" }] });
    const made: string[] = [];
    queue.connect({
      create: async (points) => void made.push(...points.map((point) => point.title)),
      order: async () => {
        // The other tab shares what is kept.
        kept.write(entry.id, null);
      },
      refresh: () => undefined,
      describe: String,
      later: () => () => undefined,
    });
    queue.add([entry]);
    await settle();
    assert.deepEqual(made, []);
    assert.deepEqual(queue.list(), []);
  });
});

test("an error that carries no answer of the server leaves open whether the moment is stored", () => {
  assert.equal(fateOf(new TypeError("Failed to fetch")), "unknown");
  assert.equal(fateOf(null), "unknown");
  assert.equal(fateOf(requestError("", 401)), "later");
  assert.equal(fateOf(requestError("", 429)), "later");
  assert.equal(fateOf(requestError("", 403)), "refused");
});
