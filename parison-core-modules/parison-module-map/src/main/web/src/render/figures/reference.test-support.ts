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
 * The reference for figures on a map: a slow painter that works out every pixel on its own, from the rules alone.
 *
 * @remarks
 * It shares no drawing code with the renderer and keeps nothing from pixel to pixel. Its rules, for one pixel:
 *
 * - The layers that show are laid on each other from the bottom up. A layer is one sheet: its tiles or objects cover
 *   each other first, then the sheet takes the layer's tint and opacity, and then it is laid on what is below.
 * - A figure stands on a level: directly above the layer it names, else above the highest of the layers figures are
 *   sorted among. On a level the figure whose feet are further down is in front.
 * - What a sorted layer holds whose lower edge is further down than a figure's feet is in front of that figure. It is
 *   laid over the figure as the one sheet it is: with the layer's tint and opacity. With equal feet the figure is in
 *   front.
 * - Map and figures are measured from one origin, which lies on a whole device pixel. A layer's shift and the corner of
 *   a figure are rounded to whole device pixels from there.
 * - A pixel of a figure that is only partly there, by its picture or by its opacity, shows the two maps mixed: the map
 *   without the figure, as much as the figure lets through, and the map with the figure as if that pixel were opaque, as
 *   much as the figure is there. So a figure that fades in or out changes the picture steadily, also behind a tree.
 *
 * @packageDocumentation
 */

import type { Camera, ViewSize } from "../geometry.ts";
import type { ObjectRenderLayer, RenderLayer, RenderMap, RenderObject } from "../layers/layers.ts";
import type { AtlasTileset, VariantImage, VariantSelection } from "../layers/tiles.ts";
import type { StageFigure } from "./figure.ts";
import { blend, CLEAR, HAIR, parseColor } from "./pixels.test-support.ts";
import type { Color, Picture } from "./pixels.test-support.ts";
import type { DepthHint } from "./place.ts";

/** Everything a picture of a map with figures follows from. */
export interface Stage {
  /** The map, orthogonal or isometric. */
  readonly map: RenderMap;
  /** Its tilesets, each a sheet that is a {@link Picture}. */
  readonly tilesets: readonly AtlasTileset<VariantImage>[];
  /** The selected variants. */
  readonly variants: VariantSelection;
  /** The base of each variant dimension. */
  readonly bases: VariantSelection;
  /** What is known of the layers figures stand among. */
  readonly hint: DepthHint;
  /** The figures, each with a {@link Picture}. */
  readonly figures: readonly StageFigure[];
}

/** A rectangle. */
export interface Box {
  /** The left edge. */
  readonly x: number;
  /** The top edge. */
  readonly y: number;
  /** The width. */
  readonly width: number;
  /** The height. */
  readonly height: number;
}

/** A pixel as it must be. */
export interface Pixel {
  /** Its color. */
  readonly color: Color;
  /** What was laid there, bottom first, for the words of a failure. */
  readonly by: readonly string[];
}

/** A tile or an object, where it lies. */
interface Thing {
  /** What it is called. */
  readonly name: string;
  /** The gid with its flips. */
  readonly gid: number;
  /** Where it lies before it is turned. */
  readonly box: Box;
  /** The point it is turned around. */
  readonly pivot: { readonly x: number; readonly y: number };
  /** The angle in degrees, clockwise. */
  readonly angle: number;
  /** Its own opacity. */
  readonly opacity: number;
  /** Its lower edge once turned, without the layer's shift. */
  readonly foot: number;
}

/** Where figures stand that name no layer. */
interface Standing {
  /** The layer they stand directly above, or `null` for above all. */
  readonly after: string | null;
  /** The layers they are sorted among. */
  readonly sorted: readonly string[];
}

/**
 * Makes the reference of one frame.
 *
 * @param stage - the map and its figures
 * @param camera - the camera as the person left it
 * @param view - the view's size
 * @param cutOuts - whether objects further down are in front of figures; `false` shows what is seen while figures are
 *   drawn over the whole layer
 * @returns a function from a device pixel to what must be seen there
 */
export function reference(stage: Stage, camera: Camera, view: ViewSize, cutOuts = true): (px: number, py: number) => Pixel {
  const frame = frameOf(camera, view);
  const layers = stage.map.layers.filter((layer) => shows(layer, stage));
  const things = new Map(layers.map((layer) => [layer.id, thingsOf(layer, stage)]));
  const standing = standingOf(stage);
  const background = stage.map.backgroundColor === null ? CLEAR : parseColor(stage.map.backgroundColor);
  // The figures from the farthest to the nearest; the order of the list decides between equal feet.
  const figures = stage.figures.map((figure) => ({ figure, level: levelOf(figure, stage, standing) })).sort((a, b) => a.figure.foot.y - b.figure.foot.y);

  return (px, py) => {
    const by: string[] = [];
    let color: Color = background;

    /**
     * Lays a sheet, or a part of it, on the pixel.
     *
     * @param layer - the layer
     * @param foot - only what stands further down than this; everything when absent
     */
    const lay = (layer: RenderLayer, foot?: number): void => {
      const shift = shiftOf(layer, stage.map, frame);
      const point = {
        x: (px + 0.5 + HAIR + frame.x - Math.round(shift.x * frame.scale)) / frame.scale,
        y: (py + 0.5 + HAIR + frame.y - Math.round(shift.y * frame.scale)) / frame.scale,
      };
      const chosen = (things.get(layer.id) ?? []).filter((thing) => foot === undefined || thing.foot + shift.y > foot);
      let sheet = CLEAR;
      for (const thing of chosen) {
        const seen = lookAt(thing, point, stage);
        if (seen[3] > 0 && thing.opacity > 0) {
          sheet = blend(sheet, seen, thing.opacity);
          by.push(`${layer.id}/${thing.name}`);
        }
      }
      const tint = tintOf(layer.tint);
      const alpha = layer.opacity * tint[3];
      if (sheet[3] > 0) {
        color = blend(color, [sheet[0] * tint[0], sheet[1] * tint[1], sheet[2] * tint[2], sheet[3]], alpha, layer.blendMode === "multiply" ? "multiply" : "source-over");
      }
    };

    const stand = (level: string | null): void => {
      for (const { figure } of figures.filter((candidate) => candidate.level === level)) {
        const seen = lookAtFigure(figure, px, py, frame);
        if (seen[3] === 0) {
          continue;
        }
        // Two maps are worked out: the one without this figure, and the one where its pixel is opaque, with everything in
        // front of it laid over it. What is seen is the first times (1 - a) plus the second times a, where a is how much
        // the figure's pixel is there. At a = 0 that is the map without the figure, at a = 1 the one with it.
        const without = color;
        color = [seen[0], seen[1], seen[2], 1];
        by.push(`figure ${figure.id}`);
        if (cutOuts) {
          for (const layer of layers.filter((candidate) => sortedFor(figure, stage, standing).includes(candidate.id))) {
            lay(layer, figure.foot.y);
          }
        }
        color = mix(without, color, seen[3]);
      }
    };

    for (const layer of stage.map.layers) {
      if (layers.includes(layer)) {
        lay(layer);
      }
      stand(layer.id);
    }
    stand(null);
    return { color, by };
  };
}

/**
 * Mixes two colors.
 *
 * @param from - the color at 0
 * @param to - the color at 1
 * @param share - how much of the second is seen, from 0 to 1
 * @returns the mixed color
 */
function mix(from: Color, to: Color, share: number): Color {
  const alpha = from[3] * (1 - share) + to[3] * share;
  // A color counts as much as it covers.
  const channel = (index: 0 | 1 | 2): number => (alpha === 0 ? 0 : (from[index] * from[3] * (1 - share) + to[index] * to[3] * share) / alpha);
  return [channel(0), channel(1), channel(2), alpha];
}

/**
 * Returns the names of the objects that are in front of a figure and whose box meets the figure's.
 *
 * @param stage - the map and its figures
 * @param camera - the camera
 * @param view - the view's size
 * @param figure - the figure
 * @param margin - how far apart two boxes may be and still count, in world pixels
 * @returns the names
 */
export function inFrontOf(stage: Stage, camera: Camera, view: ViewSize, figure: StageFigure, margin = 0): string[] {
  const frame = frameOf(camera, view);
  const body = boxOf(figure);
  const ids = sortedFor(figure, stage, standingOf(stage));
  return stage.map.layers.filter((layer) => ids.includes(layer.id) && shows(layer, stage)).flatMap((layer) => {
    const shift = shiftOf(layer, stage.map, frame);
    return thingsOf(layer, stage)
      .filter((thing) => {
        const around = turnedBox(thing);
        // One device pixel more, as both boxes are rounded on their own.
        const reach = margin + 1 / frame.scale;
        return thing.foot + shift.y > figure.foot.y
          && around.x + shift.x < body.x + body.width + reach && body.x < around.x + shift.x + around.width + reach
          && around.y + shift.y < body.y + body.height + reach && body.y < around.y + shift.y + around.height + reach;
      })
      .map((thing) => `${layer.id}/${thing.name}`);
  });
}

/** A frame in device pixels. */
interface Frame {
  /** How far the view's left edge is from the world's origin, a whole number. */
  readonly x: number;
  /** How far its top edge is. */
  readonly y: number;
  /** Device pixels per world pixel. */
  readonly scale: number;
  /** The middle of the view in world pixels. */
  readonly middle: { readonly x: number; readonly y: number };
}

/**
 * Puts the world's origin on a whole device pixel.
 *
 * @param camera - the camera
 * @param view - the view's size
 * @returns the frame
 */
function frameOf(camera: Camera, view: ViewSize): Frame {
  const scale = camera.zoom * view.pixelRatio;
  const x = Math.ceil(camera.x * scale - 0.5);
  const y = Math.ceil(camera.y * scale - 0.5);
  return { x, y, scale, middle: { x: (x + (view.width * view.pixelRatio) / 2) / scale, y: (y + (view.height * view.pixelRatio) / 2) / scale } };
}

/**
 * Returns how far a layer is moved by its offset and its parallax.
 *
 * @param layer - the layer
 * @param map - the map
 * @param frame - the frame
 * @returns the shift in world pixels
 */
function shiftOf(layer: RenderLayer, map: RenderMap, frame: Frame): { readonly x: number; readonly y: number } {
  return {
    x: layer.offsetX + (frame.middle.x - map.parallaxOriginX) * (1 - layer.parallaxX),
    y: layer.offsetY + (frame.middle.y - map.parallaxOriginY) * (1 - layer.parallaxY),
  };
}

/**
 * Returns whether a layer belongs to the selected variants.
 *
 * @param layer - the layer
 * @param stage - the stage
 * @returns `true` when it does
 */
function belongs(layer: RenderLayer, stage: Stage): boolean {
  return layer.variant === undefined || (stage.variants.get(layer.variant.dimension) ?? stage.bases.get(layer.variant.dimension)) === layer.variant.value;
}

/**
 * Returns whether a layer is seen.
 *
 * @param layer - the layer
 * @param stage - the stage
 * @returns `true` when it is
 */
function shows(layer: RenderLayer, stage: Stage): boolean {
  return layer.visible && layer.opacity > 0 && belongs(layer, stage);
}

/**
 * Returns whether figures can stand among what a layer holds.
 *
 * @param layer - the layer
 * @returns `true` for objects ordered by their feet and without a blend mode
 */
function sorts(layer: RenderLayer): layer is ObjectRenderLayer {
  return layer.kind === "objects" && layer.drawOrder === "topdown" && (layer.blendMode ?? "normal") === "normal";
}

/**
 * Finds where figures stand that name no layer.
 *
 * @param stage - the stage
 * @returns the place
 */
function standingOf(stage: Stage): Standing {
  const { layers } = stage.map;
  const there = layers.filter((layer) => belongs(layer, stage));
  let named = there.filter((layer) => stage.hint.caller.includes(layer.id));
  if (named.length === 0) {
    named = there.filter((layer) => layer.kind === "objects" && stage.hint.roles.includes(layer.id));
  }
  if (named.length === 0) {
    const seen = layers.filter((layer) => shows(layer, stage));
    named = seen.filter((layer, index) => sorts(layer) && seen.slice(0, index).some((other) => other.kind === "tiles") && seen.slice(index + 1).some((other) => other.kind === "tiles")).slice(0, 1);
  }
  return { after: named.at(-1)?.id ?? null, sorted: named.filter(sorts).map((layer) => layer.id) };
}

/**
 * Returns the level a figure stands on.
 *
 * @param figure - the figure
 * @param stage - the stage
 * @param standing - where figures stand that name no layer
 * @returns the layer it stands directly above, or `null` for above all
 */
function levelOf(figure: StageFigure, stage: Stage, standing: Standing): string | null {
  return stage.map.layers.find((layer) => layer.id === figure.layer)?.id ?? standing.after;
}

/**
 * Returns the layers a figure is sorted among.
 *
 * @param figure - the figure
 * @param stage - the stage
 * @param standing - where figures stand that name no layer
 * @returns the layers' ids
 */
function sortedFor(figure: StageFigure, stage: Stage, standing: Standing): readonly string[] {
  const own = stage.map.layers.find((layer) => layer.id === figure.layer);
  if (own === undefined || own.id === standing.after) {
    return standing.sorted;
  }
  return sorts(own) ? [own.id] : [];
}

/**
 * Lists what a layer holds in the order it is drawn in.
 *
 * @param layer - the layer
 * @param stage - the stage
 * @returns the tiles or objects, the farthest first
 */
function thingsOf(layer: RenderLayer, stage: Stage): Thing[] {
  if (layer.kind === "image") {
    const image = layer.image.base as unknown as Picture;
    return [{ name: "image", gid: 0, box: { x: 0, y: 0, width: image.width, height: image.height }, pivot: { x: 0, y: 0 }, angle: 0, opacity: 1, foot: 0 }];
  }
  if (layer.kind === "objects") {
    const things = [...layer.objects.values()].filter((object) => object.visible).map((object) => ({ object, thing: objectThing(object, stage.map) }));
    things.sort((a, b) => (layer.drawOrder === "topdown" ? a.thing.foot - b.thing.foot : 0) || compare(a.object.order ?? "", b.object.order ?? "") || compare(a.object.id, b.object.id));
    return things.map(({ thing }) => thing);
  }
  const { map } = stage;
  const isometric = map.orientation === "isometric";
  const cells: { readonly x: number; readonly y: number; readonly gid: number }[] = [];
  for (let y = 0; y < map.height; y++) {
    for (let x = 0; x < map.width; x++) {
      const gid = layer.cells.chunk(Math.floor(x / 32), Math.floor(y / 32))?.[(y % 32) * 32 + (x % 32)] ?? 0;
      if (gid !== 0) {
        cells.push({ x, y, gid });
      }
    }
  }
  // Row by row of what is seen: on an isometric map a row of the screen is a diagonal of cells.
  cells.sort((a, b) => (isometric ? a.x + a.y - b.x - b.y : a.y - b.y) || a.x - b.x);
  return cells.map(({ x, y, gid }) => {
    const size = tileOf(gid, stage).tileset;
    const left = isometric ? ((x - y + map.height - 1) * map.tileWidth) / 2 : x * map.tileWidth;
    const bottom = isometric ? ((x + y) * map.tileHeight) / 2 + map.tileHeight : (y + 1) * map.tileHeight;
    const box = { x: left, y: bottom - size.tileHeight, width: size.tileWidth, height: size.tileHeight };
    return { name: `${x},${y}`, gid, box, pivot: { x: 0, y: 0 }, angle: 0, opacity: 1, foot: bottom };
  });
}

/**
 * Compares two texts.
 *
 * @param a - one text
 * @param b - the other
 * @returns the order
 */
function compare(a: string, b: string): number {
  return a < b ? -1 : a > b ? 1 : 0;
}

/**
 * Finds where an object with a tile lies.
 *
 * @param object - the object, with a size
 * @param map - the map
 * @returns where it lies
 */
function objectThing(object: RenderObject, map: RenderMap): Thing {
  const isometric = map.orientation === "isometric";
  // Isometric maps keep an object's place along the two diagonals, both counted in cell heights.
  const pivot = isometric
    ? { x: ((object.x - object.y) / map.tileHeight + map.height) * (map.tileWidth / 2), y: (object.x + object.y) / 2 }
    : { x: object.x, y: object.y };
  const box = { x: pivot.x - (isometric ? object.width / 2 : 0), y: pivot.y - object.height, width: object.width, height: object.height };
  const thing: Thing = { name: object.id, gid: object.gid, box, pivot, angle: object.rotation, opacity: object.opacity, foot: 0 };
  const around = turnedBox(thing);
  return { ...thing, foot: around.y + around.height };
}

/**
 * Turns a point around another.
 *
 * @param point - the point
 * @param pivot - the point that stays
 * @param angle - the angle in degrees, clockwise
 * @returns the turned point
 */
function turn(point: { readonly x: number; readonly y: number }, pivot: { readonly x: number; readonly y: number }, angle: number): { readonly x: number; readonly y: number } {
  const radians = (angle * Math.PI) / 180;
  const x = point.x - pivot.x;
  const y = point.y - pivot.y;
  return { x: pivot.x + x * Math.cos(radians) - y * Math.sin(radians), y: pivot.y + x * Math.sin(radians) + y * Math.cos(radians) };
}

/**
 * Returns the upright box around a turned thing.
 *
 * @param thing - the thing
 * @returns the box
 */
function turnedBox({ box, pivot, angle }: Thing): Box {
  const corners = [0, 1].flatMap((right) => [0, 1].map((down) => turn({ x: box.x + right * box.width, y: box.y + down * box.height }, pivot, angle)));
  const x = Math.min(...corners.map((corner) => corner.x));
  const y = Math.min(...corners.map((corner) => corner.y));
  return { x, y, width: Math.max(...corners.map((corner) => corner.x)) - x, height: Math.max(...corners.map((corner) => corner.y)) - y };
}

/**
 * Finds a tile's tileset.
 *
 * @param gid - the gid with its flips
 * @param stage - the stage
 * @returns the tileset and the tile's number in it
 * @throws Error for a gid no tileset has
 */
function tileOf(gid: number, stage: Stage): { readonly tileset: AtlasTileset<VariantImage>; readonly index: number } {
  const plain = gid & 0x0fffffff;
  const tileset = stage.tilesets.find((candidate) => plain >= candidate.firstGid && plain < candidate.firstGid + candidate.tileCount);
  if (tileset === undefined) {
    throw new Error(`No tileset has the tile ${plain}`);
  }
  return { tileset, index: plain - tileset.firstGid };
}

/**
 * Looks at a thing through a point.
 *
 * @param thing - the tile or object
 * @param point - the point in the layer's own pixels
 * @param stage - the stage
 * @returns the color there, clear beside it
 */
function lookAt(thing: Thing, point: { readonly x: number; readonly y: number }, stage: Stage): Color {
  const { box, gid } = thing;
  const flat = thing.angle === 0 ? point : turn(point, thing.pivot, -thing.angle);
  let u = (flat.x - box.x) / box.width;
  let v = (flat.y - box.y) / box.height;
  if (u < 0 || v < 0 || u >= 1 || v >= 1) {
    return CLEAR;
  }
  if (gid === 0) {
    const image = stage.map.layers.find((layer) => layer.kind === "image");
    return (image?.image.base as unknown as Picture).at(Math.floor(u * box.width), Math.floor(v * box.height));
  }
  // A tile is mirrored at its diagonal first, then left to right and top to bottom; looking at it goes the other way.
  if ((gid & 0x80000000) !== 0) {
    u = 1 - u;
  }
  if ((gid & 0x40000000) !== 0) {
    v = 1 - v;
  }
  if ((gid & 0x20000000) !== 0) {
    [u, v] = [v, u];
  }
  const { tileset, index } = tileOf(gid, stage);
  const winter = tileset.image.variants?.find(({ dimension, value }) => stage.variants.get(dimension) === value)?.image;
  const sheet = (winter ?? tileset.image.base) as unknown as Picture;
  const column = index % tileset.columns;
  const row = Math.floor(index / tileset.columns);
  return sheet.at(column * tileset.tileWidth + Math.floor(u * tileset.tileWidth), row * tileset.tileHeight + Math.floor(v * tileset.tileHeight));
}

/**
 * Returns where a figure's picture lies.
 *
 * @param figure - the figure
 * @returns the box in world pixels
 */
function boxOf({ foot, image, frame, style }: StageFigure): Box {
  const whole = image as unknown as Picture;
  const width = style?.width ?? frame?.width ?? whole.width;
  const height = style?.height ?? frame?.height ?? whole.height;
  return { x: foot.x - width * (style?.anchor?.x ?? 0.5), y: foot.y - height * (style?.anchor?.y ?? 1), width, height };
}

/**
 * Looks at a figure through a device pixel.
 *
 * @param figure - the figure
 * @param px - the pixel's column
 * @param py - the pixel's row
 * @param frame - the frame
 * @returns the color there, clear beside it
 */
function lookAtFigure(figure: StageFigure, px: number, py: number, frame: Frame): Color {
  const whole = figure.image as unknown as Picture;
  const part = figure.frame ?? { x: 0, y: 0, width: whole.width, height: whole.height };
  const box = boxOf(figure);
  let u = (px + 0.5 + HAIR - (Math.round(box.x * frame.scale) - frame.x)) / Math.max(1, Math.round(box.width * frame.scale));
  const v = (py + 0.5 + HAIR - (Math.round(box.y * frame.scale) - frame.y)) / Math.max(1, Math.round(box.height * frame.scale));
  if (u < 0 || v < 0 || u >= 1 || v >= 1) {
    return CLEAR;
  }
  if (figure.style?.flipX === true) {
    u = 1 - u;
  }
  const [red, green, blue, alpha] = whole.at(part.x + Math.floor(u * part.width), part.y + Math.floor(v * part.height));
  return [red, green, blue, alpha * (figure.style?.opacity ?? 1)];
}

/**
 * Reads a layer's tint.
 *
 * @param tint - `#rrggbb` or `#aarrggbb`, or `null`
 * @returns the tint as a color
 */
function tintOf(tint: string | null): Color {
  if (tint === null) {
    return [1, 1, 1, 1];
  }
  const [red, green, blue] = parseColor(`#${tint.slice(-6)}`);
  return [red, green, blue, tint.length === 9 ? Number.parseInt(tint.slice(1, 3), 16) / 255 : 1];
}
