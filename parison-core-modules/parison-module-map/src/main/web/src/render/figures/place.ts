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
 * Where figures stand between the layers of a map: above which layer they are drawn, and in which order.
 *
 * @remarks
 * Everything here is a plain function of the layers and the figures, without a canvas. A **level** is named by the layer
 * figures are drawn directly above; `null` is the level above every layer. Most maps have one level, the one
 * {@link findDepth} finds; a figure that names its layer stands on a level of its own choice.
 *
 * @packageDocumentation
 */

import { compositeOf, layerShows } from "../layers/layers.ts";
import type { ObjectRenderLayer, RenderLayer } from "../layers/layers.ts";
import type { VariantSelection } from "../layers/tiles.ts";
import type { WorldPoint, WorldRect } from "../paintTypes.ts";
import type { PaintItem } from "../painter.ts";
import type { StageFigure } from "./figure.ts";

/** What is known of the layers figures stand among, by layer id. */
export interface DepthHint {
  /** The layers the caller names, which count before anything else; empty when it names none. */
  readonly caller: readonly string[];
  /** The layers whose role says that figures are sorted among their objects; empty when there are none. */
  readonly roles: readonly string[];
}

/** Nothing is known of the layers. */
export const NO_HINT: DepthHint = Object.freeze({ caller: Object.freeze([]), roles: Object.freeze([]) });

/** Where figures stand that name no layer. */
export interface FigurePlace {
  /**
   * Who says so: the caller, the layers' roles, a guess from the order of the layers, or nobody, and figures are drawn
   * above every layer.
   */
  readonly from: "caller" | "role" | "guess" | "none";
  /** The layers with objects figures are sorted among, bottom first. */
  readonly sorted: readonly string[];
  /** The level: the layer figures are drawn directly above, or `null` for above every layer. */
  readonly after: string | null;
}

/** Figures stand above every layer. */
export const ABOVE_ALL: FigurePlace = Object.freeze({ from: "none", sorted: Object.freeze([]), after: null });

/**
 * Finds where figures stand that name no layer: above the highest of the layers the caller names, else of those whose
 * role says so, else of a guess, else above every layer.
 *
 * @remarks
 * The guess is the lowest shown object layer drawn from the top down that has a shown tile layer below and one above.
 *
 * A layer that is switched off still counts when it is named: lanterns only shown at night do not move the figures at
 * dusk. A layer of a variant that is not selected does not count, as the winter's trees say nothing of the summer.
 *
 * @param layers - the map's layers, bottom first, groups flattened
 * @param variants - the selected variants
 * @param bases - the base value of each variant dimension
 * @param hint - what is known of the layers; ids the map does not have are passed over
 * @returns the place
 */
export function findDepth(layers: readonly RenderLayer[], variants: VariantSelection, bases: VariantSelection, hint: DepthHint): FigurePlace {
  const present = layers.filter((layer) => layerShows({ ...layer, visible: true, opacity: 1 }, variants, bases));
  for (const from of ["caller", "role"] as const) {
    const ids = new Set(from === "caller" ? hint.caller : hint.roles);
    const named = present.filter((layer) => ids.has(layer.id) && (from === "caller" || layer.kind === "objects"));
    const highest = named[named.length - 1];
    if (highest !== undefined) {
      return { from, sorted: named.filter(sortsFigures).map((layer) => layer.id), after: highest.id };
    }
  }
  const shown = layers.filter((layer) => layerShows(layer, variants, bases));
  const lowest = shown.findIndex((layer) => layer.kind === "tiles");
  const highest = shown.findLastIndex((layer) => layer.kind === "tiles");
  const guess = shown.find((layer, index) => lowest !== -1 && index > lowest && index < highest && sortsFigures(layer));
  return guess === undefined ? ABOVE_ALL : { from: "guess", sorted: [guess.id], after: guess.id };
}

/**
 * Returns whether figures can be sorted among what a layer holds: objects drawn from the top down, without a blend mode.
 * Any other layer lies wholly below or above them.
 *
 * @param layer - the layer
 * @returns `true` when they can
 */
export function sortsFigures(layer: RenderLayer): layer is ObjectRenderLayer {
  return layer.kind === "objects" && layer.drawOrder === "topdown" && compositeOf(layer.blendMode) === "source-over";
}

/**
 * Puts figures on their levels, each level's figures in drawing order: the one whose feet are further down comes later,
 * and so in front; with equal feet the order of the list decides.
 *
 * @param figures - the figures
 * @param layers - the map's layers
 * @param place - where figures stand that name no layer
 * @returns the figures by level
 */
export function byLevel<F extends Pick<StageFigure, "foot" | "layer">>(figures: readonly F[], layers: readonly Pick<RenderLayer, "id">[], place: FigurePlace): Map<string | null, F[]> {
  const known = new Set(layers.map((layer) => layer.id));
  const levels = new Map<string | null, F[]>();
  for (const figure of figures) {
    const level = figure.layer !== undefined && known.has(figure.layer) ? figure.layer : place.after;
    const list = levels.get(level);
    if (list === undefined) {
      levels.set(level, [figure]);
    } else {
      list.push(figure);
    }
  }
  for (const list of levels.values()) {
    list.sort((a, b) => a.foot.y - b.foot.y);
  }
  return levels;
}

/**
 * Places what stands for a figure on whole device pixels: its picture's corner is rounded from the same origin as the
 * map's cached images, and its size on its own, so a figure neither trembles against the ground nor changes its size as
 * it walks.
 *
 * @param item - the figure's picture or dot, in world pixels
 * @param scale - device pixels per world pixel
 * @param origin - the view's top left corner in device pixels from the world's origin
 * @returns the item in device pixels and the rectangle it covers, or `null` for an item that stands for no figure
 */
export function onDevice(item: PaintItem, scale: number, origin: WorldPoint): { readonly item: PaintItem; readonly bounds: WorldRect } | null {
  if (item.kind === "image") {
    const rect = {
      x: Math.round(item.rect.x * scale) - origin.x,
      y: Math.round(item.rect.y * scale) - origin.y,
      width: Math.max(1, Math.round(item.rect.width * scale)),
      height: Math.max(1, Math.round(item.rect.height * scale)),
    };
    return { item: { ...item, rect }, bounds: rect };
  }
  if (item.kind === "circle") {
    const center = { x: Math.round(item.center.x * scale) - origin.x, y: Math.round(item.center.y * scale) - origin.y };
    const radius = item.radius * scale;
    return { item: { ...item, center, radius }, bounds: { x: center.x - radius, y: center.y - radius, width: radius * 2, height: radius * 2 } };
  }
  return null;
}
