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
 * Whether the explorer beside the editor is hidden, so the open document has the whole width, and the key that hides
 * and shows it.
 *
 * @packageDocumentation
 */

import { useSyncExternalStore } from "react";

/**
 * Where this browser remembers that the person hid the explorer. It belongs to the person who signed in last, so the
 * next person on the same browser starts with it shown.
 */
export const SIDEBAR_HIDDEN_KEY = "parison.sidebar.hidden";

/** Whoever follows the state. */
const listeners = new Set<() => void>();

/** The state when the browser keeps nothing, so the toggle still works until the page is left. */
let fallback = false;

/**
 * Reads whether the explorer is hidden in this browser.
 *
 * @returns `true` when the person hid it; without storage, whether it was hidden on this page
 */
export function explorerHidden(): boolean {
  try {
    return window.localStorage.getItem(SIDEBAR_HIDDEN_KEY) === "true";
  } catch {
    return fallback;
  }
}

/**
 * Hides or shows the explorer and remembers it in this browser, across reloads.
 *
 * @param hidden - `true` to hide it
 */
export function setExplorerHidden(hidden: boolean): void {
  try {
    if (hidden) {
      window.localStorage.setItem(SIDEBAR_HIDDEN_KEY, "true");
    } else {
      window.localStorage.removeItem(SIDEBAR_HIDDEN_KEY);
    }
  } catch {
    // Without storage the choice still holds until the page is left.
    fallback = hidden;
  }
  listeners.forEach((listener) => listener());
}

/**
 * Follows whether the explorer is hidden; the component renders again when it changes.
 *
 * @example
 * ```tsx
 * const hidden = useExplorerHidden();
 * return hidden ? <ShowButton onClick={() => setExplorerHidden(false)} /> : <Explorer />;
 * ```
 *
 * @returns `true` while it is hidden
 */
export function useExplorerHidden(): boolean {
  return useSyncExternalStore(
    (listener) => {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
    explorerHidden,
    () => false,
  );
}

/**
 * Tells whether a key event is the one that hides and shows the explorer: Ctrl+B, or Command+B on Apple platforms, as
 * in the code editors people know.
 *
 * @remarks
 * A key a view already took, a key in rich text (where it means bold) and the key with Shift or Alt are not it, so a
 * view can claim the key for itself and the browser's Ctrl+Shift+B stays the browser's.
 *
 * @param event - the key event
 * @returns `true` when it toggles the explorer
 */
export function isExplorerKey(event: Pick<KeyboardEvent, "key" | "ctrlKey" | "metaKey" | "altKey" | "shiftKey" | "defaultPrevented" | "isComposing" | "target">): boolean {
  if (event.defaultPrevented || event.isComposing || event.altKey || event.shiftKey || !(event.ctrlKey || event.metaKey)) {
    return false;
  }
  if (event.key.toLowerCase() !== "b") {
    return false;
  }
  const target = event.target;
  return !(target instanceof HTMLElement && target.isContentEditable);
}
