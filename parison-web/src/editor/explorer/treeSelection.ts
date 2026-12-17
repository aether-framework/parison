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
 * The explorer's selection worked out without React: which rows are selected, as in a file manager or an editor's
 * explorer, and how a click or a key changes that.
 *
 * @remarks
 * Folders, documents and files can be selected (keys `f:`, `d:` and `k:`); the rows that only group or count
 * (content areas, document types, the quiet "other documents" line) cannot. A range runs in the order the rows are
 * shown, from the anchor, the row last selected on its own or toggled, to the row asked for.
 *
 * @packageDocumentation
 */

/** Which rows are selected, and where a range starts. */
export interface TreeSelection {
  /** The keys of the selected rows. */
  readonly keys: ReadonlySet<string>;
  /** The row a range starts from; `null` before anything was selected. */
  readonly anchor: string | null;
}

/** Nothing selected. */
export const NO_SELECTION: TreeSelection = Object.freeze({ keys: new Set<string>(), anchor: null });

/**
 * Tells whether a row can be selected: a folder, a document or a file.
 *
 * @param key - the row's key
 * @returns `true` for `f:`, `d:` and `k:` keys
 */
export function isSelectable(key: string): boolean {
  return key.startsWith("f:") || key.startsWith("d:") || key.startsWith("k:");
}

/**
 * Selects one row alone, as a plain click or a plain arrow key does.
 *
 * @param key - the row
 * @returns the selection; nothing when the row cannot be selected
 */
export function selectOnly(key: string): TreeSelection {
  return isSelectable(key) ? { keys: new Set([key]), anchor: key } : NO_SELECTION;
}

/**
 * Adds a row to the selection or takes it out, as Ctrl+click (⌘+click) and Ctrl+Space do; the row becomes the anchor.
 *
 * @example
 * ```ts
 * toggleKey(selectOnly("d:cave"), "d:grove").keys; // Set { "d:cave", "d:grove" }
 * ```
 *
 * @param selection - the selection before
 * @param key - the row
 * @returns the selection after; unchanged when the row cannot be selected
 */
export function toggleKey(selection: TreeSelection, key: string): TreeSelection {
  if (!isSelectable(key)) {
    return selection;
  }
  const keys = new Set(selection.keys);
  if (keys.has(key)) {
    keys.delete(key);
  } else {
    keys.add(key);
  }
  return { keys, anchor: key };
}

/**
 * Selects the rows from the anchor to a row, in the order shown, as Shift+click and Shift+Arrow do; the anchor stays.
 *
 * @remarks
 * Rows that cannot be selected inside the range are left out. Without an anchor, or with one no longer shown, the
 * range starts at the row itself.
 *
 * @example
 * ```ts
 * selectRange(selectOnly("d:a"), "d:c", ["d:a", "d:b", "d:c", "d:d"]).keys; // Set { "d:a", "d:b", "d:c" }
 * ```
 *
 * @param selection - the selection before
 * @param key - the row the range ends at
 * @param order - the keys of the rows shown, in order
 * @returns the selection after
 */
export function selectRange(selection: TreeSelection, key: string, order: readonly string[]): TreeSelection {
  const end = order.indexOf(key);
  if (end < 0) {
    return selection;
  }
  const anchor = selection.anchor !== null && order.includes(selection.anchor) ? selection.anchor : key;
  const start = order.indexOf(anchor);
  const [from, to] = start <= end ? [start, end] : [end, start];
  return { keys: new Set(order.slice(from, to + 1).filter(isSelectable)), anchor };
}

/**
 * Selects every row shown that can be selected, as Ctrl+A (⌘A) does.
 *
 * @param order - the keys of the rows shown, in order
 * @param anchor - the row the person is on, which becomes the anchor
 * @returns the selection
 */
export function selectAll(order: readonly string[], anchor: string | null): TreeSelection {
  const keys = new Set(order.filter(isSelectable));
  return { keys, anchor: anchor !== null && keys.has(anchor) ? anchor : (order.find(isSelectable) ?? null) };
}

/**
 * Leaves out of a selection the rows that are gone, after a deletion or a change of the tree.
 *
 * @param selection - the selection
 * @param existing - the keys of every row of the tree, shown or inside a closed folder
 * @returns the selection, the same object when nothing is gone
 */
export function pruneSelection(selection: TreeSelection, existing: ReadonlySet<string>): TreeSelection {
  if ([...selection.keys].every((key) => existing.has(key))) {
    return selection;
  }
  const keys = new Set([...selection.keys].filter((key) => existing.has(key)));
  return { keys, anchor: selection.anchor !== null && existing.has(selection.anchor) ? selection.anchor : null };
}

/**
 * Leaves out the rows that sit inside a selected folder, since they go wherever their folder goes.
 *
 * @example
 * ```ts
 * topmost(["f:son", "d:cave", "d:grove"], (key) => (key === "d:cave" ? ["f:son"] : [])); // ["f:son", "d:grove"]
 * ```
 *
 * @param keys - the selected rows
 * @param ancestors - the keys of the folders above a row
 * @returns the rows no other selected row holds, in the order given
 */
export function topmost(keys: Iterable<string>, ancestors: (key: string) => readonly string[]): string[] {
  const all = [...keys];
  const chosen = new Set(all);
  return all.filter((key) => !ancestors(key).some((above) => chosen.has(above)));
}

/**
 * What a click on a row asks of the selection, from the keys held down.
 *
 * - `range`: Shift, the rows from the anchor to this one.
 * - `toggle`: Ctrl or ⌘, this row in or out.
 * - `only`: no key, this row alone, and it opens.
 */
export type ClickIntent = "only" | "toggle" | "range";

/**
 * Reads what a click on a row asks of the selection.
 *
 * @param keys - the keys held down during the click
 * @returns the intent
 */
export function clickIntent(keys: { readonly shiftKey: boolean; readonly ctrlKey: boolean; readonly metaKey: boolean }): ClickIntent {
  if (keys.shiftKey) {
    return "range";
  }
  return keys.ctrlKey || keys.metaKey ? "toggle" : "only";
}
