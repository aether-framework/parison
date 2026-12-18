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
 * The rule of open conflicts, checked under chaos: three people's stores on one fake server make seeded random edits,
 * structural changes, saves, failed and late saves, re-reads, decisions, undos and reloads, and after every step
 * nothing a person wrote may be gone without a decision, nothing saved may be written over unseen, a refused change
 * must leave everything as it was, and in the end everyone must hold the same content.
 *
 * @remarks
 * Every value a person writes is a token no one else writes (`t17`), so where it is can be looked up: in the server's
 * content, in its writer's content or in a conflict's held value. A token is released when a person's own step takes
 * it out of what that person sees (an edit over it, a removal, "Take theirs", an undo): only then may it be gone.
 * Seeds and step counts are fixed; a failure names the seed, the step and the steps that led to it.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { DocumentHandle, JsonPath } from "../../contracts/document.ts";
import type { DocumentStore, DocumentStoreRegistry, HostBridge } from "../../contracts/host.ts";
import type { DocumentRead } from "../../contracts/protocol.ts";
import { BACKUP_KEY_PREFIX, DOCUMENT_TIMING } from "../../contracts/protocol.ts";
import type { FakeHost } from "../../contracts/testing.ts";
import { documentType } from "../../define/define.ts";
import { createDocumentStoreRegistry } from "../../host/documents.ts";
import { createFakeHost, fakeHostBridge } from "../../testing/fakeHost.ts";
import { patience } from "../../testing/patience.ts";
import { seedRange } from "../../testing/seeds.ts";
import { deepEqual } from "./diff.ts";
import { REQUEST_TIMEOUT_MS } from "./store.ts";

/** An entry of the test document, in an array merged per `id`. */
interface Entry {
  readonly id: string;
  readonly key: string;
  readonly text: string;
  readonly note: string;
}

/** The test document: a field, a keyed array and an array matched by position. */
interface Table {
  readonly title: string;
  readonly entries: readonly Entry[];
  readonly rows: readonly { readonly v: string }[];
}

/** The test document type. */
const TABLE = documentType<Table>("acme.notes", "table", {
  describe: (path) => path.map((segment) => (typeof segment === "object" ? String(segment.id) : String(segment))).join("."),
  matchArray: (path) => (path.length === 1 && path[0] === "rows" ? "index" : undefined),
});

/** The project of the test document. */
const PROJECT = "project-1";

/** The content every run starts with. */
const INITIAL: Table = {
  title: "Menu",
  entries: ["e1", "e2", "e3", "e4"].map((id) => ({ id, key: id, text: `${id} text`, note: `${id} note` })),
  rows: [{ v: "a" }, { v: "b" }, { v: "c" }],
};

/** The three people. */
const PEOPLE = [
  { username: "mira", displayName: "Mira" },
  { username: "ada", displayName: "Ada" },
  { username: "cleo", displayName: "Cleo" },
] as const;

/**
 * Creates a seeded generator of numbers (mulberry32).
 *
 * @param seed - the seed
 * @returns a function that returns the next number in `[0, 1)`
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
 * One person's browser: a host of their own on the shared server, and the store of the document.
 */
interface Client {
  readonly name: string;
  readonly host: FakeHost;
  readonly bridge: HostBridge;
  registry: DocumentStoreRegistry;
  store: DocumentStore;
}

/**
 * A run of the chaos: the clients, the steps so far and what is known about every token.
 */
interface Run {
  readonly seed: number;
  readonly next: () => number;
  readonly clients: Client[];
  readonly log: string[];
  /** Who wrote each token that was accepted. */
  readonly writer: Map<string, Client>;
  /** The tokens a person's own step took out of what they saw. */
  readonly released: Set<string>;
  tokenCount: number;
  entryCount: number;
  /** The document as it went into the trash, or `null` while it is there for everyone. */
  trashed: DocumentRead | null;
  /** Who has lost the right to edit for now. */
  readonly viewers: Set<Client>;
}

/**
 * Returns the document as the server has it, also while it lies in the trash.
 *
 * @param run - the run
 * @returns the content
 */
function stored(run: Run): unknown {
  return (run.trashed ?? run.clients[0]?.host.server.get("d1"))?.content;
}

/**
 * Returns the handle of a client's store.
 *
 * @param client - the client
 * @returns the current handle
 */
function handleOf(client: Client): DocumentHandle<Table> {
  return client.store.getSnapshot().handle as DocumentHandle<Table>;
}

/**
 * Collects the tokens a person sees: those in the content and those in the held values of their conflicts.
 *
 * @param client - the client
 * @returns the tokens
 */
function seenBy(client: Client): Set<string> {
  const handle = handleOf(client);
  const tokens = tokensIn(handle.content);
  handle.conflicts.forEach((conflict) => tokensIn(conflict.mine, tokens));
  return tokens;
}

/**
 * Collects the tokens a person still has: those they see and those a reload left in their backups, theirs to restore.
 *
 * @param client - the client
 * @returns the tokens
 */
function keptBy(client: Client): Set<string> {
  const tokens = seenBy(client);
  const storage = client.host.storage;
  for (let index = 0; storage !== null && index < storage.length; index++) {
    const key = storage.key(index) ?? "";
    if (key.startsWith(BACKUP_KEY_PREFIX) && key.includes(client.name)) {
      tokensIn(JSON.parse(storage.getItem(key) ?? "null"), tokens);
    }
  }
  return tokens;
}

/**
 * Opens the store of the document for a client, as a page load does.
 *
 * @param client - the client
 */
function openStore(client: Client): void {
  client.registry = createDocumentStoreRegistry(client.bridge);
  const read = client.host.server.get("d1");
  assert.ok(read !== null);
  client.store = client.registry.open(PROJECT, read, TABLE as never);
  // A mounted view: the store re-reads by itself, which is how it learns that a role or the document is back.
  client.store.attachView();
}

/**
 * Starts a run: one server, three people, each with the document open.
 *
 * @param seed - the seed
 * @returns the run
 */
function start(seed: number): Run {
  const first = createFakeHost({ user: PEOPLE[0] });
  first.server.add({ id: "d1", module: "acme.notes", type: "table", name: "Strings", content: INITIAL });
  const clients = PEOPLE.map((person, index): Client => {
    const host = index === 0 ? first : createFakeHost({ peer: first, user: person });
    const client = { name: person.username, host, bridge: fakeHostBridge(host) } as Client;
    openStore(client);
    return client;
  });
  return { seed, next: random(seed), clients, log: [], writer: new Map(), released: new Set(), tokenCount: 0, entryCount: 0, trashed: null, viewers: new Set() };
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
 * Fails with the seed, the step and the steps so far.
 *
 * @param run - the run
 * @param message - what is wrong
 */
function fail(run: Run, message: string): never {
  const state = [
    `server: ${JSON.stringify(stored(run))}`,
    ...run.clients.map((client) => `${client.name}: ${JSON.stringify(handleOf(client).content)} conflicts ${JSON.stringify(handleOf(client).conflicts.map((conflict) => [conflict.path, conflict.mine, conflict.theirs]))}`),
  ].join("\n");
  assert.fail(`${message}\nseed ${String(run.seed)}, step ${String(run.log.length)}\n${run.log.map((line, index) => `${String(index + 1)}. ${line}`).join("\n")}\n${state}`);
}

/**
 * Runs one of a person's own steps and records which tokens it took out of what they see: those are released.
 *
 * @param run - the run
 * @param client - who acts
 * @param history - whether the step is an undo or a redo, which may take back only the person's own tokens or
 *   released ones
 * @param step - the step
 */
function own(run: Run, client: Client, history: boolean, step: () => void): void {
  const before = seenBy(client);
  step();
  const after = seenBy(client);
  for (const token of before) {
    if (!after.has(token)) {
      if (history && run.writer.get(token) !== client && !run.released.has(token)) {
        fail(run, `${client.name}'s undo or redo took away ${token}, which ${run.writer.get(token)?.name ?? "?"} wrote`);
      }
      run.released.add(token);
    }
  }
}

/**
 * Makes a change through the handle and checks what the store reports about it.
 *
 * @param run - the run
 * @param client - who changes
 * @param token - the token the change writes, or `null` for a change that writes none
 * @param update - the change
 */
function change(run: Run, client: Client, token: string | null, update: (table: Table) => Table): void {
  const before = handleOf(client);
  let outcome = "";
  own(run, client, false, () => {
    outcome = before.change(update);
  });
  run.log[run.log.length - 1] += ` -> ${outcome}`;
  const after = handleOf(client);
  if (outcome === "applied") {
    if (token !== null) {
      run.writer.set(token, client);
    }
    return;
  }
  // A change that was not applied leaves everything as it was, and a locked one is said to be so.
  if (after.content !== before.content || !deepEqual(after.conflicts.map((conflict) => conflict.mine), before.conflicts.map((conflict) => conflict.mine))) {
    fail(run, `a change reported as ${outcome} changed something`);
  }
  if (outcome === "locked" && (after.conflicts.length === 0 || !client.host.toasts.some((toast) => toast.message.startsWith("Nothing changed: ")))) {
    fail(run, "a change was refused as locked without a conflict or without a notice");
  }
  if (outcome === "readOnly" && after.canEdit) {
    fail(run, "a change was refused as read-only on a document that can be edited");
  }
}

/**
 * Takes one random step.
 *
 * @param run - the run
 * @returns a promise that settles when the step and what it set off at once are done
 */
async function step(run: Run): Promise<void> {
  const client = run.clients[pick(run, run.clients.length)] as Client;
  const handle = handleOf(client);
  const clock = client.host.clock;
  const server = client.host.server;
  const token = `t${String(++run.tokenCount)}`;
  const entries = handle.content.entries;
  const target = entries[pick(run, Math.max(1, entries.length))]?.id ?? "none";
  const row = pick(run, 4);
  const say = (line: string): void => {
    run.log.push(`${client.name}: ${line}`);
  };
  switch (pick(run, 28)) {
    case 0:
    case 1:
    case 2:
    case 3:
      say(`text of ${target} = ${token}`);
      change(run, client, token, (table) => (table.entries.some((entry) => entry.id === target) ? { ...table, entries: table.entries.map((entry) => (entry.id === target ? { ...entry, text: token } : entry)) } : table));
      break;
    case 4:
      say(`note of ${target} = ${token}`);
      change(run, client, token, (table) => (table.entries.some((entry) => entry.id === target) ? { ...table, entries: table.entries.map((entry) => (entry.id === target ? { ...entry, note: token } : entry)) } : table));
      break;
    case 5:
      say(`title = ${token}`);
      change(run, client, token, (table) => ({ ...table, title: token }));
      break;
    case 6:
    case 7:
      say(`row ${String(row)} = ${token}`);
      change(run, client, token, (table) => (row < table.rows.length ? { ...table, rows: table.rows.map((each, index) => (index === row ? { v: token } : each)) } : table));
      break;
    case 8:
      say(`remove ${target}`);
      change(run, client, null, (table) => (table.entries.some((entry) => entry.id === target) ? { ...table, entries: table.entries.filter((entry) => entry.id !== target) } : table));
      break;
    case 9: {
      const id = `n${String(++run.entryCount)}`;
      say(`add ${id} with ${token}`);
      change(run, client, token, (table) => ({ ...table, entries: [...table.entries, { id, key: id, text: token, note: "" }] }));
      break;
    }
    case 10:
      say(`move ${target} to the front`);
      change(run, client, null, (table) => (table.entries[0]?.id === target || !table.entries.some((entry) => entry.id === target)
        ? table
        : { ...table, entries: [...table.entries.filter((entry) => entry.id === target), ...table.entries.filter((entry) => entry.id !== target)] }));
      break;
    case 11:
      say(`remove row ${String(row)}`);
      change(run, client, null, (table) => (row < table.rows.length ? { ...table, rows: table.rows.filter((_each, index) => index !== row) } : table));
      break;
    case 12:
      say(`add a row with ${token}`);
      change(run, client, token, (table) => ({ ...table, rows: [{ v: token }, ...table.rows] }));
      break;
    case 13:
      say("save");
      await handle.flush();
      break;
    case 14:
      say("re-read");
      await client.store.refresh();
      break;
    case 15:
      say("time passes");
      await clock.advance([0, DOCUMENT_TIMING.quietMs, DOCUMENT_TIMING.maxDelayMs, DOCUMENT_TIMING.retryMaxMs][pick(run, 4)] as number);
      break;
    case 16:
      say("the next save fails on the network");
      server.failNext("save", { problem: "network" });
      break;
    case 17: {
      say("a save gets no answer in time and is stored late");
      const release = server.hold("save");
      void handle.flush();
      await clock.advance(REQUEST_TIMEOUT_MS + 1);
      release();
      await clock.advance(0);
      break;
    }
    case 18: {
      const conflict = handle.conflicts[pick(run, Math.max(1, handle.conflicts.length))];
      const choice = pick(run, 3);
      if (conflict === undefined) {
        say("no conflict to decide");
      } else if (choice === 0) {
        say(`keep mine at ${conflict.place}`);
        own(run, client, false, () => conflict.keepMine());
      } else if (choice === 1) {
        say(`take theirs at ${conflict.place}`);
        own(run, client, false, () => conflict.takeTheirs());
      } else if (typeof conflict.mine === "string") {
        say(`field at ${conflict.place} = ${token}`);
        own(run, client, false, () => conflict.setMine(token));
        run.writer.set(token, client);
      } else {
        say("no field at the conflict");
      }
      break;
    }
    case 19:
      say("undo");
      own(run, client, true, () => handle.history.undo());
      break;
    case 20:
      say("redo");
      own(run, client, true, () => handle.history.redo());
      break;
    case 21:
      say(`restore the backup: ${client.store.getSnapshot().backup === null ? "none" : "offered"}`);
      await client.store.restoreBackup();
      break;
    case 22:
    case 23:
      if (run.viewers.delete(client)) {
        say("gets the right to edit back");
        client.host.setRole("EDITOR");
      } else {
        say("loses the right to edit");
        run.viewers.add(client);
        client.host.setRole("VIEWER");
      }
      break;
    case 24:
    case 25:
      if (run.trashed === null) {
        say("puts the document into the trash");
        run.trashed = server.get("d1");
        server.remove("d1");
      } else {
        say("takes the document out of the trash");
        server.add({ id: "d1", module: "acme.notes", type: "table", name: "Strings", content: run.trashed.content, version: run.trashed.summary.version });
        run.trashed = null;
      }
      break;
    default:
      if (run.trashed !== null) {
        say("cannot reload a document in the trash");
        break;
      }
      say("reload without saving");
      await client.registry.close("d1", { save: false });
      openStore(client);
      await clock.advance(DOCUMENT_TIMING.leaseMs);
      break;
  }
  await clock.advance(0);
}

/**
 * Checks, after a step, what must hold at any moment.
 *
 * @param run - the run
 * @param serverBefore - the tokens the server held before the step
 */
function check(run: Run, serverBefore: ReadonlySet<string>): void {
  const serverNow = tokensIn(stored(run));
  // Nothing saved is written over by someone who never decided about it.
  for (const token of serverBefore) {
    if (!serverNow.has(token) && !run.released.has(token)) {
      fail(run, `${token}, saved by ${run.writer.get(token)?.name ?? "?"}, left the server though nobody decided so`);
    }
  }
  // Nothing a person wrote is gone without their or a deciding person's step.
  for (const [token, writer] of run.writer) {
    if (!run.released.has(token) && !serverNow.has(token) && !keptBy(writer).has(token)) {
      fail(run, `${token}, written by ${writer.name}, is neither saved nor in what ${writer.name} sees or can restore`);
    }
  }
  for (const client of run.clients) {
    const handle = handleOf(client);
    for (const conflict of handle.conflicts) {
      // The content holds the other value at a conflict's place, and the held version the person's.
      if (typeof conflict.theirs === "string" && !deepEqual(valueOf(handle.content, conflict.path), conflict.theirs)) {
        fail(run, `${client.name}'s conflict at ${conflict.place} says theirs is ${conflict.theirs}, the content holds something else`);
      }
      if (typeof conflict.mine === "string" && !deepEqual(valueOf(handle.held, conflict.path), conflict.mine)) {
        fail(run, `${client.name}'s held version does not show their value at ${conflict.place}`);
      }
    }
  }
}

/**
 * Reads the value at a place of the test document.
 *
 * @param content - the content
 * @param path - the place
 * @returns the value, or `undefined`
 */
function valueOf(content: unknown, path: JsonPath): unknown {
  let value: unknown = content;
  for (const segment of path) {
    if (Array.isArray(value)) {
      value = typeof segment === "object" ? value.find((element: { id?: unknown }) => element.id === segment.id) : value[segment as number];
    } else if (typeof value === "object" && value !== null) {
      value = (value as Record<string, unknown>)[segment as string];
    } else {
      return undefined;
    }
  }
  return value;
}

/**
 * Lets everything come to rest: every conflict is decided, every save settles, everyone re-reads; then all three
 * must hold what the server holds, with nothing unsaved.
 *
 * @param run - the run
 * @returns a promise that settles when the run is checked
 */
async function rest(run: Run): Promise<void> {
  const clock = (run.clients[0] as Client).host.clock;
  // Everyone may edit again and the document is out of the trash.
  if (run.trashed !== null) {
    (run.clients[0] as Client).host.server.add({ id: "d1", module: "acme.notes", type: "table", name: "Strings", content: run.trashed.content, version: run.trashed.summary.version });
    run.trashed = null;
  }
  for (const client of run.viewers) {
    client.host.setRole("EDITOR");
  }
  run.viewers.clear();
  for (let round = 0; round < 30; round++) {
    run.log.push(`rest ${String(round + 1)}`);
    const serverBefore = tokensIn(stored(run));
    for (const client of run.clients) {
      const conflict = handleOf(client).conflicts[0];
      if (conflict !== undefined) {
        run.log[run.log.length - 1] += `, ${client.name} ${round % 2 === 0 ? "keeps" : "takes"} at ${conflict.place}`;
        own(run, client, false, () => (round % 2 === 0 ? conflict.keepMine() : conflict.takeTheirs()));
      }
      if (handleOf(client).conflicts.length === 0 && client.store.getSnapshot().backup !== null) {
        run.log[run.log.length - 1] += `, ${client.name} restores`;
        await client.store.restoreBackup();
      }
      await handleOf(client).flush();
      await client.store.refresh();
    }
    await clock.advance(DOCUMENT_TIMING.retryMaxMs);
    check(run, serverBefore);
    const server = stored(run);
    if (run.clients.every((client) => handleOf(client).conflicts.length === 0 && handleOf(client).saveState.status === "saved" && !client.registry.dirtyStores().includes(client.store) && client.store.getSnapshot().backup === null && deepEqual(handleOf(client).content, server))) {
      return;
    }
  }
  fail(run, `no rest after 30 rounds: ${run.clients.map((client) => `${client.name} ${handleOf(client).saveState.status}, ${String(handleOf(client).conflicts.length)} conflicts`).join("; ")}`);
}

describe("open conflicts under chaos", () => {
  /** The seeds of the runs: 1 to 60 in the long run, the first 20 of them in the gate. */
  const SEEDS = seedRange(1, 60, 20);
  /** The steps of each run. */
  const STEPS = 120;

  for (const seed of SEEDS) {
    test(`seed ${String(seed)}: nothing written is lost, nothing saved is written over unseen, refusals are said, and everyone ends alike`, { timeout: patience(30_000) }, async () => {
      const run = start(seed);
      await (run.clients[0] as Client).host.clock.advance(0);
      for (let count = 0; count < STEPS; count++) {
        const serverBefore = tokensIn(stored(run));
        await step(run);
        check(run, serverBefore);
      }
      await rest(run);
    });
  }
});
