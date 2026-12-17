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
 * A storage, a clock, a refusal and random numbers for the tests of the outbox.
 *
 * @packageDocumentation
 */

import { ANSWER_MS, DEAD_MS } from "./outbox.ts";

/**
 * Says how long the clock runs after a step of a seeded run. Mostly a moment; now and then longer than the time an
 * answer is waited for and than the time after which a silent page counts as closed, so that the limits are met in
 * the middle of the run and not only at its end.
 *
 * @param turn - the number of the step
 * @param seed - the seed of the run, so that the long steps fall on other steps in every run
 * @returns the time in milliseconds
 */
export function pause(turn: number, seed: number): number {
  const slot = (turn + seed) % 23;
  return slot === 0 ? DEAD_MS + 10_000 : slot === 11 ? ANSWER_MS + 1_000 : turn % 7 === 0 ? 900 : 50;
}

/** A browser's storage in memory, which can be full. */
export class Memory implements Storage {
  /** The items. */
  readonly items = new Map<string, string>();
  /** Whether every further item is refused. */
  full = false;
  /**
   * The number of items.
   *
   * @returns the number
   */
  get length(): number {
    return this.items.size;
  }
  /**
   * Removes everything.
   */
  clear(): void {
    this.items.clear();
  }
  /**
   * Returns an item.
   *
   * @param key - its key
   * @returns the item, or `null`
   */
  getItem(key: string): string | null {
    return this.items.get(key) ?? null;
  }
  /**
   * Returns a key.
   *
   * @param index - its place
   * @returns the key, or `null`
   */
  key(index: number): string | null {
    return [...this.items.keys()][index] ?? null;
  }
  /**
   * Removes an item.
   *
   * @param key - its key
   */
  removeItem(key: string): void {
    this.items.delete(key);
  }
  /**
   * Stores an item.
   *
   * @param key - its key
   * @param value - the item
   */
  setItem(key: string, value: string): void {
    if (this.full) {
      throw new Error("The storage is full");
    }
    this.items.set(key, value);
  }
}

/** A clock that moves when told. */
export class Clock {
  /** The time. */
  private time = 1_000_000;
  /** What waits. */
  private timers: { at: number; run: () => void }[] = [];
  /**
   * Returns the time.
   *
   * @returns the time
   */
  now(): number {
    return this.time;
  }
  /**
   * Runs something later.
   *
   * @param run - what runs
   * @param ms - after how many milliseconds
   * @returns a function that calls it off
   */
  schedule(run: () => void, ms: number): () => void {
    const timer = { at: this.time + ms, run };
    this.timers.push(timer);
    return () => {
      this.timers = this.timers.filter((each) => each !== timer);
    };
  }
  /**
   * Moves the time and runs what is due.
   *
   * @param ms - by how many milliseconds
   * @returns a promise that settles when all ran
   */
  async advance(ms: number): Promise<void> {
    const end = this.time + ms;
    for (;;) {
      await settled();
      const next = this.timers.filter((each) => each.at <= end).sort((a, b) => a.at - b.at)[0];
      if (next === undefined) {
        break;
      }
      this.timers = this.timers.filter((each) => each !== next);
      this.time = next.at;
      next.run();
    }
    this.time = end;
    await settled();
  }
}

/**
 * Lets every answered promise run.
 *
 * @returns a promise that settles when they ran
 */
export async function settled(): Promise<void> {
  for (let turn = 0; turn < 10; turn++) {
    await Promise.resolve();
  }
}

/**
 * The refusal of a server, as the SDK throws it.
 *
 * @param message - the server's sentence
 * @param status - the status
 * @returns the error
 */
export function refused(message: string, status = 409): Error {
  return Object.assign(new Error(message), { status });
}

/**
 * Creates a source of random numbers.
 *
 * @param seed - the seed
 * @returns a function that returns a whole number from 0 to below its argument
 */
export function random(seed: number): (below: number) => number {
  let state = seed * 0x9e3779b1;
  return (below) => {
    state = (state + 0x6d2b79f5) | 0;
    let mixed = Math.imul(state ^ (state >>> 15), 1 | state);
    mixed ^= mixed + Math.imul(mixed ^ (mixed >>> 7), 61 | mixed);
    return ((mixed ^ (mixed >>> 14)) >>> 0) % below;
  };
}
