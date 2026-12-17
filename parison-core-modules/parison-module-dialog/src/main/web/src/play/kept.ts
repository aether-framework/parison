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
 * What a person's play-through of a conversation keeps between visits.
 *
 * @packageDocumentation
 */

import { isObject } from "../script/document.ts";
import type { Pick } from "./wire.ts";

/** Most choices kept; a longer play-through keeps its first ones. */
export const MOST_KEPT_PICKS = 200;

/** Where a person left a play-through of one conversation. */
export interface KeptPlay {
  /** The choices made, in order. */
  readonly picks: readonly Pick[];
  /** The node the play starts at; the beginning when `null`. */
  readonly from: string | null;
  /** What is assumed about the world at the start, as the server gave it; the world as it is when `null`. */
  readonly world: Readonly<Record<string, unknown>> | null;
}

/** A play-through that has not begun: from the beginning, in the world as it is, nothing chosen. */
export const FRESH_PLAY: KeptPlay = { picks: [], from: null, world: null };

/**
 * Tells whether something is a choice.
 *
 * @param pick - what was kept
 * @returns whether it names a node and a way
 */
function isPick(pick: unknown): pick is Pick {
  return isObject(pick) && typeof pick.node === "string" && typeof pick.outcome === "string";
}

/**
 * Reads a kept play-through; whatever cannot be read starts fresh.
 *
 * @param kept - what the preference holds
 * @returns the play-through
 */
export function readPlay(kept: unknown): KeptPlay {
  if (!isObject(kept)) return FRESH_PLAY;
  const picks = Array.isArray(kept.picks) ? kept.picks.filter(isPick).slice(0, MOST_KEPT_PICKS) : [];
  return {
    picks: picks.map((pick) => ({ node: pick.node, outcome: pick.outcome })),
    from: typeof kept.from === "string" ? kept.from : null,
    world: isObject(kept.world) ? kept.world : null,
  };
}
