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
 * The painter: how overlays draw on the map. An overlay never touches a canvas; it makes typed draw calls, each with
 * words for people who cannot see the map, and the renderer decides how and when they reach the screen.
 *
 * @remarks
 * Draw calls are recorded, not drawn at once. Shapes, sprites and images have world sizes: an overlay's static part
 * ({@link MapOverlay.drawChunk}) is recorded once per chunk and baked into an image per chunk and zoom level, like the
 * map itself, so it costs nothing per frame. Icons and labels keep their screen size at every zoom, so they are drawn
 * on every frame from the recorded calls, labels after placement: higher priority first, and a label that would
 * overlap one already placed is left out rather than drawn over it. Labels below their zoom limit are hidden, never
 * shrunk.
 *
 * Colors are semantic ({@link SemanticColor}); the host maps them to the interface's colors, so an overlay looks like
 * the rest of Parison and follows its themes. Labels and icons carry a halo in the paper color, which keeps them
 * legible over any tile.
 *
 * @packageDocumentation
 */

import { intersects } from "./geometry.ts";
import type { Camera, ChunkRect, WorldPoint, WorldRect } from "./geometry.ts";
import type { MapGeometry } from "./orientation.ts";
import type { Context2D } from "./surface.ts";
import type {
  IconStyle,
  ImageFrame,
  ImageStyle,
  LabelStyle,
  MapPainter as PainterContract,
  PaintColor,
  PaintIcon,
  PaintImage,
  SemanticColor,
  ShapeStyle,
  SpriteStyle,
  TileStyle,
} from "./paintTypes.ts";
import { imageSize } from "./surface.ts";

export type {
  Described,
  IconStyle,
  ImageFrame,
  ImageStyle,
  LabelStyle,
  PaintColor,
  PaintIcon,
  PaintImage,
  SemanticColor,
  ShapeStyle,
  SpriteStyle,
  TileStyle,
} from "./paintTypes.ts";
import { drawPlaceholder, drawSprite, FLIP_DIAGONAL, objectSpriteRect, tileBounds } from "./layers/tiles.ts";
import type { TileAtlas } from "./layers/tiles.ts";

/** The values of the semantic colors, and the font of labels. */
export interface PainterTheme {
  /** CSS colors by meaning. */
  readonly colors: Readonly<Record<SemanticColor, string>>;
  /** The font family of labels. */
  readonly font: string;
}

/** The light theme, the interface's colors on light ground. */
export const LIGHT_THEME: PainterTheme = Object.freeze({
  colors: Object.freeze({
    accent: "#145ec1",
    ink: "#12161d",
    paper: "#f5f7f9",
    done: "#40a252",
    missing: "#ea52a8",
    outdated: "#8e6a05",
    problem: "#992328",
    progress: "#2397bc",
    danger: "#c62828",
  }),
  font: "Recursive, system-ui, sans-serif",
});

/** The dark theme. */
export const DARK_THEME: PainterTheme = Object.freeze({
  colors: Object.freeze({
    accent: "#2a71d6",
    ink: "#e9ebef",
    paper: "#0a0c10",
    done: "#5eaa67",
    missing: "#c64396",
    outdated: "#d58206",
    problem: "#bf391a",
    progress: "#27a8d2",
    danger: "#ff8a80",
  }),
  font: "Recursive, system-ui, sans-serif",
});

/**
 * Something drawn over the map by a module or by the editor itself, through a painter.
 *
 * @remarks
 * Both parts are optional. The static part is recorded once per chunk and kept until the overlay says its data
 * changed ({@link MapRenderer.invalidateOverlay}); the live part is recorded on every frame while the overlay is on, so
 * it should draw few items. An overlay that throws is switched off and reported, and the map goes on.
 */
export interface MapOverlay {
  /** The overlay's id, unique among the renderer's overlays. */
  readonly id: string;
  /**
   * Draws what is static per chunk.
   *
   * @param painter - the painter
   * @param chunk - the chunk; items may reach beyond it and are clipped to it
   */
  readonly drawChunk?: (painter: MapPainter, chunk: ChunkRect) => void;
  /**
   * Draws what changes from frame to frame, such as a moving route or others' cursors.
   *
   * @param painter - the painter
   * @param view - the world rectangle the view shows
   * @param time - the wall time in milliseconds
   */
  readonly drawLive?: (painter: MapPainter, view: WorldRect, time: number) => void;
  /**
   * Whether the overlay is drawn in front of the icons of every other overlay, such as the map's object icons: its
   * shapes and then its own icons come last. Overlays in front keep their order among themselves. `false` by default.
   */
  readonly front?: boolean;
  /**
   * The layer the overlay belongs to, such as cells proposed for it: its drawing then moves with the layer's offset
   * and parallax, as the layer's own content does, and it shows only while the layer shows (not hidden, and of the
   * selected variant). Absent for an overlay of the map as a whole, drawn without any shift. Either way it is drawn
   * above every layer, never into one.
   */
  readonly layer?: string;
  /**
   * Whether the overlay shows what is not part of the map yet, such as changes proposed and waiting for a decision.
   * Such an overlay is left out wherever the map is shown as it is rather than as the person works on it, such as the
   * overview. `false` by default.
   */
  readonly pending?: boolean;
}

/** The smallest label size, in screen pixels: smaller labels are drawn at this size. */
export const MIN_LABEL_SIZE = 11;

/** A recorded draw call. */
export type PaintItem =
  | { readonly kind: "rect"; readonly rect: WorldRect; readonly style: ShapeStyle }
  | { readonly kind: "polygon"; readonly points: readonly WorldPoint[]; readonly closed: boolean; readonly style: ShapeStyle }
  | { readonly kind: "circle"; readonly center: WorldPoint; readonly radius: number; readonly style: ShapeStyle }
  | { readonly kind: "icon"; readonly icon: PaintIcon; readonly at: WorldPoint; readonly style: IconStyle }
  | { readonly kind: "sprite"; readonly gid: number; readonly at: WorldPoint; readonly style: SpriteStyle }
  | {
      readonly kind: "image";
      /** The image, as the overlay handed it over. */
      readonly source: PaintImage;
      /** The part of the image drawn, or `null` for the whole image. */
      readonly frame: ImageFrame | null;
      /** Where the frame lands, in world pixels, worked out when it was recorded. */
      readonly rect: WorldRect;
      readonly style: ImageStyle;
    }
  | {
      readonly kind: "tile";
      readonly gid: number;
      /** The cell's left edge. */
      readonly x: number;
      /** The cell's bottom edge. */
      readonly bottom: number;
      /** The cell's size, for the placeholder of a missing tile. */
      readonly cell: { readonly width: number; readonly height: number };
      /** Whether the map is hexagonal, where the diagonal bit turns the tile. */
      readonly hexagonal: boolean;
      readonly style: TileStyle;
    }
  | { readonly kind: "label"; readonly text: string; readonly at: WorldPoint; readonly style: LabelStyle };

/**
 * Records an overlay's draw calls. One painter serves one chunk or one frame; the renderer makes it.
 *
 * @example
 * ```ts
 * const overlay: MapOverlay = {
 *   id: "forage",
 *   drawChunk(painter, chunk) {
 *     for (const area of areasIn(chunk)) {
 *       painter.rect(area.rect, { fill: { css: area.color }, opacity: 0.4, description: `Forage area: ${area.item}` });
 *       painter.label(area.item, area.center, { priority: 1 });
 *     }
 *   },
 * };
 * ```
 */
export class MapPainter implements PainterContract {
  /** The recorded calls. */
  private readonly recorded: PaintItem[] = [];
  /** The map's geometry, for {@link MapPainter.cell}. */
  private readonly geometry: MapGeometry;

  /**
   * Makes a painter.
   *
   * @param geometry - the map's geometry
   */
  constructor(geometry: MapGeometry) {
    this.geometry = geometry;
  }

  /**
   * Returns the recorded calls, in order.
   *
   * @returns the recorded calls, in order
   */
  get items(): readonly PaintItem[] {
    return this.recorded;
  }

  /**
   * Draws a cell of the grid in its own shape: a square or rectangle, a diamond on isometric and staggered maps, a
   * hexagon on hexagonal ones.
   *
   * @param x - the column
   * @param y - the row
   * @param style - the fill, outline and description
   * @throws Error if the description is empty
   */
  cell(x: number, y: number, style: ShapeStyle): void {
    if (this.geometry.orientation === "orthogonal") {
      this.rect(this.geometry.cellRect(x, y), style);
    } else {
      this.polygon(this.geometry.cellPolygon(x, y), style);
    }
  }

  /**
   * Draws a rectangle.
   *
   * @param rect - the rectangle in world pixels
   * @param style - the fill, outline and description
   * @throws Error if the description is empty
   */
  rect(rect: WorldRect, style: ShapeStyle): void {
    this.add({ kind: "rect", rect: { ...rect }, style }, style.description);
  }

  /**
   * Draws a closed polygon.
   *
   * @param points - the corners in world pixels, at least three
   * @param style - the fill, outline and description
   * @throws Error if the description is empty or there are fewer than three points
   */
  polygon(points: readonly WorldPoint[], style: ShapeStyle): void {
    if (points.length < 3) {
      throw new Error(`A polygon needs at least three points, not ${points.length}`);
    }
    this.add({ kind: "polygon", points: [...points], closed: true, style }, style.description);
  }

  /**
   * Draws an open path, such as a route; only its outline is drawn.
   *
   * @param points - the points in world pixels, at least two
   * @param style - the outline and description; a fill is ignored
   * @throws Error if the description is empty or there are fewer than two points
   */
  path(points: readonly WorldPoint[], style: ShapeStyle): void {
    if (points.length < 2) {
      throw new Error(`A path needs at least two points, not ${points.length}`);
    }
    this.add({ kind: "polygon", points: [...points], closed: false, style }, style.description);
  }

  /**
   * Draws a circle, such as a light's radius.
   *
   * @param center - the center in world pixels
   * @param radius - the radius in world pixels, at least 0
   * @param style - the fill, outline and description
   * @throws Error if the description is empty or the radius is negative
   */
  circle(center: WorldPoint, radius: number, style: ShapeStyle): void {
    if (!(radius >= 0)) {
      throw new Error(`A circle's radius is at least 0, not ${radius}`);
    }
    this.add({ kind: "circle", center: { ...center }, radius, style }, style.description);
  }

  /**
   * Draws an icon centered on a point, at the same screen size at every zoom.
   *
   * @param icon - the icon
   * @param at - the center in world pixels
   * @param style - the size, color and description
   * @throws Error if the description is empty
   */
  icon(icon: PaintIcon, at: WorldPoint, style: IconStyle): void {
    this.add({ kind: "icon", icon, at: { ...at }, style }, style.description);
  }

  /**
   * Draws a tile of the map's tilesets as a sprite, anchored as the tileset anchors tile objects (bottom left by
   * default).
   *
   * @param gid - the tile's gid, flip bits allowed
   * @param at - the anchor in world pixels
   * @param style - the size, opacity and description
   * @throws Error if the description is empty
   */
  sprite(gid: number, at: WorldPoint, style: SpriteStyle): void {
    this.add({ kind: "sprite", gid, at: { ...at }, style }, style.description);
  }

  /**
   * Draws a frame of an image standing on a point, its bottom center on the point by default. Only frames that meet
   * the view are drawn; a loading image draws nothing, a missing or broken one the placeholder.
   *
   * @param source - the image, or the state of a referenced image
   * @param frame - the part of the image, in its own pixels; `null` for the whole image
   * @param at - the anchor in world pixels
   * @param style - the size, anchor, opacity, mirroring and description
   * @throws Error if the description is empty, or the frame, the point, a size or the anchor is malformed
   */
  image(source: PaintImage, frame: ImageFrame | null, at: WorldPoint, style: ImageStyle): void {
    if (frame !== null && !(atLeastZero(frame.x) && atLeastZero(frame.y) && positive(frame.width) && positive(frame.height))) {
      throw new Error("An image's frame is a rectangle of finite numbers, at least 0, with a width and height above 0");
    }
    if (!finite(at.x) || !finite(at.y)) {
      throw new Error(`An image stands on a point of finite numbers, not ${at.x}, ${at.y}`);
    }
    if ((style.width !== undefined && !positive(style.width)) || (style.height !== undefined && !positive(style.height))) {
      throw new Error("An image's size in world pixels is a finite number above 0");
    }
    const anchor = style.anchor ?? FOOT;
    if (!finite(anchor.x) || !finite(anchor.y)) {
      throw new Error("An image's anchor is a pair of finite fractions");
    }
    // The size is fixed when recorded: a bitmap that loads or closes later moves nothing, and culling and hit tests
    // need no bitmap.
    let natural = frame;
    if (natural === null) {
      const bitmap = bitmapOf(source);
      const size = bitmap === null || bitmap === LOADING ? null : imageSize(bitmap);
      natural = size !== null && size.width > 0 && size.height > 0 ? { x: 0, y: 0, width: size.width, height: size.height } : null;
    }
    const width = style.width ?? natural?.width ?? MISSING_SIZE;
    const height = style.height ?? natural?.height ?? MISSING_SIZE;
    const rect = { x: at.x - anchor.x * width, y: at.y - anchor.y * height, width, height };
    const copied = frame === null ? null : { x: frame.x, y: frame.y, width: frame.width, height: frame.height };
    this.add({ kind: "image", source, frame: copied, rect, style }, style.description);
  }

  /**
   * Draws a tile in a cell, where and as large as a tile layer draws it there.
   *
   * @param x - the column
   * @param y - the row
   * @param gid - the gid, flip bits allowed; 0 draws nothing
   * @param style - the opacity and description
   * @throws Error if the description is empty
   */
  tile(x: number, y: number, gid: number, style: TileStyle): void {
    if (gid === 0) {
      return;
    }
    const geometry = this.geometry;
    const origin = geometry.cellOrigin(x, y);
    this.add(
      {
        kind: "tile",
        gid,
        x: origin.x,
        bottom: origin.y + geometry.cellHeight,
        cell: { width: geometry.cellWidth, height: geometry.cellHeight },
        hexagonal: geometry.orientation === "hexagonal",
        style,
      },
      style.description,
    );
  }

  /**
   * Draws a label centered above a point, at the same screen size at every zoom; it is placed only where it does not
   * cover another label.
   *
   * @param text - the text, already translated
   * @param at - the point in world pixels; the label's bottom center
   * @param style - the color, size, priority and zoom limit
   */
  label(text: string, at: WorldPoint, style: LabelStyle = {}): void {
    if (text.trim() === "") {
      return;
    }
    this.recorded.push({ kind: "label", text, at: { ...at }, style });
  }

  /**
   * Records an item after checking its description.
   *
   * @param item - the item
   * @param description - its description
   * @throws Error if the description is empty
   */
  private add(item: PaintItem, description: string): void {
    if (typeof description !== "string" || description.trim() === "") {
      throw new Error(`Every ${item.kind} drawn on the map needs a description for people who cannot see it`);
    }
    this.recorded.push(item);
  }
}

/** The anchor of an image without one: the bottom center, where a figure's feet are. */
const FOOT = Object.freeze({ x: 0.5, y: 1 });

/** The side of an image's place, in world pixels, when neither its style, its frame nor its bitmap gives a size. */
const MISSING_SIZE = 16;

/** Stands for an image that is still loading, which draws nothing yet. */
export const LOADING = Symbol("loading");

/**
 * Returns whether a value is a finite number.
 *
 * @param value - the value
 * @returns `true` for a finite number
 */
function finite(value: unknown): value is number {
  return typeof value === "number" && Number.isFinite(value);
}

/**
 * Returns whether a value is a finite number of at least 0.
 *
 * @param value - the value
 * @returns `true` for a finite number of at least 0
 */
function atLeastZero(value: unknown): boolean {
  return finite(value) && value >= 0;
}

/**
 * Returns whether a value is a finite number above 0.
 *
 * @param value - the value
 * @returns `true` for a finite number above 0
 */
function positive(value: unknown): boolean {
  return finite(value) && value > 0;
}

/**
 * Returns the bitmap of a paint image.
 *
 * @param source - the image or the state of one
 * @returns the bitmap; {@link LOADING} while it loads; `null` without one
 */
export function bitmapOf(source: PaintImage): CanvasImageSource | typeof LOADING | null {
  if (source === null || typeof source !== "object") {
    return null;
  }
  if ("status" in source && "bitmap" in source && typeof source.status === "string") {
    if (source.status === "loading") {
      return LOADING;
    }
    return source.bitmap ?? null;
  }
  return source as CanvasImageSource;
}

/**
 * Draws an image item: its frame where it was recorded, the placeholder in its place when its bitmap is missing,
 * closed or cannot be drawn.
 *
 * @remarks
 * A failure of one image never reaches the overlay: what the image is, the person decides with the files, so the map
 * shows its gap, as it does for a missing tile, and goes on. The context's state is saved only when the item changes
 * it, so a crowd of plain frames costs one `drawImage` each.
 *
 * @param context - the context, its transform mapping world pixels
 * @param item - the item
 */
function drawImageItem(context: Context2D, item: Extract<PaintItem, { kind: "image" }>): void {
  const bitmap = bitmapOf(item.source);
  if (bitmap === LOADING) {
    return;
  }
  const { rect, style } = item;
  const opacity = style.opacity ?? 1;
  const size = bitmap === null ? null : imageSize(bitmap);
  if (bitmap !== null && size !== null && size.width > 0 && size.height > 0) {
    const frame = item.frame ?? { x: 0, y: 0, width: size.width, height: size.height };
    const flip = style.flipX === true;
    const saved = flip || opacity !== 1;
    if (saved) {
      context.save();
    }
    try {
      context.globalAlpha *= opacity;
      if (flip) {
        // Mirrored around the frame's own middle, so it keeps its place.
        context.translate(rect.x * 2 + rect.width, 0);
        context.scale(-1, 1);
      }
      context.drawImage(bitmap, frame.x, frame.y, frame.width, frame.height, rect.x, rect.y, rect.width, rect.height);
      return;
    } catch {
      // Drawn below as missing.
    } finally {
      if (saved) {
        context.restore();
      }
    }
  }
  context.save();
  try {
    context.globalAlpha *= opacity;
    drawPlaceholder(context, rect.x, rect.y, rect.width, rect.height);
  } finally {
    context.restore();
  }
}

/**
 * Returns the description of an item.
 *
 * @param item - the item
 * @returns the words
 */
export function describeItem(item: PaintItem): string {
  return item.kind === "label" ? item.style.description ?? item.text : item.style.description;
}

/**
 * Returns whether an item has a world size, and is baked with its chunk, or a screen size, and is drawn per frame.
 *
 * @param item - the item
 * @returns `true` for rectangles, polygons, paths, circles, sprites, images and tiles
 */
export function isWorldSized(item: PaintItem): boolean {
  return item.kind !== "icon" && item.kind !== "label";
}

/**
 * Resolves a paint color.
 *
 * @param color - the color
 * @param theme - the theme
 * @returns CSS
 */
export function cssOf(color: PaintColor, theme: PainterTheme): string {
  return typeof color === "string" ? theme.colors[color] : color.css;
}

/**
 * Draws the world-sized items into a context whose transform maps world pixels to its own.
 *
 * @param context - the context
 * @param items - the items; icons and labels are skipped
 * @param theme - the theme
 * @param atlas - the atlas, for sprites
 * @param pixel - the size of one target pixel in world pixels, for line widths
 * @param cull - the world rectangle being drawn into, such as the view or an image tile; images that do not meet it
 *   are skipped, which keeps a crowd of frames as cheap as the few in view; none draws every image
 */
export function drawWorldItems(context: Context2D, items: readonly PaintItem[], theme: PainterTheme, atlas: TileAtlas, pixel: number, cull?: WorldRect): void {
  for (const item of items) {
    switch (item.kind) {
      case "image":
        if (cull === undefined || intersects(item.rect, cull)) {
          drawImageItem(context, item);
        }
        break;
      case "rect":
        shape(context, item.style, theme, pixel, () => context.rect(item.rect.x, item.rect.y, item.rect.width, item.rect.height));
        break;
      case "polygon":
        shape(context, item.closed ? item.style : { ...item.style, fill: undefined }, theme, pixel, () => {
          item.points.forEach((point, index) => (index === 0 ? context.moveTo(point.x, point.y) : context.lineTo(point.x, point.y)));
          if (item.closed) {
            context.closePath();
          }
        });
        break;
      case "circle":
        shape(context, item.style, theme, pixel, () => context.arc(item.center.x, item.center.y, item.radius, 0, Math.PI * 2));
        break;
      case "sprite": {
        context.save();
        context.globalAlpha *= item.style.opacity ?? 1;
        const rect = spriteRect(item, atlas);
        const sprite = atlas.sprite(item.gid);
        if (sprite === null) {
          drawPlaceholder(context, rect.x, rect.y, rect.width, rect.height);
        } else {
          drawSprite(context, sprite, item.gid, rect.x, rect.y, rect.width, rect.height);
        }
        context.restore();
        break;
      }
      case "tile": {
        context.save();
        context.globalAlpha *= item.style.opacity ?? 1;
        const sprite = atlas.sprite(item.gid);
        if (sprite === null) {
          drawPlaceholder(context, item.x, item.bottom - item.cell.height, item.cell.width, item.cell.height);
        } else {
          const bounds = tileBounds(sprite, item.gid, item.x, item.bottom, item.hexagonal);
          drawSprite(context, sprite, item.gid, bounds.x, bounds.y, bounds.width, bounds.height, item.hexagonal);
        }
        context.restore();
        break;
      }
      default:
        break;
    }
  }
}

/**
 * Returns the world rectangle of a sprite item.
 *
 * @param item - the sprite item
 * @param atlas - the atlas
 * @returns the rectangle
 */
function spriteRect(item: Extract<PaintItem, { kind: "sprite" }>, atlas: TileAtlas): WorldRect {
  const sprite = atlas.sprite(item.gid);
  if (sprite === null) {
    const width = item.style.width ?? 16;
    const height = item.style.height ?? 16;
    return { x: item.at.x, y: item.at.y - height, width, height };
  }
  const diagonal = (item.gid & FLIP_DIAGONAL) !== 0;
  const sized = diagonal ? { ...sprite, width: sprite.height, height: sprite.width } : sprite;
  return objectSpriteRect(sized, item.at, item.style.width ?? 0, item.style.height ?? 0);
}

/**
 * Fills and outlines a path.
 *
 * @param context - the context
 * @param style - the style
 * @param theme - the theme
 * @param pixel - one target pixel in world pixels
 * @param path - adds the path
 */
function shape(context: Context2D, style: ShapeStyle, theme: PainterTheme, pixel: number, path: () => void): void {
  context.save();
  context.globalAlpha *= style.opacity ?? 1;
  context.beginPath();
  path();
  if (style.fill !== undefined) {
    context.fillStyle = cssOf(style.fill, theme);
    context.fill();
  }
  if (style.stroke !== undefined) {
    const width = (style.lineWidth ?? 1) * pixel;
    context.lineWidth = width;
    context.strokeStyle = cssOf(style.stroke, theme);
    context.setLineDash(style.dashed === true ? [4 * width, 3 * width] : []);
    context.stroke();
  }
  context.restore();
}

/**
 * Returns the world bounds of an item, for clipping and hit tests; icons and labels by their anchor and a screen size
 * converted at a zoom.
 *
 * @param item - the item
 * @param atlas - the atlas
 * @param zoom - screen pixels per world pixel
 * @param measure - measures a label's width in screen pixels at its size
 * @returns the bounds
 */
export function itemBounds(item: PaintItem, atlas: TileAtlas, zoom: number, measure: (text: string, size: number) => number): WorldRect {
  switch (item.kind) {
    case "rect":
      return item.rect;
    case "polygon": {
      const xs = item.points.map((point) => point.x);
      const ys = item.points.map((point) => point.y);
      const x = Math.min(...xs);
      const y = Math.min(...ys);
      return { x, y, width: Math.max(...xs) - x, height: Math.max(...ys) - y };
    }
    case "circle":
      return { x: item.center.x - item.radius, y: item.center.y - item.radius, width: item.radius * 2, height: item.radius * 2 };
    case "sprite":
      return spriteRect(item, atlas);
    case "image":
      return item.rect;
    case "tile": {
      const sprite = atlas.sprite(item.gid);
      return sprite === null
        ? { x: item.x, y: item.bottom - item.cell.height, width: item.cell.width, height: item.cell.height }
        : tileBounds(sprite, item.gid, item.x, item.bottom, item.hexagonal);
    }
    case "icon": {
      const half = (item.style.size ?? 16) / 2 / zoom;
      return { x: item.at.x - half, y: item.at.y - half, width: half * 2, height: half * 2 };
    }
    case "label": {
      const size = labelSize(item.style);
      const width = (measure(item.text, size) + 2 * LABEL_PAD) / zoom;
      const height = (size + 2 * LABEL_PAD) / zoom;
      return { x: item.at.x - width / 2, y: item.at.y - height, width, height };
    }
  }
}

/**
 * Returns a label's size in screen pixels.
 *
 * @param style - the label's style
 * @returns the size, at least {@link MIN_LABEL_SIZE}
 */
export function labelSize(style: LabelStyle): number {
  return Math.max(MIN_LABEL_SIZE, style.size ?? 12);
}

/** The origin, standing in for a point an index does not reach. */
const ORIGIN: WorldPoint = Object.freeze({ x: 0, y: 0 });

/** The side of the grid cells label placement looks up neighbors in, in screen pixels. */
const LABEL_GRID = 128;

/** The space around a label's text, in screen pixels. */
const LABEL_PAD = 2;

/** A label that found its place, in screen pixels. */
export interface PlacedLabel {
  /** The label. */
  readonly item: Extract<PaintItem, { kind: "label" }>;
  /** Its box on the screen. */
  readonly box: { readonly x: number; readonly y: number; readonly width: number; readonly height: number };
}

/**
 * Places labels: those under their zoom limit or outside the view are left out; the rest by priority, then in the
 * order given, each only where it does not overlap one already placed.
 *
 * @param labels - the label items
 * @param camera - the camera
 * @param viewWidth - the view's width in screen pixels
 * @param viewHeight - the view's height
 * @param measure - measures a text's width in screen pixels at a size
 * @returns the placed labels, in drawing order
 */
export function placeLabels(
  labels: readonly Extract<PaintItem, { kind: "label" }>[],
  camera: Camera,
  viewWidth: number,
  viewHeight: number,
  measure: (text: string, size: number) => number,
): PlacedLabel[] {
  // Labels whose anchor is far outside the view are left out before they are measured.
  const margin = 512;
  const order = labels
    .map((item, index) => ({ item, index }))
    .filter(({ item }) => {
      if (camera.zoom < (item.style.minZoom ?? 0.25)) {
        return false;
      }
      const x = (item.at.x - camera.x) * camera.zoom;
      const y = (item.at.y - camera.y) * camera.zoom;
      return x > -margin && y > -margin && x < viewWidth + margin && y < viewHeight + margin;
    })
    .sort((a, b) => (b.item.style.priority ?? 0) - (a.item.style.priority ?? 0) || a.index - b.index);
  const placed: PlacedLabel[] = [];
  // Placed boxes by the cells of a coarse grid they touch, so a label is tested against its neighbors only.
  const grid = new Map<string, PlacedLabel[]>();
  const cellsOf = (box: { x: number; y: number; width: number; height: number }): string[] => {
    const keys: string[] = [];
    for (let gy = Math.floor(box.y / LABEL_GRID); gy <= Math.floor((box.y + box.height) / LABEL_GRID); gy++) {
      for (let gx = Math.floor(box.x / LABEL_GRID); gx <= Math.floor((box.x + box.width) / LABEL_GRID); gx++) {
        keys.push(`${gx},${gy}`);
      }
    }
    return keys;
  };
  for (const { item } of order) {
    const size = labelSize(item.style);
    const width = measure(item.text, size) + 2 * LABEL_PAD;
    const height = size + 2 * LABEL_PAD;
    const centerX = (item.at.x - camera.x) * camera.zoom;
    const bottom = (item.at.y - camera.y) * camera.zoom;
    const box = { x: Math.round(centerX - width / 2), y: Math.round(bottom - height), width, height };
    if (box.x + box.width < 0 || box.y + box.height < 0 || box.x > viewWidth || box.y > viewHeight) {
      continue;
    }
    const keys = cellsOf(box);
    if (keys.some((key) => (grid.get(key) ?? []).some((other) => intersects(other.box, box)))) {
      continue;
    }
    const label = { item, box };
    placed.push(label);
    for (const key of keys) {
      const list = grid.get(key) ?? [];
      list.push(label);
      grid.set(key, list);
    }
  }
  return placed;
}

/**
 * Draws the screen-sized items, icons and placed labels, into a context in device pixels.
 *
 * @param context - the context, its transform reset by the caller
 * @param icons - the icon items
 * @param labels - the placed labels
 * @param camera - the camera
 * @param pixelRatio - device pixels per screen pixel
 * @param theme - the theme
 */
export function drawScreenItems(
  context: Context2D,
  icons: readonly Extract<PaintItem, { kind: "icon" }>[],
  labels: readonly PlacedLabel[],
  camera: Camera,
  pixelRatio: number,
  theme: PainterTheme,
): void {
  for (const item of icons) {
    const size = item.style.size ?? 16;
    const x = ((item.at.x - camera.x) * camera.zoom - size / 2) * pixelRatio;
    const y = ((item.at.y - camera.y) * camera.zoom - size / 2) * pixelRatio;
    context.save();
    context.setTransform(pixelRatio, 0, 0, pixelRatio, Math.round(x), Math.round(y));
    if ("image" in item.icon) {
      context.drawImage(item.icon.image, 0, 0, size, size);
    } else if (typeof Path2D !== "undefined") {
      const scale = size / 24;
      context.scale(scale, scale);
      context.lineCap = "round";
      context.lineJoin = "round";
      const paths = item.icon.paths.map((data) => new Path2D(data));
      context.strokeStyle = theme.colors.paper;
      context.lineWidth = 5;
      for (const path of paths) {
        context.stroke(path);
      }
      context.strokeStyle = cssOf(item.style.color ?? "ink", theme);
      context.lineWidth = 2;
      for (const path of paths) {
        context.stroke(path);
      }
    }
    context.restore();
  }
  for (const { item, box } of labels) {
    const size = labelSize(item.style);
    context.save();
    context.setTransform(pixelRatio, 0, 0, pixelRatio, 0, 0);
    context.font = `500 ${size}px ${theme.font}`;
    context.textAlign = "center";
    context.textBaseline = "middle";
    context.lineJoin = "round";
    const x = box.x + box.width / 2;
    const y = box.y + box.height / 2;
    context.strokeStyle = theme.colors.paper;
    context.lineWidth = 3;
    context.strokeText(item.text, x, y);
    context.fillStyle = cssOf(item.style.color ?? "ink", theme);
    context.fillText(item.text, x, y);
    context.restore();
  }
}

/**
 * Returns whether an item lies under a world point.
 *
 * @param item - the item
 * @param point - the point
 * @param atlas - the atlas
 * @param zoom - screen pixels per world pixel
 * @param measure - measures labels
 * @param tolerance - how near a path still counts, in world pixels
 * @returns `true` when under the point
 */
export function itemHits(
  item: PaintItem,
  point: WorldPoint,
  atlas: TileAtlas,
  zoom: number,
  measure: (text: string, size: number) => number,
  tolerance: number,
): boolean {
  if (item.kind === "circle") {
    return Math.hypot(point.x - item.center.x, point.y - item.center.y) <= item.radius + tolerance;
  }
  if (item.kind === "polygon") {
    if (item.closed && insidePolygon(item.points, point)) {
      return true;
    }
    for (let i = 1; i < item.points.length + (item.closed ? 1 : 0); i++) {
      const a = item.points[i - 1] ?? ORIGIN;
      const b = item.points[i % item.points.length] ?? ORIGIN;
      if (segmentDistance(point, a, b) <= tolerance) {
        return true;
      }
    }
    return false;
  }
  const bounds = itemBounds(item, atlas, zoom, measure);
  return point.x >= bounds.x && point.x <= bounds.x + bounds.width && point.y >= bounds.y && point.y <= bounds.y + bounds.height;
}

/**
 * Returns whether a point lies in a polygon, by the even-odd rule.
 *
 * @param points - the corners
 * @param point - the point
 * @returns `true` when inside
 */
function insidePolygon(points: readonly WorldPoint[], point: WorldPoint): boolean {
  let result = false;
  for (let i = 0, j = points.length - 1; i < points.length; j = i++) {
    const a = points[i] ?? ORIGIN;
    const b = points[j] ?? ORIGIN;
    if (a.y > point.y !== b.y > point.y && point.x < ((b.x - a.x) * (point.y - a.y)) / (b.y - a.y) + a.x) {
      result = !result;
    }
  }
  return result;
}

/**
 * Returns the distance of a point from a segment.
 *
 * @param point - the point
 * @param a - the segment's start
 * @param b - its end
 * @returns the distance
 */
function segmentDistance(point: WorldPoint, a: WorldPoint, b: WorldPoint): number {
  const dx = b.x - a.x;
  const dy = b.y - a.y;
  const length = dx * dx + dy * dy;
  const t = length === 0 ? 0 : Math.max(0, Math.min(1, ((point.x - a.x) * dx + (point.y - a.y) * dy) / length));
  return Math.hypot(point.x - (a.x + t * dx), point.y - (a.y + t * dy));
}
