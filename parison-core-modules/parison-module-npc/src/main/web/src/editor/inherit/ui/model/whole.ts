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
 * Edits of a value that a section replaces whole, such as the look or the daily routine: the section hands over the
 * next value it built from what the person saw, and the edit stores it only where the slot holds an own value or
 * nothing is inherited, and names what the person removed on purpose so the safety net asks only about the rest.
 *
 * @packageDocumentation
 */

import type { Archetypes, CharacterJson, JsonValue, Slot } from "../../model/inheritance.ts";
import { lostPlaces } from "./guard.ts";
import type { Place } from "./guard.ts";
import { changeSlot, startSlot } from "./slots.ts";

/** An edit of a whole value, ready for the safety net. */
export interface WholeEdit {
  /**
   * Applies the edit to the content as it is when it is stored.
   *
   * @param content - the content as stored
   * @returns the content with the next value; the same content while the slot is inherited
   */
  readonly apply: (content: CharacterJson) => CharacterJson;
  /** The places the person removed on purpose: present in the value they saw, missing in the next one. */
  readonly removes: ReadonlySet<Place>;
}

/**
 * Makes the edit that replaces a slot's value whole. A slot inherited when the edit is stored is left alone, so a
 * view that is behind never cuts the slot off from its archetype without a Customize; a slot with no value anywhere
 * starts its own with the next value.
 *
 * @param id - the document's id
 * @param archetypes - the project's archetypes
 * @param slot - the slot
 * @param seen - the value the person saw, as the editor resolved it; `undefined` when there was none
 * @param next - the next value the section built from it
 * @returns the edit
 */
export function wholeEdit(id: string, archetypes: Archetypes, slot: Slot, seen: JsonValue | undefined, next: JsonValue): WholeEdit {
  const removes = new Set(seen === undefined ? [] : lostPlaces({ key: "", values: { [slot]: seen } }, { key: "", values: { [slot]: next } }));
  return {
    apply: (content) => changeSlot(startSlot(id, content, archetypes, slot, next), slot, () => next),
    removes,
  };
}

/**
 * Makes the edit that changes one part of a slot's value, such as one portrait or the everyday home. The change is
 * applied to the value as it is when the edit is stored, so what someone else changed meanwhile stays. A slot
 * inherited by then is left alone; a slot with no value anywhere starts its own.
 *
 * @param id - the document's id
 * @param archetypes - the project's archetypes
 * @param slot - the slot
 * @param seen - the value the person saw, as the editor resolved it; `undefined` when there was none
 * @param change - makes the next value from the stored one, or from `undefined` when there is none;
 *   `undefined` leaves the content as it is
 * @returns the edit
 */
export function partEdit(id: string, archetypes: Archetypes, slot: Slot, seen: JsonValue | undefined, change: (value: JsonValue | undefined) => JsonValue | undefined): WholeEdit {
  const next = change(seen);
  return {
    apply: (content) => {
      if (Object.hasOwn(content.values ?? {}, slot)) return changeSlot(content, slot, (own) => change(own) ?? own);
      const first = change(undefined);
      return first === undefined ? content : startSlot(id, content, archetypes, slot, first);
    },
    removes: next === undefined ? new Set() : wholeEdit(id, archetypes, slot, seen, next).removes,
  };
}
