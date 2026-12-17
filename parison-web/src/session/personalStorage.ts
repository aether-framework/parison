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
 * What the browser keeps of one person's work in the projects — open tabs, the preview tab, pinned tabs, the tree's
 * open folders, whether the explorer is hidden — and that a different person signing in on the same browser does not inherit.
 *
 * @packageDocumentation
 */

/** The browser entry that names the person whose work the entries below belong to. */
const OWNER_KEY = "parison.workspaceOwner";

/**
 * The prefixes of the entries that belong to the person who signed in last: one entry per project, and the one entry
 * that says the explorer is hidden.
 */
export const PERSONAL_PREFIXES: readonly string[] = Object.freeze([
  "parison.tabs.",
  "parison.previewTab.",
  "parison.pinnedTabs.",
  "parison.tree.collapsed.",
  "parison.sidebar.",
]);

/**
 * Makes the browser's entries of work in the projects the given person's: when someone else signed in last, their
 * open tabs, preview tab, pinned tabs, open folders and hidden explorer are forgotten first, so nobody opens into another person's work.
 *
 * @remarks
 * Called before the shell shows a signed-in person, so no screen reads the entries of the person before. The same
 * person signing in again keeps them. Without storage nothing is kept, so nothing is to forget.
 *
 * @example
 * ```ts
 * adoptWorkspace("mara"); // after erik worked in this browser: erik's tabs are gone
 * ```
 *
 * @param username - the person who is signed in now
 */
export function adoptWorkspace(username: string): void {
  try {
    const storage = window.localStorage;
    if (storage.getItem(OWNER_KEY) === username) {
      return;
    }
    const stale: string[] = [];
    for (let index = 0; index < storage.length; index += 1) {
      const key = storage.key(index);
      if (key !== null && PERSONAL_PREFIXES.some((prefix) => key.startsWith(prefix))) {
        stale.push(key);
      }
    }
    stale.forEach((key) => storage.removeItem(key));
    storage.setItem(OWNER_KEY, username);
  } catch {
    // Without storage nothing was kept.
  }
}
