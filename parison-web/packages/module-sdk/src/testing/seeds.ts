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
 * How many of its seeds a seeded test runs: a fixed share in an ordinary run, every seed in the long run.
 *
 * @remarks
 * A seeded (chaos or property) test lists all of its seeds and passes them through {@link seedShare} with the number
 * that an ordinary run covers. The share is always the first seeds of the list, so it is the same on every run and on
 * every machine: a seed that fails in an ordinary run fails again in the next one, and the long run covers the same
 * seeds and the rest. The environment variable `PARISON_SEEDS` chooses the run: unset, empty or `gate` for the share,
 * `all` for every seed; the Maven build sets it from `-Dparison.seeds`. Seeds that an earlier failure found belong in
 * named tests of their own, which run in every run.
 *
 * @example
 * ```ts
 * import { seedRange, seedsTitle } from "@parison/module-sdk/testing";
 *
 * // Seeds 1 to 200; an ordinary run takes 1 to 40, PARISON_SEEDS=all all 200.
 * const SEEDS = seedRange(1, 200, 40);
 *
 * test(`two people editing one table never lose a value, ${seedsTitle(SEEDS, 200)}`, async () => {
 *   for (const seed of SEEDS) {
 *     await play(seed);
 *   }
 * });
 * ```
 *
 * @packageDocumentation
 */

/**
 * Which seeds the seeded tests of this process run: `gate` for each test's fixed share, `all` for every seed.
 */
export type SeedRun = "gate" | "all";

/**
 * Reads `PARISON_SEEDS` from the environment of the process.
 *
 * @returns `all` when it says `all`; `gate` when it says `gate`, is empty or is unset
 * @throws Error when it says anything else, so that a mistyped long run never passes as one
 */
export function seedRun(): SeedRun {
  const value = (globalThis as { readonly process?: { readonly env?: Readonly<Record<string, string | undefined>> } }).process?.env?.PARISON_SEEDS;
  if (value === undefined || value === "" || value === "gate") {
    return "gate";
  }
  if (value === "all") {
    return "all";
  }
  throw new Error(`PARISON_SEEDS is "${value}"; it must be "gate" or "all"`);
}

/**
 * Returns the seeds a seeded test runs: the first `gate` of them in an ordinary run, all of them in the long run.
 *
 * @param seeds - every seed of the test, in the order they run
 * @param gate - how many of them an ordinary run takes, at least 1
 * @returns the seeds to run; the list itself in the long run or when it is no longer than `gate`
 * @throws RangeError when `gate` is not a whole number of at least 1
 */
export function seedShare(seeds: readonly number[], gate: number): readonly number[] {
  if (!Number.isInteger(gate) || gate < 1) {
    throw new RangeError(`a seeded test runs at least one seed, not ${String(gate)}`);
  }
  return seedRun() === "all" || seeds.length <= gate ? seeds : seeds.slice(0, gate);
}

/**
 * Returns the seeds `first` to `first + count - 1`, of which an ordinary run takes the first `gate`.
 *
 * @param first - the first seed
 * @param count - how many seeds the long run takes
 * @param gate - how many of them an ordinary run takes, at least 1
 * @returns the seeds to run
 * @throws RangeError when `gate` is not a whole number of at least 1
 */
export function seedRange(first: number, count: number, gate: number): readonly number[] {
  return seedShare(
    Array.from({ length: count }, (_unused, index) => first + index),
    gate,
  );
}

/**
 * Names the seeds a test runs, for its title: `seeds 1 to 40 of 200` in an ordinary run, `all 200 seeds from 1` in
 * the long run.
 *
 * @param seeds - the seeds the test runs, as {@link seedShare} or {@link seedRange} returned them
 * @param total - how many seeds the long run takes
 * @returns the words
 */
export function seedsTitle(seeds: readonly number[], total: number): string {
  const first = seeds[0];
  const last = seeds[seeds.length - 1];
  if (first === undefined || last === undefined) {
    return "no seeds";
  }
  return seeds.length >= total ? `all ${String(total)} seeds from ${String(first)}` : `seeds ${String(first)} to ${String(last)} of ${String(total)}`;
}
