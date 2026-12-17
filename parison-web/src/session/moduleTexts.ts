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
 * What modules keep for the signed-in person in the browser: for all of their tabs, or for this one together with the
 * shell's own unsaved texts, so that signing out asks about both.
 *
 * @packageDocumentation
 */

import type { PersonalStorageOptions } from "@parison/module-sdk";
import { openPersonalStorage } from "@parison/module-sdk/host";

import { forgetText, keepsTextFor, keepText, keptNames, keptText, reminderName } from "./keptText.ts";

/** The beginning of the names of modules' texts among the texts of the tab. */
const MODULE = "module/";

/**
 * Presents the texts of this tab as a storage, with the keys the host gives to what modules keep.
 *
 * @param username - the person
 * @returns the storage
 */
function tabArea(username: string): Storage {
  const person = `parison.personal.${encodeURIComponent(username)}/`;
  const waiting = `${person}waiting/`;
  const note = `${person}note/`;
  const nameOf = (key: string): string =>
    key.startsWith(note) ? reminderName(MODULE + key.slice(note.length)) : MODULE + key.slice(waiting.length);
  const keys = (): string[] => (!keepsTextFor(username) ? [] : [
    ...keptNames(MODULE).map((name) => waiting + name.slice(MODULE.length)),
    ...keptNames(reminderName(MODULE)).map((name) => note + name.slice(reminderName(MODULE).length)),
  ]);
  const area = {
    get length() {
      return keys().length;
    },
    key: (index: number) => keys()[index] ?? null,
    getItem: (key: string) => (keepsTextFor(username) ? keptText(nameOf(key)) : null),
    setItem(key: string, value: string) {
      if (!keepsTextFor(username) || !keepText(nameOf(key), value)) {
        throw new DOMException("The browser does not keep the text", "QuotaExceededError");
      }
    },
    removeItem(key: string) {
      if (keepsTextFor(username)) {
        forgetText(nameOf(key));
      }
    },
  };
  // The personal storage reads and writes through these methods alone.
  return area as unknown as Storage;
}

/**
 * Opens what a module keeps for a person.
 *
 * @param browser - the storage the tabs share, or `null` when the browser blocks it
 * @param username - the person
 * @param module - the module's id
 * @param open - tells whether the person is not gone
 * @param options - how long entries stay and which of them wait for the server
 * @returns the place, or `null` when the browser keeps nothing
 */
export function moduleStorage(browser: Storage | null, username: string, module: string, open: () => boolean, options?: PersonalStorageOptions): Storage | null {
  const area = options?.lifetime === "tab" ? tabArea(username) : browser;
  return area === null ? null : openPersonalStorage(area, username, module, open, options);
}
