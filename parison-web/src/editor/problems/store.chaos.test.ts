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
 * Seeded model-based tests of the problem lists against a server whose answers arrive late, out of order, fail, or
 * are overtaken, while people store documents, folders hide documents and lists are followed and dropped.
 *
 * @remarks
 * After every step:
 * - a list shows the answer of the newest request it sent that has come back, never an older one that arrived late;
 * - a failed read keeps the last list, and a document the person may no longer see shows no problems at all;
 * - the project's list never names a document the newest answer left out.
 *
 * Whenever every answer has arrived and every timer has run: each followed list is exactly the server's, with
 * `checking` settled, after a store alone (the lists update after a store without anyone asking) and after a read of
 * everything (as after a reconnect, when hidden documents leave).
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { ListedProblem, ProblemListing } from "@parison/module-sdk";
import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { createProblemStore, GoneError, PROBLEM_RETRY_DELAYS_MS, type ProblemAnswer, type ProblemRequests } from "./store.ts";

/**
 * A small seeded generator.
 *
 * @param seed - the seed
 * @returns numbers in [0, 1)
 */
function mulberry32(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let mixed = state;
    mixed = Math.imul(mixed ^ (mixed >>> 15), mixed | 1);
    mixed ^= mixed + Math.imul(mixed ^ (mixed >>> 7), mixed | 61);
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 4_294_967_296;
  };
}

/**
 * Lets settled promises run their continuations.
 *
 * @returns a promise that settles after the pending ones
 */
function settle(): Promise<void> {
  return new Promise((resolve) => setImmediate(resolve));
}

/** The project. */
const PROJECT = "p1";

/** Its documents. */
const DOCUMENTS = ["d1", "d2", "d3", "d4"] as const;

/** The lists a view can follow: the project's and each document's. */
const KEYS: readonly (string | null)[] = [null, ...DOCUMENTS];

/** Every seed of the long run; the gate runs the first ones. */
const SEEDS = seedRange(1, 120, 25);

/**
 * Builds one problem.
 *
 * @param documentId - the document
 * @param index - its number within the document
 * @param revision - the server's revision, so lists of different times differ
 * @returns the problem
 */
function problem(documentId: string, index: number, revision: number): ListedProblem {
  return {
    source: "core",
    code: "missing-target",
    severity: index % 2 === 0 ? "error" : "warning",
    message: `Points at nothing (${String(revision)})`,
    documentId,
    documentName: documentId.toUpperCase(),
    part: null,
    path: `/lines/${String(index)}`,
    fixes: [],
    documentVersion: revision,
    computedAt: null,
  };
}

/** One request the store sent and the fake has not answered yet. */
interface Pending {
  readonly id: number;
  readonly key: string | null;
  readonly signal: AbortSignal;
  readonly resolve: (answer: ProblemAnswer) => void;
  readonly reject: (error: unknown) => void;
}

/** The fake server: documents, which ones the person sees, and how many reads each still reports a running check. */
class FakeServer {
  revision = 0;
  readonly counts = new Map<string, number>(DOCUMENTS.map((id) => [id, 1]));
  readonly hidden = new Set<string>();
  checking = 0;
  readonly pending: Pending[] = [];
  nextId = 1;
  /** The newest request sent per list. */
  readonly newest = new Map<string | null, number>();

  readonly requests: ProblemRequests = {
    read: (_projectId, documentId, signal) =>
      new Promise<ProblemAnswer>((resolve, reject) => {
        const id = this.nextId++;
        this.newest.set(documentId, id);
        this.pending.push({ id, key: documentId, signal, resolve, reject });
      }),
  };

  /**
   * Answers what the server holds now for a list.
   *
   * @param key - the list
   * @returns the answer, or `null` when the document is hidden
   */
  answer(key: string | null): ProblemAnswer | null {
    if (key !== null && this.hidden.has(key)) {
      return null;
    }
    const documents = key === null ? DOCUMENTS.filter((id) => !this.hidden.has(id)) : [key];
    const problems = documents.flatMap((id) => Array.from({ length: this.counts.get(id) ?? 0 }, (_unused, index) => problem(id, index, this.revision)));
    return { problems, checking: this.checking > 0 };
  }
}

/** A clock whose timers run when the test says. */
class FakeClock {
  readonly timers: { readonly run: () => void; cancelled: boolean }[] = [];
  readonly delays: number[] = [];

  schedule(callback: () => void, delayMs: number): () => void {
    const timer = { run: callback, cancelled: false };
    this.timers.push(timer);
    this.delays.push(delayMs);
    return () => {
      timer.cancelled = true;
    };
  }

  /**
   * Runs the oldest timer that is still due.
   *
   * @returns whether one ran
   */
  fire(): boolean {
    while (this.timers.length > 0) {
      const timer = this.timers.shift();
      if (timer !== undefined && !timer.cancelled) {
        timer.run();
        return true;
      }
    }
    return false;
  }
}

/**
 * Compares the problems of two lists.
 *
 * @param actual - what the store shows
 * @param expected - what it should show
 * @param where - for the message
 */
function sameProblems(actual: readonly ListedProblem[], expected: readonly ListedProblem[], where: string): void {
  assert.deepEqual(
    actual.map((each) => `${each.documentId}${each.path}:${each.message}`),
    expected.map((each) => `${each.documentId}${each.path}:${each.message}`),
    where,
  );
}

/**
 * Runs one seed.
 *
 * @param seed - the seed
 */
async function run(seed: number): Promise<void> {
  const random = mulberry32(seed);
  const server = new FakeServer();
  const clock = new FakeClock();
  const store = createProblemStore({ requests: server.requests, clock });
  const stops = new Map<string | null, () => void>();
  /** What each list must show: the problems of the newest answer that came back, and whether that failed. */
  const expected = new Map<string | null, { problems: readonly ListedProblem[]; status: ProblemListing["status"] }>();
  const where = (step: number, what: string): string => `seed ${String(seed)}, step ${String(step)}: ${what}`;

  const follow = (key: string | null): void => {
    if (!stops.has(key)) {
      stops.set(key, store.subscribe(PROJECT, key, () => undefined));
    }
  };
  follow(null);
  follow("d1");

  const answerOne = async (index: number, fail: boolean): Promise<void> => {
    const [request] = server.pending.splice(index, 1);
    if (request === undefined) {
      return;
    }
    const newest = server.newest.get(request.key) === request.id && !request.signal.aborted;
    const answer = server.answer(request.key);
    if (fail) {
      request.reject(new Error("unreachable"));
      if (newest) {
        const before = expected.get(request.key);
        expected.set(request.key, { problems: before?.problems ?? [], status: "failed" });
      }
    } else if (answer === null) {
      request.reject(new GoneError());
      if (newest) {
        expected.set(request.key, { problems: [], status: "ready" });
      }
    } else {
      if (server.checking > 0) {
        server.checking -= 1;
      }
      request.resolve(answer);
      if (newest) {
        expected.set(request.key, { problems: answer.problems, status: "ready" });
      }
    }
    await settle();
  };

  const check = (step: number): void => {
    for (const key of KEYS) {
      const want = expected.get(key);
      if (want === undefined) {
        continue;
      }
      const shown = store.state(PROJECT, key);
      assert.equal(shown.status, want.status, where(step, `status of ${String(key)}`));
      sameProblems(shown.problems, want.problems, where(step, `list of ${String(key)}`));
    }
  };

  const quiesce = async (step: number): Promise<void> => {
    for (let round = 0; round < 200; round += 1) {
      if (server.pending.length > 0) {
        await answerOne(0, false);
        check(step);
        continue;
      }
      if (!clock.fire()) {
        return;
      }
      await settle();
    }
    assert.fail(where(step, "the lists never settled"));
  };

  const matchesServer = (step: number, after: string): void => {
    for (const key of stops.keys()) {
      const shown = store.state(PROJECT, key);
      const truth = server.answer(key);
      assert.equal(shown.status, "ready", where(step, `${after}: status of ${String(key)}`));
      assert.equal(shown.checking, false, where(step, `${after}: checking of ${String(key)}`));
      sameProblems(shown.problems, truth?.problems ?? [], where(step, `${after}: list of ${String(key)}`));
      for (const hidden of server.hidden) {
        assert.ok(!shown.problems.some((each) => each.documentId === hidden), where(step, `${after}: ${hidden} is hidden`));
      }
    }
  };

  for (let step = 0; step < 60; step += 1) {
    const roll = random();
    if (roll < 0.25) {
      // Someone stores a document: its problems change and checks run for a few reads.
      const document = DOCUMENTS[Math.floor(random() * DOCUMENTS.length)] ?? "d1";
      server.revision += 1;
      server.counts.set(document, Math.floor(random() * 4));
      server.checking = Math.floor(random() * 3);
      store.stored(PROJECT, document);
    } else if (roll < 0.35) {
      // A folder hides or shows a document; the store hears nothing until it reads again.
      const document = DOCUMENTS[Math.floor(random() * DOCUMENTS.length)] ?? "d1";
      if (server.hidden.has(document)) {
        server.hidden.delete(document);
      } else {
        server.hidden.add(document);
      }
    } else if (roll < 0.6 && server.pending.length > 0) {
      await answerOne(Math.floor(random() * server.pending.length), random() < 0.15);
    } else if (roll < 0.7) {
      if (clock.fire()) {
        await settle();
      }
    } else if (roll < 0.8) {
      const key = KEYS[Math.floor(random() * KEYS.length)] ?? null;
      if (stops.has(key) && key !== null) {
        stops.get(key)?.();
        stops.delete(key);
      } else {
        follow(key);
      }
    } else if (roll < 0.85) {
      store.refreshAll();
    } else if (roll < 0.9) {
      // A store with nothing changed on the server: the lists must still end as the server's.
      store.stored(PROJECT, DOCUMENTS[Math.floor(random() * DOCUMENTS.length)] ?? "d1");
    } else {
      await quiesce(step);
      // Every followed list was read after the last store, unless only folders changed since; read all to be sure.
      store.refreshAll();
      await quiesce(step);
      matchesServer(step, "after a read of everything");
    }
    check(step);
  }

  // After a store alone, the followed lists follow the server without anyone asking.
  await quiesce(1000);
  store.refreshAll();
  await quiesce(1000);
  server.revision += 1;
  server.counts.set("d1", 3);
  server.checking = 2;
  store.stored(PROJECT, "d1");
  await quiesce(1001);
  matchesServer(1001, "after a store");
}

describe("problem lists", () => {
  it(`show the newest answer, drop hidden documents and follow stores (${seedsTitle(SEEDS, 120)})`, async () => {
    for (const seed of SEEDS) {
      await run(seed);
    }
  });

  it("read again while a check runs, with growing pauses and an end", async () => {
    const server = new FakeServer();
    server.checking = 100;
    const clock = new FakeClock();
    const store = createProblemStore({ requests: server.requests, clock });
    store.subscribe(PROJECT, null, () => undefined);
    let reads = 0;
    for (let round = 0; round < 50; round += 1) {
      const request = server.pending.shift();
      if (request !== undefined) {
        reads += 1;
        request.resolve(server.answer(null) ?? { problems: [], checking: false });
        await settle();
        continue;
      }
      if (!clock.fire()) {
        break;
      }
    }
    assert.equal(reads, PROBLEM_RETRY_DELAYS_MS.length + 1, "one read, then one per pause, then it waits for a store");
    assert.deepEqual(clock.delays, [...PROBLEM_RETRY_DELAYS_MS]);
    assert.equal(store.state(PROJECT, null).checking, true);
  });

  it("forget a list's problems when the document is gone, and keep them when the server cannot be reached", async () => {
    const server = new FakeServer();
    const clock = new FakeClock();
    const store = createProblemStore({ requests: server.requests, clock });
    const seen: string[] = [];
    store.subscribe(PROJECT, "d2", () => seen.push(store.state(PROJECT, "d2").status));
    server.pending.shift()?.resolve(server.answer("d2") ?? { problems: [], checking: false });
    await settle();
    assert.equal(store.state(PROJECT, "d2").problems.length, 1);

    store.refresh(PROJECT, "d2");
    server.pending.shift()?.reject(new Error("offline"));
    await settle();
    assert.equal(store.state(PROJECT, "d2").status, "failed");
    assert.equal(store.state(PROJECT, "d2").problems.length, 1, "the last list stays while the server cannot be reached");

    store.refresh(PROJECT, "d2");
    server.pending.shift()?.reject(new GoneError());
    await settle();
    assert.deepEqual(store.state(PROJECT, "d2"), { status: "ready", problems: [], checking: false });
    assert.deepEqual(seen, ["ready", "failed", "ready"]);
  });

  it("read a list that was dropped again when it is followed after a store", async () => {
    const server = new FakeServer();
    const clock = new FakeClock();
    const store = createProblemStore({ requests: server.requests, clock });
    const stop = store.subscribe(PROJECT, "d3", () => undefined);
    server.pending.shift()?.resolve(server.answer("d3") ?? { problems: [], checking: false });
    await settle();
    stop();
    server.counts.set("d3", 3);
    store.stored(PROJECT, "d3");
    assert.equal(server.pending.length, 0, "a list nobody follows is not read");
    store.subscribe(PROJECT, "d3", () => undefined);
    assert.equal(store.state(PROJECT, "d3").problems.length, 1, "the last list shows while it is read again");
    server.pending.shift()?.resolve(server.answer("d3") ?? { problems: [], checking: false });
    await settle();
    assert.equal(store.state(PROJECT, "d3").problems.length, 3);
  });
});
