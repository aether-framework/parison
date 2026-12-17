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
 * A small seeded random number generator for the chaos tests: the same seed gives the same sequence on every machine,
 * so a failure is named by its seed and replayed from it.
 *
 * @remarks
 * Test-only; nothing in the SDK's production code imports it.
 *
 * @packageDocumentation
 */

/**
 * A seeded source of random choices (mulberry32).
 *
 * @example
 * ```ts
 * const rng = new Rng(42);
 * const tile = rng.pick([1, 2, 3]);
 * const drop = rng.chance(0.1);
 * ```
 */
export class Rng {
  /** The generator's state, a 32-bit integer. */
  private state: number;

  /**
   * Starts the sequence of a seed.
   *
   * @param seed - the seed; only its lowest 32 bits count
   */
  constructor(seed: number) {
    this.state = seed >>> 0;
  }

  /**
   * Returns the next number.
   *
   * @returns a number from 0 (inclusive) to 1 (exclusive)
   */
  next(): number {
    this.state = (this.state + 0x6d2b79f5) >>> 0;
    let mixed = this.state;
    mixed = Math.imul(mixed ^ (mixed >>> 15), mixed | 1);
    mixed ^= mixed + Math.imul(mixed ^ (mixed >>> 7), mixed | 61);
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 4_294_967_296;
  }

  /**
   * Returns the next whole number below a bound.
   *
   * @param bound - the bound, at least 1
   * @returns a whole number from 0 (inclusive) to `bound` (exclusive)
   */
  int(bound: number): number {
    return Math.floor(this.next() * bound);
  }

  /**
   * Decides with a probability.
   *
   * @param probability - how likely `true` is, from 0 to 1
   * @returns the decision
   */
  chance(probability: number): boolean {
    return this.next() < probability;
  }

  /**
   * Picks one element.
   *
   * @typeParam T - the elements
   * @param items - the elements, at least one
   * @returns the picked element
   * @throws Error if `items` is empty
   */
  pick<T>(items: readonly T[]): T {
    if (items.length === 0) {
      throw new Error("Rng.pick needs at least one element.");
    }
    return items[this.int(items.length)] as T;
  }

  /**
   * Picks one element by weight.
   *
   * @typeParam T - the elements
   * @param items - the elements with their weights; a weight of 0 or less is never picked
   * @returns the picked element
   * @throws Error if no element has a positive weight
   */
  weighted<T>(items: readonly (readonly [number, T])[]): T {
    const positive = items.filter(([weight]) => weight > 0);
    const total = positive.reduce((sum, [weight]) => sum + weight, 0);
    if (positive.length === 0) {
      throw new Error("Rng.weighted needs at least one positive weight.");
    }
    let at = this.next() * total;
    for (const [weight, item] of positive) {
      at -= weight;
      if (at < 0) {
        return item;
      }
    }
    return (positive[positive.length - 1] as readonly [number, T])[1];
  }

  /**
   * Returns the elements in a random order.
   *
   * @typeParam T - the elements
   * @param items - the elements, left as they are
   * @returns a shuffled copy
   */
  shuffle<T>(items: readonly T[]): T[] {
    const result = [...items];
    for (let index = result.length - 1; index > 0; index--) {
      const other = this.int(index + 1);
      [result[index], result[other]] = [result[other] as T, result[index] as T];
    }
    return result;
  }

  /**
   * Starts an independent sequence, so that drawing more numbers in one part of a test does not shift another's.
   *
   * @returns a generator seeded from this one
   */
  fork(): Rng {
    return new Rng(Math.floor(this.next() * 4_294_967_296));
  }
}
