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
 * Changes an editor writes into the map's head: a layer's lock, the one layer setting that decides whether a layer
 * can be painted.
 *
 * @remarks
 * The head is changed in the form the server stores it, so nothing else in it is touched: the layer is found by its
 * stable id at any depth of groups, and `locked` is always written, `false` included, as the server's codec requires.
 *
 * @packageDocumentation
 */

import { walkLayers } from "../model/head.ts";
import type { LayerJson, MapHeadJson } from "../model/head.ts";

/**
 * Returns the stored head with one layer locked or unlocked.
 *
 * @param head - the head as stored
 * @param layerId - the layer's stable id
 * @param locked - whether it is locked
 * @returns the new head, or the same head when the layer is not in it
 */
export function withLayerLocked(head: unknown, layerId: string, locked: boolean): unknown {
  if (typeof head !== "object" || head === null) {
    return head;
  }
  const record = head as Readonly<Record<string, unknown>>;
  const layers = record["layers"];
  if (!Array.isArray(layers)) {
    return head;
  }
  const [changed, next] = lockIn(layers, layerId, locked);
  return changed ? { ...record, layers: next } : head;
}

/**
 * Locks or unlocks a layer in a list of stored layers, looking into groups.
 *
 * @param layers - the stored layers
 * @param layerId - the layer
 * @param locked - whether it is locked
 * @returns whether it was found, and the new list
 */
function lockIn(layers: readonly unknown[], layerId: string, locked: boolean): readonly [boolean, unknown[]] {
  let found = false;
  const next = layers.map((layer) => {
    if (found || typeof layer !== "object" || layer === null) {
      return layer;
    }
    const record = layer as Readonly<Record<string, unknown>>;
    if (record["id"] === layerId) {
      found = true;
      // The server's layer codec requires the field, so an unlock writes `false` rather than leaving it out.
      return { ...record, locked };
    }
    const children = record["layers"];
    if (Array.isArray(children)) {
      const [inner, list] = lockIn(children, layerId, locked);
      if (inner) {
        found = true;
        return { ...record, layers: list };
      }
    }
    return layer;
  });
  return [found, next];
}

/**
 * Returns whether a layer can be painted: it is a tile layer that neither it nor a group around it locks.
 *
 * @param head - the map's head
 * @param layerId - the layer
 * @returns the layer and the lock that holds it (its own or a group's), or `null` when there is no such layer
 */
export function lockOf(head: MapHeadJson, layerId: string): { readonly layer: LayerJson; readonly lockedBy: LayerJson | null } | null {
  const entries = walkLayers(head.layers);
  const byId = new Map(entries.map((entry) => [entry.layer.id, entry]));
  const entry = byId.get(layerId);
  if (entry === undefined) {
    return null;
  }
  let lockedBy: LayerJson | null = entry.layer.locked ? entry.layer : null;
  for (let parent = entry.parent; parent !== null && lockedBy === null; parent = byId.get(parent)?.parent ?? null) {
    const group = byId.get(parent)?.layer;
    if (group?.locked === true) {
      lockedBy = group;
    }
  }
  return { layer: entry.layer, lockedBy };
}
