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
 * Refused saves under chaos: a translator whose rules let her change only some languages, and a colleague with every
 * right, edit one text table on a shared fake server while the rules change mid-edit, the translator loses and gets
 * back the right to edit, saves fail, pages reload and backups are restored. After every step nothing the translator
 * typed may be gone without her decision: it is stored, or in her content, or held as a refused value or a conflict,
 * or in a backup she can restore. A refused value is never stored, says that it was refused, and never names the
 * person herself as the one who changed its place; at the end, with the rules lifted, everyone comes to rest with the same content.
 *
 * @remarks
 * Every value a person writes is a token no one else writes (`t17`). A token is released only by its writer's own
 * step that takes it out of what they see (an edit over it, "Take theirs", an undo), or by someone else's change
 * after it was stored. Seeds are fixed; a failure names the seed, the step and every step before it.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { DocumentHandle } from "../../contracts/document.ts";
import type { DocumentStoreRegistry, HostBridge, DocumentStore } from "../../contracts/host.ts";
import { BACKUP_KEY_PREFIX, DOCUMENT_TIMING } from "../../contracts/protocol.ts";
import type { FakeHost } from "../../contracts/testing.ts";
import { documentType } from "../../define/define.ts";
import { createDocumentStoreRegistry } from "../../host/documents.ts";
import { createFakeHost, fakeHostBridge } from "../../testing/fakeHost.ts";
import { patience } from "../../testing/patience.ts";
import { seedRange } from "../../testing/seeds.ts";
import { deepEqual } from "./diff.ts";

/** An entry of the table: one text per language. */
interface Entry {
  readonly id: string;
  readonly texts: { readonly en: string; readonly de: string; readonly ja: string };
}

/** The table. */
interface Table {
  readonly entries: readonly Entry[];
}

/** The languages. */
const LANGUAGES = ["en", "de", "ja"] as const;

/** The document type. */
const TABLE = documentType<Table>("acme.strings", "table", {
  describe: (path) => path.map((segment) => (typeof segment === "object" ? String(segment.id) : String(segment))).join("."),
});

/** The project. */
const PROJECT = "project-1";

/** The content every run starts with. */
const INITIAL: Table = {
  entries: ["e1", "e2", "e3"].map((id) => ({ id, texts: { en: `${id} en`, de: `${id} de`, ja: `${id} ja` } })),
};

/**
 * The rules the translator works under in turn: which languages she may change; `all` is no rule at all.
 */
const RULES: readonly (readonly string[] | "all")[] = [["ja"], ["ja", "de"], [], "all"];

/**
 * One person's browser.
 */
interface Client {
  readonly name: string;
  readonly host: FakeHost;
  readonly bridge: HostBridge;
  registry: DocumentStoreRegistry;
  store: DocumentStore;
}

/**
 * A run: the translator Mira (index 0) and her colleague Ada (index 1), the steps so far and the tokens.
 */
interface Run {
  readonly seed: number;
  readonly next: () => number;
  readonly clients: readonly Client[];
  readonly log: string[];
  readonly writer: Map<string, Client>;
  readonly released: Set<string>;
  readonly delivered: Set<string>;
  tokens: number;
  rule: number;
  readonly viewers: Set<Client>;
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
 * Returns a client's handle.
 *
 * @param client - the client
 * @returns the handle
 */
function handleOf(client: Client): DocumentHandle<Table> {
  return client.store.getSnapshot().handle as DocumentHandle<Table>;
}

/**
 * Collects the tokens a person sees: in the content and in the held values of conflicts and refused values.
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
 * Collects the tokens a person still has: those they see and those in their backups.
 *
 * @param client - the client
 * @returns the tokens
 */
function keptBy(client: Client): Set<string> {
  const tokens = seenBy(client);
  const storage = client.host.storage;
  for (let index = 0; storage !== null && index < storage.length; index++) {
    const key = storage.key(index) ?? "";
    if (key.startsWith(BACKUP_KEY_PREFIX) && key.includes(`:${client.name}:`)) {
      tokensIn(JSON.parse(storage.getItem(key) ?? "null"), tokens);
    }
  }
  return tokens;
}

/**
 * Opens the document for a client, as a page load does.
 *
 * @param client - the client
 */
function openStore(client: Client): void {
  client.registry = createDocumentStoreRegistry(client.bridge);
  const read = client.host.server.get("d1");
  assert.ok(read !== null);
  client.store = client.registry.open(PROJECT, read, TABLE as never);
  client.store.attachView();
}

/**
 * Applies the current rule on the server: Mira may change only the listed languages.
 *
 * @param run - the run
 */
function applyRule(run: Run): void {
  const rule = RULES[run.rule % RULES.length] ?? "all";
  const server = (run.clients[0] as Client).host.server;
  server.restrict("d1", rule === "all" ? null : (path, by) => by.username === "mira" && !rule.some((language) => path.endsWith(`/texts/${language}`)));
}

/**
 * Starts a run.
 *
 * @param seed - the seed
 * @returns the run
 */
function start(seed: number): Run {
  const first = createFakeHost({ user: { username: "mira", displayName: "Mira" } });
  first.server.add({ id: "d1", module: "acme.strings", type: "table", name: "Strings", content: INITIAL });
  const clients = [first, createFakeHost({ peer: first, user: { username: "ada", displayName: "Ada" } })].map((host): Client => {
    const bridge = fakeHostBridge(host);
    const client = { name: bridge.currentUser().username, host, bridge } as Client;
    openStore(client);
    return client;
  });
  const run: Run = { seed, next: random(seed), clients, log: [], writer: new Map(), released: new Set(), delivered: new Set(), tokens: 0, rule: 0, viewers: new Set() };
  applyRule(run);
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
  const server = (run.clients[0] as Client).host.server.get("d1")?.content;
  const state = [
    `server: ${JSON.stringify(server)}`,
    ...run.clients.map((client) => `${client.name}: ${JSON.stringify(handleOf(client).content)} held ${JSON.stringify(handleOf(client).conflicts.map((conflict) => [conflict.place, conflict.mine, conflict.refused === true]))}`),
  ].join("\n");
  assert.fail(`${message}\nseed ${String(run.seed)}, step ${String(run.log.length)}\n${run.log.map((line, index) => `${String(index + 1)}. ${line}`).join("\n")}\n${state}`);
}

/**
 * Runs a person's own step and releases the tokens it took out of what they see.
 *
 * @param run - the run
 * @param client - who acts
 * @param action - the step
 */
function own(run: Run, client: Client, action: () => void): void {
  const before = seenBy(client);
  action();
  const after = seenBy(client);
  for (const token of before) {
    if (!after.has(token)) {
      run.released.add(token);
    }
  }
}

/**
 * Remembers every token a stored save carried: once stored, a value may be replaced by others' later changes.
 *
 * @param run - the run
 */
function noteDelivered(run: Run): void {
  const server = (run.clients[0] as Client).host.server;
  for (const save of server.saves) {
    if (save.problem === null) {
      tokensIn(save.content, run.delivered);
    }
  }
  tokensIn(server.get("d1")?.content, run.delivered);
}

/**
 * Takes one random step.
 *
 * @param run - the run
 * @returns a promise that settles when the step is done
 */
async function step(run: Run): Promise<void> {
  const client = run.clients[pick(run, 4) === 0 ? 1 : 0] as Client;
  const handle = handleOf(client);
  const clock = client.host.clock;
  const server = client.host.server;
  const say = (line: string): void => {
    run.log.push(`${client.name}: ${line}`);
  };
  const entry = handle.content.entries[pick(run, Math.max(1, handle.content.entries.length))]?.id ?? "none";
  const language = LANGUAGES[pick(run, LANGUAGES.length)] ?? "ja";
  switch (pick(run, 16)) {
    case 0:
    case 1:
    case 2:
    case 3:
    case 4: {
      const token = `t${String(++run.tokens)}`;
      let outcome = "";
      own(run, client, () => {
        outcome = handle.change((table) => ({
          entries: table.entries.map((each) => (each.id === entry ? { ...each, texts: { ...each.texts, [language]: token } } : each)),
        }));
      });
      say(`${entry}.${language} = ${token} -> ${outcome}`);
      if (outcome === "applied") {
        run.writer.set(token, client);
      }
      break;
    }
    case 5:
      say("save");
      await handle.flush();
      break;
    case 6:
      say("time passes");
      await clock.advance([DOCUMENT_TIMING.quietMs, DOCUMENT_TIMING.maxDelayMs, DOCUMENT_TIMING.retryMaxMs][pick(run, 3)] as number);
      break;
    case 7:
      run.rule++;
      applyRule(run);
      say(`the rules change: Mira may change ${JSON.stringify(RULES[run.rule % RULES.length])}`);
      break;
    case 8: {
      const conflict = handle.conflicts[pick(run, Math.max(1, handle.conflicts.length))];
      if (conflict === undefined) {
        say("nothing held to decide");
      } else if (pick(run, 2) === 0) {
        say(`takes the saved value at ${conflict.place}${conflict.refused === true ? " (refused)" : ""}`);
        own(run, client, () => conflict.takeTheirs());
      } else {
        say(`keeps theirs at ${conflict.place}${conflict.refused === true ? " (refused)" : ""}`);
        own(run, client, () => conflict.keepMine());
      }
      break;
    }
    case 9:
      say("the next save fails on the network");
      server.failNext("save", { problem: "network" });
      break;
    case 10:
      if (run.viewers.delete(client)) {
        say("gets the right to edit back");
        client.host.setRole("EDITOR");
      } else {
        say("loses the right to edit");
        run.viewers.add(client);
        client.host.setRole("VIEWER");
      }
      break;
    case 11:
      say(`restores the backup: ${client.store.getSnapshot().backup === null ? "none" : "offered"}`);
      await client.store.restoreBackup();
      break;
    case 12:
      say("undo");
      own(run, client, () => handle.history.undo());
      break;
    case 13:
      say("re-read");
      await client.store.refresh();
      break;
    default:
      say("reload without saving");
      await client.registry.close("d1", { save: false });
      openStore(client);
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
  for (const [token, writer] of run.writer) {
    if (!run.released.has(token) && !run.delivered.has(token) && !keptBy(writer).has(token)) {
      fail(run, `${token}, typed by ${writer.name}, was never stored and is neither in what ${writer.name} sees nor in a backup`);
    }
  }
  for (const client of run.clients) {
    for (const conflict of handleOf(client).conflicts) {
      // A refused value names nobody, or whoever changed its place since; never the person as someone else.
      if (conflict.refused === true && conflict.by !== null && conflict.by.username === client.name) {
        fail(run, `${client.name}'s refused value at ${conflict.place} names ${client.name} as the one who changed it`);
      }
    }
  }
}

/**
 * Lifts every rule and lets everything come to rest; then both must hold the server's content, nothing unsaved, and
 * every token not released must be stored.
 *
 * @param run - the run
 * @returns a promise that settles when the run is checked
 */
async function rest(run: Run): Promise<void> {
  const clock = (run.clients[0] as Client).host.clock;
  (run.clients[0] as Client).host.server.restrict("d1", null);
  for (const client of run.viewers) {
    client.host.setRole("EDITOR");
  }
  run.viewers.clear();
  for (let round = 0; round < 30; round++) {
    run.log.push(`rest ${String(round + 1)}`);
    for (const client of run.clients) {
      const conflict = handleOf(client).conflicts[0];
      if (conflict !== undefined) {
        run.log[run.log.length - 1] += `, ${client.name} ${round % 2 === 0 ? "keeps" : "takes"} at ${conflict.place}`;
        own(run, client, () => (round % 2 === 0 ? conflict.keepMine() : conflict.takeTheirs()));
      }
      if (handleOf(client).conflicts.length === 0 && client.store.getSnapshot().backup !== null) {
        run.log[run.log.length - 1] += `, ${client.name} restores`;
        await client.store.restoreBackup();
      }
      await handleOf(client).flush();
      await client.store.refresh();
    }
    await clock.advance(DOCUMENT_TIMING.retryMaxMs);
    noteDelivered(run);
    check(run);
    const server = (run.clients[0] as Client).host.server.get("d1")?.content;
    if (run.clients.every((client) => handleOf(client).conflicts.length === 0 && handleOf(client).saveState.status === "saved" && client.store.getSnapshot().backup === null && deepEqual(handleOf(client).content, server))) {
      return;
    }
  }
  fail(run, `no rest after 30 rounds: ${run.clients.map((client) => `${client.name} ${handleOf(client).saveState.status}, ${String(handleOf(client).conflicts.length)} held`).join("; ")}`);
}

describe("refused saves under chaos", () => {
  /** The seeds: 1 to 60 in the long run, the first 20 of them in the gate. */
  const SEEDS = seedRange(1, 60, 20);
  /** The steps of each run. */
  const STEPS = 100;

  for (const seed of SEEDS) {
    test(`seed ${String(seed)}: nothing typed vanishes when a rule refuses it, refused values are held and named as refused, and everyone ends alike`, { timeout: patience(30_000) }, async () => {
      const run = start(seed);
      await (run.clients[0] as Client).host.clock.advance(0);
      for (let count = 0; count < STEPS; count++) {
        await step(run);
        check(run);
      }
      await rest(run);
    });
  }

  test("the sweep reaches what it is about: refused saves, held refused values, reloads and rule changes", { timeout: patience(30_000) }, async () => {
    let refusals = 0;
    let held = 0;
    for (let seed = 1; seed <= 5; seed++) {
      const run = start(seed);
      for (let count = 0; count < STEPS; count++) {
        await step(run);
        held += handleOf(run.clients[0] as Client).conflicts.filter((conflict) => conflict.refused === true).length > 0 ? 1 : 0;
      }
      refusals += (run.clients[0] as Client).host.server.saves.filter((save) => save.problem === "write-refused").length;
    }
    assert.ok(refusals >= 5, `only ${String(refusals)} refused saves in five runs`);
    assert.ok(held >= 10, `refused values were held after only ${String(held)} steps in five runs`);
  });

  test("a value typed into a language the translator may not change is held, refused and never stored; the rest is saved", { timeout: patience(10_000) }, async () => {
    const run = start(0);
    const mira = run.clients[0] as Client;
    const clock = mira.host.clock;
    handleOf(mira).change((table) => ({
      entries: table.entries.map((each) => (each.id === "e1" ? { ...each, texts: { ...each.texts, de: "t1", ja: "t2" } } : each)),
    }));
    await clock.advance(DOCUMENT_TIMING.quietMs);
    await clock.advance(DOCUMENT_TIMING.quietMs);
    const stored = mira.host.server.get("d1")?.content as Table;
    assert.equal(stored.entries[0]?.texts.ja, "t2");
    assert.equal(stored.entries[0]?.texts.de, "e1 de");
    const held = handleOf(mira).conflicts;
    assert.equal(held.length, 1);
    assert.equal(held[0]?.refused, true);
    assert.equal(held[0]?.mine, "t1");
    assert.equal(held[0]?.theirs, "e1 de");
    assert.equal(held[0]?.by, null);
    assert.ok(mira.host.toasts.some((toast) => toast.message === "You may not change entries.e1.texts.de. Your value is kept: copy it or take the saved one. Everything else is being saved."));
    // A reload keeps it: it is in the backup and held again on restore.
    await mira.registry.close("d1", { save: false });
    openStore(mira);
    await clock.advance(DOCUMENT_TIMING.leaseMs);
    await mira.store.restoreBackup();
    await clock.advance(DOCUMENT_TIMING.quietMs);
    const again = handleOf(mira).conflicts;
    assert.equal(again.length, 1);
    assert.equal(again[0]?.refused, true);
    assert.equal(again[0]?.mine, "t1");
  });

  test("a refusal that names no place the store can find keeps every value and stops retrying", { timeout: patience(10_000) }, async () => {
    const run = start(0);
    const mira = run.clients[0] as Client;
    mira.host.server.restrict("d1", null);
    mira.host.server.failNext("save", { problem: "write-refused", message: "No." });
    handleOf(mira).change((table) => ({ entries: table.entries.map((each) => (each.id === "e2" ? { ...each, texts: { ...each.texts, ja: "t9" } } : each)) }));
    await mira.host.clock.advance(DOCUMENT_TIMING.quietMs);
    assert.equal(handleOf(mira).content.entries[1]?.texts.ja, "t9");
    assert.equal(handleOf(mira).saveState.status, "failed");
    const saves = mira.host.server.saves.length;
    await mira.host.clock.advance(DOCUMENT_TIMING.retryMaxMs * 2);
    assert.equal(mira.host.server.saves.length, saves);
  });
});
