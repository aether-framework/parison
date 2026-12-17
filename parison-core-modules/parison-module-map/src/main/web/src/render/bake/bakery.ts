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
 * The bakery: where image tiles are baked. In a worker with `OffscreenCanvas` where the browser has both, so filling
 * the cache for newly seen parts never costs the main thread a frame; otherwise on the main thread, in slices within
 * the frame's allowance.
 *
 * @remarks
 * Jobs carry a priority (lower first) and are taken in that order; a job asked for again only changes its priority,
 * and the queue holds at most 2,048, dropping the least urgent. The worker gets copies of the tileset images once per
 * atlas and copies of the cells each job reads, and answers with an `ImageBitmap` it transfers. At most a few jobs
 * are posted at a time, so a job asked for while the camera moves overtakes those it made unnecessary.
 *
 * A job that fails is reported and dropped; the caller asks for it again when it still needs it. Only a worker that
 * crashes, or fails three jobs in a row, is given up for the main thread.
 *
 * @packageDocumentation
 */

import { bakeChunk, chunkImageSize, scratchFrom } from "./bake.ts";
import type { BakeInput, BakeLayer, ChunkReader } from "./bake.ts";
import { reachArea } from "./bake.ts";
import { CHUNK_CELLS, IMAGE_SIZE } from "../geometry.ts";
import type { MipLevel } from "../geometry.ts";
import type { RenderObject } from "../layers/layers.ts";
import { MapGeometry } from "../orientation.ts";
import type { GridShape } from "../orientation.ts";
import type { DrawableImage, Surface, SurfaceFactory } from "../surface.ts";
import type { AtlasTile, AtlasTileset, ObjectAlignment, TileAtlas } from "../layers/tiles.ts";

/** Jobs at or above this priority are baked ahead for later; they never take a frame's last allowance. */
export const PREFETCH_PRIORITY = 1_000_000;

/** The most jobs a queue holds. */
export const MAX_QUEUE = 2048;

/** A job: an image tile of a band at a level. */
export interface BakeJob {
  /** The cache key of the result. */
  readonly key: string;
  /** Lower is sooner. */
  readonly priority: number;
  /** What to bake. */
  readonly input: BakeInput;
}

/** A baked image: a surface baked on the main thread, which can be patched, or a bitmap from the worker. */
export type BakedImage = { readonly kind: "surface"; readonly surface: Surface } | { readonly kind: "bitmap"; readonly bitmap: ImageBitmap };

/** Receives baked images. */
export type BakedListener = (key: string, image: BakedImage, millis: number) => void;

/** Receives jobs that failed, with what went wrong. */
export type FailedListener = (key: string, error: unknown) => void;

/** Where jobs are baked. */
export interface BakeBackend {
  /** `worker` or `main`. */
  readonly kind: "worker" | "main";
  /**
   * Asks for a job, or changes the priority of one already asked for and not started.
   *
   * @param job - the job
   */
  request(job: BakeJob): void;
  /**
   * Changes the priority of a job asked for and not started; a job running keeps going.
   *
   * @param key - the key
   * @param priority - the new priority
   * @returns `true` when the job is asked for or running, so it need not be built again
   */
  reprioritize(key: string, priority: number): boolean;
  /**
   * Drops jobs not yet started, and marks those running so their results are dropped.
   *
   * @param predicate - accepts the keys to drop
   */
  cancel(predicate: (key: string) => boolean): void;
  /**
   * Returns whether a job is asked for or running.
   *
   * @param key - the key
   * @returns `true` when pending
   */
  pending(key: string): boolean;
  /** The number of jobs asked for or running. */
  readonly size: number;
  /**
   * Bakes on the main thread within a time allowance; a worker backend does nothing here.
   *
   * @param allowance - the milliseconds it may take; one job of those wanted now is baked even beyond it
   * @param now - the clock
   * @returns the milliseconds spent
   */
  pump(allowance: number, now: () => number): number;
  /**
   * Uses a new atlas for jobs from now on.
   *
   * @param atlas - the atlas
   */
  setAtlas(atlas: TileAtlas): void;
  /**
   * Ends the backend: jobs are dropped and a worker is ended.
   */
  dispose(): void;
}

/**
 * A queue of jobs by priority, a job asked for twice kept once, at most {@link MAX_QUEUE} long.
 */
export class JobQueue {
  /** The jobs by key. */
  private readonly jobs = new Map<string, BakeJob>();
  /** The most jobs held. */
  private readonly limit: number;

  /**
   * Makes a queue.
   *
   * @param limit - the most jobs held; when full, the least urgent job goes
   */
  constructor(limit = MAX_QUEUE) {
    this.limit = limit;
  }

  /**
   * Returns the number of jobs.
   *
   * @returns the number of jobs
   */
  get size(): number {
    return this.jobs.size;
  }

  /**
   * Adds a job, or replaces the waiting one of the same key; when the queue is full, the least urgent job goes, which
   * may be this one.
   *
   * @param job - the job
   */
  put(job: BakeJob): void {
    this.jobs.set(job.key, job);
    if (this.jobs.size > this.limit) {
      let worst: BakeJob | undefined;
      for (const candidate of this.jobs.values()) {
        if (worst === undefined || candidate.priority > worst.priority) {
          worst = candidate;
        }
      }
      if (worst !== undefined) {
        this.jobs.delete(worst.key);
      }
    }
  }

  /**
   * Returns whether a key waits.
   *
   * @param key - the key
   * @returns `true` when it waits
   */
  has(key: string): boolean {
    return this.jobs.has(key);
  }

  /**
   * Returns the lowest priority waiting.
   *
   * @returns the priority, or `Infinity` when none waits
   */
  best(): number {
    let best = Infinity;
    for (const job of this.jobs.values()) {
      best = Math.min(best, job.priority);
    }
    return best;
  }

  /**
   * Takes the job of the lowest priority; of equal ones, the one asked for first.
   *
   * @returns the job, or `undefined` when none waits
   */
  take(): BakeJob | undefined {
    let best: BakeJob | undefined;
    for (const job of this.jobs.values()) {
      if (best === undefined || job.priority < best.priority) {
        best = job;
      }
    }
    if (best !== undefined) {
      this.jobs.delete(best.key);
    }
    return best;
  }

  /**
   * Changes the priority of a waiting job.
   *
   * @param key - the key
   * @param priority - the new priority
   * @returns `true` when the job waits
   */
  reprioritize(key: string, priority: number): boolean {
    const job = this.jobs.get(key);
    if (job === undefined) {
      return false;
    }
    if (job.priority !== priority) {
      this.jobs.set(key, { ...job, priority });
    }
    return true;
  }

  /**
   * Drops the jobs whose key a predicate accepts.
   *
   * @param predicate - accepts the keys to drop
   */
  drop(predicate: (key: string) => boolean): void {
    for (const key of [...this.jobs.keys()]) {
      if (predicate(key)) {
        this.jobs.delete(key);
      }
    }
  }
}

/**
 * Returns the backend that bakes on the main thread, in slices. Jobs baked ahead for later are left alone: the main
 * thread bakes only what a frame wants now.
 *
 * @param surfaces - makes the surfaces images are baked into
 * @param atlas - the first atlas
 * @param onBaked - receives each baked image
 * @param onFailed - receives each job that threw, which is dropped
 * @returns the backend
 */
export function mainThreadBackend(surfaces: SurfaceFactory, atlas: TileAtlas, onBaked: BakedListener, onFailed: FailedListener): BakeBackend {
  const queue = new JobQueue();
  const scratch = scratchFrom((width, height) => surfaces.create(width, height));
  let current = atlas;
  return {
    kind: "main",
    request(job: BakeJob): void {
      if (job.priority < PREFETCH_PRIORITY) {
        queue.put(job);
      }
    },
    reprioritize: (key, priority) => queue.reprioritize(key, priority),
    cancel: (predicate) => queue.drop(predicate),
    pending: (key) => queue.has(key),
    get size() {
      return queue.size;
    },
    pump(allowance: number, now: () => number): number {
      const start = now();
      let job = queue.take();
      while (job !== undefined) {
        const began = now();
        try {
          const size = chunkImageSize(job.input.level);
          const surface = surfaces.create(size.width, size.height);
          bakeChunk(surface, scratch, current, job.input);
          onBaked(job.key, { kind: "surface", surface }, now() - began);
        } catch (error) {
          onFailed(job.key, error);
        }
        job = now() - start < allowance ? queue.take() : undefined;
      }
      return now() - start;
    },
    setAtlas(next: TileAtlas): void {
      current = next;
    },
    dispose(): void {
      queue.drop(() => true);
    },
  };
}

/** A tileset as the worker gets it: its images as bitmaps it owns. */
export type WorkerTileset = AtlasTileset<ImageBitmap | null>;

/** A layer of a job as the worker gets it: tile layers carry copies of the chunks they read. */
export type WorkerLayer =
  | {
      readonly kind: "tiles";
      readonly chunks: readonly (readonly [number, number, Uint32Array])[];
      readonly opacity: number;
      readonly tint: string | null;
    }
  | {
      readonly kind: "objects";
      readonly objects: readonly RenderObject[];
      readonly opacity: number;
      readonly tint: string | null;
      readonly color: string | null;
    };

/** A message to the worker. */
export type ToWorker =
  | {
      readonly type: "atlas";
      readonly version: number;
      readonly tilesets: readonly WorkerTileset[];
      readonly tileWidth: number;
      readonly tileHeight: number;
      readonly defaultAlignment: ObjectAlignment;
    }
  | {
      readonly type: "bake";
      readonly id: number;
      readonly version: number;
      readonly shape: GridShape;
      readonly imageX: number;
      readonly imageY: number;
      readonly level: MipLevel;
      readonly skipAnimated: boolean;
      readonly layers: readonly WorkerLayer[];
    };

/** A message from the worker. */
export type FromWorker =
  | { readonly type: "baked"; readonly id: number; readonly bitmap: ImageBitmap; readonly millis: number }
  | { readonly type: "failed"; readonly id: number; readonly message: string };

/** The end of a worker the backend talks to; a `Worker` is one, and tests hand in fakes. */
export interface WorkerPort {
  /**
   * Sends a message.
   *
   * @param message - the message
   * @param transfer - the objects whose ownership moves with it
   */
  postMessage(message: ToWorker, transfer: Transferable[]): void;
  /** Receives the worker's messages. */
  onmessage: ((event: MessageEvent<FromWorker>) => void) | null;
  /** Receives the worker's failures. */
  onerror: ((event: ErrorEvent) => void) | null;
  /**
   * Ends the worker.
   */
  terminate(): void;
}

/** How many jobs are posted to the worker at a time. */
const IN_FLIGHT = 3;

/** How many jobs in a row may fail before the worker is given up. */
const FAILURES_IN_A_ROW = 3;

/**
 * Copies the images of an atlas into bitmaps the worker may own, so the images the renderer was given are never
 * transferred or closed.
 *
 * @param atlas - the atlas
 * @param copy - copies one image; `createImageBitmap` in the browser
 * @returns the tilesets with copied images, the bitmaps to transfer, their decoded bytes, and how many copies failed
 */
export async function copyAtlas(
  atlas: TileAtlas,
  copy: (image: DrawableImage) => Promise<ImageBitmap>,
): Promise<{ readonly tilesets: WorkerTileset[]; readonly bitmaps: ImageBitmap[]; readonly bytes: number; readonly failures: number }> {
  const copies = new Map<DrawableImage, Promise<ImageBitmap | null>>();
  let failures = 0;
  const copyOnce = (image: DrawableImage | null | undefined): Promise<ImageBitmap | null> => {
    if (image === null || image === undefined) {
      return Promise.resolve(null);
    }
    let copied = copies.get(image);
    if (copied === undefined) {
      copied = Promise.resolve(image).then(copy).catch(() => {
        failures++;
        return null;
      });
      copies.set(image, copied);
    }
    return copied;
  };
  const tilesets = await Promise.all(atlas.tilesets.map(async (tileset): Promise<WorkerTileset> => {
    const tiles = new Map<number, AtlasTile<ImageBitmap | null>>();
    for (const [id, tile] of tileset.tiles) {
      const image = tile.image === undefined ? undefined : await copyOnce(tile.image);
      tiles.set(id, { ...(tile.rect === undefined ? {} : { rect: tile.rect }), ...(tile.animation === undefined ? {} : { animation: tile.animation }), ...(image === undefined ? {} : { image }) });
    }
    return { ...tileset, image: await copyOnce(tileset.image), tiles };
  }));
  const bitmaps: ImageBitmap[] = [];
  let bytes = 0;
  for (const copied of copies.values()) {
    const bitmap = await copied;
    if (bitmap !== null) {
      bitmaps.push(bitmap);
      bytes += (bitmap.width || 0) * (bitmap.height || 0) * 4;
    }
  }
  return { tilesets, bitmaps, bytes, failures };
}

/**
 * Returns the chunks of cells a job reads: those under its image tile and those whose tiles reach into it.
 *
 * @param input - the job's input
 * @param atlas - the atlas, for the reach
 * @returns the chunk positions
 */
function neighborhood(input: BakeInput, atlas: TileAtlas): [number, number][] {
  const geometry = new MapGeometry(input.shape);
  const image = { x: input.imageX * IMAGE_SIZE, y: input.imageY * IMAGE_SIZE, width: IMAGE_SIZE, height: IMAGE_SIZE };
  const cells = geometry.cellRange(reachArea(image, atlas));
  const out: [number, number][] = [];
  for (let y = Math.floor(cells.y0 / CHUNK_CELLS); y <= Math.floor(cells.y1 / CHUNK_CELLS); y++) {
    for (let x = Math.floor(cells.x0 / CHUNK_CELLS); x <= Math.floor(cells.x1 / CHUNK_CELLS); x++) {
      out.push([x, y]);
    }
  }
  return out;
}

/**
 * Turns a job's layers into what the worker gets: copies of the chunks each tile layer reads.
 *
 * @param input - the job's input
 * @param atlas - the atlas
 * @returns the layers and the buffers to transfer
 */
export function workerLayers(input: BakeInput, atlas: TileAtlas): { readonly layers: WorkerLayer[]; readonly transfer: ArrayBuffer[] } {
  const transfer: ArrayBuffer[] = [];
  const around = neighborhood(input, atlas);
  const layers = input.layers.map((layer): WorkerLayer => {
    if (layer.kind === "objects") {
      return { kind: "objects", objects: layer.objects, opacity: layer.opacity, tint: layer.tint, color: layer.color };
    }
    const chunks: [number, number, Uint32Array][] = [];
    for (const [x, y] of around) {
      const cells = layer.read(x, y);
      if (cells !== null) {
        const copy = cells.slice();
        transfer.push(copy.buffer);
        chunks.push([x, y, copy]);
      }
    }
    return { kind: "tiles", chunks, opacity: layer.opacity, tint: layer.tint };
  });
  return { layers, transfer };
}

/**
 * Turns the layers the worker got back into bake layers.
 *
 * @param layers - the layers of a message
 * @returns the bake layers
 */
export function bakeLayersOf(layers: readonly WorkerLayer[]): BakeLayer[] {
  return layers.map((layer): BakeLayer => {
    if (layer.kind === "objects") {
      return layer;
    }
    const chunks = new Map<string, Uint32Array>();
    for (const [x, y, cells] of layer.chunks) {
      chunks.set(`${x},${y}`, cells);
    }
    const read: ChunkReader = (x, y) => chunks.get(`${x},${y}`) ?? null;
    return { kind: "tiles", read, opacity: layer.opacity, tint: layer.tint };
  });
}

/** What the worker backend tells its owner besides baked images. */
export interface WorkerEvents {
  /** Receives each baked image. */
  readonly onBaked: BakedListener;
  /** Receives each job the worker could not bake; the job is dropped. */
  readonly onFailed: FailedListener;
  /** Called once when the worker is given up, with the jobs it had; the caller bakes them elsewhere. */
  readonly onFailure: (jobs: readonly BakeJob[]) => void;
  /** Called when an atlas was copied, with the bytes of the worker's copies and how many images could not be copied. */
  readonly onAtlas?: (bytes: number, failures: number) => void;
}

/**
 * Returns the backend that bakes in a worker.
 *
 * @param port - the worker
 * @param atlas - the first atlas
 * @param copy - copies an image into a bitmap the worker may own
 * @param events - receives baked images, failures and copies
 * @returns the backend
 */
export function workerBackend(port: WorkerPort, atlas: TileAtlas, copy: (image: DrawableImage) => Promise<ImageBitmap>, events: WorkerEvents): BakeBackend {
  const queue = new JobQueue();
  const flying = new Map<number, BakeJob>();
  const flyingKeys = new Map<string, number>();
  const dropped = new Set<number>();
  let nextId = 1;
  let current = atlas;
  let ready = -1;
  let failed = false;
  let disposed = false;
  let failuresInARow = 0;

  const send = (): void => {
    if (failed || disposed || ready !== current.version) {
      return;
    }
    while (flying.size < IN_FLIGHT) {
      const job = queue.take();
      if (job === undefined) {
        return;
      }
      const id = nextId++;
      const { layers, transfer } = workerLayers(job.input, current);
      flying.set(id, job);
      flyingKeys.set(job.key, id);
      port.postMessage({
        type: "bake",
        id,
        version: current.version,
        shape: job.input.shape,
        imageX: job.input.imageX,
        imageY: job.input.imageY,
        level: job.input.level,
        skipAnimated: job.input.skipAnimated,
        layers,
      }, transfer);
    }
  };

  const loadAtlas = (next: TileAtlas): void => {
    void copyAtlas(next, copy).then(({ tilesets, bitmaps, bytes, failures }) => {
      if (disposed || failed || next !== current) {
        for (const bitmap of bitmaps) {
          bitmap.close();
        }
        return;
      }
      events.onAtlas?.(bytes, failures);
      port.postMessage({
        type: "atlas",
        version: next.version,
        tilesets,
        tileWidth: next.cellWidth,
        tileHeight: next.cellHeight,
        defaultAlignment: next.defaultAlignment,
      }, bitmaps);
      ready = next.version;
      send();
    });
  };

  const fail = (): void => {
    if (failed) {
      return;
    }
    failed = true;
    const jobs = [...flying.entries()].filter(([id]) => !dropped.has(id)).map(([, job]) => job);
    for (let job = queue.take(); job !== undefined; job = queue.take()) {
      jobs.push(job);
    }
    flying.clear();
    flyingKeys.clear();
    port.terminate();
    events.onFailure(jobs);
  };

  port.onmessage = (event: MessageEvent<FromWorker>): void => {
    const message = event.data;
    const job = flying.get(message.id);
    flying.delete(message.id);
    if (job !== undefined && flyingKeys.get(job.key) === message.id) {
      flyingKeys.delete(job.key);
    }
    const stale = dropped.delete(message.id);
    if (message.type === "failed") {
      failuresInARow++;
      if (job !== undefined && !stale) {
        events.onFailed(job.key, new Error(message.message));
      }
      if (failuresInARow >= FAILURES_IN_A_ROW) {
        fail();
        return;
      }
      send();
      return;
    }
    failuresInARow = 0;
    if (job === undefined || stale || disposed) {
      message.bitmap.close();
    } else {
      events.onBaked(job.key, { kind: "bitmap", bitmap: message.bitmap }, message.millis);
    }
    send();
  };
  port.onerror = (): void => fail();
  loadAtlas(atlas);

  return {
    kind: "worker",
    request(job: BakeJob): void {
      if (flyingKeys.has(job.key)) {
        return;
      }
      queue.put(job);
      send();
    },
    cancel(predicate: (key: string) => boolean): void {
      queue.drop(predicate);
      for (const [key, id] of [...flyingKeys]) {
        if (predicate(key)) {
          dropped.add(id);
          flyingKeys.delete(key);
        }
      }
    },
    reprioritize: (key, priority) => flyingKeys.has(key) || queue.reprioritize(key, priority),
    pending: (key) => queue.has(key) || flyingKeys.has(key),
    get size() {
      return queue.size + flyingKeys.size;
    },
    pump: () => 0,
    setAtlas(next: TileAtlas): void {
      current = next;
      for (const id of flying.keys()) {
        dropped.add(id);
      }
      flyingKeys.clear();
      loadAtlas(next);
    },
    dispose(): void {
      disposed = true;
      queue.drop(() => true);
      port.terminate();
    },
  };
}
