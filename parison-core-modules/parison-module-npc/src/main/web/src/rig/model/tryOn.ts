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
 * The look the rig editor tries on: drawn from the rig as it is now and a number, so the same number gives the same
 * look and every change of the rig shows at once.
 *
 * @packageDocumentation
 */

import type { RigJson } from "../../appearance/compose/compose.ts";
import { applyStudio, startAppearance, studioState } from "../../appearance/studio/model/appearance.ts";
import type { StudioState } from "../../appearance/studio/model/appearance.ts";

/**
 * Makes a source of numbers in [0, 1) from a seed (mulberry32): the same seed gives the same numbers.
 *
 * @param seed - the seed
 * @returns the source
 */
export function seededRandom(seed: number): () => number {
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
 * Draws the look to try on, the way a new character on the rig gets one.
 *
 * @remarks
 * The look is derived, never kept: it starts from the rig's first parts and lets chance, seeded by `seed`, pick the
 * rest. A rig that gains its first parts therefore shows a look at once, a removed part never lingers, and "Try
 * another look" only changes the seed.
 *
 * @param rigId - the rig document's id
 * @param rig - the rig as it is now
 * @param seed - the draw
 * @returns the studio state that holds the look
 */
export function tryOnLook(rigId: string, rig: RigJson, seed: number): StudioState {
  const env = { rig: (id: string) => (id === rigId ? rig : undefined), random: seededRandom(seed) };
  return applyStudio(studioState(startAppearance(rigId, rig)), { kind: "another", target: null }, env);
}
