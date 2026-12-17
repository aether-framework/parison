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
 * How a value slot stands for the editor: the document's own, inherited from an archetype, or not set anywhere, and
 * what a reset would bring back.
 *
 * @packageDocumentation
 */

import { reset, resolve } from "../../model/inheritance.ts";
import type { Archetypes, CharacterJson, JsonValue, Resolution, Slot } from "../../model/inheritance.ts";

/** Where a slot's effective value comes from. */
export type SlotState =
  | {
      /** The document holds the value itself. */
      readonly kind: "own";
      /** The value a reset would bring back from the archetypes, or `undefined` when they hold none. */
      readonly underneath: JsonValue | undefined;
      /** The archetype that value comes from, or `undefined`. */
      readonly underneathFrom: string | undefined;
    }
  | {
      /** The value comes from an archetype. */
      readonly kind: "inherited";
      /** The archetype holding it. */
      readonly from: string;
    }
  | {
      /** No document of the chain holds a value. */
      readonly kind: "none";
    };

/**
 * Tells how a slot stands.
 *
 * @param id - the document's id
 * @param content - the document's content
 * @param resolution - its resolution
 * @param archetypes - the project's archetypes
 * @param slot - the slot
 * @returns the slot's state
 */
export function slotState(id: string, content: CharacterJson, resolution: Resolution, archetypes: Archetypes, slot: Slot): SlotState {
  const from = resolution.valueFrom[slot];
  if (from === undefined) {
    return { kind: "none" };
  }
  if (from !== id) {
    return { kind: "inherited", from };
  }
  const beneath = resolve(id, reset(content, slot), archetypes);
  return { kind: "own", underneath: beneath.values[slot], underneathFrom: beneath.valueFrom[slot] };
}

/**
 * Gives a slot an own value where nothing is inherited, such as a first social profile. Whether something is
 * inherited is decided on the content as it is when the edit is stored, so a view that is behind never hides an
 * archetype's value.
 *
 * @param id - the document's id
 * @param content - the document's content
 * @param archetypes - the project's archetypes
 * @param slot - the slot
 * @param value - the value
 * @returns the content with the value; the same content when the slot already holds an own value or inherits one
 */
export function startSlot(id: string, content: CharacterJson, archetypes: Archetypes, slot: Slot, value: JsonValue): CharacterJson {
  const own = content.values ?? {};
  if (Object.hasOwn(own, slot) || resolve(id, content, archetypes).valueFrom[slot] !== undefined) {
    return content;
  }
  return { ...content, values: { ...own, [slot]: value } };
}

/**
 * Changes the own value of a slot; nothing happens while the slot is inherited, so an edit made on a stale view never
 * cuts the slot off from its archetype without a Customize.
 *
 * @param content - the document's content
 * @param slot - the slot
 * @param update - makes the next value from the own one
 * @returns the content with the next value; the same content when the slot holds no own value
 */
export function changeSlot(content: CharacterJson, slot: Slot, update: (own: JsonValue) => JsonValue): CharacterJson {
  const own = content.values ?? {};
  if (!Object.hasOwn(own, slot) || own[slot] === undefined) {
    return content;
  }
  const next = update(own[slot]);
  return next === own[slot] ? content : { ...content, values: { ...own, [slot]: next } };
}
