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
 * What the renderer draws: a map as a list of layers in drawing order, and the bands that layers are baked in.
 *
 * @remarks
 * The renderer takes a flat list. {@link flattenLayers} turns Tiled's group layers into it, multiplying opacity and
 * parallax, adding offsets and tints and hiding what a hidden group holds, as Tiled does.
 *
 * Consecutive visible layers that move alike (the same parallax and offset) are baked together into one **band** per
 * chunk and zoom level, each layer with its opacity and tint, so a frame composes one image per band and chunk instead
 * of one per layer. The highlighted layer, when there is one, is a band of its own, which splits the others into those
 * below and those above it; dimming them then costs nothing per frame. Figures that stand between the layers split them
 * in the same way.
 *
 * @packageDocumentation
 */

import type { LayerPlacement } from "../geometry.ts";
import type { GridShape } from "../orientation.ts";
import type { VariantImage, VariantSelection } from "./tiles.ts";

/** The cells of a tile layer, read per chunk; a `GridView` of the module SDK is one. */
export interface CellSource {
  /**
   * Returns the cells of a chunk of 32 by 32 cells.
   *
   * @param chunkX - the chunk column
   * @param chunkY - the chunk row
   * @returns the cells row by row as gids, which the renderer never changes; `null` while the chunk is not loaded
   */
  chunk(chunkX: number, chunkY: number): Uint32Array | null;
  /**
   * Listens for chunks that changed.
   *
   * @param listener - called with the changed chunk keys `x,y`
   * @returns a function that stops listening
   */
  subscribeChunks(listener: (chunks: readonly string[]) => void): () => void;
}

/** The shapes of objects, as Tiled names them. */
export type ObjectShapeName = "rectangle" | "ellipse" | "point" | "polygon" | "polyline" | "text" | "capsule";

/** The text of a text object. */
export interface RenderText {
  /** The text. */
  readonly text: string;
  /** The font family; the interface's when absent. */
  readonly fontFamily?: string;
  /** The size in world pixels; 16 when absent. */
  readonly pixelSize?: number;
  /** The color as CSS; black when absent. */
  readonly color?: string;
  /** Whether it is bold. */
  readonly bold?: boolean;
  /** Whether it is italic. */
  readonly italic?: boolean;
  /** The alignment across. */
  readonly hAlign?: "left" | "center" | "right" | "justify";
  /** The alignment down. */
  readonly vAlign?: "top" | "center" | "bottom";
}

/** An object as the renderer draws and hit-tests it. */
export interface RenderObject {
  /** The object's stable id. */
  readonly id: string;
  /** Its position across, in world pixels: the anchor it turns around. */
  readonly x: number;
  /** Its position down. */
  readonly y: number;
  /** Its width; 0 for points and for tile objects at the tile's size. */
  readonly width: number;
  /** Its height. */
  readonly height: number;
  /** Its rotation in degrees, clockwise, around its position. */
  readonly rotation: number;
  /** Its shape. */
  readonly shape: ObjectShapeName;
  /** The gid of a tile object with its flip bits; 0 for other objects. */
  readonly gid: number;
  /** Whether it is shown. */
  readonly visible: boolean;
  /** Its opacity from 0 to 1. */
  readonly opacity: number;
  /** The points of a polygon or polyline, relative to the position. */
  readonly points?: readonly { readonly x: number; readonly y: number }[];
  /** The text of a text object. */
  readonly text?: RenderText;
  /** The order key among the layer's objects, for the `index` drawing order. */
  readonly order?: string;
  /** The object's name, for words about it. */
  readonly name?: string;
  /** The object's class, for words about it. */
  readonly type?: string;
  /**
   * Whether the view draws the object's mark itself, such as the icon of a point object's class; the renderer then
   * leaves a point's own mark out. Hits are unchanged.
   */
  readonly marked?: boolean;
}

/** Ties a layer to one value of a variant dimension: it shows only while that value is selected. */
export interface VariantBinding {
  /** The dimension, such as `season`. */
  readonly dimension: string;
  /** The value, such as `winter`. */
  readonly value: string;
}

/** What every layer has. */
interface LayerBase extends LayerPlacement {
  /** The layer's stable id. */
  readonly id: string;
  /** Whether it is shown. */
  readonly visible: boolean;
  /** Its opacity from 0 to 1. */
  readonly opacity: number;
  /** Its tint as CSS `#rrggbb` or `#aarrggbb` (Tiled's order); `null` for none. */
  readonly tint: string | null;
  /** The variant it belongs to; absent for a layer every variant shows. */
  readonly variant?: VariantBinding;
  /**
   * How the layer blends with those below it, as Tiled's `mode` names it (`multiply`, `screen`, `overlay`, `darken`,
   * `lighten`, `color-dodge`, `color-burn`, `hard-light`, `soft-light`, `difference`, `exclusion`, `hue`,
   * `saturation`, `color`, `luminosity`, `add`); normal when absent. A blending layer is composed on its own.
   */
  readonly blendMode?: string;
}

/**
 * Returns the canvas composite operation of a Tiled blend mode.
 *
 * @param mode - the mode, or `undefined`
 * @returns the operation; `source-over` for normal and for names it does not know
 */
export function compositeOf(mode: string | undefined): GlobalCompositeOperation {
  if (mode === undefined || mode === "normal") {
    return "source-over";
  }
  if (mode === "add") {
    return "lighter";
  }
  return BLEND_MODES.has(mode) ? (mode as GlobalCompositeOperation) : "source-over";
}

/** The blend modes a canvas composes as Tiled does. */
const BLEND_MODES: ReadonlySet<string> = new Set([
  "multiply", "screen", "overlay", "darken", "lighten", "color-dodge", "color-burn", "hard-light", "soft-light",
  "difference", "exclusion", "hue", "saturation", "color", "luminosity",
]);

/** A tile layer. */
export interface TileRenderLayer extends LayerBase {
  /** The kind. */
  readonly kind: "tiles";
  /** Its cells. */
  readonly cells: CellSource;
}

/** An object layer. */
export interface ObjectRenderLayer extends LayerBase {
  /** The kind. */
  readonly kind: "objects";
  /** Its objects by id. A new map replaces them; the renderer compares the objects by identity to find changes. */
  readonly objects: ReadonlyMap<string, RenderObject>;
  /** `topdown` draws objects by their bottom edge, `index` by their order key. */
  readonly drawOrder: "topdown" | "index";
  /** The color of shapes without a tile, as CSS; Tiled's gray when `null`. */
  readonly color: string | null;
}

/** An image layer. */
export interface ImageRenderLayer extends LayerBase {
  /** The kind. */
  readonly kind: "image";
  /** The image and its variants. */
  readonly image: VariantImage;
  /** Whether the image repeats across. */
  readonly repeatX: boolean;
  /** Whether the image repeats down. */
  readonly repeatY: boolean;
}

/** A layer the renderer draws. */
export type RenderLayer = TileRenderLayer | ObjectRenderLayer | ImageRenderLayer;

/** A group of layers, flattened by {@link flattenLayers}. */
export interface GroupLayer extends LayerBase {
  /** The kind. */
  readonly kind: "group";
  /** Its layers, bottom first. */
  readonly layers: readonly (RenderLayer | GroupLayer)[];
}

/**
 * The map the renderer draws: its grid in any of Tiled's orientations, and its layers. World pixels are the map's
 * pixels as Tiled draws it at zoom 1.
 */
export interface RenderMap extends GridShape {
  /** The parallax origin across, in world pixels. */
  readonly parallaxOriginX: number;
  /** The parallax origin down. */
  readonly parallaxOriginY: number;
  /** The background as CSS, or `null` to leave the canvas clear. */
  readonly backgroundColor: string | null;
  /** The layers, bottom first, groups flattened. */
  readonly layers: readonly RenderLayer[];
}

/**
 * Multiplies two tints channel by channel, as nested tints combine in Tiled.
 *
 * @param outer - the group's tint, or `null`
 * @param inner - the layer's tint, or `null`
 * @returns the combined tint, or `null` when neither has one
 */
export function combineTints(outer: string | null, inner: string | null): string | null {
  if (outer === null) {
    return inner;
  }
  if (inner === null) {
    return outer;
  }
  const a = parseTint(outer);
  const b = parseTint(inner);
  return formatTint({ r: (a.r * b.r) / 255, g: (a.g * b.g) / 255, b: (a.b * b.b) / 255, a: (a.a * b.a) / 255 });
}

/** A tint's channels from 0 to 255. */
export interface Rgba {
  /** Red. */
  readonly r: number;
  /** Green. */
  readonly g: number;
  /** Blue. */
  readonly b: number;
  /** Alpha. */
  readonly a: number;
}

/**
 * Reads a tint in Tiled's forms `#rrggbb` and `#aarrggbb`, the `#` optional.
 *
 * @param tint - the tint
 * @returns its channels; opaque white for text that is no color, which tints nothing
 */
export function parseTint(tint: string): Rgba {
  const hex = tint.startsWith("#") ? tint.slice(1) : tint;
  if (!/^(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$/.test(hex)) {
    return { r: 255, g: 255, b: 255, a: 255 };
  }
  const value = Number.parseInt(hex, 16);
  if (hex.length === 6) {
    return { r: (value >>> 16) & 255, g: (value >>> 8) & 255, b: value & 255, a: 255 };
  }
  return { r: (value >>> 16) & 255, g: (value >>> 8) & 255, b: value & 255, a: (value >>> 24) & 255 };
}

/**
 * Writes channels as a tint `#aarrggbb`.
 *
 * @param color - the channels, rounded
 * @returns the tint
 */
function formatTint(color: Rgba): string {
  const part = (value: number): string => Math.round(value).toString(16).padStart(2, "0");
  return `#${part(color.a)}${part(color.r)}${part(color.g)}${part(color.b)}`;
}

/**
 * Returns whether a tint changes nothing: opaque white.
 *
 * @param tint - the tint, or `null`
 * @returns `true` for `null` and opaque white
 */
export function isNeutralTint(tint: string | null): boolean {
  if (tint === null) {
    return true;
  }
  const { r, g, b, a } = parseTint(tint);
  return r === 255 && g === 255 && b === 255 && a === 255;
}

/**
 * Flattens group layers into the renderer's list: each layer gets the product of its groups' opacities and parallax
 * factors, the sum of their offsets, their tints multiplied in, and is hidden when a group is; a layer bound to a
 * variant keeps the innermost binding.
 *
 * @param layers - the layers and groups, bottom first
 * @returns the layers, bottom first
 */
export function flattenLayers(layers: readonly (RenderLayer | GroupLayer)[]): RenderLayer[] {
  const out: RenderLayer[] = [];
  const walk = (items: readonly (RenderLayer | GroupLayer)[], parent: LayerBase | null): void => {
    for (const item of items) {
      const merged: LayerBase = parent === null
        ? item
        : {
            id: item.id,
            visible: parent.visible && item.visible,
            opacity: parent.opacity * item.opacity,
            tint: combineTints(parent.tint, item.tint),
            offsetX: parent.offsetX + item.offsetX,
            offsetY: parent.offsetY + item.offsetY,
            parallaxX: parent.parallaxX * item.parallaxX,
            parallaxY: parent.parallaxY * item.parallaxY,
            ...(item.variant ?? parent.variant ? { variant: item.variant ?? parent.variant } : {}),
          };
      if (item.kind === "group") {
        walk(item.layers, merged);
      } else {
        out.push({ ...item, ...merged } as RenderLayer);
      }
    }
  };
  walk(layers, null);
  return out;
}

/**
 * Returns whether a layer shows under a selection of variants: visible, and either bound to no variant or to the
 * selected value of its dimension.
 *
 * @param layer - the layer
 * @param variants - the selected variants
 * @param bases - the base value of each dimension, which counts as selected when the dimension is not
 * @returns `true` when it shows
 */
export function layerShows(layer: RenderLayer, variants: VariantSelection, bases: VariantSelection = new Map()): boolean {
  if (!layer.visible || layer.opacity <= 0) {
    return false;
  }
  if (layer.variant === undefined) {
    return true;
  }
  const selected = variants.get(layer.variant.dimension) ?? bases.get(layer.variant.dimension);
  return selected === layer.variant.value;
}

/** A run of layers baked together. */
export interface Band {
  /** Identifies the band's content: its layers with their opacity and tint. */
  readonly key: string;
  /** The id of its first layer, which names its place while its content is baked again. */
  readonly slot: string;
  /** The layers, bottom first; tile and object layers only. */
  readonly layers: readonly (TileRenderLayer | ObjectRenderLayer)[];
  /** How the band moves. */
  readonly placement: LayerPlacement;
  /** The opacity the band is composed with: 1, or the dimming of layers around the highlighted one. */
  readonly alpha: number;
  /** How the band is composed onto what lies below: its only layer's blend mode, or `source-over`. */
  readonly composite: GlobalCompositeOperation;
}

/** A step of drawing a frame: a band from the cache, an image layer drawn directly, or the figures of a level. */
export type DrawStep =
  | { readonly kind: "band"; readonly band: Band }
  | { readonly kind: "image"; readonly layer: ImageRenderLayer; readonly alpha: number }
  | {
      readonly kind: "figures";
      /** The layer the figures stand directly above, or `null` for above every layer. */
      readonly level: string | null;
    };

/** How strongly layers other than the highlighted one are shown. */
export const DIMMED_ALPHA = 0.35;

/** No figures between the layers. */
const NO_LEVELS: ReadonlySet<string | null> = new Set();

/**
 * Plans the bands of a frame.
 *
 * @param layers - the map's layers, bottom first
 * @param variants - the selected variants
 * @param highlight - the id of the layer to highlight, whose band stands alone and dims the others, or `null`
 * @param bases - the base value of each variant dimension
 * @param levels - where figures are drawn: the ids of the layers they stand directly above, shown or not, and `null` for
 *   above every layer; a layer the map does not have is passed over. Each level splits the layers around it once.
 * @returns the steps, bottom first
 */
export function planBands(
  layers: readonly RenderLayer[],
  variants: VariantSelection,
  highlight: string | null,
  bases: VariantSelection = new Map(),
  levels: ReadonlySet<string | null> = NO_LEVELS,
): DrawStep[] {
  const steps: DrawStep[] = [];
  const highlighted = highlight !== null && layers.some((layer) => layer.id === highlight && layerShows(layer, variants, bases));
  let run: (TileRenderLayer | ObjectRenderLayer)[] = [];
  let runAlpha = 1;
  const flush = (): void => {
    const first = run[0];
    if (first !== undefined) {
      steps.push({
        kind: "band",
        band: {
          key: run.map(layerKey).join("|"),
          slot: first.id,
          layers: run,
          placement: { offsetX: first.offsetX, offsetY: first.offsetY, parallaxX: first.parallaxX, parallaxY: first.parallaxY },
          alpha: runAlpha,
          composite: run.length === 1 ? compositeOf(first.blendMode) : "source-over",
        },
      });
      run = [];
    }
  };
  const add = (layer: RenderLayer): void => {
    const alpha = highlighted && layer.id !== highlight ? DIMMED_ALPHA : 1;
    if (layer.kind === "image") {
      flush();
      steps.push({ kind: "image", layer, alpha });
      return;
    }
    const previous = run[run.length - 1];
    // A blending layer needs everything below it composed first, so it is a band of its own.
    const blends = compositeOf(layer.blendMode) !== "source-over" || (previous !== undefined && compositeOf(previous.blendMode) !== "source-over");
    const alone = blends || (highlighted && (layer.id === highlight || previous?.id === highlight));
    if (previous !== undefined && (alone || !movesAlike(previous, layer) || alpha !== runAlpha)) {
      flush();
    }
    if (run.length === 0) {
      runAlpha = alpha;
    }
    run.push(layer);
  };
  for (const layer of layers) {
    if (layerShows(layer, variants, bases)) {
      add(layer);
    }
    if (levels.has(layer.id)) {
      flush();
      steps.push({ kind: "figures", level: layer.id });
    }
  }
  flush();
  if (levels.has(null)) {
    steps.push({ kind: "figures", level: null });
  }
  return steps;
}

/**
 * Returns what of a layer its baked images show: its id, opacity and tint, and for an object layer the color of its
 * shapes and its drawing order.
 *
 * @param layer - the layer
 * @returns the key
 */
function layerKey(layer: TileRenderLayer | ObjectRenderLayer): string {
  const base = `${layer.id}@${layer.opacity}${layer.tint === null ? "" : `~${layer.tint}`}`;
  return layer.kind === "objects" ? `${base}^${layer.color ?? ""}^${layer.drawOrder}` : base;
}

/**
 * Returns whether two layers move alike.
 *
 * @param a - one layer
 * @param b - the other
 * @returns `true` when their offsets and parallax factors are equal
 */
function movesAlike(a: LayerPlacement, b: LayerPlacement): boolean {
  return a.offsetX === b.offsetX && a.offsetY === b.offsetY && a.parallaxX === b.parallaxX && a.parallaxY === b.parallaxY;
}

