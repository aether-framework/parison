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
 * The random choices of a seeded test, the same for the same seed on every machine.
 *
 * @packageDocumentation
 */

/** A source of choices. */
export interface Choices {
  /** Returns a whole number from zero up to a bound, exclusive. */
  readonly below: (bound: number) => number;
  /** Returns `true` with a probability. */
  readonly chance: (probability: number) => boolean;
  /** Returns one of several values. */
  readonly pick: <T>(values: readonly T[]) => T;
}

/**
 * Starts the choices of a seed.
 *
 * @param seed - the seed
 * @returns the choices
 */
export function choicesOf(seed: number): Choices {
  let state = (seed * 0x9e3779b1) >>> 0;
  const next = (): number => {
    state = (state + 0x6d2b79f5) >>> 0;
    let mixed = Math.imul(state ^ (state >>> 15), state | 1);
    mixed ^= mixed + Math.imul(mixed ^ (mixed >>> 7), mixed | 61);
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 0x1_0000_0000;
  };
  const below = (bound: number): number => Math.floor(next() * bound);
  return {
    below,
    chance: (probability) => next() < probability,
    pick: (values) => {
      if (values.length === 0) throw new RangeError("There is nothing to pick from");
      return values[below(values.length)] as (typeof values)[number];
    },
  };
}
