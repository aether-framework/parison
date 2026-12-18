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
 * Refused saves of a document stored in parts, under chaos: Mira edits the head and the parts of a board while the
 * rules that let her change them rotate mid-edit (some parts refused, the head refused, everything refused, nothing
 * refused), a module rule lets her only read and then change again, she loses and regains the right to edit, Ada's
 * agent changes the same parts on the server, saves fail, the page is closed offline and opened again. After every
 * step nothing Mira typed may be gone without her decision: it is stored, or in what she sees, or held as a refused
 * or conflicting version, or in the browser's storage; a store the rules let only read takes no change; and at the
 * end, with the rules lifted, she holds what the server holds.
 *
 * @remarks
 * Every value is a token no one else writes (`t17`). Mira's tokens are released only by her own step that takes them
 * out of what she sees, or once stored, by a later change of anyone's. Seeds are fixed; a failure names the seed and
 * every step before it.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { AgentReference } from "../../contracts/agents.ts";
import { HEAD_CONFLICT } from "../../contracts/parts.ts";
import { DOCUMENT_TIMING, type UserReferenceView } from "../../contracts/protocol.ts";
import type { FakeHost } from "../../contracts/testing.ts";
import { createFakeHost, FAKE_PROJECT_ID, fakeHostBridge } from "../../testing/fakeHost.ts";
import { patience } from "../../testing/patience.ts";
import { seedRange } from "../../testing/seeds.ts";
import { deepEqual } from "../store/diff.ts";
import { PartsStore } from "./parts.ts";

/** A part: cell values and a label. */
interface Cells {
  readonly values: readonly string[];
  readonly label?: string;
}

/** The head. */
interface Head {
  readonly title: string;
}

/** The parts of the board. */
const KEYS = ["cells/0", "cells/1", "cells/2", "cells/3"] as const;

/** The module of the board. */
const MODULE = "acme.board";

/** The owner the store's parts are wanted by. */
const OWNER = Symbol("chaos");

/** Ada's agent, a participant of its own. */
const LEKTOR: AgentReference = { connectionId: "c-lektor", name: "Lektor-Bot", ownParticipant: true, personId: "user-ada", personName: "Ada" };

/** The agent as the server names its changes. */
const AGENT: UserReferenceView = { username: "ada", displayName: "Ada", agent: LEKTOR };

/** The rules Mira works under in turn: the keys (`@head` for the head) she may not change; `all` refuses everything. */
const RULES: readonly (readonly string[] | "all")[] = [["cells/0", "cells/1"], [HEAD_CONFLICT], [], "all", ["cells/2"]];

/** A run. */
interface Run {
  readonly seed: number;
  readonly next: () => number;
  readonly host: FakeHost;
  store: PartsStore<Head, Cells>;
  readonly log: string[];
  readonly mine: Set<string>;
  readonly released: Set<string>;
  readonly delivered: Set<string>;
  tokens: number;
  rule: number;
  moduleRead: boolean;
  viewer: boolean;
}

/**
 * Creates a seeded generator of numbers (mulberry32).
 *
 * @param seed - the seed
 * @returns the next number in `[0, 1)` per call
 */
function random(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let mixed = state;
    mixed = Math.imul(mixed ^ (mixed >>> 15), mixed | 1);
    mixed ^= mixed + Math.imul(mixed ^ (mixed >>> 7), mixed | 61);
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 4294967296;
  };
}

/**
 * Collects the tokens in a value.
 *
 * @param value - any JSON value
 * @param into - the set to add to
 * @returns `into`
 */
function tokensIn(value: unknown, into: Set<string> = new Set()): Set<string> {
  if (typeof value === "string") {
    if (/^t\d+$/.test(value)) {
      into.add(value);
    }
  } else if (Array.isArray(value)) {
    value.forEach((element) => tokensIn(element, into));
  } else if (typeof value === "object" && value !== null) {
    Object.values(value).forEach((element) => tokensIn(element, into));
  }
  return into;
}

/**
 * Collects the tokens Mira sees: the head, the parts and the versions held for her decision.
 *
 * @param run - the run
 * @returns the tokens
 */
function seen(run: Run): Set<string> {
  const snapshot = run.store.getSnapshot();
  const tokens = tokensIn(snapshot.head);
  for (const part of snapshot.parts.values()) {
    tokensIn(part, tokens);
  }
  for (const conflict of snapshot.conflicts) {
    tokensIn(conflict.discarded, tokens);
  }
  return tokens;
}

/**
 * Collects the tokens Mira still has: those she sees and those in the browser's storage for the board.
 *
 * @param run - the run
 * @returns the tokens
 */
function kept(run: Run): Set<string> {
  const tokens = seen(run);
  const storage = run.host.storage;
  for (let index = 0; storage !== null && index < storage.length; index++) {
    const key = storage.key(index) ?? "";
    if (key.includes(":mira:board")) {
      try {
        tokensIn(JSON.parse(storage.getItem(key) ?? "null"), tokens);
      } catch {
        // Not JSON: a sign of life, no content.
      }
    }
  }
  return tokens;
}

/**
 * Waits for a promise of the store while driving the fake clock, so that a pause the store takes (a retry, a timeout,
 * a heartbeat) passes; a promise that never settles fails the run with its steps instead of hanging the test.
 *
 * @param run - the run
 * @param promise - the promise
 * @param what - what is awaited, for the failure
 * @returns a promise that settles when the promise did
 */
async function drive(run: Run, promise: Promise<unknown>, what: string): Promise<void> {
  let done = false;
  let failure: unknown = null;
  promise.then(
    () => {
      done = true;
    },
    (error: unknown) => {
      done = true;
      failure = error;
    },
  );
  for (let round = 0; round < 200 && !done; round++) {
    // Retries back off up to their longest pause, which several failed requests in a row reach.
    await run.host.clock.advance(round < 5 ? 0 : round < 40 ? DOCUMENT_TIMING.quietMs : DOCUMENT_TIMING.retryMaxMs);
  }
  if (!done) {
    fail(run, `${what} never settled`);
  }
  if (failure !== null) {
    throw failure;
  }
}

/**
 * Opens Mira's store and waits until it has the head and every part.
 *
 * @param run - the run
 * @returns a promise that settles when the store is ready
 */
async function open(run: Run): Promise<void> {
  run.store = new PartsStore<Head, Cells>(fakeHostBridge(run.host), FAKE_PROJECT_ID, "board");
  await drive(run, run.store.started, "opening the store");
  run.store.want(OWNER, [...KEYS]);
  await run.host.clock.advance(0);
}

/**
 * Applies the current rule on the server.
 *
 * @param run - the run
 */
function applyRule(run: Run): void {
  const rule = RULES[run.rule % RULES.length] ?? [];
  run.host.server.restrictParts("board", (key, by) => by.username === "mira" && by.agent === undefined && (rule === "all" || rule.includes(key)));
}

/**
 * Starts a run.
 *
 * @param seed - the seed
 * @returns the run
 */
async function start(seed: number): Promise<Run> {
  const host = createFakeHost({ user: { username: "mira", displayName: "Mira" } });
  const parts: Record<string, Cells> = {};
  for (const key of KEYS) {
    parts[key] = { values: ["a", "b"] };
  }
  host.server.add({ id: "board", module: MODULE, type: "board", content: { head: { title: "Board" }, parts }, parted: true });
  const run = { seed, next: random(seed), host, log: [], mine: new Set(), released: new Set(), delivered: new Set(), tokens: 0, rule: 0, moduleRead: false, viewer: false } as unknown as Run;
  applyRule(run);
  await open(run);
  return run;
}

/**
 * Picks a number below a bound.
 *
 * @param run - the run
 * @param bound - the bound, at least 1
 * @returns an integer in `[0, bound)`
 */
function pick(run: Run, bound: number): number {
  return Math.floor(run.next() * bound);
}

/**
 * Fails with the seed, the steps and the state.
 *
 * @param run - the run
 * @param message - what is wrong
 */
function fail(run: Run, message: string): never {
  const snapshot = run.store.getSnapshot();
  assert.fail(
    `${message}\nseed ${String(run.seed)}, step ${String(run.log.length)}\n${run.log.map((line, index) => `${String(index + 1)}. ${line}`).join("\n")}\n`
      + `server: ${JSON.stringify(run.host.server.get("board")?.content)}\nmira: ${snapshot.status} ${String(snapshot.readOnly)} ${JSON.stringify(snapshot.head)} ${JSON.stringify([...snapshot.parts])} held ${JSON.stringify(snapshot.conflicts.map((conflict) => [conflict.key, conflict.kind, conflict.refused === true, conflict.discarded]))}`,
  );
}

/**
 * Runs one of Mira's own steps and releases the tokens it took out of what she sees.
 *
 * @param run - the run
 * @param action - the step
 */
function own(run: Run, action: () => void): void {
  const before = seen(run);
  action();
  const after = seen(run);
  for (const token of before) {
    if (!after.has(token)) {
      run.released.add(token);
    }
  }
}

/**
 * Remembers every token a stored version carried.
 *
 * @param run - the run
 */
function noteDelivered(run: Run): void {
  for (const save of run.host.server.partSaves) {
    if (save.problem === null) {
      tokensIn(save.changes, run.delivered);
    }
  }
  tokensIn(run.host.server.get("board")?.content, run.delivered);
}

/**
 * Sets the effective access Mira works with: the module only to read, or no rule.
 *
 * @param run - the run
 */
function applyAccess(run: Run): void {
  run.host.setEffectiveAccess(run.moduleRead ? { role: "EDITOR", modules: { [MODULE]: { access: "READ", scopes: {} } } } : null);
}

/**
 * Takes one random step.
 *
 * @param run - the run
 * @returns a promise that settles when the step is done
 */
async function step(run: Run): Promise<void> {
  const clock = run.host.clock;
  const key = KEYS[pick(run, KEYS.length)] ?? "cells/0";
  const say = (line: string): void => {
    run.log.push(line);
  };
  switch (pick(run, 16)) {
    case 0:
    case 1:
    case 2:
    case 3: {
      const token = `t${String(++run.tokens)}`;
      const label = pick(run, 2) === 0;
      let taken = false;
      own(run, () => {
        taken = run.store.editPart(key, (part) => (label ? { values: part?.values ?? [], label: token } : { ...part, values: [token, ...(part?.values ?? []).slice(1)] }));
      });
      say(`mira: ${key}.${label ? "label" : "values[0]"} = ${token} -> ${String(taken)}`);
      if (taken) {
        run.mine.add(token);
      }
      if (taken && (run.moduleRead || run.viewer)) {
        fail(run, "a store the rules let only read took a change");
      }
      break;
    }
    case 4: {
      const token = `t${String(++run.tokens)}`;
      let taken = false;
      own(run, () => {
        taken = run.store.editHead(() => ({ title: token }));
      });
      say(`mira: title = ${token} -> ${String(taken)}`);
      if (taken) {
        run.mine.add(token);
      }
      break;
    }
    case 5:
    case 6: {
      const token = `t${String(++run.tokens)}`;
      run.host.server.editPart("board", key, (part) => ({ ...(part as Cells), values: [...((part as Cells | undefined)?.values ?? []).slice(0, 1), token] }), AGENT);
      say(`Lektor-Bot: ${key}.values[1] = ${token} (stored)`);
      break;
    }
    case 7:
      say("mira's store re-reads");
      await drive(run, run.store.refresh(), "a re-read");
      break;
    case 8:
      say("mira saves");
      await drive(run, run.store.flush(), "a save");
      break;
    case 9:
      say("time passes");
      await clock.advance([DOCUMENT_TIMING.quietMs, DOCUMENT_TIMING.maxDelayMs, DOCUMENT_TIMING.retryMaxMs][pick(run, 3)] as number);
      break;
    case 10:
      run.rule++;
      applyRule(run);
      say(`the rules change: Mira may not change ${JSON.stringify(RULES[run.rule % RULES.length])}`);
      break;
    case 11:
      run.moduleRead = !run.moduleRead;
      applyAccess(run);
      say(run.moduleRead ? "a module rule lets Mira only read" : "the module rule is lifted");
      break;
    case 12:
      run.viewer = !run.viewer;
      run.host.setRole(run.viewer ? "VIEWER" : "EDITOR");
      say(run.viewer ? "Mira loses the right to edit" : "Mira gets the right to edit back");
      break;
    case 13: {
      const conflicts = run.store.getSnapshot().conflicts;
      const conflict = conflicts[pick(run, Math.max(1, conflicts.length))];
      if (conflict === undefined) {
        say("mira: nothing to decide");
      } else if (pick(run, 2) === 0) {
        say(`mira keeps hers at ${conflict.key}${conflict.refused === true ? " (refused)" : ""}`);
        own(run, () => {
          run.store.keepMine(conflict.id);
        });
      } else {
        say(`mira takes the saved one at ${conflict.key}${conflict.refused === true ? " (refused)" : ""}`);
        own(run, () => {
          run.store.takeTheirs(conflict.id);
        });
      }
      break;
    }
    case 14:
      say("the next save fails on the network");
      run.host.server.failNext("parts", { problem: "network" });
      break;
    default:
      say("mira closes the page while offline and opens it again");
      run.host.server.failNext("parts", { problem: "network" });
      await drive(run, run.store.close(), "closing the store");
      await open(run);
      await clock.advance(DOCUMENT_TIMING.quietMs);
      break;
  }
  await clock.advance(0);
  noteDelivered(run);
}

/**
 * Checks what must hold after every step.
 *
 * @param run - the run
 */
function check(run: Run): void {
  const have = kept(run);
  for (const token of run.mine) {
    if (!run.released.has(token) && !run.delivered.has(token) && !have.has(token)) {
      fail(run, `${token}, typed by Mira, was never stored and is neither in what she sees nor in the browser's storage`);
    }
  }
  const snapshot = run.store.getSnapshot();
  if ((run.moduleRead || run.viewer) && snapshot.status !== "loading" && snapshot.readOnly === null) {
    fail(run, "the rules let Mira only read, but her store takes changes");
  }
}

/**
 * Lifts every rule and lets everything come to rest: Mira's store then holds what the server holds, with nothing
 * unsaved, and every token of hers not released was stored.
 *
 * @param run - the run
 * @returns a promise that settles when the run is checked
 */
async function rest(run: Run): Promise<void> {
  run.host.server.restrictParts("board", null);
  run.moduleRead = false;
  run.viewer = false;
  applyAccess(run);
  run.host.setRole("EDITOR");
  for (let round = 0; round < 30; round++) {
    run.log.push(`rest ${String(round + 1)}`);
    const conflict = run.store.getSnapshot().conflicts[0];
    if (conflict !== undefined) {
      own(run, () => {
        if (round % 2 === 0) {
          run.store.keepMine(conflict.id);
        } else {
          run.store.takeTheirs(conflict.id);
        }
      });
    }
    await drive(run, run.store.flush(), "a save at rest");
    await run.host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
    await drive(run, run.store.refresh(), "a re-read at rest");
    await run.host.clock.advance(0);
    noteDelivered(run);
    check(run);
    const snapshot = run.store.getSnapshot();
    const server = run.host.server.get("board")?.content as { readonly head: Head; readonly parts: Record<string, Cells> } | undefined;
    if (
      snapshot.conflicts.length === 0
      && snapshot.dirtyKeys.length === 0
      && snapshot.status === "saved"
      && deepEqual(snapshot.head, server?.head)
      && KEYS.every((each) => deepEqual(snapshot.parts.get(each), server?.parts[each]))
    ) {
      for (const token of run.mine) {
        if (!run.released.has(token) && !run.delivered.has(token)) {
          fail(run, `${token}, typed by Mira, was never stored though she never let it go`);
        }
      }
      await drive(run, run.store.close(), "closing the store at rest");
      return;
    }
  }
  const snapshot = run.store.getSnapshot();
  fail(run, `no rest after 30 rounds: ${snapshot.status}, ${String(snapshot.conflicts.length)} held, dirty ${snapshot.dirtyKeys.join(",")}`);
}

describe("refused saves of parts under chaos", () => {
  /** The seeds: 1 to 60 in the long run, the first 20 of them in the gate. */
  const SEEDS = seedRange(1, 60, 20);
  /** The steps of each run. */
  const STEPS = 80;

  for (const seed of SEEDS) {
    test(`seed ${String(seed)}: nothing typed into a part vanishes when a rule refuses it, a read-only rule takes no change, and the store ends with the server`, { timeout: patience(30_000) }, async () => {
      const run = await start(seed);
      for (let count = 0; count < STEPS; count++) {
        await step(run);
        check(run);
      }
      await rest(run);
    });
  }

  test("the sweep reaches what it is about: refused part saves, held refused versions, read-only by a module rule", { timeout: patience(30_000) }, async () => {
    let refusals = 0;
    let held = 0;
    let readOnly = 0;
    for (let seed = 1; seed <= 5; seed++) {
      const run = await start(seed);
      for (let count = 0; count < STEPS; count++) {
        await step(run);
        held += run.store.getSnapshot().conflicts.some((conflict) => conflict.refused === true) ? 1 : 0;
        readOnly += run.moduleRead && run.store.getSnapshot().readOnly === "role" ? 1 : 0;
      }
      refusals += run.host.server.partSaves.filter((save) => save.problem === "write-refused").length;
      await run.store.close();
    }
    assert.ok(refusals >= 5, `only ${String(refusals)} refused saves in five runs`);
    assert.ok(held >= 10, `refused versions were held after only ${String(held)} steps`);
    assert.ok(readOnly >= 5, `a module rule made the store read-only after only ${String(readOnly)} steps`);
  });

  test("a refused part keeps the saved version, holds Mira's as refused, survives a reload, and the other parts are saved", { timeout: patience(10_000) }, async () => {
    const run = await start(0);
    run.host.server.restrictParts("board", (key) => key === "cells/0");
    run.store.editPart("cells/0", () => ({ values: ["t1"] }));
    run.store.editPart("cells/1", () => ({ values: ["t2"] }));
    await run.host.clock.advance(DOCUMENT_TIMING.quietMs);
    await run.host.clock.advance(0);
    const server = run.host.server.get("board")?.content as { readonly parts: Record<string, Cells> };
    assert.deepEqual(server.parts["cells/1"], { values: ["t2"] });
    assert.deepEqual(server.parts["cells/0"], { values: ["a", "b"] });
    const snapshot = run.store.getSnapshot();
    assert.deepEqual(snapshot.parts.get("cells/0"), { values: ["a", "b"] });
    assert.deepEqual(snapshot.conflicts.map((conflict) => [conflict.key, conflict.refused, conflict.discarded]), [["cells/0", true, { values: ["t1"] }]]);
    assert.equal(snapshot.dirtyKeys.length, 0);
    await run.store.close();
    await open(run);
    assert.deepEqual(run.store.getSnapshot().conflicts.map((conflict) => [conflict.key, conflict.refused, conflict.discarded]), [["cells/0", true, { values: ["t1"] }]]);
    // Once the rule is lifted, keeping hers stores it.
    run.host.server.restrictParts("board", null);
    const conflict = run.store.getSnapshot().conflicts[0];
    assert.ok(conflict !== undefined && run.store.keepMine(conflict.id));
    await run.store.flush();
    assert.deepEqual((run.host.server.get("board")?.content as { readonly parts: Record<string, Cells> }).parts["cells/0"], { values: ["t1"] });
    await run.store.close();
  });

  test("a refused head, named by its path below /head as the server names it, is held as refused and the parts are saved", { timeout: patience(10_000) }, async () => {
    const run = await start(0);
    run.host.server.restrictParts("board", (key) => key === HEAD_CONFLICT);
    run.store.editHead(() => ({ title: "Mine" }));
    run.store.editPart("cells/1", () => ({ values: ["t2"] }));
    await run.host.clock.advance(DOCUMENT_TIMING.quietMs);
    await run.host.clock.advance(0);
    const server = run.host.server.get("board")?.content as { readonly head: Head; readonly parts: Record<string, Cells> };
    assert.deepEqual(server.parts["cells/1"], { values: ["t2"] });
    assert.deepEqual(server.head, { title: "Board" });
    const snapshot = run.store.getSnapshot();
    assert.deepEqual(snapshot.conflicts.map((conflict) => [conflict.key, conflict.refused, conflict.discarded]), [[HEAD_CONFLICT, true, { title: "Mine" }]]);
    await run.store.close();
  });

  test("a module rule that lets Mira only read turns the store read-only in place, keeps her change, and saves it once lifted", { timeout: patience(10_000) }, async () => {
    const run = await start(0);
    run.host.server.restrictParts("board", null);
    run.store.editPart("cells/2", () => ({ values: ["t3"] }));
    run.moduleRead = true;
    applyAccess(run);
    assert.equal(run.store.getSnapshot().readOnly, "role");
    assert.equal(run.store.editPart("cells/2", () => ({ values: ["t4"] })), false);
    await run.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.deepEqual(run.store.getSnapshot().parts.get("cells/2"), { values: ["t3"] });
    assert.deepEqual((run.host.server.get("board")?.content as { readonly parts: Record<string, Cells> }).parts["cells/2"], { values: ["a", "b"] });
    run.moduleRead = false;
    applyAccess(run);
    await run.host.clock.advance(0);
    await run.store.flush();
    assert.deepEqual((run.host.server.get("board")?.content as { readonly parts: Record<string, Cells> }).parts["cells/2"], { values: ["t3"] });
    await run.store.close();
  });
});
