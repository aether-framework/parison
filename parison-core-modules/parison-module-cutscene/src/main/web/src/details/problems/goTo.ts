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
 * Takes the person to what is open or broken, with the keyboard.
 *
 * @packageDocumentation
 */

import type { Here } from "../../here/here.ts";

/** What takes the keyboard. */
const CONTROLS = "input, button, textarea, select, [role=combobox]";

/**
 * Moves the keyboard once what was asked for is drawn.
 *
 * @param find - finds the element
 */
export function focusSoon(find: () => HTMLElement | null | undefined): void {
  requestAnimationFrame(() => requestAnimationFrame(() => find()?.focus()));
}

/**
 * Moves the keyboard to a field of the step whose details are open, or to its row when there is no such field.
 *
 * @param step - the step
 * @param field - the field; absent for the step as a whole
 */
export function focusStep(step: string, field?: string): void {
  focusSoon(() => {
    const details = document.querySelector<HTMLElement>("[data-details]");
    const at = field === undefined ? null : (details?.querySelector<HTMLElement>(`[id$="-${CSS.escape(field)}"]`) ?? null);
    return (at?.matches(CONTROLS) === true ? at : at?.querySelector<HTMLElement>(CONTROLS)) ?? document.querySelector<HTMLElement>(`[data-step="${CSS.escape(step)}"]`) ?? details?.querySelector<HTMLElement>(CONTROLS);
  });
}

/**
 * Opens somebody in the cast, also when they were opened and folded away before.
 *
 * @param here - where the person is
 * @param member - their id in the cast
 */
export function goToPerson(here: Here, member: string): void {
  here.clear();
  requestAnimationFrame(() => {
    here.markPerson(member);
    focusSoon(() => document.querySelector<HTMLElement>(`[data-member="${CSS.escape(member)}"] :is(${CONTROLS})`));
  });
}
