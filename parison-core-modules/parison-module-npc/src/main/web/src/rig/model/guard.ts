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
 * The guard of the rig editor: what an edit would take away, and whether it may.
 *
 * @remarks
 * Work in a rig is a direction an animation faces, an animation, a slot with its parts, a part with its sheet and a
 * rule. An edit that takes any of it away without the person having asked for exactly that is held back until the
 * person agrees: removing a slot takes its parts and rules, removing a direction takes the animations that face only
 * it. Taking away what the person aimed at (the direction they removed) is the edit itself; the guard asks about the
 * rest, and only about places that hold work: a slot without parts or a direction no animation faces goes without a
 * question.
 *
 * The question is asked before the edit and the answer covers the places named in it. When the document has changed
 * meanwhile and the edit would now take more, the edit is dropped instead of taking what nobody agreed to.
 *
 * @packageDocumentation
 */

import type { RigJson } from "../../appearance/compose/compose.ts";

import { violation } from "./rig.ts";

/**
 * A place in a rig that holds work: `direction:<key>`, `animation:<key>`, `facing:<animation>@<direction>`,
 * `slot:<key>`, `part:<id>` or `rule:<id>`.
 */
export type RigLoss = `direction:${string}` | `animation:${string}` | `facing:${string}@${string}` | `slot:${string}` | `part:${string}` | `rule:${string}`;

/** What becomes of an edit. */
export type RigCommit =
  | { readonly kind: "done"; readonly content: RigJson }
  | { readonly kind: "ask"; readonly lost: readonly RigLoss[] }
  | { readonly kind: "unchanged" };

/**
 * Lists the places of a rig that hold work.
 *
 * @param rig - the rig
 * @returns each place, keyed by itself
 */
export function placesOf(rig: RigJson): Set<RigLoss> {
  const places = new Set<RigLoss>();
  for (const direction of rig.directions) places.add(`direction:${direction.key}`);
  for (const animation of rig.animations) {
    places.add(`animation:${animation.key}`);
    for (const direction of animation.directions) places.add(`facing:${animation.key}@${direction}`);
  }
  for (const slot of rig.slots) places.add(`slot:${slot.key}`);
  for (const part of rig.parts) places.add(`part:${part.id}`);
  for (const rule of rig.rules) places.add(`rule:${rule.id}`);
  return places;
}

/**
 * Lists what an edit takes away.
 *
 * @param before - the rig before the edit
 * @param after - the rig after it
 * @returns the places of `before` missing from `after`, in the order of `before`
 */
export function lostPlaces(before: RigJson, after: RigJson): RigLoss[] {
  const kept = placesOf(after);
  return [...placesOf(before)].filter((each) => !kept.has(each));
}

/**
 * Says whether losing a place needs the person's word: a direction only when an animation faces it, a slot only when
 * it has parts; everything else always.
 *
 * @param before - the rig before the edit
 * @param place - the place
 * @returns whether to ask
 */
export function holdsWork(before: RigJson, place: RigLoss): boolean {
  if (place.startsWith("direction:")) {
    const key = place.slice("direction:".length);
    return before.animations.some((each) => each.directions.includes(key));
  }
  if (place.startsWith("slot:")) {
    const key = place.slice("slot:".length);
    return before.parts.some((each) => each.slot === key);
  }
  return true;
}

/**
 * Decides an edit.
 *
 * @param current - the rig now
 * @param next - the rig the edit makes
 * @param intended - the places the person aimed the edit at; losing them needs no question
 * @param confirmed - the places the person agreed to lose, or `false` before they were asked
 * @returns `done` with the content to store; `ask` with the places to ask about, when nothing was confirmed yet;
 *   `unchanged` when the edit changes nothing, would not be stored, or would take more than was confirmed
 */
export function commitRig(current: RigJson, next: RigJson, intended: ReadonlySet<RigLoss>, confirmed: ReadonlySet<RigLoss> | false): RigCommit {
  if (next === current || violation(next) !== null) return { kind: "unchanged" };
  if (JSON.stringify(next) === JSON.stringify(current)) return { kind: "unchanged" };
  const lost = lostPlaces(current, next).filter((each) => !intended.has(each) && holdsWork(current, each));
  if (lost.length === 0) return { kind: "done", content: next };
  if (confirmed === false) return { kind: "ask", lost };
  return lost.every((each) => confirmed.has(each)) ? { kind: "done", content: next } : { kind: "unchanged" };
}
