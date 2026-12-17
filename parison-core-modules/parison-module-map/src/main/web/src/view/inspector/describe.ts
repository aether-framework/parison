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
 * What a cell holds, in words and as data: the tiles of the visible layers from the top down, the values of data
 * layers, and the objects there. The live region, the inspector and the status bar read the same answer.
 *
 * @packageDocumentation
 */

import type { Cell } from "../../render/geometry.ts";
import type { VariantSelection } from "../../render/layers/tiles.ts";
import type { ObjectHit } from "../../render/renderer.ts";
import type { LayerJson, MapHeadJson, TilesetJson } from "../../model/head.ts";
import { walkLayers } from "../../model/head.ts";
import { displayNameOf, humanize } from "../../model/objects.ts";
import type { MapObjectInfo } from "../../model/objects.ts";
import { layerVisible } from "../../model/scene.ts";
import type { LayerSettings } from "../../model/scene.ts";
import { tileOf } from "../../model/tiles.ts";
import type { TileRef } from "../../model/tiles.ts";
import type { MapT } from "../../messages.ts";
import type { LayerGrid } from "../content.ts";

/** One layer's content in a cell. */
export type CellLayer =
  | {
      /** A tile layer. */
      readonly kind: "tiles";
      /** The layer. */
      readonly layer: LayerJson;
      /** The tile. */
      readonly tile: TileRef;
    }
  | {
      /** A data layer. */
      readonly kind: "data";
      /** The layer. */
      readonly layer: LayerJson;
      /** The value. */
      readonly value: number;
      /** The value's name from the legend, or `null` when the legend does not name it. */
      readonly name: string | null;
    };

/** What a cell holds. */
export interface CellContent {
  /** The cell. */
  readonly cell: Cell;
  /** The layers with something in the cell, the topmost first. */
  readonly layers: readonly CellLayer[];
  /** The objects that meet the cell's middle, the topmost first. */
  readonly objects: readonly { readonly layer: LayerJson; readonly object: MapObjectInfo }[];
}

/**
 * Returns whether a layer and every group above it show, under the view's settings and the chosen variants.
 *
 * @param head - the map's head
 * @param settings - the view's settings
 * @param variants - the chosen variants, the bases filled in
 * @returns the ids of the layers that show
 */
export function shownLayers(head: MapHeadJson, settings: LayerSettings, variants: VariantSelection): ReadonlySet<string> {
  const shown = new Set<string>();
  const byId = new Map<string, { layer: LayerJson; parent: string | null }>();
  for (const entry of walkLayers(head.layers)) {
    byId.set(entry.layer.id, entry);
  }
  for (const [id, entry] of byId) {
    let visible = true;
    let current: { layer: LayerJson; parent: string | null } | undefined = entry;
    let binding: LayerJson["variant"] = null;
    while (current !== undefined) {
      visible &&= layerVisible(current.layer, settings);
      binding ??= current.layer.variant;
      current = current.parent === null ? undefined : byId.get(current.parent);
    }
    if (visible && (binding === null || variants.get(binding.dimension) === binding.value)) {
      shown.add(id);
    }
  }
  return shown;
}

/**
 * Finds what a cell holds.
 *
 * @param head - the map's head
 * @param tilesets - the loaded tileset documents
 * @param cell - the cell
 * @param grids - the cells of a layer by id
 * @param shown - the layers that show
 * @param hits - the objects at the cell's middle, from the renderer
 * @param objectOf - looks up a loaded object
 * @returns what the cell holds
 */
export function cellContent(
  head: MapHeadJson,
  tilesets: ReadonlyMap<string, TilesetJson>,
  cell: Cell,
  grids: (layerId: string) => LayerGrid,
  shown: ReadonlySet<string>,
  hits: readonly ObjectHit[],
  objectOf: (layerId: string, id: string) => MapObjectInfo | undefined,
): CellContent {
  const layers: CellLayer[] = [];
  const byId = new Map<string, LayerJson>();
  for (const { layer } of walkLayers(head.layers)) {
    byId.set(layer.id, layer);
    if (!shown.has(layer.id)) {
      continue;
    }
    if (layer.kind === "tiles") {
      const value = grids(layer.id).cell(cell.x, cell.y);
      const tile = value === null ? null : tileOf(head, tilesets, value);
      if (tile !== null) {
        layers.unshift({ kind: "tiles", layer, tile });
      }
    } else if (layer.kind === "data" && layer.spec !== null) {
      const sub = layer.spec.subdivision;
      const value = grids(layer.id).cell(cell.x * sub, cell.y * sub);
      if (value !== null && value !== 0) {
        const entry = layer.spec.legend.find((candidate) => candidate.value === value);
        layers.unshift({ kind: "data", layer, value, name: entry === undefined || entry.name === "" ? null : entry.name });
      }
    }
  }
  const objects: { layer: LayerJson; object: MapObjectInfo }[] = [];
  for (const hit of hits) {
    const layer = byId.get(hit.layerId);
    const object = objectOf(hit.layerId, hit.object.id);
    if (layer !== undefined && object !== undefined) {
      objects.push({ layer, object });
    }
  }
  return { cell, layers, objects };
}

/**
 * Names a tile in words: its tileset, its local id and its class.
 *
 * @param t - the strings
 * @param tile - the tile
 * @returns the words
 */
export function tileWords(t: MapT, tile: TileRef): string {
  const className = tile.tile?.type ?? "";
  const tileset = humanize(tile.tilesetName);
  return className === ""
    ? t("describe.tile", { tileset, id: tile.localId })
    : t("describe.tileClass", { tileset, id: tile.localId, className: humanize(className) });
}

/**
 * Names an object in words for people: its display name or its name made readable, and its class, or its shape when
 * it has no name.
 *
 * @param t - the strings
 * @param object - the object
 * @param classLabel - the name people read for a class, such as a contributed kind's; the class made readable by default
 * @returns the words
 */
export function objectWords(t: MapT, object: MapObjectInfo, classLabel: (className: string) => string = humanize): string {
  const shape = t(`inspector.shapes.${object.gid !== 0 ? "tile" : object.shape}`);
  const name = displayNameOf(object) ?? t("inspector.unnamedObject", { shape });
  return object.type === undefined ? name : t("describe.object", { name, className: classLabel(object.type) });
}

/**
 * Names a layer, or says it has no name.
 *
 * @param t - the strings
 * @param layer - the layer
 * @returns the name
 */
export function layerName(t: MapT, layer: LayerJson): string {
  return layer.name === "" ? t("layers.unnamed") : layer.name;
}

/**
 * Says what a cell holds, for the live region: its place, the topmost tiles, data values and objects.
 *
 * @param t - the strings
 * @param content - what the cell holds, or `null` outside the map
 * @param cell - the cell asked about
 * @param full - whether to name every layer; the topmost three otherwise
 * @returns the sentence
 */
export function describeCell(t: MapT, content: CellContent | null, cell: Cell | null, full: boolean): string {
  if (cell === null || content === null) {
    return t("describe.outside");
  }
  const parts = [t("describe.cell", { x: cell.x, y: cell.y })];
  const layers = full ? content.layers : content.layers.slice(0, 3);
  if (layers.length === 0 && content.objects.length === 0) {
    parts.push(t("describe.empty"));
  }
  for (const entry of layers) {
    if (entry.kind === "tiles") {
      parts.push(t("describe.layer", { layer: layerName(t, entry.layer), tile: tileWords(t, entry.tile) }));
    } else {
      parts.push(t("describe.data", { layer: layerName(t, entry.layer), value: entry.name ?? t("data.unnamed", { value: entry.value }) }));
    }
  }
  const objects = full ? content.objects : content.objects.slice(0, 3);
  if (objects.length > 0) {
    parts.push(t("describe.objects", { list: objects.map(({ object }) => objectWords(t, object)).join(", ") }));
  }
  return parts.join(" ");
}
