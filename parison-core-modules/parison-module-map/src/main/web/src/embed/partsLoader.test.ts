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
 * Tests of the reader of an embedded stage: what is shown of a map stays until everything of its newer revision is
 * read, whatever is slow, fails or comes out of order, and in the end the newest revision is shown.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { encodeGridChunk, GRID_CHUNK_CELLS } from "@parison/module-sdk";
import type { ModulePartsRead } from "@parison/module-sdk";

import { report, seeded, sequenceOf, shrink } from "../chaos.test-support.ts";
import type { Failure } from "../chaos.test-support.ts";
import { LayerContentStore } from "../view/content.ts";
import { StagePartsLoader } from "./partsLoader.ts";
import type { PartWant } from "./partsLoader.ts";

/** A read the server has not answered yet. */
interface Held {
  /** The keys asked for. */
  readonly keys: readonly string[];
  /** Answers with the map as it was when asked. */
  readonly answer: (omit?: readonly string[]) => Promise<void>;
  /** Fails the read. */
  readonly fail: (how: "throw" | "null") => Promise<void>;
}

/** A server with one map whose ground holds the map's version in every cell, and one object per bucket named after it. */
class FakeServer {
  /** The map's version. */
  version = 1;
  /** The reads not answered yet. */
  readonly held: Held[] = [];
  /** The keys of parts the map stores but nobody can read. */
  readonly damaged = new Set<string>();
  /** The keys of parts the map does not have. */
  readonly missing = new Set<string>();
  /** Every key ever asked for. */
  readonly seen = new Set<string>();
  /** The pauses asked for, with their calls. */
  readonly pauses: { readonly ms: number; readonly callback: () => void }[] = [];

  /**
   * Holds a read.
   *
   * @param _map - the map
   * @param request - what is asked for
   * @returns the answer
   */
  readonly read = ((_map: string, request: { readonly keys: readonly string[] }) =>
    new Promise((resolve, reject) => {
      const version = this.version;
      request.keys.forEach((key) => this.seen.add(key));
      const settle = (act: () => void) => async (): Promise<void> => {
        this.held.splice(this.held.indexOf(held), 1);
        act();
        await flush();
      };
      const held: Held = {
        keys: request.keys,
        answer: (omit = []) =>
          settle(() =>
            resolve({
              summary: {},
              head: null,
              parts: request.keys
                .filter((key) => !omit.includes(key) && !this.missing.has(key))
                .map((key) => ({ key, revision: version, content: this.damaged.has(key) ? { cells: "!" } : contentOf(key, version) })),
              absent: request.keys.filter((key) => !omit.includes(key) && this.missing.has(key)),
              omitted: omit,
            }),
          )(),
        fail: (how) => settle(() => (how === "null" ? resolve(null) : reject(new Error("offline"))))(),
      };
      this.held.push(held);
    })) as unknown as ModulePartsRead;

  /**
   * Keeps a call for later.
   *
   * @param callback - the call
   * @param ms - the pause
   * @returns a function that withdraws it
   */
  readonly later = (callback: () => void, ms: number): (() => void) => {
    const pause = { ms, callback };
    this.pauses.push(pause);
    return () => {
      const at = this.pauses.indexOf(pause);
      if (at >= 0) {
        this.pauses.splice(at, 1);
      }
    };
  };

  /**
   * Runs the pauses that were asked for.
   */
  elapse(): void {
    for (const { callback } of this.pauses.splice(0)) {
      callback();
    }
  }

  /**
   * Answers everything until nothing is left to answer or to wait for.
   */
  async settle(): Promise<void> {
    for (let round = 0; round < 200 && (this.held.length > 0 || this.pauses.length > 0); round++) {
      await this.held[0]?.answer();
      if (this.held.length === 0) {
        this.elapse();
      }
    }
  }
}

/**
 * Returns a part as the server stores it.
 *
 * @param key - the part's key
 * @param version - the map's version
 * @returns the content
 */
function contentOf(key: string, version: number): unknown {
  return key.startsWith("objects/")
    ? { [`object-${key}`]: { name: String(version), shape: "point", x: 0, y: 0 } }
    : { cells: encodeGridChunk(new Uint32Array(GRID_CHUNK_CELLS).fill(version)) };
}

/**
 * Waits for the answers on their way.
 */
async function flush(): Promise<void> {
  for (let turn = 0; turn < 6; turn++) {
    await Promise.resolve();
  }
}

/**
 * Names what a view at a column shows: two by two chunks of the ground and one bucket of the places.
 *
 * @param column - the column
 * @returns the areas
 */
function viewAt(column: number): PartWant[] {
  return [
    { part: "tiles", layerId: "ground", area: { x0: column, y0: 0, x1: column + 1, y1: 1 } },
    { part: "objects", layerId: "places", area: { x0: column, y0: 0, x1: column, y1: 0 } },
  ];
}

/**
 * Makes a loader as the stage uses it: it asks for the view whenever another revision is read.
 *
 * @param server - the server
 * @returns the loader, what it shows, and a function that moves the view
 */
function setup(server: FakeServer): {
  readonly loader: StagePartsLoader<{ readonly version: number }>;
  readonly ground: (column: number, row?: number) => number | null;
  readonly place: (column: number) => string | null;
  readonly move: (column: number) => void;
  readonly saved: () => void;
} {
  const content = new LayerContentStore();
  const loader = new StagePartsLoader(server.read, "map", content, { version: server.version }, server.later);
  let column = 0;
  const ask = (): void => loader.want(loader.state().incoming, viewAt(column));
  let asked = loader.state().incoming;
  // As React does, the stage asks after the state changed, not within the change.
  loader.subscribe(() => {
    if (loader.state().incoming !== asked) {
      asked = loader.state().incoming;
      queueMicrotask(ask);
    }
  });
  ask();
  return {
    loader,
    ground: (x, y = 0) => content.cells("ground").chunk(x, y)?.[0] ?? null,
    place: (x) => (content.stored("places", `object-objects/places/${String(x)},0`) as { readonly name: string } | undefined)?.name ?? null,
    move: (to) => {
      column = to;
      ask();
    },
    saved: () => {
      server.version++;
      loader.refresh({ version: server.version });
    },
  };
}

describe("the reader of an embedded stage", () => {
  test("shows the first parts as they come", async () => {
    const server = new FakeServer();
    const { ground, place } = setup(server);
    assert.equal(ground(0), null);
    await server.held[0]?.answer();
    assert.equal(ground(0), 1);
    assert.equal(place(0), null);
    await server.settle();
    assert.equal(place(0), "1");
  });

  test("keeps what it shows until everything of the newer revision is read, then swaps in one step", async () => {
    const server = new FakeServer();
    const { loader, ground, place, saved } = setup(server);
    await server.settle();
    saved();
    await flush();
    assert.equal(ground(0), 1);
    await server.held[0]?.answer();
    assert.deepEqual([ground(0), place(0), loader.state().shown.version], [1, "1", 1]);
    await server.held[0]?.answer();
    assert.deepEqual([ground(0), place(0), loader.state().shown.version], [2, "2", 2]);
  });

  test("keeps what it shows while reads fail, and asks again after longer and longer pauses", async () => {
    const server = new FakeServer();
    const { ground, place, saved } = setup(server);
    await server.settle();
    saved();
    await flush();
    const pauses: number[] = [];
    for (let attempt = 0; attempt < 5; attempt++) {
      while (server.held.length > 0) {
        await server.held[0]?.fail(attempt % 2 === 0 ? "throw" : "null");
      }
      assert.deepEqual([ground(0), place(0)], [1, "1"]);
      assert.equal(server.pauses.length, 1);
      pauses.push(server.pauses[0]?.ms ?? 0);
      server.elapse();
    }
    assert.deepEqual(pauses, [3000, 6000, 12_000, 24_000, 30_000]);
    await server.settle();
    assert.deepEqual([ground(0), place(0)], [2, "2"]);
  });

  test("a map saved without a pause still shows its changes", async () => {
    const server = new FakeServer();
    const { loader, ground, saved } = setup(server);
    await server.settle();
    for (let save = 0; save < 10; save++) {
      saved();
      await flush();
      await server.held[0]?.answer();
    }
    assert.ok(loader.state().shown.version > 3);
    await server.settle();
    assert.equal(ground(0), 11);
  });

  test("parts the server left out are asked for at once, and parts it never hands out after a pause", async () => {
    const server = new FakeServer();
    const { ground } = setup(server);
    const keys = server.held[0]?.keys ?? [];
    await server.held[0]?.answer(keys.slice(1));
    assert.equal(ground(0), 1);
    const again = server.held.at(-1);
    assert.deepEqual(again?.keys, keys.slice(1));
    const count = server.held.length;
    await again?.answer(again.keys);
    assert.equal(server.held.length, count - 1);
    assert.equal(server.pauses.length, 1);
    await server.settle();
    assert.equal(ground(1), 1);
  });

  test("nothing is asked for and nothing changes after its end", async () => {
    const server = new FakeServer();
    const { loader, ground, move, saved } = setup(server);
    const first = server.held[0];
    await server.held[1]?.fail("throw");
    loader.end();
    assert.equal(server.pauses.length, 0);
    await first?.answer();
    saved();
    move(3);
    assert.equal(ground(0), null);
    assert.equal(server.held.length, 0);
  });

  test("one that ends and goes on at once reads everything, and what had failed too", async () => {
    const server = new FakeServer();
    const { loader, ground } = setup(server);
    await server.held[0]?.fail("throw");
    loader.end();
    assert.equal(server.pauses.length, 0);
    loader.resume();
    assert.equal(server.pauses.length, 1);
    await server.settle();
    assert.equal(ground(0), 1);
  });
});

/**
 * Names the chunk in view of one layer.
 *
 * @param layerId - the layer
 * @returns the areas
 */
function layerView(layerId: string): PartWant[] {
  return [{ part: "tiles", layerId, area: { x0: 0, y0: 0, x1: 0, y1: 0 } }];
}

/**
 * Makes a loader of a stage whose state names the layers to show.
 *
 * @param server - the server
 * @param first - the layers shown first
 * @returns the loader, what a layer holds, and functions that show other layers and save the map
 */
function stateful(
  server: FakeServer,
  first: readonly string[],
): {
  readonly loader: StagePartsLoader<{ readonly version: number }>;
  readonly cell: (layerId: string) => number | null;
  readonly show: (layers: readonly string[]) => void;
  readonly saved: () => void;
} {
  const content = new LayerContentStore();
  const loader = new StagePartsLoader(server.read, "map", content, { version: server.version }, server.later);
  let layers = first;
  const ask = (): void => loader.want(loader.state().incoming, layers.flatMap(layerView));
  let asked = loader.state().incoming;
  loader.subscribe(() => {
    if (loader.state().incoming !== asked) {
      asked = loader.state().incoming;
      queueMicrotask(ask);
    }
  });
  ask();
  return {
    loader,
    cell: (layerId) => content.cells(layerId).chunk(0, 0)?.[0] ?? null,
    show: (next) => {
      layers = next;
      ask();
    },
    saved: () => {
      server.version++;
      loader.refresh({ version: server.version });
    },
  };
}

describe("what is known of the parts in view", () => {
  test("reading, missing and read are told apart", async () => {
    const server = new FakeServer();
    server.missing.add("tiles/summer/0,0");
    const { loader, cell } = stateful(server, ["summer"]);
    assert.equal(loader.state().progress, "reading");
    await server.held[0]?.answer();
    assert.equal(loader.state().progress, "read");
    assert.equal(cell("summer"), null);
  });

  test("a part that is there but can't be read is unreadable, not missing, until it is replaced", async () => {
    const server = new FakeServer();
    server.damaged.add("tiles/summer/0,0");
    const { loader, saved } = stateful(server, ["summer"]);
    await server.settle();
    assert.equal(loader.state().progress, "unreadable");
    server.damaged.clear();
    saved();
    await flush();
    await server.settle();
    assert.equal(loader.state().progress, "read");
  });

  test("a damaged part of a layer that does not show is not mentioned", async () => {
    const server = new FakeServer();
    server.damaged.add("tiles/winter/0,0");
    const { loader, show } = stateful(server, ["winter"]);
    await server.settle();
    show(["summer"]);
    await server.settle();
    assert.equal(loader.state().progress, "read");
    show(["winter"]);
    assert.equal(loader.state().progress, "unreadable");
  });

  test("a failed read stays failed through every further attempt until one answers", async () => {
    const server = new FakeServer();
    const { loader } = stateful(server, ["summer"]);
    await server.held[0]?.fail("throw");
    assert.equal(loader.state().progress, "failed");
    server.elapse();
    assert.equal(loader.state().progress, "failed");
    await server.held[0]?.answer();
    assert.equal(loader.state().progress, "read");
  });

  test("a stage that shows no layer with parts has read everything", () => {
    const server = new FakeServer();
    const { loader } = stateful(server, []);
    assert.equal(loader.state().progress, "read");
  });
});

describe("a stage whose state changes", () => {
  test("a read of the former state that failed is not tried again", async () => {
    const server = new FakeServer();
    const { loader, show } = stateful(server, ["winter"]);
    const winter = server.held[0];
    show(["summer"]);
    await winter?.fail("throw");
    assert.equal(server.pauses.length, 0);
    await server.settle();
    assert.equal(loader.state().progress, "read");
  });

  test("a layer that no longer shows does not hold back a newer revision", async () => {
    const server = new FakeServer();
    const { loader, cell, show, saved } = stateful(server, ["ground", "winter"]);
    await server.settle();
    saved();
    await flush();
    await server.held.find((held) => held.keys.includes("tiles/winter/0,0"))?.fail("throw");
    await server.held[0]?.answer();
    assert.equal(loader.state().shown.version, 1);
    show(["ground"]);
    assert.equal(loader.state().shown.version, 2);
    assert.equal(cell("ground"), 2);
    server.seen.clear();
    server.elapse();
    assert.deepEqual([...server.seen], []);
  });

  test("going there and back asks for nothing again", async () => {
    const server = new FakeServer();
    const { cell, show } = stateful(server, ["summer"]);
    await server.settle();
    show(["winter"]);
    await server.settle();
    server.seen.clear();
    show(["summer"]);
    show(["winter"]);
    show(["summer"]);
    assert.deepEqual([...server.seen], []);
    assert.equal(cell("summer"), 1);
  });
});

/** The layers of the seeded states: each state shows the ground and one or two of the others. */
const STATES: readonly (readonly string[])[] = [["ground", "summer"], ["ground", "winter"], ["ground", "winter", "lights"], ["ground"]];

/** A step of the model of changing states. */
type StateStep = "state0" | "state1" | "state2" | "state3" | "save" | "answer" | "answerLast" | "omit" | "fail" | "failLast" | "elapse";

/**
 * Runs a sequence of states, saves and answers in any order. After every step what is called read holds the cells of
 * the shown revision or a newer one, a revision never goes back, nothing in view goes blank while the state stays, and
 * only layers of states that were asked for are read. In the end the newest state is complete at the newest revision.
 *
 * @param steps - the sequence
 * @returns the first broken rule, or `null`
 */
async function runStates(steps: readonly StateStep[]): Promise<Failure | null> {
  const server = new FakeServer();
  const { loader, cell, show, saved } = stateful(server, STATES[0] ?? []);
  let layers = STATES[0] ?? [];
  const allowed = new Set(layers);
  let version = 1;
  for (const [index, step] of steps.entries()) {
    const before = layers.map(cell);
    let stays = true;
    if (step.startsWith("state")) {
      layers = STATES[Number(step.slice(5))] ?? [];
      layers.forEach((layer) => allowed.add(layer));
      stays = false;
      server.seen.clear();
      show(layers);
    } else if (step === "save") {
      saved();
    } else if (step === "answer") {
      await server.held[0]?.answer();
    } else if (step === "answerLast") {
      await server.held.at(-1)?.answer();
    } else if (step === "omit") {
      await server.held[0]?.answer(server.held[0].keys);
    } else if (step === "fail") {
      await server.held[0]?.fail("throw");
    } else if (step === "failLast") {
      await server.held.at(-1)?.fail("null");
    } else {
      server.elapse();
    }
    await flush();
    const asked = [...server.seen].map((key) => key.split("/")[1] ?? "");
    if (asked.some((layer) => !allowed.has(layer)) || (!stays && asked.some((layer) => !layers.includes(layer)))) {
      return { rule: "asked", step: index, message: `read ${asked.join(" ")} for ${layers.join(" ")}` };
    }
    const { shown, progress } = loader.state();
    if (shown.version < version) {
      return { rule: "older", step: index, message: `version ${String(shown.version)} after ${String(version)}` };
    }
    version = shown.version;
    const after = layers.map(cell);
    if (progress === "read" && after.some((value) => value === null || value < version)) {
      return { rule: "read", step: index, message: `${layers.join(" ")} is called read at ${String(version)} with ${JSON.stringify(after)}` };
    }
    if (progress !== "read" && after.every((value) => value !== null)) {
      return { rule: "progress", step: index, message: `${layers.join(" ")} is called ${progress} with ${JSON.stringify(after)}` };
    }
    if (stays && after.some((value, at) => value === null && before[at] !== null)) {
      return { rule: "flash", step: index, message: `${JSON.stringify(before)} became ${JSON.stringify(after)}` };
    }
  }
  await server.settle();
  await flush();
  const end = layers.map(cell);
  if (loader.state().progress !== "read" || loader.state().shown.version !== server.version || end.some((value) => value !== server.version)) {
    return { rule: "end", step: steps.length, message: `${layers.join(" ")} at ${String(server.version)} shows ${JSON.stringify(end)}, ${loader.state().progress}` };
  }
  return null;
}

/** A step of the model: what the person, the author of the map or the server does. */
type Step = "save" | "left" | "right" | "answer" | "answerLast" | "omit" | "fail" | "elapse";

/**
 * Runs a sequence and checks after every step that nothing in view went, that it shows one revision at a time, and that
 * revisions only rise; and at the end that the newest is shown everywhere in view.
 *
 * @param steps - the sequence
 * @returns the first broken rule, or `null`
 */
async function run(steps: readonly Step[]): Promise<Failure | null> {
  const server = new FakeServer();
  const { loader, ground, place, move, saved } = setup(server);
  let column = 0;
  let version = 1;
  const inView = (): (number | string | null)[] => [ground(column, 0), ground(column + 1, 0), ground(column, 1), ground(column + 1, 1), place(column)];
  for (const [index, step] of steps.entries()) {
    if (step === "left" || step === "right") {
      column = Math.max(0, Math.min(4, column + (step === "left" ? -1 : 1)));
    }
    const before = inView();
    if (step === "save") {
      saved();
    } else if (step === "left" || step === "right") {
      move(column);
    } else if (step === "answer") {
      await server.held[0]?.answer();
    } else if (step === "answerLast") {
      await server.held.at(-1)?.answer();
    } else if (step === "omit") {
      await server.held[0]?.answer(server.held[0].keys.slice(1));
    } else if (step === "fail") {
      await server.held[0]?.fail("throw");
    } else {
      server.elapse();
    }
    await flush();
    const after = inView();
    if (after.some((value, at) => value === null && before[at] !== null)) {
      return { rule: "flash", step: index, message: `${JSON.stringify(before)} became ${JSON.stringify(after)}` };
    }
    const shown = loader.state().shown.version;
    if (shown < version) {
      return { rule: "older", step: index, message: `version ${String(shown)} after ${String(version)}` };
    }
    version = shown;
    if (after.some((value) => value !== null && Number(value) < shown)) {
      return { rule: "mixed", step: index, message: `version ${String(shown)} shows ${JSON.stringify(after)}` };
    }
  }
  await server.settle();
  const wanted = String(server.version);
  if (inView().some((value) => String(value) !== wanted) || String(loader.state().shown.version) !== wanted) {
    return { rule: "end", step: steps.length, message: `version ${wanted} shows ${JSON.stringify(inView())}` };
  }
  return null;
}

describe("whatever comes late, fails or comes out of order", () => {
  test("nothing in view goes, and the newest revision is shown in the end (seeded)", async () => {
    const seeds = process.env["PARISON_SEEDS"] === "all" ? 200 : 20;
    for (let seed = 1; seed <= seeds; seed++) {
      const steps = sequenceOf<Step>(seeded(seed), 60, [["save", 3], ["left", 1], ["right", 1], ["answer", 5], ["answerLast", 4], ["omit", 2], ["fail", 2], ["elapse", 1]]);
      const failure = await run(steps);
      if (failure !== null) {
        assert.fail(report("embedded stage", seed, failure, await shrink(steps, failure, run)));
      }
    }
  });

  test("the newest state is shown in the end, never overwritten by the answers of an older one (seeded)", async () => {
    const seeds = process.env["PARISON_SEEDS"] === "all" ? 200 : 20;
    for (let seed = 1; seed <= seeds; seed++) {
      const steps = sequenceOf<StateStep>(seeded(seed), 60, [
        ["state0", 2],
        ["state1", 2],
        ["state2", 2],
        ["state3", 1],
        ["save", 2],
        ["answer", 5],
        ["answerLast", 4],
        ["omit", 1],
        ["fail", 2],
        ["failLast", 2],
        ["elapse", 2],
      ]);
      const failure = await runStates(steps);
      if (failure !== null) {
        assert.fail(report("embedded stage states", seed, failure, await shrink(steps, failure, runStates)));
      }
    }
  });
});
