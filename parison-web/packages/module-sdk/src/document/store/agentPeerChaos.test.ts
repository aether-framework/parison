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
 * Agents as peers, under chaos: Mira edits a text table in her browser, with unsaved changes and held conflicts, while
 * agents change the same table on the server: her own agent, which appears as a badge on her ("Mira (via Claude)"),
 * and Ada's agent, which appears as a participant of its own ("Lektor-Bot (for Ada)"). Their changes reach Mira's
 * store as new versions it re-reads; in between she saves, decides, undoes, closes and reloads. After every step
 * nothing Mira typed may be gone without her decision, an agent's change at a place she has unsaved is held as a
 * conflict that names the agent, never her alone, and her own agent never makes her tab read-only or passes as her.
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
import type { DocumentHandle } from "../../contracts/document.ts";
import type { DocumentStore, DocumentStoreRegistry, HostBridge } from "../../contracts/host.ts";
import { BACKUP_KEY_PREFIX, DOCUMENT_TIMING, type UserReferenceView } from "../../contracts/protocol.ts";
import type { FakeHost } from "../../contracts/testing.ts";
import { documentType } from "../../define/define.ts";
import { createDocumentStoreRegistry } from "../../host/documents.ts";
import { createFakeHost, fakeHostBridge } from "../../testing/fakeHost.ts";
import { patience } from "../../testing/patience.ts";
import { seedRange } from "../../testing/seeds.ts";
import { deepEqual } from "./diff.ts";

/** An entry of the table. */
interface Entry {
  readonly id: string;
  readonly text: string;
  readonly note: string;
}

/** The table. */
interface Table {
  readonly title: string;
  readonly entries: readonly Entry[];
}

/** The document type. */
const TABLE = documentType<Table>("acme.strings", "table", {
  describe: (path) => path.map((segment) => (typeof segment === "object" ? String(segment.id) : String(segment))).join("."),
});

/** The project. */
const PROJECT = "project-1";

/** The content every run starts with. */
const INITIAL: Table = {
  title: "Menu",
  entries: ["e1", "e2", "e3"].map((id) => ({ id, text: `${id} text`, note: `${id} note` })),
};

/** Mira's own agent, shown as a badge on her. */
const CLAUDE: AgentReference = { connectionId: "c-claude", name: "Claude", ownParticipant: false, personId: "u-mira", personName: "Mira" };

/** Ada's agent, shown as a participant of its own. */
const LEKTOR: AgentReference = { connectionId: "c-lektor", name: "Lektor-Bot", ownParticipant: true, personId: "u-ada", personName: "Ada" };

/** The agents as the server names their changes. */
const AGENTS: readonly UserReferenceView[] = [
  { username: "mira", displayName: "Mira", agent: CLAUDE },
  { username: "ada", displayName: "Ada", agent: LEKTOR },
];

/** A run. */
interface Run {
  readonly seed: number;
  readonly next: () => number;
  readonly host: FakeHost;
  readonly bridge: HostBridge;
  registry: DocumentStoreRegistry;
  store: DocumentStore;
  readonly log: string[];
  /** Mira's tokens. */
  readonly mine: Set<string>;
  readonly released: Set<string>;
  readonly delivered: Set<string>;
  tokens: number;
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
 * Returns Mira's handle.
 *
 * @param run - the run
 * @returns the handle
 */
function handleOf(run: Run): DocumentHandle<Table> {
  return run.store.getSnapshot().handle as DocumentHandle<Table>;
}

/**
 * Collects the tokens Mira sees: in the content and in the held values of her conflicts.
 *
 * @param run - the run
 * @returns the tokens
 */
function seen(run: Run): Set<string> {
  const handle = handleOf(run);
  const tokens = tokensIn(handle.content);
  handle.conflicts.forEach((conflict) => tokensIn(conflict.mine, tokens));
  return tokens;
}

/**
 * Collects the tokens Mira still has: those she sees and those in her backups.
 *
 * @param run - the run
 * @returns the tokens
 */
function kept(run: Run): Set<string> {
  const tokens = seen(run);
  const storage = run.host.storage;
  for (let index = 0; storage !== null && index < storage.length; index++) {
    const key = storage.key(index) ?? "";
    if (key.startsWith(BACKUP_KEY_PREFIX)) {
      tokensIn(JSON.parse(storage.getItem(key) ?? "null"), tokens);
    }
  }
  return tokens;
}

/**
 * Opens Mira's store, as a page load does.
 *
 * @param run - the run
 */
function open(run: Run): void {
  run.registry = createDocumentStoreRegistry(run.bridge);
  const read = run.host.server.get("d1");
  assert.ok(read !== null);
  run.store = run.registry.open(PROJECT, read, TABLE as never);
  run.store.attachView();
}

/**
 * Starts a run.
 *
 * @param seed - the seed
 * @returns the run
 */
function start(seed: number): Run {
  const host = createFakeHost({ user: { username: "mira", displayName: "Mira" } });
  host.server.add({ id: "d1", module: "acme.strings", type: "table", name: "Strings", content: INITIAL });
  const run = { seed, next: random(seed), host, bridge: fakeHostBridge(host), log: [], mine: new Set(), released: new Set(), delivered: new Set(), tokens: 0 } as unknown as Run;
  open(run);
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
  const handle = handleOf(run);
  assert.fail(
    `${message}\nseed ${String(run.seed)}, step ${String(run.log.length)}\n${run.log.map((line, index) => `${String(index + 1)}. ${line}`).join("\n")}\n`
      + `server: ${JSON.stringify(run.host.server.get("d1")?.content)}\nmira: ${JSON.stringify(handle.content)} held ${JSON.stringify(handle.conflicts.map((conflict) => [conflict.place, conflict.mine, conflict.by]))}`,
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
  for (const save of run.host.server.saves) {
    if (save.problem === null) {
      tokensIn(save.content, run.delivered);
    }
  }
  tokensIn(run.host.server.get("d1")?.content, run.delivered);
}

/**
 * Writes a new token into a random place of the table.
 *
 * @param run - the run
 * @param table - the table
 * @param token - the token
 * @returns the place written and the new table
 */
function write(run: Run, table: Table, token: string): { readonly place: string; readonly table: Table } {
  const entry = table.entries[pick(run, Math.max(1, table.entries.length))];
  if (entry === undefined || pick(run, 6) === 0) {
    return { place: "title", table: { ...table, title: token } };
  }
  const field = pick(run, 2) === 0 ? "text" : "note";
  return { place: `${entry.id}.${field}`, table: { ...table, entries: table.entries.map((each) => (each.id === entry.id ? { ...each, [field]: token } : each)) } };
}

/**
 * Takes one random step.
 *
 * @param run - the run
 * @returns a promise that settles when the step is done
 */
async function step(run: Run): Promise<void> {
  const handle = handleOf(run);
  const clock = run.host.clock;
  const say = (line: string): void => {
    run.log.push(line);
  };
  switch (pick(run, 14)) {
    case 0:
    case 1:
    case 2:
    case 3: {
      const token = `t${String(++run.tokens)}`;
      let outcome = "";
      let place = "";
      own(run, () => {
        outcome = handle.change((table) => {
          const written = write(run, table, token);
          place = written.place;
          return written.table;
        });
      });
      say(`mira: ${place} = ${token} -> ${outcome}`);
      if (outcome === "applied") {
        run.mine.add(token);
      }
      break;
    }
    case 4:
    case 5:
    case 6: {
      const agent = AGENTS[pick(run, AGENTS.length)] as UserReferenceView;
      const token = `t${String(++run.tokens)}`;
      let place = "";
      run.host.server.edit("d1", (content) => {
        const written = write(run, content as Table, token);
        place = written.place;
        return written.table;
      }, agent);
      say(`${agent.agent?.name ?? "?"}: ${place} = ${token} (stored)`);
      break;
    }
    case 7:
      say("mira's store re-reads (a resync)");
      await run.store.refresh();
      break;
    case 8:
      say("mira saves");
      await handle.flush();
      break;
    case 9:
      say("time passes");
      await clock.advance([DOCUMENT_TIMING.quietMs, DOCUMENT_TIMING.maxDelayMs, DOCUMENT_TIMING.retryMaxMs][pick(run, 3)] as number);
      break;
    case 10: {
      const conflict = handle.conflicts[pick(run, Math.max(1, handle.conflicts.length))];
      if (conflict === undefined) {
        say("mira: nothing to decide");
      } else if (pick(run, 2) === 0) {
        say(`mira keeps hers at ${conflict.place}`);
        own(run, () => conflict.keepMine());
      } else {
        say(`mira takes the agent's at ${conflict.place}`);
        own(run, () => conflict.takeTheirs());
      }
      break;
    }
    case 11:
      say("mira undoes");
      own(run, () => handle.history.undo());
      break;
    case 12:
      say(`mira restores the backup: ${run.store.getSnapshot().backup === null ? "none" : "offered"}`);
      await run.store.restoreBackup();
      break;
    default:
      say("mira reloads without saving");
      await run.registry.close("d1", { save: false });
      open(run);
      await clock.advance(DOCUMENT_TIMING.leaseMs);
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
      fail(run, `${token}, typed by Mira, was never stored and is neither in what she sees nor in a backup`);
    }
  }
  const handle = handleOf(run);
  if (!handle.canEdit) {
    fail(run, "an agent made Mira's tab read-only");
  }
  for (const conflict of handle.conflicts) {
    // Mira never conflicts with herself: a conflict that names her names her agent.
    if (conflict.by !== null && conflict.by.username === "mira" && conflict.by.agent === undefined) {
      fail(run, `the conflict at ${conflict.place} names Mira herself instead of her agent`);
    }
  }
}

/**
 * Lets everything come to rest: conflicts decided, backups restored, saves settled; then Mira holds the server's
 * content and nothing unsaved, and every token of hers not released was stored.
 *
 * @param run - the run
 * @returns a promise that settles when the run is checked
 */
async function rest(run: Run): Promise<void> {
  for (let round = 0; round < 30; round++) {
    run.log.push(`rest ${String(round + 1)}`);
    const conflict = handleOf(run).conflicts[0];
    if (conflict !== undefined) {
      own(run, () => (round % 2 === 0 ? conflict.keepMine() : conflict.takeTheirs()));
    }
    if (handleOf(run).conflicts.length === 0 && run.store.getSnapshot().backup !== null) {
      await run.store.restoreBackup();
    }
    await handleOf(run).flush();
    await run.store.refresh();
    await run.host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
    noteDelivered(run);
    check(run);
    const handle = handleOf(run);
    if (handle.conflicts.length === 0 && handle.saveState.status === "saved" && run.store.getSnapshot().backup === null && deepEqual(handle.content, run.host.server.get("d1")?.content)) {
      return;
    }
  }
  fail(run, `no rest after 30 rounds: ${handleOf(run).saveState.status}, ${String(handleOf(run).conflicts.length)} held`);
}

describe("agents as peers under chaos", () => {
  /** The seeds: 1 to 80 in the long run, the first 20 of them in the gate. */
  const SEEDS = seedRange(1, 80, 20);
  /** The steps of each run. */
  const STEPS = 100;

  for (const seed of SEEDS) {
    test(`seed ${String(seed)}: nothing Mira typed is lost to an agent, conflicts name the agent, and her own agent is never her`, { timeout: patience(30_000) }, async () => {
      const run = start(seed);
      await run.host.clock.advance(0);
      for (let count = 0; count < STEPS; count++) {
        await step(run);
        check(run);
      }
      await rest(run);
    });
  }

  test("the sweep reaches what it is about: conflicts held against each agent", { timeout: patience(30_000) }, async () => {
    const named = new Set<string>();
    for (let seed = 1; seed <= 10; seed++) {
      const run = start(seed);
      for (let count = 0; count < STEPS; count++) {
        await step(run);
        for (const conflict of handleOf(run).conflicts) {
          if (conflict.by?.agent !== undefined) {
            named.add(conflict.by.agent.connectionId);
          }
        }
      }
    }
    assert.deepEqual([...named].sort(), ["c-claude", "c-lektor"]);
  });

  test("an unsaved value of Mira's that her own agent changes meanwhile is held as a conflict naming the agent", { timeout: patience(10_000) }, async () => {
    const run = start(0);
    handleOf(run).change((table) => ({ ...table, title: "t1" }));
    run.host.server.edit("d1", (content) => ({ ...(content as Table), title: "t2" }), AGENTS[0]);
    await run.store.refresh();
    const conflict = handleOf(run).conflicts[0];
    assert.equal(conflict?.mine, "t1");
    assert.equal(conflict?.theirs, "t2");
    assert.deepEqual(conflict?.by?.agent, CLAUDE);
  });

  test("an undo that skips what Mira's own agent changed since names the agent, not someone else", { timeout: patience(10_000) }, async () => {
    const run = start(0);
    handleOf(run).change((table) => ({ ...table, title: "t1" }));
    await handleOf(run).flush();
    run.host.server.edit("d1", (content) => ({ ...(content as Table), title: "t2" }), AGENTS[0]);
    await run.store.refresh();
    handleOf(run).history.undo();
    assert.ok(
      run.host.toasts.some((toast) => toast.message === "Couldn’t undo the change to title: Mira (via Claude) changed it since."),
      JSON.stringify(run.host.toasts.map((toast) => toast.message)),
    );
  });
});
