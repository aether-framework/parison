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
 * Tests of the bakery: the job queue, baking on the main thread within an allowance, and the worker protocol with a
 * fake worker.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { BakeInput } from "./bake.ts";
import { bakeLayersOf, copyAtlas, JobQueue, mainThreadBackend, PREFETCH_PRIORITY, workerBackend, workerLayers } from "./bakery.ts";
import type { BakedImage, BakeJob, FromWorker, ToWorker, WorkerPort } from "./bakery.ts";
import { fakeClock, fakeImage, fakeSurfaces, MemoryCells } from "../fake.test-support.ts";
import { TileAtlas } from "../layers/tiles.ts";
import type { AtlasTile } from "../layers/tiles.ts";

const SHEET = fakeImage("sheet", 160, 160);
const TREE = fakeImage("tree", 16, 32);
const GRID = { width: 100, height: 100, tileWidth: 16, tileHeight: 16 };

/**
 * Makes an atlas of a sheet and, when asked, a tall tile that reaches into the chunk above.
 *
 * @param tall - whether to add the tall tile
 * @returns the atlas
 */
function atlas(tall = false): TileAtlas {
  const tiles = new Map<number, AtlasTile>(tall ? [[0, { image: TREE }]] : []);
  return new TileAtlas([
    { firstGid: 1, tileWidth: 16, tileHeight: 16, columns: 10, tileCount: 100, margin: 0, spacing: 0, image: SHEET, offsetX: 0, offsetY: 0, tiles: new Map() },
    { firstGid: 101, tileWidth: 16, tileHeight: 16, columns: 0, tileCount: 1, margin: 0, spacing: 0, image: null, offsetX: 0, offsetY: 0, tiles },
  ], 16, 16, 7);
}

/**
 * Makes a job.
 *
 * @param key - the key
 * @param priority - the priority
 * @param cells - the cells it reads
 * @returns the job
 */
function job(key: string, priority: number, cells = new MemoryCells()): BakeJob {
  const input: BakeInput = {
    shape: GRID,
    imageX: 1,
    imageY: 1,
    level: 1,
    skipAnimated: true,
    layers: [{ kind: "tiles", read: (x, y) => cells.chunk(x, y), opacity: 1, tint: null }],
  };
  return { key, priority, input };
}

/**
 * Lets pending promises settle.
 *
 * @returns a promise that resolves after the current macrotask
 */
function settle(): Promise<void> {
  return new Promise((resolve) => setImmediate(resolve));
}

/** A fake worker that records messages and answers on request. */
class FakeWorker implements WorkerPort {
  /** The messages sent to it. */
  readonly sent: { readonly message: ToWorker; readonly transfer: Transferable[] }[] = [];
  /** Receives answers. */
  onmessage: ((event: MessageEvent<FromWorker>) => void) | null = null;
  /** Receives failures. */
  onerror: ((event: ErrorEvent) => void) | null = null;
  /** Whether it was ended. */
  terminated = false;

  /**
   * Records a message.
   *
   * @param message - the message
   * @param transfer - the transferred objects
   */
  postMessage(message: ToWorker, transfer: Transferable[]): void {
    this.sent.push({ message, transfer });
  }

  /**
   * Ends it.
   */
  terminate(): void {
    this.terminated = true;
  }

  /**
   * Returns the bake messages sent.
   *
   * @returns the messages
   */
  bakes(): Extract<ToWorker, { type: "bake" }>[] {
    return this.sent.map((entry) => entry.message).filter((message): message is Extract<ToWorker, { type: "bake" }> => message.type === "bake");
  }

  /**
   * Answers a bake with a bitmap.
   *
   * @param id - the bake's id
   * @returns the fake bitmap
   */
  answer(id: number): { closed: number } {
    const bitmap = { closed: 0, width: 512, height: 512, close() { this.closed++; } };
    this.onmessage?.({ data: { type: "baked", id, bitmap: bitmap as unknown as ImageBitmap, millis: 3 } } as MessageEvent<FromWorker>);
    return bitmap;
  }
}

/**
 * Copies an image into a fake bitmap that remembers its original.
 *
 * @param image - the image
 * @returns the copy
 */
function copy(image: unknown): Promise<ImageBitmap> {
  return Promise.resolve({ copyOf: image, close() {} } as unknown as ImageBitmap);
}

describe("the job queue", () => {
  test("takes the lowest priority first, the first asked of equal ones, and keeps a key once", () => {
    const queue = new JobQueue();
    queue.put(job("a", 5));
    queue.put(job("b", 1));
    queue.put(job("c", 1));
    queue.put(job("a", 0));
    assert.equal(queue.size, 3);
    assert.deepEqual([queue.take()?.key, queue.take()?.key, queue.take()?.key, queue.take()], ["a", "b", "c", undefined]);
  });

  test("drops by key", () => {
    const queue = new JobQueue();
    queue.put(job("b:1", 1));
    queue.put(job("o:1", 1));
    queue.drop((key) => key.startsWith("b:"));
    assert.equal(queue.has("b:1"), false);
    assert.equal(queue.has("o:1"), true);
  });
});

describe("baking on the main thread", () => {
  test("bakes within the allowance, at least one job, and hands out patchable surfaces", () => {
    const clock = fakeClock();
    const baked: [string, BakedImage][] = [];
    const surfaces = fakeSurfaces();
    const realCreate = surfaces.create.bind(surfaces);
    const timed = { ...surfaces, create: (w: number, h: number) => {
      clock.advance(2);
      return realCreate(w, h);
    } };
    const backend = mainThreadBackend(timed, atlas(), (key, image) => baked.push([key, image]), () => assert.fail("no failure expected"));
    for (const [key, priority] of [["a", 3], ["b", 1], ["c", 2]] as const) {
      backend.request(job(key, priority));
    }
    backend.pump(0, clock.now);
    assert.deepEqual(baked.map(([key]) => key), ["b"]);
    backend.pump(3, clock.now);
    assert.deepEqual(baked.map(([key]) => key), ["b", "c", "a"]);
    assert.equal(baked[0]?.[1].kind, "surface");
    backend.dispose();
    assert.equal(backend.size, 0);
  });

  test("never takes jobs baked ahead for later", () => {
    const backend = mainThreadBackend(fakeSurfaces(), atlas(), () => assert.fail("nothing baked"), () => undefined);
    backend.request(job("ahead", PREFETCH_PRIORITY + 1));
    assert.equal(backend.size, 0);
  });

  test("reports a job that throws, drops it, and goes on with the next", () => {
    const surfaces = fakeSurfaces();
    let calls = 0;
    const refusing = { create: (w: number, h: number) => {
      calls++;
      if (calls === 1) {
        throw new Error("The browser refused a 2D context");
      }
      return surfaces.create(w, h);
    } };
    const baked: string[] = [];
    const failed: string[] = [];
    const backend = mainThreadBackend(refusing, atlas(), (key) => baked.push(key), (key) => failed.push(key));
    backend.request(job("a", 0));
    backend.request(job("b", 1));
    backend.pump(10, fakeClock().now);
    assert.deepEqual(failed, ["a"]);
    assert.deepEqual(baked, ["b"]);
    assert.equal(backend.size, 0);
  });
});

describe("the job queue's bound", () => {
  test("drops the least urgent job when full", () => {
    const queue = new JobQueue(2);
    queue.put(job("a", 5));
    queue.put(job("b", 1));
    queue.put(job("c", 3));
    assert.deepEqual([queue.has("a"), queue.has("b"), queue.has("c")], [false, true, true]);
    assert.equal(queue.best(), 1);
  });
});

describe("baking in a worker", () => {
  test("copies the atlas's images once and transfers the copies, never the originals", async () => {
    const shared = atlas(true);
    const { tilesets, bitmaps } = await copyAtlas(shared, copy);
    assert.equal(bitmaps.length, 2);
    assert.equal((tilesets[0]?.image as unknown as { copyOf: unknown }).copyOf, SHEET);
    assert.equal((tilesets[1]?.tiles.get(0)?.image as unknown as { copyOf: unknown }).copyOf, TREE);
  });

  test("sends copies of the chunks a job reads, its neighbors where tiles reach, and reads them back", () => {
    const cells = new MemoryCells();
    cells.put(40, 40, 5);
    cells.put(40, 64, 101);
    const { layers, transfer } = workerLayers(job("a", 0, cells).input, atlas(true));
    const tiles = layers[0];
    assert.ok(tiles?.kind === "tiles");
    assert.deepEqual(tiles.chunks.map(([x, y]) => `${x},${y}`), ["1,1", "1,2"]);
    assert.notEqual(tiles.chunks[0]?.[2], cells.chunk(1, 1));
    assert.equal(transfer.length, 2);
    const [back] = bakeLayersOf(layers);
    assert.ok(back?.kind === "tiles");
    assert.equal(back.read(1, 2)?.[8], 101);
    assert.equal(back.read(0, 0), null);
  });

  test("waits for the atlas, keeps a few jobs in flight, and hands over the bitmaps", async () => {
    const port = new FakeWorker();
    const baked: string[] = [];
    const backend = workerBackend(port, atlas(), copy, {
      onBaked: (key) => baked.push(key),
      onFailed: () => assert.fail("no failure expected"),
      onFailure: () => assert.fail("no failure expected"),
    });
    for (const key of ["a", "b", "c", "d"]) {
      backend.request(job(key, key.charCodeAt(0)));
    }
    assert.equal(port.bakes().length, 0);
    await settle();
    assert.equal(port.sent[0]?.message.type, "atlas");
    assert.equal(port.sent[0]?.message.type === "atlas" ? port.sent[0].message.version : 0, 7);
    assert.deepEqual(port.bakes().map((message) => message.id), [1, 2, 3]);
    assert.equal(backend.size, 4);
    assert.equal(backend.pending("d"), true);
    port.answer(1);
    assert.deepEqual(baked, ["a"]);
    assert.equal(port.bakes().length, 4);
  });

  test("drops the results of cancelled jobs and closes their bitmaps", async () => {
    const port = new FakeWorker();
    const baked: string[] = [];
    const backend = workerBackend(port, atlas(), copy, { onBaked: (key) => baked.push(key), onFailed: () => undefined, onFailure: () => undefined });
    backend.request(job("a", 0));
    await settle();
    backend.cancel((key) => key === "a");
    assert.equal(backend.pending("a"), false);
    const bitmap = port.answer(1);
    assert.deepEqual(baked, []);
    assert.equal(bitmap.closed, 1);
  });

  test("reports a job the worker could not bake and keeps the worker", async () => {
    const port = new FakeWorker();
    const failed: string[] = [];
    let gaveUp = false;
    const backend = workerBackend(port, atlas(), copy, {
      onBaked: () => undefined,
      onFailed: (key) => failed.push(key),
      onFailure: () => {
        gaveUp = true;
      },
    });
    backend.request(job("a", 0));
    backend.request(job("b", 1));
    await settle();
    port.onmessage?.({ data: { type: "failed", id: 1, message: "too large" } } as MessageEvent<FromWorker>);
    port.answer(2);
    assert.deepEqual(failed, ["a"]);
    assert.equal(gaveUp, false);
    assert.equal(port.terminated, false);
  });

  test("hands its jobs to the caller and ends after three failures in a row, or a crash", async () => {
    const port = new FakeWorker();
    let handed: readonly BakeJob[] = [];
    const backend = workerBackend(port, atlas(), copy, {
      onBaked: () => undefined,
      onFailed: () => undefined,
      onFailure: (jobs) => {
        handed = jobs;
      },
    });
    for (const key of ["a", "b", "c", "d", "e"]) {
      backend.request(job(key, key.charCodeAt(0)));
    }
    await settle();
    for (const id of [1, 2, 3]) {
      port.onmessage?.({ data: { type: "failed", id, message: "boom" } } as MessageEvent<FromWorker>);
    }
    assert.deepEqual(handed.map((item) => item.key).sort(), ["d", "e"]);
    assert.equal(port.terminated, true);
    const crashed = new FakeWorker();
    let crashedJobs = -1;
    const other = workerBackend(crashed, atlas(), copy, { onBaked: () => undefined, onFailed: () => undefined, onFailure: (jobs) => {
      crashedJobs = jobs.length;
    } });
    other.request(job("a", 0));
    await settle();
    crashed.onerror?.({} as ErrorEvent);
    assert.equal(crashedJobs, 1);
  });

  test("does not post an atlas to a worker it gave up", async () => {
    const port = new FakeWorker();
    const backend = workerBackend(port, atlas(), copy, { onBaked: () => undefined, onFailed: () => undefined, onFailure: () => undefined });
    port.onerror?.({} as ErrorEvent);
    backend.setAtlas(atlas(true));
    await settle();
    assert.equal(port.sent.filter((entry) => entry.message.type === "atlas").length, 0);
  });
});
