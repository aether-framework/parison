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
 * Cut-outs: what of the map stands in front of a figure, drawn over that figure alone.
 *
 * @remarks
 * The map's cached images hold all of a layer's trees in one picture, and a figure is drawn on top of it. Where a tree
 * stands in front of a figure, the figure's picture is therefore put together first: the figure, and on its pixels
 * alone (`source-atop`) the trees in front of it, exactly as the cached image shows them. That picture lies in a slot of
 * one shared sheet and is laid on the map like any other. No cached image changes when a figure walks, and nothing of a
 * tree is drawn onto the map a second time, so shadows stay as light as they are.
 *
 * A picture is put together again only when something about it changed. A crowd that stands still, also while the view
 * pans, costs one draw for each figure.
 *
 * @packageDocumentation
 */

import { requireOpen } from "../bake/bake.ts";
import type { Scratch } from "../bake/bake.ts";
import { drawTinted } from "../bake/tint.ts";
import { deviceRect, IMAGE_SIZE, imageRect, imagesOf, intersects } from "../geometry.ts";
import type { Camera, DeviceRect, MipLevel, WorldPoint, WorldRect } from "../geometry.ts";
import type { ObjectIndex } from "../hit.ts";
import { isNeutralTint, parseTint } from "../layers/layers.ts";
import type { ObjectRenderLayer, RenderObject } from "../layers/layers.ts";
import { DEFAULT_OBJECT_COLOR, drawObject, objectFrame, OUTLINE_PAD, sortForDrawing } from "../layers/objects.ts";
import type { TileAtlas } from "../layers/tiles.ts";
import type { Affine } from "../orientation.ts";
import { bitmapOf, drawWorldItems, LOADING } from "../painter.ts";
import type { PainterTheme, PaintItem } from "../painter.ts";
import { imageSize } from "../surface.ts";
import type { Context2D, Surface, SurfaceFactory } from "../surface.ts";
import { SlotSheet } from "./sheet.ts";
import type { SheetSlot } from "./sheet.ts";

/** A figure is cut out whole up to this many device pixels a side; a larger one only where it is in view. */
const WHOLE_SIDE = 512;

/** How many pixels of a cached image around a region take part when it is enlarged or reduced. */
const SAMPLED = 2;

/** By how much a lower edge must lie below a figure's feet, in world pixels, to stand in front of it. */
const IN_FRONT = 1e-6;

/** A layer whose objects may stand in front of figures. */
export interface CoverLayer {
  /** The layer. */
  readonly layer: ObjectRenderLayer;
  /** Where its objects lie. */
  readonly index: ObjectIndex;
  /** How far it is shifted on the screen, in world pixels. */
  readonly shift: WorldPoint;
  /** The opacity its cached images are laid with, beside its own. */
  readonly dim: number;
}

/** What every cut-out of a frame shares. */
export interface CutOutFrame {
  /** The camera, on whole device pixels. */
  readonly camera: Camera;
  /** Device pixels per CSS pixel. */
  readonly pixelRatio: number;
  /** The zoom level of the cached images. */
  readonly level: MipLevel;
  /** The canvas in device pixels. */
  readonly canvas: WorldRect;
  /** The atlas. */
  readonly atlas: TileAtlas;
  /** The map's object matrix. */
  readonly matrix: Affine;
  /** The colors of figures without a picture. */
  readonly theme: PainterTheme;
  /** Scratch surfaces for layers laid as one sheet. */
  readonly scratch: Scratch;
}

/** A figure to cut out. */
export interface CutOutFigure {
  /** The figure's id. */
  readonly id: string;
  /** Its picture or dot in device pixels of the view. */
  readonly item: PaintItem;
  /** What the item covers in device pixels of the view. */
  readonly bounds: WorldRect;
  /** How far down its feet stand, in world pixels. */
  readonly foot: number;
}

/** The objects of a layer that stand in front of a figure, in drawing order. */
interface Cover {
  /** The layer. */
  readonly from: CoverLayer;
  /** The objects. */
  readonly objects: readonly RenderObject[];
}

/** A picture on the sheet that was put together. */
interface Kept {
  /** Where it lies. */
  readonly slot: SheetSlot;
  /** Everything it follows from; the same values give the same picture. */
  made: readonly unknown[];
  /** The round it was last used in. */
  round: number;
}

/** A figure with everything in front of it, ready to be laid on the view. */
export interface CutOut {
  /** The figure. */
  readonly figure: CutOutFigure;
  /** The part of the view it covers, in whole device pixels. */
  readonly region: DeviceRect;
  /** What stands in front, the lowest layer first. */
  readonly covers: readonly Cover[];
  /** Its slot, or `null` when the sheet was full and it is put together while it is drawn. */
  readonly slot: SheetSlot | null;
}

/** Puts figures and what stands in front of them together, and keeps the result from frame to frame. */
export class CutOuts {
  /** The sheet. */
  private readonly sheet: SlotSheet;
  /** Makes the canvas for what finds no room on the sheet. */
  private readonly surfaces: SurfaceFactory;
  /** The pictures on the sheet, by figure. */
  private readonly kept = new Map<string, Kept>();
  /** The canvas for what finds no room on the sheet, used by one figure after the other, or `null`. */
  private spare: Surface | null = null;
  /** Whether the spare canvas was used in this round. */
  private spareUsed = false;
  /** Counts the frames. */
  private round = 0;
  /** What the frame shares. */
  private frame: CutOutFrame | null = null;
  /** How many pictures were put together in this round. */
  private count = 0;

  /**
   * Makes cut-outs without any canvas yet.
   *
   * @param surfaces - makes the canvases
   */
  constructor(surfaces: SurfaceFactory) {
    this.surfaces = surfaces;
    this.sheet = new SlotSheet(surfaces);
  }

  /**
   * Returns the bytes of the canvases.
   *
   * @returns the bytes: at most 8 MiB and, only while figures find no room on the sheet, one canvas of at most four
   *   times the view
   */
  get bytes(): number {
    return this.sheet.bytes + (this.spare === null ? 0 : this.spare.canvas.width * this.spare.canvas.height * 4);
  }

  /**
   * Returns how many pictures this frame put together; the others were kept from the frame before.
   *
   * @returns the number
   */
  get composed(): number {
    return this.count;
  }

  /**
   * Starts a frame.
   *
   * @param frame - what its cut-outs share
   */
  begin(frame: CutOutFrame): void {
    this.round++;
    this.frame = frame;
    this.count = 0;
    this.spareUsed = false;
    if (this.sheet.settle()) {
      this.kept.clear();
      this.sheet.clear(false);
    }
  }

  /**
   * Prepares a figure. All figures of a frame are prepared before the first is drawn: a canvas that is drawn from and
   * then changed is copied whole.
   *
   * @param figure - the figure, which meets the view
   * @param layers - the layers it is sorted among, the lowest first
   * @returns the cut-out, or `null` when nothing stands in front of the figure and it is drawn as it is
   * @throws ClosedImageError when an image of something in front can no longer be drawn
   */
  prepare(figure: CutOutFigure, layers: readonly CoverLayer[]): CutOut | null {
    const frame = this.current();
    const picture = figure.item.kind === "image" ? bitmapOf(figure.item.source) : null;
    if (layers.length === 0 || picture === LOADING) {
      return null;
    }
    const region = regionOf(figure, frame);
    const covers = layers.map((from) => ({ from, objects: inFront(region, figure.foot, from, frame) })).filter(({ objects }) => objects.length > 0);
    if (covers.length === 0) {
      return null;
    }
    const made = isLive(picture) ? null : ingredients(figure, picture, region, covers, frame);
    // Two figures of one id share no slot.
    let key = figure.id;
    for (let twin = 1; this.kept.get(key)?.round === this.round; twin++) {
      key = `${figure.id}\n${twin}`;
    }
    let kept = this.kept.get(key);
    if (kept !== undefined && made !== null && same(kept.made, made)) {
      kept.round = this.round;
      return { figure, region, covers, slot: kept.slot };
    }
    if (kept !== undefined && (kept.slot.width < region.width || kept.slot.height < region.height || kept.slot.width * kept.slot.height > 4 * (region.width + 16) * (region.height + 16))) {
      this.forget(key, kept);
      kept = undefined;
    }
    if (kept === undefined) {
      const slot = this.sheet.take(region.width, region.height) ?? this.takeAfterSweep(region);
      if (slot === null) {
        return { figure, region, covers, slot: null };
      }
      kept = { slot, made: [], round: this.round };
      this.kept.set(key, kept);
    }
    kept.round = this.round;
    // What fails halfway is put together anew the next time.
    kept.made = [];
    this.compose(this.sheet.surface.context, kept.slot, { figure, region, covers, slot: kept.slot }, frame);
    kept.made = made ?? [];
    return { figure, region, covers, slot: kept.slot };
  }

  /**
   * Lays a cut-out on the view.
   *
   * @param context - the view's context, with an identity transform
   * @param cutOut - the cut-out, prepared in this frame
   * @throws ClosedImageError when an image of something in front can no longer be drawn
   */
  draw(context: Context2D, cutOut: CutOut): void {
    const { region, slot } = cutOut;
    let source = slot === null ? null : this.sheet.surface;
    if (source === null) {
      source = this.spareOf(region);
      this.compose(source.context, { x: 0, y: 0 }, cutOut, this.current());
    }
    context.imageSmoothingEnabled = false;
    context.drawImage(source.canvas, slot?.x ?? 0, slot?.y ?? 0, region.width, region.height, region.x, region.y, region.width, region.height);
  }

  /**
   * Ends a frame: what it did not use is given back.
   */
  end(): void {
    this.sweep();
    if (!this.spareUsed) {
      this.spare = null;
    }
    this.frame = null;
  }

  /**
   * Forgets everything, canvases included.
   */
  clear(): void {
    this.kept.clear();
    this.sheet.clear();
    this.spare = null;
  }

  /**
   * Returns what the frame shares.
   *
   * @returns the frame
   * @throws Error outside a frame
   */
  private current(): CutOutFrame {
    if (this.frame === null) {
      throw new Error("A cut-out is prepared and drawn between the begin and the end of a frame");
    }
    return this.frame;
  }

  /**
   * Gives back the slots this frame has not used so far and tries once more.
   *
   * @param region - the region that found no room
   * @returns the slot, or `null`
   */
  private takeAfterSweep(region: DeviceRect): SheetSlot | null {
    return this.sweep() ? this.sheet.take(region.width, region.height) : null;
  }

  /**
   * Gives back every slot this frame has not used.
   *
   * @returns `true` when there was one
   */
  private sweep(): boolean {
    const before = this.kept.size;
    for (const [key, kept] of this.kept) {
      if (kept.round !== this.round) {
        this.forget(key, kept);
      }
    }
    return this.kept.size < before;
  }

  /**
   * Gives a slot back.
   *
   * @param key - the figure
   * @param kept - what was kept of it
   */
  private forget(key: string, kept: Kept): void {
    this.kept.delete(key);
    this.sheet.release(kept.slot);
  }

  /**
   * Returns the spare canvas, at least of a region's size.
   *
   * @param region - the region
   * @returns the canvas
   */
  private spareOf(region: DeviceRect): Surface {
    const size = this.spare?.canvas;
    if (this.spare === null || size === undefined || size.width < region.width || size.height < region.height) {
      const side = (wanted: number, had = 0): number => Math.max(had, 2 ** Math.ceil(Math.log2(wanted)));
      this.spare = this.surfaces.create(side(region.width, size?.width), side(region.height, size?.height));
    }
    this.spareUsed = true;
    return this.spare;
  }

  /**
   * Puts a figure and what stands in front of it together.
   *
   * @param g - the context drawn into
   * @param at - where the region's top left corner lies in it
   * @param cutOut - the figure and what stands in front of it
   * @param frame - what the frame shares
   */
  private compose(g: Context2D, at: WorldPoint, { figure, region, covers }: CutOut, frame: CutOutFrame): void {
    this.count++;
    g.save();
    try {
      g.setTransform(1, 0, 0, 1, 0, 0);
      g.beginPath();
      g.rect(at.x, at.y, region.width, region.height);
      g.clip();
      g.clearRect(at.x, at.y, region.width, region.height);
      g.imageSmoothingEnabled = frame.camera.zoom * frame.pixelRatio < 1;
      g.translate(at.x - region.x, at.y - region.y);
      drawWorldItems(g, [figure.item], frame.theme, frame.atlas, frame.pixelRatio);
      g.globalCompositeOperation = "source-atop";
      for (const cover of covers) {
        for (const part of partsOf(region, cover, frame)) {
          layCover(g, { x: at.x - region.x, y: at.y - region.y }, part, cover.from, frame);
        }
      }
    } finally {
      g.restore();
    }
  }
}

/** The objects in front of a figure within one image tile, or within all of them where the tiles fit seamlessly. */
interface Part {
  /** The world rectangle of the image tile the objects are placed by. */
  readonly image: WorldRect;
  /** Where that tile lies in the view, in device pixels. */
  readonly rect: DeviceRect;
  /** The part of the region to draw, in device pixels of the view. */
  readonly region: DeviceRect;
  /** The objects that reach into it. */
  readonly objects: readonly RenderObject[];
}

/**
 * Returns the region of the view a figure is cut out in: the whole figure, so that it is kept while the view pans, or
 * what is in view of a very large one.
 *
 * @param figure - the figure
 * @param frame - what the frame shares
 * @returns the region in whole device pixels
 */
function regionOf({ item, bounds }: CutOutFigure, frame: CutOutFrame): DeviceRect {
  // A dot has an outline around its circle.
  const around = item.kind === "image" ? 0 : 2 * frame.pixelRatio;
  const x = Math.floor(bounds.x - around);
  const y = Math.floor(bounds.y - around);
  const x2 = Math.ceil(bounds.x + bounds.width + around);
  const y2 = Math.ceil(bounds.y + bounds.height + around);
  const whole = { x, y, width: x2 - x, height: y2 - y };
  return whole.width <= WHOLE_SIDE && whole.height <= WHOLE_SIDE ? whole : overlap(whole, frame.canvas);
}

/**
 * Returns the overlap of two device rectangles that meet.
 *
 * @param a - one rectangle
 * @param b - the other
 * @returns the overlap
 */
function overlap(a: WorldRect, b: WorldRect): DeviceRect {
  const x = Math.max(a.x, b.x);
  const y = Math.max(a.y, b.y);
  return { x, y, width: Math.min(a.x + a.width, b.x + b.width) - x, height: Math.min(a.y + a.height, b.y + b.height) - y };
}

/**
 * Returns the objects of a layer that stand in front of a figure, in drawing order.
 *
 * @param region - the figure's region in device pixels of the view
 * @param foot - how far down the figure's feet stand, in world pixels
 * @param from - the layer
 * @param frame - what the frame shares
 * @returns the objects
 */
function inFront(region: DeviceRect, foot: number, { layer, index, shift }: CoverLayer, frame: CutOutFrame): readonly RenderObject[] {
  const scale = frame.camera.zoom * frame.pixelRatio;
  // One device pixel for the rounding of the layer's shift, one image pixel for an outline.
  const around = 1 / scale + 1 / frame.level;
  const rect = {
    x: region.x / scale + frame.camera.x - shift.x - around,
    y: region.y / scale + frame.camera.y - shift.y - around,
    width: region.width / scale + 2 * around,
    height: region.height / scale + 2 * around,
  };
  const ids = index.reaching(rect, foot - shift.y + IN_FRONT, OUTLINE_PAD);
  if (ids.length === 0) {
    return [];
  }
  const objects = ids.map((id) => layer.objects.get(id)).filter((object): object is RenderObject => object !== undefined && object.visible && object.opacity > 0);
  return objects.length < 2 ? objects : sortForDrawing(objects, layer.drawOrder, frame.atlas, frame.matrix, (object) => index.boundsOf(object.id));
}

/**
 * Divides what stands in front of a figure by the image tiles that show it on the map. At most zooms neighboring tiles
 * fit seamlessly and one part does for all; at others each tile is rounded to whole device pixels on its own, and what
 * is laid over the figure follows each of them.
 *
 * @param region - the figure's region in device pixels of the view
 * @param cover - the objects
 * @param frame - what the frame shares
 * @returns the parts
 */
function partsOf(region: DeviceRect, { from, objects }: Cover, frame: CutOutFrame): Part[] {
  const { camera, pixelRatio } = frame;
  const scale = camera.zoom * pixelRatio;
  const tiles = tilesOf(region, from.shift, frame);
  const first = imageRect(tiles.x0, tiles.y0);
  const size = IMAGE_SIZE * scale;
  const single = tiles.x0 === tiles.x1 && tiles.y0 === tiles.y1;
  // All of it must fit one scratch surface, which is as large as an image tile.
  const room = (IMAGE_SIZE - 2 * SAMPLED - 2) * (scale / frame.level);
  if (single || (Number.isInteger(size) && region.width <= room && region.height <= room)) {
    return [{ image: first, rect: deviceRect(first, camera, pixelRatio, from.shift), region, objects }];
  }
  const parts: Part[] = [];
  for (let iy = tiles.y0; iy <= tiles.y1; iy++) {
    for (let ix = tiles.x0; ix <= tiles.x1; ix++) {
      const image = imageRect(ix, iy);
      const rect = deviceRect(image, camera, pixelRatio, from.shift);
      const part = overlap(region, rect);
      if (part.width > 0 && part.height > 0) {
        const reaching = objects.filter((object) => intersects(from.index.boundsOf(object.id) ?? image, image));
        if (reaching.length > 0) {
          parts.push({ image, rect, region: part, objects: reaching });
        }
      }
    }
  }
  return parts;
}

/**
 * Returns the image tiles of a layer a region of the view lies on.
 *
 * @param region - the region in device pixels
 * @param shift - the layer's shift in world pixels
 * @param frame - what the frame shares
 * @returns the range; one pixel wider than the region, as tiles are rounded to whole pixels
 */
function tilesOf(region: DeviceRect, shift: WorldPoint, { camera, pixelRatio }: CutOutFrame): ReturnType<typeof imagesOf> {
  const scale = camera.zoom * pixelRatio;
  return imagesOf({
    x: (region.x - 1) / scale + camera.x - shift.x,
    y: (region.y - 1) / scale + camera.y - shift.y,
    width: (region.width + 2) / scale,
    height: (region.height + 2) / scale,
  });
}

/**
 * Lays objects on the figure's pixels as the map's cached image shows them.
 *
 * @param g - the context, clipped to the figure's region, laying only on what is drawn already
 * @param shift - from device pixels of the view to the context's
 * @param part - the objects and their image tile
 * @param from - the layer
 * @param frame - what the frame shares
 */
function layCover(g: Context2D, shift: WorldPoint, part: Part, from: CoverLayer, frame: CutOutFrame): void {
  const { layer } = from;
  const { image, rect, region, objects } = part;
  const { atlas, matrix, level } = frame;
  for (const object of objects) {
    const sprite = object.gid === 0 ? null : atlas.sprite(object.gid);
    if (sprite !== null) {
      requireOpen(sprite.image);
    }
  }
  const tint = layer.tint === null || isNeutralTint(layer.tint) ? null : layer.tint;
  const alpha = layer.opacity * from.dim * (tint === null ? 1 : parseTint(tint).a / 255);
  const color = layer.color ?? DEFAULT_OBJECT_COLOR;
  // The edges of an image tile are rounded each on its own, so it may be a pixel wider than high.
  const across = rect.width / IMAGE_SIZE;
  const down = rect.height / IMAGE_SIZE;
  g.save();
  try {
    g.setTransform(1, 0, 0, 1, shift.x, shift.y);
    g.beginPath();
    g.rect(region.x, region.y, region.width, region.height);
    g.clip();
    g.globalAlpha = alpha;
    const alone = alpha >= 1 || (objects.length === 1 && objects[0]?.gid !== 0);
    if (tint === null && alone && across === down && (across === level || (Number.isInteger(across) && objects.every((object) => onPixels(object, atlas, matrix))))) {
      g.imageSmoothingEnabled = level < 1;
      g.translate(rect.x, rect.y);
      g.scale(across, down);
      g.translate(-image.x, -image.y);
      for (const object of objects) {
        drawObject(g, object, atlas, color, 1 / level, matrix);
      }
      return;
    }
    // As the cached image: drawn in its pixels, tinted as one sheet, then enlarged or reduced as it is.
    const pixelAcross = across / level;
    const pixelDown = down / level;
    const [x, width] = sampled(region.x - rect.x, region.width, rect.width, pixelAcross);
    const [y, height] = sampled(region.y - rect.y, region.height, rect.height, pixelDown);
    const plain = frame.scratch.get(0, width, height);
    const s = plain.context;
    s.save();
    try {
      s.setTransform(1, 0, 0, 1, 0, 0);
      s.clearRect(0, 0, width, height);
      s.beginPath();
      s.rect(0, 0, width, height);
      s.clip();
      s.imageSmoothingEnabled = level < 1;
      s.setTransform(level, 0, 0, level, -image.x * level - x, -image.y * level - y);
      for (const object of objects) {
        drawObject(s, object, atlas, color, 1 / level, matrix);
      }
    } finally {
      s.restore();
    }
    let sheet = plain;
    if (tint !== null) {
      sheet = frame.scratch.get(1, width, height);
      drawTinted(sheet, plain.canvas, tint, width, height);
    }
    g.imageSmoothingEnabled = pixelAcross < 1;
    g.drawImage(sheet.canvas, 0, 0, width, height, rect.x + x * pixelAcross, rect.y + y * pixelDown, width * pixelAcross, height * pixelDown);
  } finally {
    g.restore();
  }
}

/**
 * Returns which pixels of a cached image take part in a stretch of the view.
 *
 * @param from - where the stretch starts, in device pixels from the image's edge
 * @param length - its length in device pixels
 * @param whole - the image's length in device pixels
 * @param perPixel - device pixels per pixel of the image
 * @returns the first pixel and their number; only pixels of the image when the stretch lies within it
 */
function sampled(from: number, length: number, whole: number, perPixel: number): readonly [number, number] {
  const inside = from >= 0 && from + length <= whole;
  const first = Math.floor(from / perPixel) - SAMPLED;
  const last = Math.ceil((from + length) / perPixel) + SAMPLED;
  const start = inside ? Math.max(0, first) : first;
  return [start, (inside ? Math.min(Math.round(whole / perPixel), last) : last) - start];
}

/**
 * Returns whether an object's picture lies on whole pixels of the map at its own size, so that it can be enlarged
 * directly.
 *
 * @param object - the object
 * @param atlas - the atlas
 * @param matrix - the map's object matrix
 * @returns `true` when it does
 */
function onPixels(object: RenderObject, atlas: TileAtlas, matrix: Affine): boolean {
  const sprite = object.gid === 0 || object.rotation !== 0 ? null : atlas.sprite(object.gid);
  if (sprite === null) {
    return false;
  }
  const frame = objectFrame(object, atlas, matrix);
  const own = (frame.width === sprite.width && frame.height === sprite.height) || (frame.width === sprite.height && frame.height === sprite.width);
  return own && Number.isInteger(frame.x) && Number.isInteger(frame.y);
}

/**
 * Returns whether a picture may change without becoming another object, as a canvas or a video does.
 *
 * @param picture - the picture
 * @returns `true` when it may
 */
function isLive(picture: CanvasImageSource | null | typeof LOADING): boolean {
  return picture !== null && typeof picture === "object" && ("getContext" in picture || "videoWidth" in picture);
}

/**
 * Lists everything a cut-out's picture follows from.
 *
 * @param figure - the figure
 * @param picture - its bitmap, or `null` without one
 * @param region - its region in the view
 * @param covers - what stands in front
 * @param frame - what the frame shares
 * @returns the values; equal values give an equal picture
 */
function ingredients(figure: CutOutFigure, picture: CanvasImageSource | null | typeof LOADING, region: DeviceRect, covers: readonly Cover[], frame: CutOutFrame): unknown[] {
  const { item, bounds } = figure;
  const made: unknown[] = [picture, frame.atlas, frame.level, frame.camera.zoom * frame.pixelRatio, bounds.x - region.x, bounds.y - region.y, bounds.width, bounds.height, region.width, region.height];
  if (item.kind === "image") {
    const size = picture === null || picture === LOADING ? null : imageSize(picture);
    const part = item.frame;
    made.push(size?.width, size?.height, part?.x, part?.y, part?.width, part?.height, item.style.opacity, item.style.flipX);
  } else {
    made.push(frame.theme);
  }
  for (const { from, objects } of covers) {
    const { layer, shift, dim } = from;
    made.push(layer.id, layer.opacity, layer.tint, layer.color, dim, ...objects);
    const tiles = tilesOf(region, shift, frame);
    for (let iy = tiles.y0; iy <= tiles.y1; iy++) {
      for (let ix = tiles.x0; ix <= tiles.x1; ix++) {
        const rect = deviceRect(imageRect(ix, iy), frame.camera, frame.pixelRatio, shift);
        made.push(ix, iy, rect.x - region.x, rect.y - region.y, rect.width, rect.height);
      }
    }
  }
  return made;
}

/**
 * Compares two lists of values.
 *
 * @param a - one list
 * @param b - the other
 * @returns `true` when they hold the same values in the same order
 */
function same(a: readonly unknown[], b: readonly unknown[]): boolean {
  return a.length === b.length && a.every((value, index) => Object.is(value, b[index]));
}
