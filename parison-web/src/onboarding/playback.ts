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
 * Which card of a page of choice cards plays its scene or demo.
 *
 * @packageDocumentation
 */

import { playingScene } from "@parison/module-sdk/host";

/**
 * Where the person is on a page of choice cards.
 */
export interface CardMoment {
  /** The card under the pointer, or `null`. */
  readonly hovered: string | null;
  /** The card with the keyboard focus, or `null`. */
  readonly focused: string | null;
  /** The chosen cards, in the order they were chosen. */
  readonly chosen: readonly string[];
  /** The cards that have something to play, in the page's order. */
  readonly withScene: readonly string[];
  /** Whether the page's motion is paused. */
  readonly paused: boolean;
  /** Whether the person asked for less motion. */
  readonly reducedMotion: boolean;
}

/**
 * Picks the one card that plays: the card under the pointer, else the focused one, else the last chosen, else the
 * first card that has something to play, so a page never opens on still pictures alone; none while motion is paused
 * or the person asked for less.
 *
 * @example
 * ```ts
 * cardToPlay({ hovered: null, focused: null, chosen: [], withScene: ["a", "b"], paused: false, reducedMotion: false }); // "a"
 * ```
 *
 * @param moment - where the person is on the page
 * @returns the card's key, or `null` when none plays
 */
export function cardToPlay(moment: CardMoment): string | null {
  const { hovered, focused, chosen, withScene, paused, reducedMotion } = moment;
  if (paused || reducedMotion) {
    return null;
  }
  return playingScene({ focused: hovered ?? focused, chosen, withScene }) ?? withScene[0] ?? null;
}
