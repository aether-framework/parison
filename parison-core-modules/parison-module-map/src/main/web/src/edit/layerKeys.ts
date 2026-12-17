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
 * Tiled's layer keys wherever the map editor has the focus: Ctrl+Shift+N a new tile layer above the active one,
 * Ctrl+Shift+D a copy of the active layer, Ctrl+Shift+Up and Down raise and lower it.
 *
 * @remarks
 * Chrome keeps Ctrl+Shift+N for a private window and never hands it to a page, so Alt+Shift+N does the same there;
 * the key sheet and the menu name both.
 *
 * @packageDocumentation
 */

import type { LayerActions } from "./layers.ts";

/** The modifier keys and the key of a key press. */
interface KeyPress {
  /** Ctrl. */
  readonly ctrlKey: boolean;
  /** ⌘. */
  readonly metaKey: boolean;
  /** Shift. */
  readonly shiftKey: boolean;
  /** Alt. */
  readonly altKey: boolean;
  /** The key. */
  readonly key: string;
  /** The physical key, which stays `KeyN` with Alt on a Mac, where the key is a special character. */
  readonly code?: string;
}

/**
 * Answers a layer key of Tiled.
 *
 * @param event - the key press
 * @param actions - the layer actions
 * @param activeLayer - the active layer
 * @returns `true` when the key was a layer key and was answered
 */
export function layerKey(event: KeyPress, actions: LayerActions, activeLayer: string | null): boolean {
  const ctrl = (event.ctrlKey || event.metaKey) && event.shiftKey && !event.altKey;
  const alt = event.altKey && event.shiftKey && !event.ctrlKey && !event.metaKey;
  const letter = event.code?.startsWith("Key") === true ? event.code.slice(3).toLowerCase() : event.key.toLowerCase();
  if ((ctrl || alt) && letter === "n") {
    actions.add("TILES", activeLayer);
    return true;
  }
  if (!ctrl || activeLayer === null) {
    return false;
  }
  if (letter === "d") {
    void actions.duplicate(activeLayer);
    return true;
  }
  if (event.key === "ArrowUp") {
    actions.raise(activeLayer);
    return true;
  }
  if (event.key === "ArrowDown") {
    actions.lower(activeLayer);
    return true;
  }
  return false;
}
