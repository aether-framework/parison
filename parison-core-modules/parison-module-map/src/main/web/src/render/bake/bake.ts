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
 * Baking: drawing one band of one image tile at one zoom level into an image, whole or only a region of it.
 *
 * @remarks
 * The same code bakes on the main thread and in the worker; it touches nothing but the contexts it is given. An image
 * tile is a square of the map as drawn, in map pixels, so it serves every orientation alike: it draws every cell whose
 * tile reaches into it, clipped to itself, in the map's drawing order, so tiles cross image edges without seams and
 * overlap in Tiled's order.
 *
 * A layer at full opacity without tint is drawn straight into the image. Otherwise it is drawn into a scratch
 * surface, tinted there (multiplied, then cut back to the tiles' own alpha) and laid onto the image at its opacity,
 * so overlapping tiles of one layer do not darken each other as they would at a per-tile opacity.
 *
 * @packageDocumentation
 */

import { drawTinted } from "./tint.ts";
import { CHUNK_CELLS, IMAGE_SIZE, intersects } from "../geometry.ts";
import type { MipLevel, WorldRect } from "../geometry.ts";
import { isNeutralTint, parseTint } from "../layers/layers.ts";
import type { RenderObject } from "../layers/layers.ts";
import { DEFAULT_OBJECT_COLOR, drawObject } from "../layers/objects.ts";
import { MapGeometry } from "../orientation.ts";
import type { GridShape } from "../orientation.ts";
import { imageSize } from "../surface.ts";
import type { Context2D, DrawableImage, Surface } from "../surface.ts";
import { MISSING_COLOR, drawPlaceholder, drawSprite, tileBounds } from "../layers/tiles.ts";
import type { TileAtlas } from "../layers/tiles.ts";

/** Reads the cells of a chunk of 32 by 32 cells of a tile layer. */
export type ChunkReader = (chunkX: number, chunkY: number) => Uint32Array | null;

/** A tile layer to bake. */
export interface BakeTileLayer {
  /** The kind. */
  readonly kind: "tiles";
  /** Reads its chunks: those under the image and those its tiles reach in from. */
  readonly read: ChunkReader;
  /** Its opacity. */
  readonly opacity: number;
  /** Its tint, or `null`. */
  readonly tint: string | null;
}

/** An object layer to bake. */
export interface BakeObjectLayer {
  /** The kind. */
  readonly kind: "objects";
  /** The objects that touch the image, in drawing order. */
  readonly objects: readonly RenderObject[];
  /** Its opacity. */
  readonly opacity: number;
  /** Its tint, or `null`. */
  readonly tint: string | null;
  /** The color of shapes, or `null` for Tiled's gray. */
  readonly color: string | null;
}

/** A layer to bake. */
export type BakeLayer = BakeTileLayer | BakeObjectLayer;

/** What to bake. */
export interface BakeInput {
  /** The map's grid. */
  readonly shape: GridShape;
  /** The image tile's column. */
  readonly imageX: number;
  /** The image tile's row. */
  readonly imageY: number;
  /** The zoom level. */
  readonly level: MipLevel;
  /** The band's layers, bottom first. */
  readonly layers: readonly BakeLayer[];
  /** Whether to leave animated tiles out. */
  readonly skipAnimated: boolean;
  /** Maps a gid to the gid drawn, the frame of an animated tile; the gid itself when absent. */
  readonly frame?: (gid: number) => number;
  /**
   * Chooses the cells of tile layers to draw, by the layer's index in {@link BakeInput.layers}, the stored gid and the
   * cell; every cell when absent.
   */
  readonly include?: (layer: number, gid: number, x: number, y: number) => boolean;
  /**
   * Rectangles in world pixels the repaint is limited to, inside the region; each is widened to whole image pixels.
   * The whole region when absent.
   */
  readonly clip?: readonly WorldRect[];
}

/** Gives scratch surfaces for layers drawn with an opacity or a tint. */
export interface Scratch {
  /**
   * Returns a surface of at least the size, with an identity transform; what it holds is undefined.
   *
   * @param index - 0 or 1: two are needed at once for tinting
   * @param width - the width
   * @param height - the height
   * @returns the surface
   */
  get(index: 0 | 1, width: number, height: number): Surface;
}

/**
 * An image the renderer was given that can no longer be drawn: a bitmap that was closed, or an image that broke. The
 * work that met it is dropped and done again once the view hands in the replacement.
 */
export class ClosedImageError extends Error {
  /**
   * Makes the error.
   */
  constructor() {
    super("A tileset image was closed or is broken; the view must hand the renderer its replacement first");
    this.name = "ClosedImageError";
  }
}

/**
 * Throws when an image can no longer be drawn; a closed `ImageBitmap` reports a size of 0 by 0.
 *
 * @param image - the image
 * @throws ClosedImageError when it has no pixels
 */
export function requireOpen(image: DrawableImage): void {
  const size = imageSize(image);
  if (size.width <= 0 || size.height <= 0) {
    throw new ClosedImageError();
  }
}

/**
 * Returns the size of an image tile at a zoom level, the same for every map: at most 512 by 512 pixels, whatever the
 * cell size.
 *
 * @param level - the level
 * @returns the width and height in pixels
 */
export function chunkImageSize(level: MipLevel): { readonly width: number; readonly height: number } {
  const side = Math.max(1, Math.ceil(IMAGE_SIZE * level));
  return { width: side, height: side };
}

/**
 * Bakes an image tile into a surface, or repaints a region of it.
 *
 * @remarks
 * A region is widened to whole pixels of the image, and every tile that meets the widened region is drawn again, so a
 * repaint at a level where cells do not end on whole pixels leaves no seam. Clip rectangles are widened the same way,
 * so no clip edge is antialiased.
 *
 * @param target - the surface, sized by {@link chunkImageSize}
 * @param scratch - scratch surfaces
 * @param atlas - the atlas
 * @param input - what to bake
 * @param region - the world rectangle to repaint, which is cleared first; the whole image when absent
 * @returns the number of tiles and objects drawn
 * @throws ClosedImageError when a tileset image can no longer be drawn
 */
export function bakeChunk(target: Surface, scratch: Scratch, atlas: TileAtlas, input: BakeInput, region?: WorldRect): number {
  const { imageX, imageY, level } = input;
  const image: WorldRect = { x: imageX * IMAGE_SIZE, y: imageY * IMAGE_SIZE, width: IMAGE_SIZE, height: IMAGE_SIZE };
  const wanted = region === undefined ? image : clipRect(region, image);
  if (wanted === null) {
    return 0;
  }
  const size = chunkImageSize(level);
  const pixel = devicePixelRect(wanted, image, level, size);
  if (pixel.width <= 0 || pixel.height <= 0) {
    return 0;
  }
  const clips = (input.clip ?? []).map((rect) => devicePixelRect(rect, image, level, size)).filter((rect) => rect.width > 0 && rect.height > 0);
  if (input.clip !== undefined && clips.length === 0) {
    return 0;
  }
  // The area drawn again is what the cleared pixels cover in the world, not the rectangle asked for.
  const area: WorldRect = { x: image.x + pixel.x / level, y: image.y + pixel.y / level, width: pixel.width / level, height: pixel.height / level };
  const geometry = new MapGeometry(input.shape);
  const context = target.context;
  const limit = (g: Context2D): void => {
    g.beginPath();
    if (clips.length > 0) {
      for (const rect of clips) {
        g.rect(rect.x, rect.y, rect.width, rect.height);
      }
    } else {
      g.rect(pixel.x, pixel.y, pixel.width, pixel.height);
    }
    g.clip();
  };
  context.save();
  let drawn = 0;
  try {
    context.setTransform(1, 0, 0, 1, 0, 0);
    limit(context);
    context.clearRect(pixel.x, pixel.y, pixel.width, pixel.height);
    context.imageSmoothingEnabled = level < 1;
    for (const [index, layer] of input.layers.entries()) {
      const direct = layer.opacity >= 1 && isNeutralTint(layer.tint);
      if (direct) {
        context.setTransform(level, 0, 0, level, -image.x * level, -image.y * level);
        drawn += drawLayer(context, atlas, geometry, input, index, layer, area, level);
        continue;
      }
      // The scratch surfaces hold the repainted region alone, at their top left: a canvas drawn from after it changed
      // is copied whole, so a small one keeps a patch of a few cells cheap.
      const w = pixel.width;
      const h = pixel.height;
      const plain = scratch.get(0, w, h);
      const g = plain.context;
      g.save();
      try {
        g.setTransform(1, 0, 0, 1, 0, 0);
        g.clearRect(0, 0, w, h);
        g.beginPath();
        if (clips.length > 0) {
          for (const rect of clips) {
            g.rect(rect.x - pixel.x, rect.y - pixel.y, rect.width, rect.height);
          }
        } else {
          g.rect(0, 0, w, h);
        }
        g.clip();
        g.imageSmoothingEnabled = level < 1;
        g.setTransform(level, 0, 0, level, -image.x * level - pixel.x, -image.y * level - pixel.y);
        drawn += drawLayer(g, atlas, geometry, input, index, layer, area, level);
      } finally {
        g.restore();
      }
      let source: Surface = plain;
      let alpha = layer.opacity;
      if (layer.tint !== null && !isNeutralTint(layer.tint)) {
        const tint = parseTint(layer.tint);
        const tinted = scratch.get(1, w, h);
        drawTinted(tinted, plain.canvas, layer.tint, w, h);
        source = tinted;
        alpha *= tint.a / 255;
      }
      context.setTransform(1, 0, 0, 1, 0, 0);
      context.globalAlpha = alpha;
      context.drawImage(source.canvas, 0, 0, w, h, pixel.x, pixel.y, w, h);
      context.globalAlpha = 1;
    }
  } finally {
    context.restore();
  }
  return drawn;
}

/**
 * Returns a world rectangle as whole pixels of an image tile, rounded outward and clamped to the image.
 *
 * @param area - the world rectangle
 * @param image - the image tile's world rectangle
 * @param level - the level
 * @param size - the image size
 * @returns the pixel rectangle
 */
function devicePixelRect(area: WorldRect, image: WorldRect, level: number, size: { width: number; height: number }): WorldRect {
  const x = Math.max(0, Math.floor((area.x - image.x) * level + 1e-6));
  const y = Math.max(0, Math.floor((area.y - image.y) * level + 1e-6));
  const x2 = Math.min(size.width, Math.ceil((area.x + area.width - image.x) * level - 1e-6));
  const y2 = Math.min(size.height, Math.ceil((area.y + area.height - image.y) * level - 1e-6));
  return { x, y, width: Math.max(0, x2 - x), height: Math.max(0, y2 - y) };
}

/**
 * Returns the overlap of two rectangles.
 *
 * @param a - one rectangle
 * @param b - the other
 * @returns the overlap, or `null` when they do not overlap
 */
function clipRect(a: WorldRect, b: WorldRect): WorldRect | null {
  const x = Math.max(a.x, b.x);
  const y = Math.max(a.y, b.y);
  const x2 = Math.min(a.x + a.width, b.x + b.width);
  const y2 = Math.min(a.y + a.height, b.y + b.height);
  return x2 > x && y2 > y ? { x, y, width: x2 - x, height: y2 - y } : null;
}

/**
 * Draws one layer's content that touches an area.
 *
 * @param context - the context in world pixels, clipped to the area
 * @param atlas - the atlas
 * @param geometry - the map's geometry
 * @param input - the bake
 * @param index - the layer's index in the bake
 * @param layer - the layer
 * @param area - the world area
 * @param level - the level, for outline widths
 * @returns the number of tiles or objects drawn
 */
function drawLayer(
  context: Context2D,
  atlas: TileAtlas,
  geometry: MapGeometry,
  input: BakeInput,
  index: number,
  layer: BakeLayer,
  area: WorldRect,
  level: number,
): number {
  if (layer.kind === "objects") {
    let drawn = 0;
    const matrix = geometry.objectMatrix();
    for (const object of layer.objects) {
      drawObject(context, object, atlas, layer.color ?? DEFAULT_OBJECT_COLOR, 1 / level, matrix);
      drawn++;
    }
    return drawn;
  }
  const include = input.include;
  const skip = input.skipAnimated ? (gid: number) => atlas.isAnimated(gid) : null;
  const choose = include === undefined ? skip : (gid: number, x: number, y: number) => (skip?.(gid) ?? false) || !include(index, gid, x, y);
  return drawCells(context, atlas, geometry, layer.read, area, choose, input.frame);
}

/**
 * Reads single cells of a tile layer across its chunks, keeping the chunk last read.
 *
 * @param read - reads chunks
 * @returns a function from a cell to its gid, 0 where nothing is loaded
 */
export function cellReader(read: ChunkReader): (x: number, y: number) => number {
  const chunks = new Map<string, Uint32Array | null>();
  let lastX = Number.NaN;
  let lastY = Number.NaN;
  let last: Uint32Array | null = null;
  return (x, y) => {
    const cx = Math.floor(x / CHUNK_CELLS);
    const cy = Math.floor(y / CHUNK_CELLS);
    if (cx !== lastX || cy !== lastY) {
      const key = `${cx},${cy}`;
      let cells = chunks.get(key);
      if (cells === undefined) {
        cells = read(cx, cy);
        chunks.set(key, cells);
      }
      lastX = cx;
      lastY = cy;
      last = cells;
    }
    return last === null ? 0 : last[(y - cy * CHUNK_CELLS) * CHUNK_CELLS + (x - cx * CHUNK_CELLS)] ?? 0;
  };
}

/**
 * Widens an area by how far tiles reach beyond their cells, the other way round: a tile reaching up is found below.
 *
 * @param area - the area
 * @param atlas - the atlas
 * @returns the area in which cells may draw into it
 */
export function reachArea(area: WorldRect, atlas: TileAtlas): WorldRect {
  const reach = atlas.overhang();
  return {
    x: area.x - reach.right,
    y: area.y - reach.down,
    width: area.width + reach.left + reach.right,
    height: area.height + reach.up + reach.down,
  };
}

/**
 * Draws the cells of a tile layer whose tiles touch an area, in the map's drawing order.
 *
 * @param context - the context in world pixels
 * @param atlas - the atlas
 * @param geometry - the map's geometry
 * @param read - reads chunks
 * @param area - the world area
 * @param skip - leaves out the cells it accepts, by gid and cell, or `null`
 * @param frame - maps a gid to the gid to draw, for animation frames; the gid itself when absent
 * @returns the number of tiles drawn
 * @throws ClosedImageError when a tileset image can no longer be drawn
 */
export function drawCells(
  context: Context2D,
  atlas: TileAtlas,
  geometry: MapGeometry,
  read: ChunkReader,
  area: WorldRect,
  skip: ((gid: number, x: number, y: number) => boolean) | null,
  frame?: (gid: number) => number,
): number {
  const cell = cellReader(read);
  const range = geometry.cellRange(reachArea(area, atlas));
  const tw = geometry.cellWidth;
  const th = geometry.cellHeight;
  const orthogonal = geometry.orientation === "orthogonal";
  const hexagonal = geometry.orientation === "hexagonal";
  let drawn = 0;
  geometry.forEachCell(range, (x, y) => {
    const stored = cell(x, y);
    if (stored === 0 || (skip !== null && skip(stored, x, y))) {
      return;
    }
    const gid = frame === undefined ? stored : frame(stored);
    const sprite = atlas.sprite(gid);
    const origin = geometry.cellOrigin(x, y);
    if (sprite === null) {
      if (intersects({ x: origin.x, y: origin.y, width: tw, height: th }, area)) {
        if (orthogonal) {
          drawPlaceholder(context, origin.x, origin.y, tw, th);
        } else {
          context.fillStyle = MISSING_COLOR;
          context.beginPath();
          geometry.cellPolygon(x, y).forEach((point, index) => (index === 0 ? context.moveTo(point.x, point.y) : context.lineTo(point.x, point.y)));
          context.closePath();
          context.fill();
        }
        drawn++;
      }
      return;
    }
    const bounds = tileBounds(sprite, gid, origin.x, origin.y + th, hexagonal);
    if (intersects(bounds, area)) {
      requireOpen(sprite.image);
      drawSprite(context, sprite, gid, bounds.x, bounds.y, bounds.width, bounds.height, hexagonal);
      drawn++;
    }
  });
  return drawn;
}

/**
 * Makes scratch surfaces from a factory, one per index and size rounded up to a power of two, so a small region gets a
 * small surface; at most 2 times 7 times 7 surfaces up to 512 by 512 pixels.
 *
 * @param create - makes a surface
 * @returns the scratch
 */
export function scratchFrom(create: (width: number, height: number) => Surface): Scratch {
  const kept = new Map<string, Surface>();
  const bucket = (size: number): number => 2 ** Math.max(3, Math.ceil(Math.log2(Math.max(1, size))));
  return {
    get(index: 0 | 1, width: number, height: number): Surface {
      const w = bucket(width);
      const h = bucket(height);
      const key = `${index}:${w}:${h}`;
      let surface = kept.get(key);
      if (surface === undefined) {
        surface = create(w, h);
        kept.set(key, surface);
      }
      return surface;
    },
  };
}
