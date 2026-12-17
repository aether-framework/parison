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
 * What the seeded tests of the module's views share: a small random generator with a seed, and a shrinker that cuts a
 * failing sequence of steps down to a short one.
 *
 * @remarks
 * Nothing here reads the clock or `Math.random()`: the same seed always gives the same sequence, so a failure a test
 * prints can be run again as it was.
 *
 * @packageDocumentation
 */

/**
 * Returns a generator of numbers from 0 (inclusive) to 1 (exclusive) that follows from its seed alone (mulberry32).
 *
 * @example
 * ```ts
 * const random = seeded(7);
 * const first = random(); // the same number in every run
 * ```
 *
 * @param seed - the seed, taken as an unsigned 32-bit number
 * @returns the generator
 */
export function seeded(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let mixed = state;
    mixed = Math.imul(mixed ^ (mixed >>> 15), mixed | 1);
    mixed ^= mixed + Math.imul(mixed ^ (mixed >>> 7), mixed | 61);
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 4294967296;
  };
}

/**
 * Draws a sequence of steps, each one of the weighted choices.
 *
 * @example
 * ```ts
 * sequenceOf(seeded(1), 3, [["type", 3], ["enter", 1]]); // for example ["type", "type", "enter"]
 * ```
 *
 * @typeParam T - a step
 * @param random - the generator
 * @param length - how many steps
 * @param weighted - the steps with their weights, each above 0
 * @returns the sequence
 */
export function sequenceOf<T>(random: () => number, length: number, weighted: readonly (readonly [T, number])[]): T[] {
  const total = weighted.reduce((sum, [, weight]) => sum + weight, 0);
  const steps: T[] = [];
  for (let index = 0; index < length; index++) {
    let at = random() * total;
    let chosen = weighted[0]?.[0] as T;
    for (const [step, weight] of weighted) {
      chosen = step;
      at -= weight;
      if (at < 0) {
        break;
      }
    }
    steps.push(chosen);
  }
  return steps;
}

/**
 * Cuts a failing sequence down: drops the steps after the failure, then every step whose removal keeps the same kind of
 * failure, in passes, within a bound of runs.
 *
 * @typeParam T - a step
 * @param steps - the failing sequence
 * @param failed - the failure of the whole sequence
 * @param run - runs a sequence and answers with its failure, or `null` when it passes
 * @param maxRuns - the most runs to spend
 * @returns the shortest failing sequence found, with its failure
 */
export async function shrink<T>(
  steps: readonly T[],
  failed: Failure,
  run: (steps: readonly T[]) => Promise<Failure | null>,
  maxRuns = 40,
): Promise<{ readonly steps: readonly T[]; readonly failure: Failure }> {
  let best = steps.slice(0, failed.step + 1);
  let failure = failed;
  let runs = 0;
  let shorter = true;
  while (shorter && runs < maxRuns) {
    shorter = false;
    for (let index = best.length - 1; index >= 0 && runs < maxRuns; index--) {
      const candidate = [...best.slice(0, index), ...best.slice(index + 1)];
      runs++;
      const result = await run(candidate);
      if (result !== null && result.rule === failure.rule) {
        best = candidate.slice(0, result.step + 1);
        failure = result;
        shorter = true;
        index = Math.min(index, best.length);
      }
    }
  }
  return { steps: best, failure };
}

/**
 * A rule a run broke.
 */
export interface Failure {
  /** The rule's short name, the same for every failure of one kind. */
  readonly rule: string;
  /** The index of the step after which the rule was broken; the sequence's length for the check at its end. */
  readonly step: number;
  /** What was seen, in words. */
  readonly message: string;
}

/**
 * Writes a failure with everything needed to run it again.
 *
 * @param scenario - the scenario's name
 * @param seed - the seed
 * @param original - the failure of the generated sequence
 * @param shrunk - the shortest failing sequence found, with its failure
 * @returns the text
 */
export function report<T>(scenario: string, seed: number, original: Failure, shrunk: { readonly steps: readonly T[]; readonly failure: Failure }): string {
  return [
    `${scenario}, seed ${String(seed)}: broke "${original.rule}" after step ${String(original.step)}: ${original.message}`,
    `  shortest sequence found (${String(shrunk.steps.length)} steps): ${JSON.stringify(shrunk.steps)}`,
    `  there: ${shrunk.failure.message}`,
  ].join("\n");
}
