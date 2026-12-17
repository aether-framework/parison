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
 * Reads what an embedded stage shows of a map, read only: the chunks and object buckets of the area in view, in as few
 * requests as the read limits allow, into the layer content the renderer draws from.
 *
 * @remarks
 * An embedded stage is not a view of the map, so it has no live model of it; it reads the parts it needs once and
 * reads them again when the map's version rises. Meanwhile the parts read before stay shown: the new ones are kept aside
 * until everything that was shown is read again, and then they take its place in one step, together with the head they
 * belong to. A part the map does not have is empty; parts whose read failed are asked for again after a pause, and with
 * the next area. Which layers are in view may change at any time: an answer for a layer that no longer is fills that
 * layer only, so it never takes the place of what is asked for now.
 *
 * @packageDocumentation
 */

import { decodeGridChunk, PART_LIMITS } from "@parison/module-sdk";
import type { ModulePartsRead } from "@parison/module-sdk";

import { mapObjectsOf } from "../model/objects.ts";
import { chunkKey } from "../render/geometry.ts";
import type { GridLike, LayerContentStore } from "../view/content.ts";

/** The cells of one tile or data layer, as far as they are read. */
class ReadGrid implements GridLike {
  /** The chunks read, by `x,y`; `null` for one the map does not have. */
  chunks: ReadonlyMap<string, Uint32Array | null> = new Map();
  /** Who hears of chunks read. */
  private readonly listeners = new Set<(chunks: readonly string[]) => void>();

  /**
   * Returns a chunk's cells.
   *
   * @param chunkX - the chunk's column
   * @param chunkY - the chunk's row
   * @returns the cells, or `null` while unread or empty
   */
  chunk(chunkX: number, chunkY: number): Uint32Array | null {
    return this.chunks.get(chunkKey(chunkX, chunkY)) ?? null;
  }

  /**
   * Listens for chunks read.
   *
   * @param listener - called with their keys
   * @returns a function that stops listening
   */
  subscribeChunks(listener: (chunks: readonly string[]) => void): () => void {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  }

  /**
   * Tells the listeners of chunks read.
   *
   * @param keys - their keys
   */
  tell(keys: readonly string[]): void {
    for (const listener of [...this.listeners]) {
      listener(keys);
    }
  }
}

/** An area in chunk or bucket units: the first and last column and row, both included. */
export interface PartArea {
  /** The first column. */
  readonly x0: number;
  /** The first row. */
  readonly y0: number;
  /** The last column. */
  readonly x1: number;
  /** The last row. */
  readonly y1: number;
}

/** The part kinds an embedded stage reads. */
export type StagePart = "tiles" | "data" | "objects";

/** What is to be read of one layer. */
export interface PartWant {
  /** The layer's part kind. */
  readonly part: StagePart;
  /** The layer. */
  readonly layerId: string;
  /** The area in chunk or bucket units. */
  readonly area: PartArea;
}

/**
 * What is known of the parts in view.
 *
 * @remarks
 * A part the map does not have counts as read: there is nothing to come and nothing wrong.
 *
 * - `reading`: some are still on their way.
 * - `failed`: the read of some failed and has not been made up for; they are asked for again.
 * - `unreadable`: all are there, but what the map stores of some can't be understood, so they show nothing.
 * - `read`: all are there.
 */
export type PartsProgress = "reading" | "failed" | "unreadable" | "read";

/**
 * Which revision of the map is shown, which one is being read and how far the view is, a new object whenever any of them
 * changes.
 *
 * @typeParam R - what the caller calls a revision, such as the map's head
 */
export interface LoaderState<R> {
  /** The revision the shown parts belong to. */
  readonly shown: R;
  /** The revision whose parts are read; the shown one while nothing newer is read. */
  readonly incoming: R;
  /** How far the shown revision's parts in the areas asked for last are. */
  readonly progress: PartsProgress;
}

/**
 * Calls back after a pause.
 *
 * @param callback - the call
 * @param ms - the pause in milliseconds
 * @returns a function that withdraws the call
 */
export type Later = (callback: () => void, ms: number) => () => void;

/** The pause before parts whose read failed are asked for again, in milliseconds; it doubles with every failure. */
export const RETRY_FIRST_MS = 3000;

/** The longest pause between two attempts, in milliseconds. */
export const RETRY_MOST_MS = 30_000;

/** The objects of one bucket by id, as stored. */
type Bucket = ReadonlyMap<string, object>;

/** The parts read of one revision of the map. */
interface Reading<R> {
  /** The revision. */
  readonly revision: R;
  /** The chunks read per tile and data layer, by `x,y`; `null` for one the map does not have. */
  readonly cells: Map<string, Map<string, Uint32Array | null>>;
  /** The buckets read per object layer, by `x,y`. */
  readonly buckets: Map<string, Map<string, Bucket>>;
  /** The keys read or being read. */
  readonly asked: Set<string>;
  /** The keys that must be read before this reading is shown. */
  readonly awaited: Set<string>;
  /** The keys whose read failed, with their layers, to be asked for again. */
  readonly failed: Map<string, PartWant>;
  /** The keys whose last answered read failed, also while they are asked for again. */
  readonly troubled: Set<string>;
  /** The keys of parts that were read but can't be understood. */
  readonly unreadable: Set<string>;
  /** Whether an area was asked for, so that {@link Reading.awaited} says something. */
  asking: boolean;
}

/**
 * Reads the parts an embedded stage shows into its layer content.
 *
 * @typeParam R - what the caller calls a revision of the map, compared by identity
 */
export class StagePartsLoader<R> {
  /** Reads parts. */
  private readonly read: ModulePartsRead;
  /** The map. */
  private readonly mapId: string;
  /** Where read parts go. */
  private readonly content: LayerContentStore;
  /** Calls back after a pause. */
  private readonly later: Later;
  /** What the content draws from, per tile and data layer: the same object for as long as the loader lives. */
  private readonly grids = new Map<string, ReadGrid>();
  /** The object layers that were served. */
  private readonly objectLayers = new Set<string>();
  /** The parts shown. */
  private front: Reading<R>;
  /** The parts being read to take the place of those shown, or `null`. */
  private back: Reading<R> | null = null;
  /** The newest revision told while another one was being read, or `null`. */
  private queued: R | null = null;
  /** What {@link StagePartsLoader.state} returns. */
  private snapshot: LoaderState<R>;
  /** The areas asked for last, or `null` before the first. */
  private wants: readonly PartWant[] | null = null;
  /** The layers of {@link StagePartsLoader.wants}, as `<part>/<layer>`. */
  private wantedLayers: ReadonlySet<string> = new Set();
  /** Who hears of another state. */
  private readonly listeners = new Set<() => void>();
  /** Withdraws the next attempt at failed parts, or `null` while none is planned. */
  private withdraw: (() => void) | null = null;
  /** The pause before the next attempt. */
  private pause = RETRY_FIRST_MS;
  /** Whether the loader was ended. */
  private ended = false;

  /**
   * Makes a loader.
   *
   * @param read - reads parts of the module's maps
   * @param mapId - the map
   * @param content - where read parts go
   * @param revision - the revision to show first; its parts are shown as they come
   * @param later - calls back after a pause; the browser's timer by default
   */
  constructor(read: ModulePartsRead, mapId: string, content: LayerContentStore, revision: R, later: Later = timer) {
    this.read = read;
    this.mapId = mapId;
    this.content = content;
    this.later = later;
    this.front = emptyReading(revision);
    this.snapshot = { shown: revision, incoming: revision, progress: "reading" };
  }

  /**
   * Returns which revision is shown, which one is read and how far the view is.
   *
   * @returns the state, the same object until something in it changes
   */
  readonly state = (): LoaderState<R> => this.snapshot;

  /**
   * Listens for another revision shown or read, and for another progress.
   *
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  readonly subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  };

  /**
   * Starts to read a newer revision of the map, after it changed. What is shown stays until the caller asked for the
   * areas in view with {@link StagePartsLoader.want} and all of it that was shown is read. A revision told while
   * another one is read waits for that one, so a map saved without a pause still shows its changes; only the newest
   * waits.
   *
   * @param revision - the revision
   */
  refresh(revision: R): void {
    if (this.ended || revision === (this.queued ?? this.snapshot.incoming)) {
      return;
    }
    // A reading that waits for another attempt is not worth waiting for.
    if (this.back !== null && this.back.failed.size === 0) {
      this.queued = revision;
      return;
    }
    this.start(revision);
  }

  /** Ends the loader: answers still coming are dropped and nothing is asked for again. */
  end(): void {
    this.ended = true;
    this.withdraw?.();
    this.withdraw = null;
  }

  /**
   * Takes an {@link StagePartsLoader.end} back, for a component React unmounts and mounts again at once, as its strict
   * mode does.
   */
  resume(): void {
    this.ended = false;
    if (this.withdraw === null && (this.front.failed.size > 0 || (this.back?.failed.size ?? 0) > 0)) {
      this.retryLater();
    }
  }

  /**
   * Reads the parts in the areas in view that are not read yet. Layers without an area are no longer waited for, and
   * their failed reads are not tried again; what was read of them stays, so showing them again needs no read.
   *
   * @param revision - the revision whose layers these are; anything but the one being read is ignored, as the caller
   *   hears of that one and asks again
   * @param wants - the areas of every layer in view, all of them on every call
   */
  want(revision: R, wants: readonly PartWant[]): void {
    const reading = this.back ?? this.front;
    if (this.ended || revision !== reading.revision) {
      return;
    }
    const first = !reading.asking;
    reading.asking = true;
    this.wants = wants;
    this.wantedLayers = new Set(wants.map(({ part, layerId }) => `${part}/${layerId}`));
    this.forgetUnwanted();
    for (const { part, layerId, area } of wants) {
      const keys: string[] = [];
      for (let y = area.y0; y <= area.y1; y++) {
        for (let x = area.x0; x <= area.x1; x++) {
          const key = `${part}/${layerId}/${x},${y}`;
          const asked = reading.asked.has(key);
          if (!asked) {
            reading.asked.add(key);
            reading.failed.delete(key);
            keys.push(key);
          }
          // Also one asked for before: its layer may have been hidden meanwhile and not been waited for.
          if (reading === this.back && !isRead(reading, part, layerId, key) && ((first && !asked) || isRead(this.front, part, layerId, key))) {
            reading.awaited.add(key);
          }
        }
      }
      if (reading === this.front && !(part === "objects" ? this.objectLayers.has(layerId) : this.grids.has(layerId))) {
        this.serve(part, layerId, [], true);
      }
      this.ask(reading, { part, layerId, area }, keys);
    }
    this.swapWhenRead();
    this.publish();
  }

  /**
   * Stops waiting for layers that are no longer in view and trying their failed reads again.
   */
  private forgetUnwanted(): void {
    for (const reading of this.back === null ? [this.front] : [this.front, this.back]) {
      for (const key of [...reading.awaited, ...reading.failed.keys()]) {
        if (!this.wantedLayers.has(layerOf(key))) {
          reading.awaited.delete(key);
          reading.failed.delete(key);
        }
      }
    }
    if (this.withdraw !== null && this.front.failed.size === 0 && (this.back?.failed.size ?? 0) === 0) {
      this.withdraw();
      this.withdraw = null;
    }
  }

  /**
   * Starts the reading of a revision beside what is shown.
   *
   * @param revision - the revision
   */
  private start(revision: R): void {
    this.queued = null;
    this.back = emptyReading(revision);
    this.publish();
  }

  /**
   * Asks for parts in as few requests as the limits allow.
   *
   * @param reading - the reading they belong to
   * @param want - their layer
   * @param keys - the keys
   */
  private ask(reading: Reading<R>, want: PartWant, keys: readonly string[]): void {
    for (let start = 0; start < keys.length; start += PART_LIMITS.maxKeysPerRead) {
      void this.fetch(reading, want, keys.slice(start, start + PART_LIMITS.maxKeysPerRead));
    }
  }

  /**
   * Reads one batch of keys and puts what it read in place.
   *
   * @param reading - the reading they belong to
   * @param want - their layer
   * @param keys - the keys
   */
  private async fetch(reading: Reading<R>, want: PartWant, keys: readonly string[]): Promise<void> {
    let answer: Awaited<ReturnType<ModulePartsRead>>;
    try {
      answer = await this.read(this.mapId, { keys, head: false });
    } catch {
      answer = null;
    }
    if (this.ended || (reading !== this.front && reading !== this.back)) {
      return;
    }
    // An answer without one of the keys brings the next request no further either.
    if (answer === null || answer.omitted.length >= keys.length) {
      this.fail(reading, want, keys);
      return;
    }
    this.pause = RETRY_FIRST_MS;
    const omitted = new Set(answer.omitted);
    const byKey = new Map(answer.parts.map((part) => [part.key, part.content]));
    const wanted = this.wantedLayers.has(`${want.part}/${want.layerId}`);
    const places: string[] = [];
    for (const key of keys) {
      if (omitted.has(key)) {
        continue;
      }
      const place = placeOf(key);
      const stored = byKey.get(key);
      places.push(place);
      let readable: boolean;
      if (want.part === "objects") {
        const bucket = bucketOf(stored);
        readable = bucket !== null;
        entryOf(reading.buckets, want.layerId).set(place, bucket ?? new Map());
      } else {
        const cells = cellsOf(stored);
        readable = cells !== null;
        entryOf(reading.cells, want.layerId).set(place, cells);
      }
      if (stored !== undefined && !readable) {
        reading.unreadable.add(key);
      }
      reading.troubled.delete(key);
      reading.awaited.delete(key);
      // An answer that came late shows from now on, so the newer revision must have this part too before it is shown.
      if (reading === this.front && this.back !== null && wanted && (this.back.failed.has(key) || (this.back.asked.has(key) && !isRead(this.back, want.part, want.layerId, key)))) {
        this.back.awaited.add(key);
      }
    }
    if (wanted) {
      this.ask(reading, want, [...omitted]);
    } else {
      omitted.forEach((key) => reading.asked.delete(key));
    }
    if (reading === this.front) {
      this.serve(want.part, want.layerId, places);
    } else {
      this.swapWhenRead();
    }
    this.publish();
  }

  /**
   * Keeps parts whose read failed for another attempt after a pause; the next area may ask for them sooner. Those of a
   * layer that is no longer in view are asked for when it is again.
   *
   * @param reading - the reading they belong to
   * @param want - their layer
   * @param keys - the keys
   */
  private fail(reading: Reading<R>, want: PartWant, keys: readonly string[]): void {
    const wanted = this.wantedLayers.has(`${want.part}/${want.layerId}`);
    for (const key of keys) {
      reading.asked.delete(key);
      reading.troubled.add(key);
      if (wanted) {
        reading.failed.set(key, want);
      }
    }
    if (!wanted) {
      return;
    }
    if (reading === this.back && this.queued !== null) {
      this.start(this.queued);
    }
    if (this.withdraw === null) {
      this.retryLater();
    }
    this.publish();
  }

  /**
   * Asks for every failed part again after a pause.
   */
  private retryLater(): void {
    this.withdraw = this.later(() => {
      this.withdraw = null;
      this.pause = Math.min(this.pause * 2, RETRY_MOST_MS);
      this.retry(this.front);
      if (this.back !== null) {
        this.retry(this.back);
      }
    }, this.pause);
  }

  /**
   * Asks again for the failed parts of a reading.
   *
   * @param reading - the reading
   */
  private retry(reading: Reading<R>): void {
    const byLayer = new Map<string, { readonly want: PartWant; readonly keys: string[] }>();
    for (const [key, want] of reading.failed) {
      const layer = `${want.part}/${want.layerId}`;
      const entry = byLayer.get(layer) ?? { want, keys: [] };
      entry.keys.push(key);
      byLayer.set(layer, entry);
      reading.asked.add(key);
    }
    reading.failed.clear();
    for (const { want, keys } of byLayer.values()) {
      this.ask(reading, want, keys);
    }
  }

  /**
   * Shows the newer parts once everything that was shown is read again.
   */
  private swapWhenRead(): void {
    const back = this.back;
    if (back === null || !back.asking || back.awaited.size > 0) {
      return;
    }
    const before = this.front;
    this.front = back;
    this.back = null;
    for (const layerId of new Set([...this.grids.keys(), ...back.cells.keys()])) {
      this.serve("tiles", layerId, [...new Set([...(before.cells.get(layerId)?.keys() ?? []), ...(back.cells.get(layerId)?.keys() ?? [])])]);
    }
    for (const layerId of new Set([...this.objectLayers, ...back.buckets.keys()])) {
      this.serve("objects", layerId, []);
    }
    if (this.queued !== null) {
      this.start(this.queued);
    } else {
      this.publish();
    }
  }

  /**
   * Hands the content what is shown of a layer.
   *
   * @param part - the layer's part kind
   * @param layerId - the layer
   * @param places - the chunks that were read or went, as `x,y`; not needed for objects
   * @param loading - whether nothing of the layer is read yet
   */
  private serve(part: StagePart, layerId: string, places: readonly string[], loading = false): void {
    if (part === "objects") {
      this.objectLayers.add(layerId);
      const stored = new Map([...(this.front.buckets.get(layerId)?.values() ?? [])].flatMap((bucket) => [...bucket]));
      this.content.serveObjects(layerId, mapObjectsOf(stored), loading, stored);
      return;
    }
    let grid = this.grids.get(layerId);
    if (grid === undefined) {
      grid = new ReadGrid();
      this.grids.set(layerId, grid);
    }
    grid.chunks = this.front.cells.get(layerId) ?? new Map();
    this.content.serveGrid(layerId, grid, loading);
    grid.tell(places);
  }

  /**
   * Tells how far the shown parts in the areas asked for last are.
   *
   * @returns the progress
   */
  private progress(): PartsProgress {
    if (this.wants === null) {
      return "reading";
    }
    let waiting = false;
    let damaged = false;
    for (const { part, layerId, area } of this.wants) {
      for (let y = area.y0; y <= area.y1; y++) {
        for (let x = area.x0; x <= area.x1; x++) {
          const key = `${part}/${layerId}/${x},${y}`;
          if (isRead(this.front, part, layerId, key)) {
            damaged ||= this.front.unreadable.has(key);
          } else if (this.front.troubled.has(key) || this.back?.troubled.has(key) === true) {
            return "failed";
          } else {
            waiting = true;
          }
        }
      }
    }
    return waiting ? "reading" : damaged ? "unreadable" : "read";
  }

  /**
   * Tells the listeners of the state if anything in it changed.
   */
  private publish(): void {
    const state: LoaderState<R> = { shown: this.front.revision, incoming: (this.back ?? this.front).revision, progress: this.progress() };
    if (state.shown === this.snapshot.shown && state.incoming === this.snapshot.incoming && state.progress === this.snapshot.progress) {
      return;
    }
    this.snapshot = state;
    for (const listener of [...this.listeners]) {
      listener();
    }
  }
}

/**
 * Calls back with the browser's timer.
 *
 * @param callback - the call
 * @param ms - the pause in milliseconds
 * @returns a function that withdraws the call
 */
function timer(callback: () => void, ms: number): () => void {
  const handle = setTimeout(callback, ms);
  return () => clearTimeout(handle);
}

/**
 * Makes a reading of which nothing is read yet.
 *
 * @param revision - the revision
 * @returns the reading
 */
function emptyReading<R>(revision: R): Reading<R> {
  return { revision, cells: new Map(), buckets: new Map(), asked: new Set(), awaited: new Set(), failed: new Map(), troubled: new Set(), unreadable: new Set(), asking: false };
}

/**
 * Tells whether a part is read, also when the map does not have it or it can't be understood.
 *
 * @param reading - the reading
 * @param part - the part kind
 * @param layerId - the layer
 * @param key - the part's key
 * @returns `true` when it is
 */
function isRead(reading: Reading<unknown>, part: StagePart, layerId: string, key: string): boolean {
  return (part === "objects" ? reading.buckets : reading.cells).get(layerId)?.has(placeOf(key)) === true;
}

/**
 * Returns the layer in a part's key.
 *
 * @param key - the key, as `tiles/<layer>/<x>,<y>`
 * @returns the part kind and the layer, as `tiles/<layer>`
 */
function layerOf(key: string): string {
  return key.slice(0, key.lastIndexOf("/"));
}

/**
 * Returns a layer's entry, made when there is none.
 *
 * @param layers - the entries by layer
 * @param layerId - the layer
 * @returns the entry
 */
function entryOf<T>(layers: Map<string, Map<string, T>>, layerId: string): Map<string, T> {
  let entry = layers.get(layerId);
  if (entry === undefined) {
    entry = new Map();
    layers.set(layerId, entry);
  }
  return entry;
}

/**
 * Returns the place in a part's key.
 *
 * @param key - the key, as `tiles/<layer>/<x>,<y>`
 * @returns the place, as `x,y`
 */
function placeOf(key: string): string {
  return key.slice(key.lastIndexOf("/") + 1);
}

/**
 * Reads a stored chunk.
 *
 * @param content - the stored chunk, or `undefined` for one the map does not have
 * @returns the cells, or `null` for a missing or unreadable one
 */
function cellsOf(content: unknown): Uint32Array | null {
  if (typeof content !== "object" || content === null || typeof (content as { readonly cells?: unknown }).cells !== "string") {
    return null;
  }
  try {
    return decodeGridChunk((content as { readonly cells: string }).cells);
  } catch {
    return null;
  }
}

/**
 * Reads a stored bucket of objects.
 *
 * @param content - the stored bucket, or `undefined` for one the map does not have
 * @returns the objects by id, or `null` for a missing or unreadable one
 */
function bucketOf(content: unknown): Bucket | null {
  if (typeof content !== "object" || content === null || Array.isArray(content)) {
    return null;
  }
  return new Map(Object.entries(content).filter((entry): entry is [string, object] => typeof entry[1] === "object" && entry[1] !== null));
}
