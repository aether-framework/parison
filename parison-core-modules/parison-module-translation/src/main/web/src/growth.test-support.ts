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
 * Measures how an operation's cost grows with its input, for the timing tests: a comparison of the same work on a
 * small and a large input in the same run, which machine load cannot fail the way a fixed number of milliseconds can.
 *
 * @packageDocumentation
 */

/**
 * Measures how much longer work on a large input takes than the same work on a small one.
 *
 * @remarks
 * The measurement compares the two sides with each other rather than with a fixed time, so a slower machine or other
 * processes on it, which stretch both sides alike, do not change the result. Both sides repeat their work until a
 * batch lasts equally long (at least three milliseconds, far above the timer's resolution, and longer than one run of
 * the dearer work), so a batch on either side is as likely to be interrupted by the scheduler or a garbage collection.
 * Each round times one batch of each side back to back, in alternating order, and each side keeps its fastest batch:
 * load only ever adds time, so the fastest batch is the least disturbed one, and the ratio of the two fastest batches
 * is the ratio of the work itself. Quick work gets twenty-one rounds; slow work stops after seven once a quarter of a
 * second has passed, which keeps the test short.
 *
 * @param cheaper - the work on the small input
 * @param dearer - the work on the large input
 * @returns the ratio of the dearer side's fastest time per run to the cheaper side's, and the dearer side's fastest
 *   time per run in milliseconds
 */
export function growthBetween(cheaper: () => unknown, dearer: () => unknown): { growth: number; fastest: number } {
  const batch = (work: () => unknown, runs: number): number => {
    const start = performance.now();
    for (let index = 0; index < runs; index++) {
      work();
    }
    return (performance.now() - start) / runs;
  };
  cheaper();
  dearer();
  const span = Math.max(3, 1.2 * batch(dearer, 1));
  const runsFor = (work: () => unknown): number => {
    let runs = 1;
    let each = batch(work, runs);
    while (runs < 65_536 && each * runs < span / 4) {
      runs *= 2;
      each = batch(work, runs);
    }
    return Math.max(1, Math.round(span / each));
  };
  const cheaperRuns = runsFor(cheaper);
  const dearerRuns = runsFor(dearer);
  let fastestCheaper = Infinity;
  let fastest = Infinity;
  const begin = performance.now();
  for (let round = 0; round < 21 && (round < 7 || performance.now() - begin < 250); round++) {
    if (round % 2 === 0) {
      fastestCheaper = Math.min(fastestCheaper, batch(cheaper, cheaperRuns));
      fastest = Math.min(fastest, batch(dearer, dearerRuns));
    } else {
      fastest = Math.min(fastest, batch(dearer, dearerRuns));
      fastestCheaper = Math.min(fastestCheaper, batch(cheaper, cheaperRuns));
    }
  }
  return { growth: fastest / fastestCheaper, fastest };
}
