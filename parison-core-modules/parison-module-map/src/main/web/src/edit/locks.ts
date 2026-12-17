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
 * Locking and unlocking layers in the map itself, for everyone: written into the head as a step of the person's undo,
 * shown as saving until the server confirmed it, taken back with a sentence when the server refuses it, and read again
 * when someone else changes the head.
 *
 * @packageDocumentation
 */

import { useConfirm, useLiveResync } from "@parison/module-sdk";
import type { DocumentParts } from "@parison/module-sdk";
import { useCallback, useEffect, useMemo, useRef } from "react";

import { messages } from "../messages.ts";
import { walkLayers } from "../model/head.ts";
import type { MapHeadJson } from "../model/head.ts";
import { layerName } from "../view/inspector/describe.ts";
import type { LayerActions } from "./layers.ts";

/** What {@link useLayerLocks} gives the view. */
export interface LayerLocks {
  /**
   * Locks or unlocks a layer for everyone; the first unlock in a view asks first. `null` for those who may not change
   * the map.
   */
  readonly lockLayer: ((layerId: string, locked: boolean) => void) | null;
  /** Whether a change of the head waits for the server. */
  readonly pending: boolean;
}

/**
 * Locks and unlocks layers in the map's head, and keeps the head in step with the server.
 *
 * @param parts - the view's document in parts
 * @param head - the map's head as read
 * @param actions - the layer actions that write the lock
 * @returns the lock action and whether a change is still saving
 */
export function useLayerLocks(parts: DocumentParts<unknown, never>, head: MapHeadJson, actions: LayerActions): LayerLocks {
  const t = messages.useT();
  const confirm = useConfirm();
  const { refresh } = parts;
  const asked = useRef(false);
  const headRef = useRef(head);
  useEffect(() => {
    headRef.current = head;
  });

  // Someone else saved the head, a lock or anything else in it: read it again.
  useLiveResync((keys) => {
    if (keys === null || keys.includes("@head")) {
      void refresh();
    }
  });

  const { set } = actions;
  const lockLayer = useCallback(
    async (layerId: string, locked: boolean): Promise<void> => {
      const layer = walkLayers(headRef.current.layers).find((entry) => entry.layer.id === layerId)?.layer;
      const name = layer === undefined ? layerId : layerName(t, layer);
      if (!locked && !asked.current) {
        const agreed = await confirm({
          title: t("edit.lock.confirmTitle", { layer: name }),
          description: t("edit.lock.confirmText", { layer: name }),
          confirmLabel: t("edit.lock.confirm"),
        });
        if (!agreed) {
          return;
        }
        asked.current = true;
      }
      set(layerId, { locked });
    },
    [confirm, set, t],
  );

  return useMemo(() => ({ lockLayer: actions.canEdit ? (layerId: string, locked: boolean) => void lockLayer(layerId, locked) : null, pending: actions.pending }), [actions.canEdit, lockLayer, actions.pending]);
}
