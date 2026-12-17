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
 * Who speaks next, and who a typed line names as its speaker.
 *
 * @packageDocumentation
 */

import type { Spot } from "../edit/edit.ts";
import { nodeOf, nodesIn, placeOf } from "../edit/place.ts";
import { isObject } from "../script/document.ts";
import type { DialogContent, NodeJson } from "../script/document.ts";

/**
 * Returns who speaks at a node.
 *
 * @param node - the node
 * @param player - the player's id in the cast, who speaks by answering
 * @returns the id in the cast; `undefined` when nobody does
 */
function speakerOf(node: NodeJson, player: string | undefined): string | undefined {
  if (node.kind === "choice") return player;
  const speaker: unknown = node.kind === "line" && isObject(node.line) ? node.line.speaker : undefined;
  return typeof speaker === "string" ? speaker : undefined;
}

/**
 * Guesses who speaks a new line: the one who spoke before the last, or the next of the cast when only one has spoken.
 *
 * @param dialog - the conversation
 * @param spot - where the line comes
 * @returns the id in the cast; `undefined` for the narrator, when there is nobody in the cast
 */
export function nextSpeaker(dialog: DialogContent, spot: Spot): string | undefined {
  const cast = dialog.cast.filter((member) => isObject(member) && typeof member.id === "string");
  const ids = new Set(cast.map((member) => member.id));
  const player = cast.find((member) => isObject(member.who) && (member.who as { readonly player?: unknown }).player === true)?.id;
  let last: string | undefined;
  const seen = new Set<string>();
  let place = spot.in;
  let after = spot.after;
  // Outward, from the spot to the top: what was said before the part that holds the spot was said before the line.
  for (;;) {
    const near = nodesIn(dialog.nodes, place);
    const at = after === undefined ? near.length - 1 : after === null ? -1 : near.findIndex((node) => node.id === after);
    for (let index = at; index >= 0; index -= 1) {
      const node = near[index];
      const speaker = node === undefined ? undefined : speakerOf(node, player);
      if (speaker === undefined || !ids.has(speaker)) continue;
      if (last === undefined) last = speaker;
      else if (speaker !== last) return speaker;
    }
    if (place === undefined || seen.has(place.node)) break;
    seen.add(place.node);
    const holder = nodeOf(dialog.nodes, place.node);
    if (holder === undefined) break;
    // The holder itself comes first: inside an answer, the player has just spoken.
    after = holder.id;
    place = placeOf(holder);
  }
  if (last === undefined) return cast[0]?.id;
  const next = cast.findIndex((member) => member.id === last) + 1;
  return cast[next % cast.length]?.id;
}

/** A typed line that names its speaker. */
export interface TypedSpeaker {
  /** The id in the cast. */
  readonly speaker: string;
  /** The words after the colon. */
  readonly words: string;
}

/**
 * Reads the speaker from a typed line such as "Mira: Good morning!".
 *
 * @param typed - the typed words
 * @param cast - the ids of the cast with the names people see
 * @returns the speaker and the rest, or `null` when the line starts with nobody's name
 */
export function typedSpeaker(typed: string, cast: readonly { readonly id: string; readonly name: string }[]): TypedSpeaker | null {
  const at = typed.search(/[::]/u);
  if (at <= 0) return null;
  const wanted = typed.slice(0, at).trim().toLocaleLowerCase();
  const member = wanted === "" ? undefined : cast.find((each) => each.name.trim().toLocaleLowerCase() === wanted);
  return member === undefined ? null : { speaker: member.id, words: typed.slice(at + 1).trimStart() };
}
