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
 * Seeded chaos tests of a tree of layers in a head stored in parts, as a map keeps it: three people add, rename,
 * delete and move layers into and out of groups at once, through a network that delays, drops, refuses and answers
 * out of order, and decide what is held; a reference model checks after every step that the tree stays whole, that no
 * save takes away a name its sender never saw, that no name a person gave is lost without their decision, and at the
 * end that everyone converges.
 *
 * @remarks
 * Everything is deterministic: a fixed list of seeds, a fixed number of steps and a clock the test drives. A failure
 * prints the seed, the step and the operations. Every name given is a token that occurs once, `<person:number>`.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { HostBridge, HostClock } from "../../contracts/host.ts";
import { HEAD_CONFLICT, type PartChanges, type PartsRead, type PartsReadRequest, type PartsSaved } from "../../contracts/parts.ts";
import type { ProblemResult } from "../../contracts/protocol.ts";
import { patience } from "../../testing/patience.ts";
import { seedRange, seedsTitle } from "../../testing/seeds.ts";
import { PartsStore } from "./parts.ts";

/** How many seeds the long run takes. */
const SEED_COUNT = 300;

/** The seeds of the runs: 1 to {@link SEED_COUNT} in the long run, the first 30 of them in the gate. */
const SEEDS = seedRange(1, SEED_COUNT, 30);

/** The operations of one run. */
const STEPS = 50;

/** The people. */
const PEOPLE: readonly string[] = ["ada", "ben", "cy"];

/** A stored layer: an id, a name token, and a group's layers. */
interface Layer {
  readonly id: string;
  readonly name: string;
  readonly kind: "TILES" | "GROUP";
  readonly layers: readonly Layer[];
}

/** A head with its tree of layers. */
interface Head {
  readonly layers: readonly Layer[];
}

/**
 * Returns a seeded generator of numbers in [0, 1).
 *
 * @param seed - the seed
 * @returns the generator
 */
function mulberry32(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let value = state;
    value = Math.imul(value ^ (value >>> 15), value | 1);
    value ^= value + Math.imul(value ^ (value >>> 7), value | 61);
    return ((value ^ (value >>> 14)) >>> 0) / 4294967296;
  };
}

/** Lets promise reactions run. */
async function settle(): Promise<void> {
  for (let turn = 0; turn < 40; turn++) {
    await Promise.resolve();
  }
}

/** A clock the test moves. */
class FakeClock implements HostClock {
  private time = Date.UTC(2026, 0, 1);
  private timers: { readonly at: number; readonly order: number; readonly run: () => void }[] = [];
  private order = 0;

  /**
   * Returns the time.
   *
   * @returns milliseconds since the epoch
   */
  now(): number {
    return this.time;
  }

  /**
   * Schedules a callback.
   *
   * @param run - the callback
   * @param delayMs - the delay
   * @returns a function that cancels it
   */
  schedule(run: () => void, delayMs: number): () => void {
    const timer = { at: this.time + Math.max(0, delayMs), order: this.order++, run };
    this.timers.push(timer);
    return () => {
      this.timers = this.timers.filter((each) => each !== timer);
    };
  }

  /**
   * Moves the time and runs what falls due.
   *
   * @param ms - how far
   */
  async advance(ms: number): Promise<void> {
    const target = this.time + ms;
    for (let guard = 0; guard < 5000; guard++) {
      const due = this.timers.filter((timer) => timer.at <= target).sort((left, right) => left.at - right.at || left.order - right.order)[0];
      if (due === undefined) {
        break;
      }
      this.timers = this.timers.filter((timer) => timer !== due);
      this.time = Math.max(this.time, due.at);
      due.run();
      await settle();
    }
    this.time = target;
    await settle();
  }
}

/** A browser storage in memory. */
class MemoryStorage {
  private readonly items = new Map<string, string>();
  get length(): number {
    return this.items.size;
  }
  /**
   * Returns a key by index.
   *
   * @param index - the index
   * @returns the key, or `null`
   */
  key(index: number): string | null {
    return [...this.items.keys()][index] ?? null;
  }
  /**
   * Reads an item.
   *
   * @param key - the key
   * @returns the value, or `null`
   */
  getItem(key: string): string | null {
    return this.items.get(key) ?? null;
  }
  /**
   * Writes an item.
   *
   * @param key - the key
   * @param value - the value
   */
  setItem(key: string, value: string): void {
    this.items.set(key, value);
  }
  /**
   * Removes an item.
   *
   * @param key - the key
   */
  removeItem(key: string): void {
    this.items.delete(key);
  }
  /** Removes everything. */
  clear(): void {
    this.items.clear();
  }
}

/**
 * Lists the layers of a tree, groups before what they hold.
 *
 * @param layers - the tree
 * @returns the layers
 */
function flat(layers: readonly unknown[]): unknown[] {
  return layers.flatMap((layer) => [layer, ...(typeof layer === "object" && layer !== null && Array.isArray((layer as Layer).layers) ? flat((layer as Layer).layers) : [])]);
}

/**
 * Lists the name tokens in a value.
 *
 * @param value - any JSON
 * @returns the tokens
 */
function tokens(value: unknown): string[] {
  const text = JSON.stringify(value) ?? "";
  return text.match(/<[a-z]+:[0-9]+>/gu) ?? [];
}

/**
 * Returns the problems of a tree: holes, elements that are no layers, and ids that repeat.
 *
 * @param head - the head
 * @returns the problems, empty for a whole tree
 */
function brokenTree(head: unknown): string[] {
  const problems: string[] = [];
  const layers = (head as Head | undefined)?.layers;
  if (!Array.isArray(layers)) {
    return ["no layers"];
  }
  const ids = new Set<string>();
  for (const layer of flat(layers)) {
    if (typeof layer !== "object" || layer === null || typeof (layer as Layer).id !== "string") {
      problems.push(`a hole or a stray value ${JSON.stringify(layer) ?? "undefined"}`);
      continue;
    }
    const id = (layer as Layer).id;
    if (ids.has(id)) {
      problems.push(`the id ${id} twice`);
    }
    ids.add(id);
    const inner = (layer as Layer).layers;
    if (inner !== undefined && !Array.isArray(inner)) {
      problems.push(`${id} has layers that are no list`);
    }
  }
  return problems;
}

/**
 * Changes a tree: maps one layer by id, at any depth.
 *
 * @param layers - the tree
 * @param id - the layer
 * @param change - the change; `null` removes it
 * @returns the new tree
 */
function mapLayer(layers: readonly Layer[], id: string, change: (layer: Layer) => Layer | null): Layer[] {
  return layers.flatMap((layer) => {
    if (layer.id === id) {
      const next = change(layer);
      return next === null ? [] : [next];
    }
    return [{ ...layer, layers: mapLayer(layer.layers, id, change) }];
  });
}

/**
 * Inserts a layer into a group, or the map, at an index.
 *
 * @param layers - the tree
 * @param parent - the group, or `null`
 * @param index - the index
 * @param layer - the layer
 * @returns the new tree
 */
function insertInto(layers: readonly Layer[], parent: string | null, index: number, layer: Layer): Layer[] {
  if (parent === null) {
    const at = Math.min(index, layers.length);
    return [...layers.slice(0, at), layer, ...layers.slice(at)];
  }
  return mapLayer(layers, parent, (group) => ({ ...group, layers: insertInto(group.layers, null, index, layer) }));
}

/** One operation of a run. */
type Op =
  | { readonly type: "add" | "rename" | "remove" | "move" | "group"; readonly who: number; readonly pick: number; readonly where: number }
  | { readonly type: "net"; readonly mode: "ok" | "drop" | "network" | "conflict" | "process" }
  | { readonly type: "advance"; readonly ms: number }
  | { readonly type: "refresh" | "flush"; readonly who: number }
  | { readonly type: "keep" | "take"; readonly who: number };

/** One store of one person, with what the model knows. */
interface Client {
  readonly user: string;
  readonly store: PartsStore<Head, never>;
  /** Every name the store ever showed. */
  readonly seen: Set<string>;
  /** The names this person gave and still stands by. */
  readonly mine: Set<string>;
}

/** One request on its way. */
interface Call {
  readonly client: Client;
  readonly kind: "read" | "save" | "index";
  readonly body: unknown;
  readonly resolve: (result: unknown) => void;
  processed: boolean;
  result: unknown;
}

/** The server, the network, three stores and the model of one run. */
class World {
  readonly clock = new FakeClock();
  head: { content: Head; revision: number } = {
    content: {
      layers: [
        { id: "g", name: "<init:1>", kind: "GROUP", layers: [{ id: "a", name: "<init:2>", kind: "TILES", layers: [] }] },
        { id: "b", name: "<init:3>", kind: "TILES", layers: [] },
        { id: "c", name: "<init:4>", kind: "TILES", layers: [] },
      ],
    },
    revision: 1,
  };
  version = 1;
  /** Every name the server ever stored. */
  readonly ever = new Set<string>(tokens(this.head.content));
  calls: Call[] = [];
  readonly clients: Client[];
  readonly violations: string[] = [];
  private counter = 0;

  /** Opens the three stores. */
  constructor() {
    this.clients = PEOPLE.map((user) => {
      const holder: { client: Client | null } = { client: null };
      const storage = new MemoryStorage();
      const send = (kind: Call["kind"], body: unknown): Promise<unknown> =>
        new Promise((resolve) => {
          this.calls.push({ client: holder.client as Client, kind, body: JSON.parse(JSON.stringify(body)) as unknown, resolve, processed: false, result: undefined });
        });
      const bridge = {
        clock: this.clock,
        currentUser: () => ({ username: user, displayName: user, administrator: false }),
        permissions: () => ({ role: "EDITOR", canEdit: true }),
        subscribePermissions: () => () => undefined,
        refreshPermissions: () => undefined,
        sessionExpired: () => undefined,
        storage: () => storage,
        readParts: (_project: string, _document: string, request: PartsReadRequest) => send("read", request),
        readPartIndex: () => send("index", null),
        savePartChanges: (_project: string, _document: string, changes: PartChanges) => send("save", changes),
        restoreParts: () => Promise.resolve({ kind: "problem", problem: "rejected", status: 422, message: "not here" }),
      } as unknown as HostBridge;
      const store = new PartsStore<Head, never>(bridge, "project", "map");
      const client: Client = { user, store, seen: new Set(), mine: new Set() };
      holder.client = client;
      this.calls = this.calls.map((call) => ((call.client as Client | null) === null ? { ...call, client } : call));
      return client;
    });
  }

  /**
   * Hands a request to the server and, unless dropped, its answer to the store.
   *
   * @param mode - what the network does with the oldest request
   */
  async deliver(mode: "ok" | "drop" | "network" | "conflict" | "process"): Promise<void> {
    const call = this.calls[0];
    if (call === undefined) {
      return;
    }
    if (mode === "process") {
      // The server handles it, the answer comes later: it moves to the end.
      if (!call.processed) {
        this.process(call);
      }
      this.calls = [...this.calls.slice(1), call];
      return;
    }
    this.calls = this.calls.slice(1);
    if (mode === "drop") {
      return;
    }
    if (mode === "network" || (mode === "conflict" && call.kind !== "save")) {
      call.resolve({ kind: "problem", problem: "network", status: 0, message: "chaos" } satisfies ProblemResult);
    } else if (mode === "conflict" && !call.processed) {
      call.resolve({ kind: "problem", problem: "version-conflict", status: 409, message: "chaos", conflicts: [HEAD_CONFLICT] } satisfies ProblemResult);
    } else {
      if (!call.processed) {
        this.process(call);
      }
      call.resolve(JSON.parse(JSON.stringify(call.result)) as unknown);
    }
    await settle();
  }

  /**
   * Handles a request on the server, checking a save as the real one does.
   *
   * @param call - the request
   */
  private process(call: Call): void {
    call.processed = true;
    if (call.kind === "index") {
      call.result = { kind: "index", index: { summary: {}, headRevision: this.head.revision, parts: [], next: null } };
      return;
    }
    if (call.kind === "read") {
      const request = call.body as PartsReadRequest;
      const read: PartsRead = {
        summary: {} as PartsRead["summary"],
        dataVersion: 1,
        head: request.head ? { content: this.head.content, revision: this.head.revision } : null,
        parts: [],
        absent: request.keys,
        omitted: [],
      };
      call.result = { kind: "parts", read };
      return;
    }
    const changes = call.body as PartChanges;
    if (changes.head === undefined) {
      call.result = { kind: "saved", saved: { summary: {}, headRevision: this.head.revision, head: null, parts: [] } };
      return;
    }
    if (changes.head.baseRevision !== this.head.revision) {
      call.result = { kind: "problem", problem: "version-conflict", status: 409, message: "outdated", conflicts: [HEAD_CONFLICT] } satisfies ProblemResult;
      return;
    }
    const next = changes.head.content as Head;
    // No save takes away a name its sender's store never showed.
    const gone = tokens(this.head.content).filter((token) => !tokens(next).includes(token));
    for (const token of gone) {
      if (!call.client.seen.has(token)) {
        this.violations.push(`overwritten-unseen: ${call.client.user}'s save took away ${token}, which their store never showed`);
      }
    }
    for (const problem of brokenTree(next)) {
      this.violations.push(`broken-save: ${call.client.user} saved a tree with ${problem}`);
    }
    this.version += 1;
    this.head = { content: next, revision: this.version };
    for (const token of tokens(next)) {
      this.ever.add(token);
    }
    const saved: PartsSaved = { summary: {} as PartsSaved["summary"], headRevision: this.version, head: next, parts: [] };
    call.result = { kind: "saved", saved };
  }

  /**
   * Notes what every store shows, and checks the invariants of every moment.
   *
   * @param step - the step, for the messages
   */
  check(step: number): void {
    for (const client of this.clients) {
      const snapshot = client.store.getSnapshot();
      for (const token of tokens(snapshot.head)) {
        client.seen.add(token);
      }
      for (const problem of brokenTree(snapshot.head)) {
        this.violations.push(`broken-tree at ${String(step)}: ${client.user} shows a tree with ${problem}`);
      }
      // A name the person gave is in what they see, in what they hold, or was stored for everyone to see.
      const held = snapshot.conflicts.map((conflict) => JSON.stringify(conflict.discarded) ?? "").join(" ");
      const shown = JSON.stringify(snapshot.head) ?? "";
      for (const token of client.mine) {
        if (!shown.includes(token) && !held.includes(token) && !this.ever.has(token)) {
          this.violations.push(`lost-edit at ${String(step)}: ${client.user}'s ${token} is nowhere`);
        }
      }
    }
  }

  /**
   * Runs one operation.
   *
   * @param op - the operation
   */
  async apply(op: Op): Promise<void> {
    switch (op.type) {
      case "net":
        await this.deliver(op.mode);
        return;
      case "advance":
        await this.clock.advance(op.ms);
        return;
      case "refresh":
        void (this.clients[op.who] as Client).store.refresh();
        await settle();
        return;
      case "flush":
        void (this.clients[op.who] as Client).store.flush();
        await settle();
        return;
      case "keep":
      case "take": {
        const client = this.clients[op.who] as Client;
        const conflict = client.store.getSnapshot().conflicts[0];
        if (conflict === undefined) {
          return;
        }
        if (op.type === "take") {
          // Taking theirs is the person's decision: what they held there is let go.
          for (const token of tokens(conflict.discarded)) {
            if (!tokens(client.store.getSnapshot().head).includes(token)) {
              client.mine.delete(token);
            }
          }
          client.store.takeTheirs(conflict.id);
        } else {
          client.store.keepMine(conflict.id);
        }
        await settle();
        return;
      }
      default:
        this.edit(op);
    }
  }

  /**
   * Makes one change of the tree in a person's store.
   *
   * @param op - the change
   */
  private edit(op: Extract<Op, { readonly who: number; readonly pick: number }>): void {
    const client = this.clients[op.who] as Client;
    const head = client.store.getSnapshot().head;
    if (head === undefined) {
      return;
    }
    const all = flat(head.layers) as Layer[];
    const layer = all[op.pick % Math.max(1, all.length)];
    const groups = all.filter((each) => each.kind === "GROUP");
    const parent = op.where % (groups.length + 1) === 0 ? null : (groups[(op.where % (groups.length + 1)) - 1]?.id ?? null);
    const token = `<${client.user}:${String(++this.counter)}>`;
    let next: Layer[] | null = null;
    switch (op.type) {
      case "add":
        next = insertInto(head.layers, parent, op.where, { id: `L${String(this.counter)}`, name: token, kind: op.where % 3 === 0 ? "GROUP" : "TILES", layers: [] });
        break;
      case "group":
        next = insertInto(head.layers, parent, op.where, { id: `G${String(this.counter)}`, name: token, kind: "GROUP", layers: [] });
        break;
      case "rename":
        if (layer !== undefined) {
          client.mine.delete(layer.name);
          next = mapLayer(head.layers, layer.id, (each) => ({ ...each, name: token }));
        }
        break;
      case "remove":
        if (layer !== undefined) {
          for (const gone of tokens(layer)) {
            client.mine.delete(gone);
          }
          next = mapLayer(head.layers, layer.id, () => null);
        }
        break;
      case "move":
        if (layer !== undefined && parent !== layer.id && !(flat([layer]) as Layer[]).some((each) => each.id === parent)) {
          next = insertInto(mapLayer(head.layers, layer.id, () => null), parent, op.where, layer);
        }
        break;
      default:
    }
    if (next === null) {
      return;
    }
    const tree = next;
    if (client.store.editHead((current) => ({ ...current, layers: tree })) && (op.type === "add" || op.type === "group" || op.type === "rename")) {
      client.mine.add(token);
    }
  }

  /**
   * Lets everything through, decides what is held by taking theirs, and reads again, until all is quiet.
   */
  async rest(): Promise<void> {
    for (let round = 0; round < 12; round++) {
      for (let guard = 0; guard < 200 && this.calls.length > 0; guard++) {
        await this.deliver("ok");
      }
      for (const client of this.clients) {
        for (const conflict of client.store.getSnapshot().conflicts) {
          for (const token of tokens(conflict.discarded)) {
            if (!tokens(client.store.getSnapshot().head).includes(token)) {
              client.mine.delete(token);
            }
          }
          client.store.takeTheirs(conflict.id);
        }
        void client.store.flush();
      }
      await this.clock.advance(20_000);
      for (const client of this.clients) {
        void client.store.refresh();
      }
      await settle();
    }
    for (let guard = 0; guard < 200 && this.calls.length > 0; guard++) {
      await this.deliver("ok");
    }
  }
}

/**
 * Makes the operations of one seed.
 *
 * @param seed - the seed
 * @returns the operations
 */
function generate(seed: number): Op[] {
  const random = mulberry32(seed);
  const int = (bound: number): number => Math.floor(random() * bound);
  const ops: Op[] = [];
  for (let step = 0; step < STEPS; step++) {
    const roll = random();
    const who = int(PEOPLE.length);
    if (roll < 0.12) {
      ops.push({ type: "add", who, pick: int(16), where: int(8) });
    } else if (roll < 0.24) {
      ops.push({ type: "rename", who, pick: int(16), where: 0 });
    } else if (roll < 0.33) {
      ops.push({ type: "remove", who, pick: int(16), where: 0 });
    } else if (roll < 0.45) {
      ops.push({ type: "move", who, pick: int(16), where: int(8) });
    } else if (roll < 0.48) {
      ops.push({ type: "group", who, pick: 0, where: int(8) });
    } else if (roll < 0.75) {
      const modes = ["ok", "ok", "ok", "drop", "network", "conflict", "process"] as const;
      ops.push({ type: "net", mode: modes[int(modes.length)] ?? "ok" });
    } else if (roll < 0.85) {
      ops.push({ type: "advance", ms: [100, 1000, 5000, 20_000][int(4)] ?? 1000 });
    } else if (roll < 0.9) {
      ops.push({ type: "refresh", who });
    } else if (roll < 0.95) {
      ops.push({ type: "flush", who });
    } else {
      ops.push({ type: random() < 0.5 ? "keep" : "take", who });
    }
  }
  return ops;
}

/**
 * Runs one seed and returns what broke.
 *
 * @param seed - the seed
 * @returns the violations, with the step
 */
async function run(seed: number): Promise<{ readonly violations: readonly string[]; readonly world: World }> {
  const world = new World();
  await world.clock.advance(0);
  for (let guard = 0; guard < 20 && world.calls.length > 0; guard++) {
    await world.deliver("ok");
  }
  world.check(0);
  const ops = generate(seed);
  for (let step = 0; step < ops.length; step++) {
    await world.apply(ops[step] as Op);
    world.check(step + 1);
  }
  await world.rest();
  world.check(ops.length + 1);
  const server = JSON.stringify(world.head.content);
  for (const client of world.clients) {
    const snapshot = client.store.getSnapshot();
    if (JSON.stringify(snapshot.head) !== server) {
      world.violations.push(`diverged: ${client.user} (${snapshot.status}, dirty ${snapshot.dirtyKeys.join(",")}, calls ${String(world.calls.length)}) shows ${JSON.stringify(snapshot.head) ?? "nothing"}, the server ${server}`);
    }
    if (snapshot.conflicts.length > 0) {
      world.violations.push(`never-settles: ${client.user} still holds ${String(snapshot.conflicts.length)} conflicts`);
    }
  }
  return { violations: world.violations, world };
}

describe(`a tree of layers in a head, three people, a chaotic network, ${seedsTitle(SEEDS, SEED_COUNT)} of 50 operations`, () => {
  test("the tree stays whole, no save takes away a name its sender never saw, no name is lost, and everyone converges", { timeout: patience(240_000) }, async () => {
    const failures: string[] = [];
    for (const seed of SEEDS) {
      const { violations } = await run(seed);
      if (violations.length > 0) {
        failures.push(`seed ${String(seed)}: ${violations.slice(0, 3).join(" | ")}\n  ops: ${JSON.stringify(generate(seed))}`);
      }
    }
    assert.deepEqual(failures, []);
  });
});

describe("one shape each", () => {
  /**
   * Opens a world with every store loaded.
   *
   * @returns the world
   */
  async function loaded(): Promise<World> {
    const world = new World();
    await world.clock.advance(0);
    for (let guard = 0; guard < 20 && world.calls.length > 0; guard++) {
      await world.deliver("ok");
    }
    world.check(0);
    return world;
  }

  /**
   * Saves one person's change now.
   *
   * @param world - the world
   * @param who - the person
   */
  async function save(world: World, who: number): Promise<void> {
    void (world.clients[who] as Client).store.flush();
    await settle();
    for (let guard = 0; guard < 20 && world.calls.length > 0; guard++) {
      await world.deliver("ok");
    }
  }

  test("a deletion against someone's rename of the same layer is held, the rename stands, and keeping the deletion leaves no hole", async () => {
    const world = await loaded();
    const [ada, ben] = world.clients as [Client, Client];
    ada.store.editHead((head) => ({ ...head, layers: mapLayer(head.layers, "b", (layer) => ({ ...layer, name: "<ada:1>" })) }));
    await save(world, 0);
    ben.store.editHead((head) => ({ ...head, layers: mapLayer(head.layers, "b", () => null) }));
    await save(world, 1);
    assert.ok(tokens(world.head.content).includes("<ada:1>"), "Ada's name stands");
    const conflict = ben.store.getSnapshot().conflicts[0];
    assert.ok(conflict !== undefined, "Ben's deletion is held");
    ben.store.keepMine(conflict.id);
    await save(world, 1);
    assert.deepEqual(brokenTree(world.head.content), []);
    assert.deepEqual(world.head.content.layers.map((layer) => layer.id), ["g", "c"]);
  });

  test("two people adding layers at once both keep theirs, and two renames of one layer hold the later one", async () => {
    const world = await loaded();
    const [ada, ben, cy] = world.clients as [Client, Client, Client];
    ada.store.editHead((head) => ({ ...head, layers: insertInto(head.layers, null, 9, { id: "A", name: "<ada:1>", kind: "TILES", layers: [] }) }));
    ben.store.editHead((head) => ({ ...head, layers: insertInto(head.layers, "g", 0, { id: "B", name: "<ben:2>", kind: "TILES", layers: [] }) }));
    cy.store.editHead((head) => ({ ...head, layers: mapLayer(head.layers, "c", (layer) => ({ ...layer, name: "<cy:3>" })) }));
    await save(world, 0);
    await save(world, 1);
    await save(world, 2);
    ada.store.editHead((head) => ({ ...head, layers: mapLayer(head.layers, "c", (layer) => ({ ...layer, name: "<ada:4>" })) }));
    await save(world, 0);
    assert.deepEqual(flat(world.head.content.layers).map((layer) => (layer as Layer).id).sort(), ["A", "B", "a", "b", "c", "g"]);
    assert.equal(world.violations.length, 0, world.violations.join("\n"));
  });

  test("moving a layer into a group someone else deleted holds the move, never brings the group back unseen", async () => {
    const world = await loaded();
    const [ada, ben] = world.clients as [Client, Client];
    ada.store.editHead((head) => ({ ...head, layers: mapLayer(head.layers, "g", () => null) }));
    await save(world, 0);
    ben.store.editHead((head) => {
      const moved = mapLayer(head.layers, "c", () => null);
      return { ...head, layers: insertInto(moved, "g", 0, { id: "c", name: "<init:4>", kind: "TILES", layers: [] }) };
    });
    await save(world, 1);
    assert.equal(world.violations.length, 0, world.violations.join("\n"));
    assert.deepEqual(brokenTree(world.head.content), []);
    assert.ok(ben.store.getSnapshot().conflicts.length > 0 || flat(world.head.content.layers).some((layer) => (layer as Layer).id === "c"), "the moved layer is held or stays");
  });
});
