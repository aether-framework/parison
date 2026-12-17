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
 * Shrinks a failing sequence of operations to a short one that still fails, so a chaos failure reads as a scenario.
 *
 * @remarks
 * Test-only; nothing in the SDK's production code imports it.
 *
 * @packageDocumentation
 */

/**
 * Removes operations from a failing sequence while it keeps failing.
 *
 * @remarks
 * Chunks are dropped first (halves, quarters, ...), then single operations, again and again until a whole pass over
 * single operations removes nothing or the budget of replays is used up. The result is 1-minimal when the budget
 * suffices: dropping any one operation of it makes the failure disappear. `fails` must be deterministic and must
 * replay a sequence in which earlier operations are missing (an operation that no longer applies is a no-op).
 *
 * @example
 * ```ts
 * const minimal = await shrink(ops, async (candidate) => (await replay(seed, candidate)) !== null);
 * ```
 *
 * @typeParam T - the operations
 * @param ops - the failing sequence
 * @param fails - replays a sequence and tells whether it still fails
 * @param budget - the most replays to spend
 * @returns the shortest failing sequence found, in the original order
 */
export async function shrink<T>(ops: readonly T[], fails: (candidate: readonly T[]) => Promise<boolean>, budget = 600): Promise<readonly T[]> {
  let current = ops;
  let spent = 0;
  let size = Math.max(1, Math.floor(current.length / 2));
  for (;;) {
    let removed = false;
    for (let start = 0; start < current.length && spent < budget; ) {
      const candidate = [...current.slice(0, start), ...current.slice(start + size)];
      spent++;
      if (await fails(candidate)) {
        current = candidate;
        removed = true;
      } else {
        start += size;
      }
    }
    if (spent >= budget || (size === 1 && !removed)) {
      return current;
    }
    size = Math.max(1, Math.floor(size / 2));
  }
}
