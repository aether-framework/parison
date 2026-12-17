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
 * The small seeded machinery of the chaos tests: a random generator, a runner that replays a generated sequence of
 * steps and checks after every step, and a shrinker that names the shortest sequence that still fails.
 *
 * @remarks
 * Test support only. Nothing here reads the wall clock or `Math.random()`: a seed always produces the same sequence,
 * so a failure is repeated by its seed. Which seeds a test runs comes from `seedRange` of `@parison/module-sdk/testing`.
 *
 * @packageDocumentation
 */

/**
 * A seeded random generator.
 */
export interface Random {
  /**
   * Returns the next number.
   *
   * @returns a number from 0 inclusive to 1 exclusive
   */
  next(): number;
  /**
   * Returns a whole number below a bound.
   *
   * @param bound - the exclusive upper bound, at least 1
   * @returns a whole number from 0 inclusive to `bound` exclusive
   */
  below(bound: number): number;
  /**
   * Picks one of a list.
   *
   * @typeParam T - an item
   * @param items - the list, not empty
   * @returns one item
   */
  pick<T>(items: readonly T[]): T;
}

/**
 * Creates a seeded random generator (mulberry32).
 *
 * @param seed - the seed
 * @returns the generator
 */
export function random(seed: number): Random {
  let state = seed >>> 0;
  const next = (): number => {
    state = (state + 0x6d2b79f5) >>> 0;
    let mixed = state;
    mixed = Math.imul(mixed ^ (mixed >>> 15), mixed | 1);
    mixed ^= mixed + Math.imul(mixed ^ (mixed >>> 7), mixed | 61);
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 4294967296;
  };
  const below = (bound: number): number => Math.floor(next() * bound);
  return {
    next,
    below,
    pick<T>(items: readonly T[]): T {
      return items[below(items.length)] as T;
    },
  };
}

/**
 * What a failed run says: the step that broke an invariant and why.
 */
export interface ChaosFailure {
  /** The index of the step after which the invariant was broken. */
  readonly step: number;
  /** What was broken. */
  readonly message: string;
}

/**
 * Runs a sequence of steps and tells where it failed.
 *
 * @typeParam Op - a step
 * @param ops - the steps
 * @returns the failure, or `null` when every invariant held after every step
 */
export type ChaosRun<Op> = (ops: readonly Op[]) => Promise<ChaosFailure | null>;

/**
 * Shrinks a failing sequence: cuts it after the failing step, then drops single steps while it still fails.
 *
 * @typeParam Op - a step
 * @param ops - the failing sequence
 * @param failure - how it failed
 * @param run - replays a sequence
 * @param budget - the most replays
 * @returns the shortest failing sequence found and its failure
 */
export async function shrink<Op>(
  ops: readonly Op[],
  failure: ChaosFailure,
  run: ChaosRun<Op>,
  budget = 30,
): Promise<{ readonly ops: readonly Op[]; readonly failure: ChaosFailure }> {
  let best = ops.slice(0, failure.step + 1);
  let bestFailure = failure;
  let left = budget;
  let progress = true;
  while (progress && left > 0) {
    progress = false;
    for (let index = best.length - 2; index >= 0 && left > 0; index--) {
      const candidate = [...best.slice(0, index), ...best.slice(index + 1)];
      left--;
      const result = await run(candidate);
      if (result !== null) {
        best = candidate.slice(0, result.step + 1);
        bestFailure = result;
        progress = true;
        index = Math.min(index, best.length - 1);
      }
    }
  }
  return { ops: best, failure: bestFailure };
}

/**
 * Runs generated sequences for a list of seeds and throws for the first that fails, naming the seed, the step and
 * the shrunk sequence.
 *
 * @typeParam Op - a step
 * @param seedList - the seeds
 * @param generate - generates the sequence of a seed
 * @param run - replays a sequence
 * @returns a promise that settles when every seed passed
 * @throws Error for the first failing seed
 */
export async function chaos<Op>(seedList: readonly number[], generate: (rng: Random) => readonly Op[], run: ChaosRun<Op>): Promise<void> {
  for (const seed of seedList) {
    const ops = generate(random(seed));
    const failure = await run(ops);
    if (failure !== null) {
      const small = await shrink(ops, failure, run);
      throw new Error(
        `seed ${String(seed)}, step ${String(failure.step)} of ${String(ops.length)}: ${failure.message}\n` +
          `shrunk to ${String(small.ops.length)} steps: ${JSON.stringify(small.ops)}\n` +
          `which fails with: ${small.failure.message}`,
      );
    }
  }
}
