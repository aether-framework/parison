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
 * The decoded images of a page, per host: loaded in batches, kept per revision, and closed when the room is needed.
 *
 * @remarks
 * A revision's bytes never change, so a decoded revision is good for as long as the page lives; a new revision is a
 * new key. Every image in use stays; images no component uses are kept for a component that asks again, newest use
 * last, until their decoded size passes the budget, and the oldest are closed first.
 *
 * Requests made in the same task are collected and sent together, at most {@link BATCH_LIMIT} per read, so a map that
 * mounts a thousand tiles asks a handful of times. A batch names each file once, as the server answers each file once:
 * two revisions of one file go into separate batches. What a batch leaves out because its preview is not made yet or
 * its original is too large for a batch is read on its own, once. A batch that fails is tried once more after
 * {@link RETRY_MS} for the images still in use.
 *
 * Releasing an image never closes anything at once: the budget is enforced in a microtask, after the components of
 * the same commit acquired what they still need, so a component that swaps its set of images, or a mount that React
 * repeats in strict mode, never loses an image it keeps.
 *
 * @packageDocumentation
 */

import type { AssetBatchItem, AssetBitmapFailure, AssetPreviewSize, HostAssets } from "../contracts/assets.ts";

/** The most files one batch read asks for; the server's own limit. */
export const BATCH_LIMIT = 500;

/** How long a failed batch waits before its images still in use are asked for once more, in milliseconds. */
export const RETRY_MS = 1500;

/** The decoded bytes kept for images no component uses, by default: 256 MiB of RGBA pixels. */
export const DEFAULT_BITMAP_BUDGET = 256 * 1024 * 1024;

/**
 * Where one image stands in the cache.
 */
export type CachedBitmap =
  | {
      /** On its way. */
      readonly status: "loading";
    }
  | {
      /** Decoded. */
      readonly status: "ready";
      /** The bitmap. */
      readonly bitmap: ImageBitmap;
    }
  | {
      /** The host answered without it: missing or hidden. */
      readonly status: "absent";
    }
  | {
      /** The host has no bitmap for it. */
      readonly status: "failed";
      /** Why. */
      readonly reason: AssetBitmapFailure;
    };

/** The state every new entry starts in. */
const LOADING: CachedBitmap = Object.freeze({ status: "loading" });

/** The state of a file a batch did not mention. */
const ABSENT: CachedBitmap = Object.freeze({ status: "absent" });

/**
 * One image the cache holds or loads.
 */
interface Entry {
  /** The cache key. */
  readonly key: string;
  /** The project. */
  readonly projectId: string;
  /** The file and revision. */
  readonly item: AssetBatchItem;
  /** The preview size, or `null` for the original. */
  readonly preview: AssetPreviewSize | null;
  /** Where it stands. */
  state: CachedBitmap;
  /** The decoded size in bytes, counted once it is ready. */
  bytes: number;
  /** The components using it. */
  readonly listeners: Set<() => void>;
  /** Whether a failed batch already asked for it once more. */
  retried: boolean;
}

/**
 * Returns the cache key of an image.
 *
 * @param projectId - the project
 * @param item - the file and revision
 * @param preview - the preview size, or `null`
 * @returns the key
 */
export function bitmapKey(projectId: string, item: AssetBatchItem, preview: AssetPreviewSize | null): string {
  return `${projectId}\n${item.id}\n${String(item.revision)}\n${preview === null ? "original" : String(preview)}`;
}

/**
 * The decoded images of one host.
 */
export class BitmapCache {
  /** The host the bytes come from. */
  private readonly host: HostAssets;
  /** The entries, oldest use first. */
  private readonly entries = new Map<string, Entry>();
  /** The entries waiting for the next batch. */
  private readonly queue: Entry[] = [];
  /** Whether a batch is scheduled. */
  private scheduled = false;
  /** Whether a trim is scheduled. */
  private trimming = false;
  /** The decoded bytes of ready entries. */
  private held = 0;
  /** The decoded bytes kept for unused images. */
  private budget: number;

  /**
   * Creates an empty cache.
   *
   * @param host - the host the bytes come from
   * @param budget - the decoded bytes kept for unused images
   */
  constructor(host: HostAssets, budget: number = DEFAULT_BITMAP_BUDGET) {
    this.host = host;
    this.budget = budget;
  }

  /**
   * Returns the decoded bytes the cache holds, in use or not.
   *
   * @returns the bytes
   */
  get heldBytes(): number {
    return this.held;
  }

  /**
   * Changes the budget for unused images and closes what is now beyond it.
   *
   * @param bytes - the decoded bytes to keep, `0` to keep nothing unused
   */
  setBudget(bytes: number): void {
    this.budget = Math.max(0, bytes);
    this.trim();
  }

  /**
   * Returns the state of an image, without loading it.
   *
   * @param key - the key
   * @returns the state; `loading` for an image the cache does not have
   */
  peek(key: string): CachedBitmap {
    return this.entries.get(key)?.state ?? LOADING;
  }

  /**
   * Uses an image until the returned function is called, loading it if the cache does not have it.
   *
   * @param projectId - the project
   * @param item - the file and revision
   * @param preview - the preview size, or `null` for the original
   * @param listener - called when its state changes
   * @returns the key and a function that stops using it; calling it twice does nothing
   */
  acquire(projectId: string, item: AssetBatchItem, preview: AssetPreviewSize | null, listener: () => void): { readonly key: string; readonly release: () => void } {
    const key = bitmapKey(projectId, item, preview);
    let entry = this.entries.get(key);
    if (entry === undefined) {
      entry = { key, projectId, item, preview, state: LOADING, bytes: 0, listeners: new Set(), retried: false };
      this.entries.set(key, entry);
      this.enqueue(entry);
    } else {
      // A use moves the entry to the end, so the oldest use is closed first.
      this.entries.delete(key);
      this.entries.set(key, entry);
    }
    const held = entry;
    const own = (): void => listener();
    held.listeners.add(own);
    let active = true;
    return {
      key,
      release: () => {
        if (!active) {
          return;
        }
        active = false;
        held.listeners.delete(own);
        if (held.listeners.size === 0 && held.state.status !== "ready" && held.state.status !== "loading") {
          // A failure or an absence is asked again by the next component, which may see the file come back.
          this.entries.delete(held.key);
        } else if (this.entries.get(held.key) === held) {
          // The last use counts: an image released just now is the newest of the unused ones.
          this.entries.delete(held.key);
          this.entries.set(held.key, held);
        }
        this.scheduleTrim();
      },
    };
  }

  /**
   * Loads a failed image again, telling everyone who uses it.
   *
   * @param key - the key; one that did not fail is left alone
   */
  retry(key: string): void {
    const entry = this.entries.get(key);
    if (entry?.state.status === "failed") {
      entry.retried = false;
      this.enqueue(entry);
      this.settle(entry, LOADING);
    }
  }

  /**
   * Closes every bitmap and forgets everything, as when the person signs out.
   */
  clear(): void {
    for (const entry of this.entries.values()) {
      if (entry.state.status === "ready") {
        entry.state.bitmap.close();
      }
    }
    this.entries.clear();
    this.queue.length = 0;
    this.held = 0;
  }

  /**
   * Enforces the budget in a microtask, once for every release of the same task.
   */
  private scheduleTrim(): void {
    if (this.trimming) {
      return;
    }
    this.trimming = true;
    queueMicrotask(() => {
      this.trimming = false;
      this.trim();
    });
  }

  /**
   * Puts an entry into the next batch.
   *
   * @param entry - the entry
   */
  private enqueue(entry: Entry): void {
    this.queue.push(entry);
    if (!this.scheduled) {
      this.scheduled = true;
      queueMicrotask(() => {
        this.scheduled = false;
        this.flush();
      });
    }
  }

  /**
   * Sends what waits, grouped by project and preview size, in batches of at most {@link BATCH_LIMIT} that name each
   * file once.
   */
  private flush(): void {
    const groups = new Map<string, { readonly ids: Set<string>; readonly list: Entry[] }[]>();
    for (const entry of this.queue.splice(0)) {
      if (this.entries.get(entry.key) !== entry) {
        continue;
      }
      const group = `${entry.projectId}\n${String(entry.preview)}`;
      // Each round holds a file once; a second revision of a file goes into the next round.
      const rounds = groups.get(group) ?? [];
      const round = rounds.find((candidate) => !candidate.ids.has(entry.item.id));
      if (round === undefined) {
        rounds.push({ ids: new Set([entry.item.id]), list: [entry] });
      } else {
        round.ids.add(entry.item.id);
        round.list.push(entry);
      }
      groups.set(group, rounds);
    }
    for (const rounds of groups.values()) {
      for (const { list } of rounds) {
        for (let start = 0; start < list.length; start += BATCH_LIMIT) {
          void this.readBatch(list.slice(start, start + BATCH_LIMIT));
        }
      }
    }
  }

  /**
   * Reads one batch and settles each of its entries.
   *
   * @param batch - the entries, of one project and preview size
   */
  private async readBatch(batch: readonly Entry[]): Promise<void> {
    const first = batch[0];
    if (first === undefined) {
      return;
    }
    let answer;
    try {
      answer = await this.host.readBatch(first.projectId, batch.map((entry) => entry.item), first.preview);
    } catch {
      const again = batch.filter((entry) => !entry.retried && entry.listeners.size > 0 && this.entries.get(entry.key) === entry);
      for (const entry of batch) {
        if (again.includes(entry)) {
          entry.retried = true;
        } else {
          this.settle(entry, { status: "failed", reason: "error" });
        }
      }
      if (again.length > 0) {
        setTimeout(() => {
          for (const entry of again) {
            if (this.entries.get(entry.key) === entry) {
              this.enqueue(entry);
            }
          }
        }, RETRY_MS);
      }
      return;
    }
    const byId = new Map<string, Entry>(batch.map((entry) => [entry.item.id, entry]));
    const answered = new Set<string>();
    const work: Promise<void>[] = [];
    for (const file of answer.files) {
      const entry = byId.get(file.id);
      if (entry === undefined || file.revision !== entry.item.revision) {
        continue;
      }
      answered.add(file.id);
      work.push(this.decode(entry, file.blob));
    }
    for (const skip of answer.skipped) {
      const entry = byId.get(skip.id);
      if (entry === undefined || answered.has(skip.id)) {
        continue;
      }
      answered.add(skip.id);
      if (skip.reason === "pending" || skip.reason === "too-large") {
        work.push(this.readAlone(entry));
      } else {
        this.settle(entry, { status: "failed", reason: skip.reason });
      }
    }
    for (const entry of batch) {
      if (!answered.has(entry.item.id)) {
        this.settle(entry, ABSENT);
      }
    }
    await Promise.all(work);
  }

  /**
   * Reads one image on its own: a preview that is not made yet, which reading makes, or an original a batch does not
   * carry.
   *
   * @param entry - the entry
   */
  private async readAlone(entry: Entry): Promise<void> {
    let blob: Blob;
    try {
      blob = await this.host.readContent(entry.projectId, entry.item, entry.preview);
    } catch {
      this.settle(entry, { status: "failed", reason: "error" });
      return;
    }
    await this.decode(entry, blob);
  }

  /**
   * Decodes an entry's bytes.
   *
   * @param entry - the entry
   * @param blob - the bytes
   */
  private async decode(entry: Entry, blob: Blob): Promise<void> {
    let bitmap: ImageBitmap;
    try {
      bitmap = await this.host.decode(blob);
    } catch {
      this.settle(entry, { status: "failed", reason: "no-preview" });
      return;
    }
    if (this.entries.get(entry.key) !== entry) {
      // Nobody waits for it any more: the cache was cleared meanwhile.
      bitmap.close();
      return;
    }
    entry.bytes = bitmap.width * bitmap.height * 4;
    this.held += entry.bytes;
    // A later failure of the same image may be tried again.
    entry.retried = false;
    this.settle(entry, { status: "ready", bitmap });
    this.scheduleTrim();
  }

  /**
   * Sets an entry's state and tells its users; an entry nobody uses any more that did not become ready is dropped.
   *
   * @param entry - the entry
   * @param state - its new state
   */
  private settle(entry: Entry, state: CachedBitmap): void {
    if (this.entries.get(entry.key) !== entry) {
      return;
    }
    entry.state = state;
    if (entry.listeners.size === 0 && state.status !== "ready") {
      this.entries.delete(entry.key);
      return;
    }
    for (const listener of [...entry.listeners]) {
      listener();
    }
  }

  /**
   * Closes the bitmaps of the oldest unused images until the unused ones fit the budget.
   */
  private trim(): void {
    let unused = 0;
    for (const entry of this.entries.values()) {
      if (entry.listeners.size === 0 && entry.state.status === "ready") {
        unused += entry.bytes;
      }
    }
    if (unused <= this.budget) {
      return;
    }
    for (const entry of [...this.entries.values()]) {
      if (unused <= this.budget) {
        return;
      }
      if (entry.listeners.size === 0 && entry.state.status === "ready") {
        entry.state.bitmap.close();
        this.entries.delete(entry.key);
        this.held -= entry.bytes;
        unused -= entry.bytes;
      }
    }
  }
}

/** The caches, one per host. */
const caches = new WeakMap<HostAssets, BitmapCache>();

/**
 * Returns the cache of a host, creating it once.
 *
 * @param host - the host
 * @returns the cache
 */
export function bitmapCacheOf(host: HostAssets): BitmapCache {
  let cache = caches.get(host);
  if (cache === undefined) {
    cache = new BitmapCache(host);
    caches.set(host, cache);
  }
  return cache;
}

/**
 * Closes every bitmap a host's files were decoded into and forgets them, as when the person signs out.
 *
 * @param host - the host's files
 */
export function clearAssetBitmaps(host: HostAssets): void {
  caches.get(host)?.clear();
}
