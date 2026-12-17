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
 * The tab row of a project's editor, worked out without React: which tabs are open and which one is the preview.
 *
 * @packageDocumentation
 */

/** What the key of a place's tab starts with, so it never collides with a document id. */
export const PLACE_PREFIX = "place:";

/**
 * Tells whether a tab key names a place rather than a document.
 *
 * @param key - the key
 * @returns `true` for a place
 */
export function isPlaceKey(key: string): boolean {
  return key.startsWith(PLACE_PREFIX);
}

/**
 * The open tabs of a project and which of them is the preview tab.
 */
export interface TabRow {
  /** The keys of the open tabs, in order: document ids and place keys. */
  readonly tabs: readonly string[];
  /** The key of the place in the preview tab, which the next place replaces; `null` for none. */
  readonly preview: string | null;
}

/**
 * Brings a document or a place to the front of the tab row.
 *
 * @remarks
 * A key with a tab keeps it, and the row stays as it is. A document gets a tab of its own at the end. A place takes
 * the preview tab: it replaces the place previewed before, at that place's position, or else gets a tab at the end,
 * and becomes the preview itself; a place the person kept is not the preview and is never replaced.
 *
 * @example
 * ```ts
 * bringToFront({ tabs: ["d1", "place:members"], preview: "place:members" }, "place:languages");
 * // { tabs: ["d1", "place:languages"], preview: "place:languages" }
 * bringToFront({ tabs: ["d1", "place:members"], preview: null }, "place:languages");
 * // { tabs: ["d1", "place:members", "place:languages"], preview: "place:languages" }
 * ```
 *
 * @param row - the tabs and the preview now
 * @param key - the document id or place key that comes to the front
 * @returns the tabs and the preview after it
 */
export function bringToFront(row: TabRow, key: string): TabRow {
  if (row.tabs.includes(key)) {
    return row;
  }
  if (!isPlaceKey(key)) {
    return { tabs: [...row.tabs, key], preview: row.preview };
  }
  const replaced = row.preview !== null && row.tabs.includes(row.preview) ? row.preview : null;
  return { tabs: replaced === null ? [...row.tabs, key] : row.tabs.map((id) => (id === replaced ? key : id)), preview: key };
}

/**
 * Which tabs a menu entry of a tab closes besides the tab itself: every other tab, those before or after it, the tabs
 * without unsaved changes, or all of them.
 */
export type CloseScope = "others" | "left" | "right" | "saved" | "all";

/**
 * Why closing several tabs would close nothing, so the menu entry can say so: `"none"` when there are no such tabs,
 * `"pinned"` when every such tab is pinned, `"unsaved"` when every such tab that is not pinned has unsaved changes.
 */
export type NothingToClose = "none" | "pinned" | "unsaved";

/**
 * The tabs a scope looks at, before pinned tabs and unsaved changes count.
 *
 * @param tabs - the keys of the open tabs, in order
 * @param target - the tab whose menu was opened
 * @param scope - which tabs to close
 * @returns the keys, in the row's order
 */
function candidatesOf(tabs: readonly string[], target: string, scope: CloseScope): string[] {
  const index = tabs.indexOf(target);
  switch (scope) {
    case "others":
      return tabs.filter((key) => key !== target);
    case "left":
      return index < 0 ? [] : tabs.slice(0, index);
    case "right":
      return index < 0 ? [] : tabs.slice(index + 1);
    case "saved":
    case "all":
      return [...tabs];
  }
}

/**
 * Works out which tabs closing several tabs closes, in the row's order.
 *
 * @remarks
 * Closing several tabs never closes a pinned one: pinning is how a person keeps a tab through "close others" and
 * "close all". A pinned tab still closes on its own. "Close saved" leaves every tab with unsaved changes, so it never
 * needs to ask.
 *
 * @example
 * ```ts
 * tabsToClose(["d1", "d2", "d3"], new Set(["d1"]), "d2", "others", () => false); // ["d3"]
 * tabsToClose(["d1", "d2", "d3"], new Set(), "d2", "left", () => false);         // ["d1"]
 * ```
 *
 * @param tabs - the keys of the open tabs, in order
 * @param pinned - the pinned tabs
 * @param target - the tab whose menu was opened
 * @param scope - which tabs to close
 * @param unsaved - tells whether a tab's document has unsaved changes
 * @returns the keys to close, in the row's order; empty when there is nothing to close
 */
export function tabsToClose(
  tabs: readonly string[],
  pinned: ReadonlySet<string>,
  target: string,
  scope: CloseScope,
  unsaved: (key: string) => boolean,
): string[] {
  return candidatesOf(tabs, target, scope).filter((key) => !pinned.has(key) && (scope !== "saved" || !unsaved(key)));
}

/**
 * Says why closing several tabs would close nothing.
 *
 * @example
 * ```ts
 * nothingToClose(["d1", "d2"], new Set(), "d1", "left", () => false);           // "none"
 * nothingToClose(["d1", "d2"], new Set(["d1"]), "d2", "left", () => false);     // "pinned"
 * nothingToClose(["d1", "d2"], new Set(), "d1", "saved", () => true);           // "unsaved"
 * ```
 *
 * @param tabs - the keys of the open tabs, in order
 * @param pinned - the pinned tabs
 * @param target - the tab whose menu was opened
 * @param scope - which tabs to close
 * @param unsaved - tells whether a tab's document has unsaved changes
 * @returns the reason, or `null` when at least one tab would close
 */
export function nothingToClose(
  tabs: readonly string[],
  pinned: ReadonlySet<string>,
  target: string,
  scope: CloseScope,
  unsaved: (key: string) => boolean,
): NothingToClose | null {
  if (tabsToClose(tabs, pinned, target, scope, unsaved).length > 0) {
    return null;
  }
  const candidates = candidatesOf(tabs, target, scope);
  if (candidates.length === 0) {
    return "none";
  }
  return candidates.every((key) => pinned.has(key)) ? "pinned" : "unsaved";
}

/**
 * The open tabs of a project in order, and the pinned ones among them in the order they were pinned.
 */
export interface PinnedRow {
  /** The keys of the open tabs, in order. */
  readonly tabs: readonly string[];
  /** The keys of the pinned tabs, in the order they were pinned. */
  readonly pinned: readonly string[];
}

/**
 * Pins a tab or unpins it, and moves it to where the pinned tabs end.
 *
 * @remarks
 * Pinned tabs stand at the start of the row. A tab that is pinned moves to the end of the pinned ones; a tab that is
 * unpinned moves to the start of the others, right after the pinned ones. Pinned keys without an open tab are dropped.
 *
 * @example
 * ```ts
 * pinTab({ tabs: ["d1", "d2", "d3"], pinned: ["d1"] }, "d3", true);        // { tabs: ["d1", "d3", "d2"], pinned: ["d1", "d3"] }
 * pinTab({ tabs: ["d1", "d3", "d2"], pinned: ["d1", "d3"] }, "d1", false); // { tabs: ["d3", "d1", "d2"], pinned: ["d3"] }
 * ```
 *
 * @param row - the open tabs and the pinned ones
 * @param key - the tab
 * @param pin - `true` to pin, `false` to unpin
 * @returns the row after it; the same row when nothing changes
 */
export function pinTab(row: PinnedRow, key: string, pin: boolean): PinnedRow {
  if (!row.tabs.includes(key) || row.pinned.includes(key) === pin) {
    return row;
  }
  const kept = row.pinned.filter((id) => id !== key && row.tabs.includes(id));
  const pinned = pin ? [...kept, key] : kept;
  const others = row.tabs.filter((id) => !pinned.includes(id) && id !== key);
  return { tabs: pin ? [...pinned, ...others] : [...pinned, key, ...others], pinned };
}

/**
 * Chooses the tab that comes to the front when tabs close: the nearest open tab after the one in front, else the
 * nearest before it.
 *
 * @example
 * ```ts
 * nextInFront(["d1", "d2", "d3", "d4"], new Set(["d2", "d3"]), "d2"); // "d4"
 * nextInFront(["d1", "d2", "d3"], new Set(["d2", "d3"]), "d3");       // "d1"
 * ```
 *
 * @param tabs - the keys of the open tabs, in order, before the close
 * @param closing - the tabs that close
 * @param active - the tab in front, if any
 * @returns the tab to bring to the front; `undefined` when the tab in front stays open or no tab is left
 */
export function nextInFront(tabs: readonly string[], closing: ReadonlySet<string>, active: string | undefined): string | undefined {
  if (active === undefined || !closing.has(active)) {
    return undefined;
  }
  const index = tabs.indexOf(active);
  const after = tabs.slice(index + 1).find((key) => !closing.has(key));
  return after ?? tabs.slice(0, Math.max(index, 0)).reverse().find((key) => !closing.has(key));
}
