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
 * Which object layers hold markers and which draw the map with tile objects, for "Hide markers".
 *
 * @remarks
 * A map says nothing about it in its head, so the view learns it from the objects as they load: a layer with a tile
 * object (one that draws a tile, such as Starely's trees and houses) draws the map, and stays so even when most of its
 * objects are points, so trees and houses never disappear with the markers; a layer whose loaded objects are all
 * shapes, points or texts holds markers. A layer not seen yet is neither, and "Hide markers" leaves it alone.
 *
 * @packageDocumentation
 */

import type { LayerJson } from "../../model/head.ts";
import type { LayerSettings } from "../../model/scene.ts";

/** The object layers seen so far, by what they hold. */
export interface LayerKinds {
  /** The layers seen to draw the map with tile objects. */
  readonly art: readonly string[];
  /** The layers seen to hold markers only. */
  readonly markers: readonly string[];
}

/** No layer seen yet. */
export const NO_LAYER_KINDS: LayerKinds = Object.freeze({ art: Object.freeze([]), markers: Object.freeze([]) });

/**
 * Returns the kinds with what the loaded objects now say.
 *
 * @param kinds - the kinds seen so far
 * @param layers - the map's layers
 * @param objects - the loaded objects of a layer, with their `gid` (0 for an object that draws no tile)
 * @returns the kinds, the same object when nothing changed
 */
export function layerKindsOf(
  kinds: LayerKinds,
  layers: readonly LayerJson[],
  objects: (layerId: string) => Iterable<{ readonly gid: number }>,
): LayerKinds {
  const art = [...kinds.art];
  const markers = [...kinds.markers];
  let changed = false;
  for (const layer of layers) {
    if (layer.kind !== "objects" || art.includes(layer.id)) {
      continue;
    }
    let any = false;
    let tile = false;
    for (const object of objects(layer.id)) {
      any = true;
      if (object.gid !== 0) {
        tile = true;
        break;
      }
    }
    if (tile) {
      art.push(layer.id);
      const at = markers.indexOf(layer.id);
      if (at >= 0) {
        markers.splice(at, 1);
      }
      changed = true;
    } else if (any && !markers.includes(layer.id)) {
      markers.push(layer.id);
      changed = true;
    }
  }
  return changed ? { art, markers } : kinds;
}

/**
 * Returns settings with layers hidden: a layer the map shows gets a setting that hides it, and one the map hides loses
 * the setting that showed it.
 *
 * @param settings - the settings now
 * @param layers - the map's layers
 * @param ids - the layers to hide
 * @returns the settings
 */
export function hiddenSettings(settings: LayerSettings, layers: readonly LayerJson[], ids: readonly string[]): LayerSettings {
  const visible = new Map(settings.visible);
  for (const layer of layers) {
    if (!ids.includes(layer.id)) {
      continue;
    }
    if (layer.visible) {
      visible.set(layer.id, false);
    } else {
      visible.delete(layer.id);
    }
  }
  return { ...settings, visible };
}
