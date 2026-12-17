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
 * The chunk cache: baked images by key, bounded in bytes, the least recently used going first.
 *
 * @packageDocumentation
 */

/** An entry of the cache. */
interface Entry<V> {
  /** The value. */
  value: V;
  /** Its size in bytes. */
  readonly bytes: number;
  /** The frame it was last used in. */
  frame: number;
}

/**
 * A map from keys to values with a budget of bytes. Using a value makes it the most recent; when an insert goes over
 * the budget, the least recently used values go, except those used in the current frame, so the images a frame draws
 * are never taken from under it. Every value that goes is handed to `onEvict`, which frees it (closes a bitmap,
 * shrinks a canvas).
 *
 * @typeParam V - the values
 */
export class ChunkCache<V> {
  /** The entries, least recently used first (a `Map` keeps insertion order). */
  private readonly entries = new Map<string, Entry<V>>();
  /** The budget in bytes. */
  private budget: number;
  /** Frees an evicted value. */
  private readonly onEvict: (key: string, value: V) => void;
  /** The bytes held. */
  private held = 0;
  /** The current frame. */
  private frame = 0;

  /**
   * Makes a cache.
   *
   * @param budget - the bytes to hold at most, beyond the values of the current frame
   * @param onEvict - frees a value that leaves the cache, by eviction, deletion or replacement
   */
  constructor(budget: number, onEvict: (key: string, value: V) => void = () => undefined) {
    this.budget = budget;
    this.onEvict = onEvict;
  }

  /**
   * Returns the bytes held.
   *
   * @returns the bytes held
   */
  get bytes(): number {
    return this.held;
  }

  /**
   * Returns the number of values held.
   *
   * @returns the number of values held
   */
  get size(): number {
    return this.entries.size;
  }

  /**
   * Changes the budget, evicting down to it at once.
   *
   * @param budget - the bytes to hold at most, beyond the values of the current frame
   */
  setBudget(budget: number): void {
    this.budget = budget;
    this.evict();
  }

  /**
   * Evicts down to a number of bytes below the budget, such as after the browser refused a canvas.
   *
   * @param bytes - the bytes to keep at most, beyond the values of the current frame
   */
  trim(bytes: number): void {
    const budget = this.budget;
    this.budget = Math.min(budget, bytes);
    this.evict();
    this.budget = budget;
  }

  /**
   * Starts a frame: values used from now on are protected from eviction until the next frame starts.
   *
   * @returns the frame number
   */
  nextFrame(): number {
    this.frame++;
    return this.frame;
  }

  /**
   * Returns a value and makes it the most recent.
   *
   * @param key - the key
   * @returns the value, or `undefined`
   */
  get(key: string): V | undefined {
    const entry = this.entries.get(key);
    if (entry === undefined) {
      return undefined;
    }
    this.entries.delete(key);
    this.entries.set(key, entry);
    entry.frame = this.frame;
    return entry.value;
  }

  /**
   * Returns a value without making it more recent.
   *
   * @param key - the key
   * @returns the value, or `undefined`
   */
  peek(key: string): V | undefined {
    return this.entries.get(key)?.value;
  }

  /**
   * Returns whether a key is held.
   *
   * @param key - the key
   * @returns `true` when held
   */
  has(key: string): boolean {
    return this.entries.has(key);
  }

  /**
   * Puts a value as the most recent, frees the one it replaces, and evicts down to the budget.
   *
   * @param key - the key
   * @param value - the value
   * @param bytes - its size in bytes
   */
  set(key: string, value: V, bytes: number): void {
    const old = this.entries.get(key);
    if (old !== undefined) {
      this.entries.delete(key);
      this.held -= old.bytes;
      if (old.value !== value) {
        this.onEvict(key, old.value);
      }
    }
    this.entries.set(key, { value, bytes, frame: this.frame });
    this.held += bytes;
    this.evict();
  }

  /**
   * Replaces a held value in place, keeping its recency and size, without freeing the old one.
   *
   * @param key - the key
   * @param value - the value
   * @returns `true` when the key was held
   */
  swap(key: string, value: V): boolean {
    const entry = this.entries.get(key);
    if (entry === undefined) {
      return false;
    }
    entry.value = value;
    return true;
  }

  /**
   * Deletes a value and frees it.
   *
   * @param key - the key
   * @returns `true` when it was held
   */
  delete(key: string): boolean {
    const entry = this.entries.get(key);
    if (entry === undefined) {
      return false;
    }
    this.entries.delete(key);
    this.held -= entry.bytes;
    this.onEvict(key, entry.value);
    return true;
  }

  /**
   * Deletes and frees every value whose key a predicate accepts.
   *
   * @param predicate - accepts the keys to delete
   * @returns the number deleted
   */
  deleteWhere(predicate: (key: string) => boolean): number {
    let count = 0;
    for (const key of [...this.entries.keys()]) {
      if (predicate(key)) {
        this.delete(key);
        count++;
      }
    }
    return count;
  }

  /**
   * Returns the keys, least recently used first.
   *
   * @returns the keys
   */
  keys(): string[] {
    return [...this.entries.keys()];
  }

  /**
   * Deletes and frees everything.
   */
  clear(): void {
    this.deleteWhere(() => true);
  }

  /**
   * Evicts the least recently used values not used in the current frame until the bytes fit the budget.
   */
  private evict(): void {
    if (this.held <= this.budget) {
      return;
    }
    for (const [key, entry] of this.entries) {
      if (this.held <= this.budget) {
        return;
      }
      if (entry.frame === this.frame) {
        continue;
      }
      this.entries.delete(key);
      this.held -= entry.bytes;
      this.onEvict(key, entry.value);
    }
  }
}
