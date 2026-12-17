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
 * The inheritance controls of a value a section replaces whole, such as the look, the portraits or the daily routine:
 * the section shows the value the document resolves to, edits it only while it is the document's own or nothing is
 * inherited, and stores every change through the safety net.
 *
 * @packageDocumentation
 */

import { customize, reset, resolve } from "../model/inheritance.ts";
import type { JsonValue, Slot } from "../model/inheritance.ts";
import { useGuardedChange } from "./guarded.ts";
import type { SlotLineProps } from "./Inherited.tsx";
import { sectionMessages } from "./messages.ts";
import type { Place } from "./model/guard.ts";
import { slotState } from "./model/slots.ts";
import type { SlotState } from "./model/slots.ts";
import { partEdit, wholeEdit } from "./model/whole.ts";
import { archetypeName } from "./section.ts";
import type { SectionProps } from "./section.ts";

/** A whole value as its section works with it. */
export interface WholeSlot {
  /** Where the value comes from. */
  readonly state: SlotState;
  /** The value the document resolves to, its own or inherited; `undefined` when no document of the chain holds one. */
  readonly value: JsonValue | undefined;
  /** Whether the section only shows the value: the person may not change the document, or the value is inherited. */
  readonly readOnly: boolean;
  /**
   * Stores the next value, built from {@link WholeSlot.value}; what the person removed from it goes without a
   * question, anything else that would go asks first.
   *
   * @param next - the next value
   * @returns whether it was stored; `false` when the person declined the question or nothing changed
   */
  readonly replace: (next: JsonValue) => Promise<boolean>;
  /**
   * Stores a change of one part of the value, made from the value as it is when the change is stored, so what someone
   * else changed meanwhile stays.
   *
   * @param update - makes the next value from the stored one, or from `undefined` when there is none;
   *   `undefined` starts none
   * @returns whether it was stored; `false` when the person declined the question or nothing changed
   */
  readonly change: (update: (value: JsonValue | undefined) => JsonValue | undefined) => Promise<boolean>;
  /** The properties of the line saying where the value comes from, with "Customize" or "Use the archetype's again". */
  readonly line: SlotLineProps;
}

/**
 * Returns a whole value of the open document with its inheritance controls.
 *
 * @param props - the section's document, archetypes and access
 * @param slot - the slot
 * @param label - the undo label of an edit
 * @param describe - names a place for the question before something goes, such as "a part of the look"
 * @returns the value, its state and its controls
 */
export function useWholeSlot(props: SectionProps, slot: Slot, label: string, describe: (place: Place) => string): WholeSlot {
  const { id, handle, resolution, archetypes } = props;
  const t = sectionMessages.useT();
  const guarded = useGuardedChange();
  const state = slotState(id, handle.content, resolution, archetypes.lookup, slot);
  const value = resolution.values[slot];
  const replace = (next: JsonValue): Promise<boolean> => {
    const edit = wholeEdit(id, archetypes.lookup, slot, value, next);
    return guarded(handle, edit.apply, { label, removes: edit.removes, describe });
  };
  const change = (update: (current: JsonValue | undefined) => JsonValue | undefined): Promise<boolean> => {
    const edit = partEdit(id, archetypes.lookup, slot, value, update);
    return guarded(handle, edit.apply, { label, removes: edit.removes, describe });
  };
  const line: SlotLineProps = {
    state,
    nameOf: (archetype) => archetypeName(archetypes, archetype, t("inherit.archetype")),
    readOnly: props.readOnly,
    onCustomize: () => void guarded(handle, (current) => customize(current, resolve(id, current, archetypes.lookup), slot), { label: t("inherit.customize"), describe }),
    onReset: () => void guarded(handle, (current) => reset(current, slot), { label, describe }),
  };
  return { state, value, readOnly: props.readOnly || state.kind === "inherited", replace, change, line };
}
