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
 * The layer tree as the layers panel walks it: rows the topmost first, folded groups, layers of objects and data,
 * and the settings that show one layer only.
 *
 * @packageDocumentation
 */

import type { LayerJson } from "../../model/head.ts";
import { walkLayers } from "../../model/head.ts";
import type { LayerSettings } from "../../model/scene.ts";

/** A row of the tree. */
export interface Row {
  /** The layer. */
  readonly layer: LayerJson;
  /** Its depth. */
  readonly depth: number;
  /** The group it is in, or `null`. */
  readonly parent: string | null;
}

/**
 * Lists layers the topmost first, each group before its layers, leaving out what folded groups hold.
 *
 * @param layers - the layers, bottom first
 * @param folded - the ids of folded groups
 * @param depth - the depth of these layers
 * @param parent - their group, or `null`
 * @returns the rows
 */
export function treeRows(layers: readonly LayerJson[], folded: ReadonlySet<string>, depth = 0, parent: string | null = null): Row[] {
  return [...layers]
    .reverse()
    .flatMap((layer) => [{ layer, depth, parent }, ...(folded.has(layer.id) ? [] : treeRows(layer.layers, folded, depth + 1, layer.id))]);
}

/**
 * Returns whether a layer is one people who look rather than build rarely need: objects and data.
 *
 * @param layer - the layer
 * @returns `true` for an object or data layer
 */
export function technicalLayer(layer: LayerJson): boolean {
  return layer.kind === "objects" || layer.kind === "data";
}

/**
 * Returns the settings that show one layer only: it, the groups it is in and what it holds.
 *
 * @param layers - the top layers
 * @param id - the layer to show
 * @param current - the settings now
 * @returns the settings
 */
export function soloSettings(layers: readonly LayerJson[], id: string, current: LayerSettings): LayerSettings {
  const all = walkLayers(layers);
  const parents = new Map(all.map((entry) => [entry.layer.id, entry.parent]));
  const keep = new Set<string>();
  for (let at: string | null | undefined = id; at !== null && at !== undefined; at = parents.get(at)) {
    keep.add(at);
  }
  const inside = (layerId: string): boolean => {
    for (let at: string | null | undefined = parents.get(layerId); at !== null && at !== undefined; at = parents.get(at)) {
      if (at === id) {
        return true;
      }
    }
    return false;
  };
  const visible = new Map<string, boolean>();
  for (const { layer } of all) {
    const show = keep.has(layer.id) || inside(layer.id);
    if (show !== layer.visible) {
      visible.set(layer.id, show);
    }
  }
  return { ...current, visible };
}


/** Where on a row a dragged layer is dropped: above it, below it, or into it, for a group. */
export type DropZone = "above" | "below" | "into";

/**
 * Returns where a dragged layer lands when dropped on a row, as a place in the stored tree.
 *
 * @remarks
 * The rows show the topmost layer first, the stored lists keep the bottom first. Above a row is the next index in its
 * list, below it the same index; below a group that shows what it holds is the top of that group. The index is
 * counted in the list without the dragged layer, as moving takes it out first. A group is never dropped into itself
 * or into a group it holds.
 *
 * @param layers - the map's layers, bottom first
 * @param dragged - the dragged layer's id
 * @param target - the row's layer id
 * @param zone - where on the row
 * @param folded - the folded groups
 * @returns the place, or `null` when the drop is not possible or changes nothing
 */
export function dropPlace(layers: readonly LayerJson[], dragged: string, target: string, zone: DropZone, folded: ReadonlySet<string>): { readonly parent: string | null; readonly index: number } | null {
  const all = walkLayers(layers);
  const byId = new Map(all.map((entry) => [entry.layer.id, entry]));
  const source = byId.get(dragged);
  const row = byId.get(target);
  if (source === undefined || row === undefined || dragged === target) {
    return null;
  }
  // Nothing goes into the dragged layer itself or anything it holds.
  for (let at: string | null = row.layer.id; at !== null; at = byId.get(at)?.parent ?? null) {
    if (at === dragged) {
      return null;
    }
  }
  const listOf = (parent: string | null): readonly LayerJson[] => (parent === null ? layers : (byId.get(parent)?.layer.layers ?? []));
  let parent: string | null;
  let index: number;
  if (zone === "into" && row.layer.kind === "group") {
    parent = row.layer.id;
    index = row.layer.layers.length;
  } else if (zone === "below" && row.layer.kind === "group" && !folded.has(row.layer.id) && row.layer.layers.length > 0) {
    parent = row.layer.id;
    index = row.layer.layers.length;
  } else {
    parent = row.parent;
    const at = listOf(parent).findIndex((layer) => layer.id === target);
    index = zone === "above" ? at + 1 : at;
  }
  const from = listOf(source.parent).findIndex((layer) => layer.id === dragged);
  if (source.parent === parent) {
    if (from < index) {
      index -= 1;
    }
    if (from === index) {
      return null;
    }
  }
  return { parent, index };
}
