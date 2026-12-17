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
 * Tiles: what a cell value means and how a tile is drawn. A cell holds a Tiled global tile id (gid), whose top bits
 * flip and rotate the tile; the atlas resolves the rest to an image, a source rectangle and an animation.
 *
 * @packageDocumentation
 */

import type { WorldPoint } from "../geometry.ts";
import type { Context2D, DrawableImage } from "../surface.ts";

/** The gid bit that flips a tile horizontally. */
export const FLIP_HORIZONTAL = 0x80000000;
/** The gid bit that flips a tile vertically. */
export const FLIP_VERTICAL = 0x40000000;
/** The gid bit that flips a tile over its anti-diagonal (a quarter turn with a flip). */
export const FLIP_DIAGONAL = 0x20000000;
/** The gid bit that turns a hexagonal tile by 120 degrees; ignored on the orthogonal grid. */
export const ROTATE_HEXAGONAL = 0x10000000;
/** The bits of a gid that name the tile. */
export const GID_MASK = 0x0fffffff;

/** One frame of a tile's animation. */
export interface AnimationFrame {
  /** The local id of the tile the frame shows, in the same tileset. */
  readonly tileId: number;
  /** How long the frame shows, in milliseconds. */
  readonly duration: number;
}

/** An image with the variants that replace it, such as one sheet per season. */
export interface VariantImage {
  /** The image shown when no variant applies; `null` while it is not loaded or when it is missing. */
  readonly base: DrawableImage | null;
  /** The images of variants; the first one whose dimension is selected with its value wins. */
  readonly variants?: readonly {
    /** The variant dimension, such as `season`. */
    readonly dimension: string;
    /** The value, such as `winter`. */
    readonly value: string;
    /** The image; `null` while it is not loaded, which falls back to the base. */
    readonly image: DrawableImage | null;
  }[];
}

/** A tile of a tileset with something of its own: an image, a sub-rectangle or an animation. */
export interface AtlasTile<I = DrawableImage | null> {
  /** The tile's own image, for image-collection tilesets. */
  readonly image?: I;
  /** The part of the image the tile shows; the whole image when absent. */
  readonly rect?: { readonly x: number; readonly y: number; readonly width: number; readonly height: number };
  /** The animation; absent or empty for a still tile. */
  readonly animation?: readonly AnimationFrame[];
}

/** How a tile object is anchored at its position, as Tiled's `objectalignment` names it. */
export type ObjectAlignment =
  | "topleft"
  | "top"
  | "topright"
  | "left"
  | "center"
  | "right"
  | "bottomleft"
  | "bottom"
  | "bottomright";

/** A tileset as the atlas reads it, with its images already chosen. */
export interface AtlasTileset<I = DrawableImage | null> {
  /** The gid of the tileset's first tile in the map. */
  readonly firstGid: number;
  /** The width of a tile in the sheet, in pixels. */
  readonly tileWidth: number;
  /** The height of a tile in the sheet, in pixels. */
  readonly tileHeight: number;
  /** The tiles in a row of the sheet; 0 for an image collection. */
  readonly columns: number;
  /** The number of tiles. */
  readonly tileCount: number;
  /** The pixels around the sheet's tiles. */
  readonly margin: number;
  /** The pixels between the sheet's tiles. */
  readonly spacing: number;
  /** The sheet; `null` for an image collection, or while the sheet is not loaded. */
  readonly image: I;
  /** How far every tile is drawn from its place across, in world pixels. */
  readonly offsetX: number;
  /** How far every tile is drawn from its place down. */
  readonly offsetY: number;
  /** `grid` draws every tile at the map's cell size; `tile` (the default) at its own size. */
  readonly renderSize?: "tile" | "grid";
  /** How a tile drawn at the cell size keeps its shape; `stretch` by default. */
  readonly fillMode?: "stretch" | "preserve-aspect-fit";
  /** How tile objects of this tileset are anchored; `bottomleft` by default, as on an orthogonal map. */
  readonly objectAlignment?: ObjectAlignment;
  /** The tiles with something of their own, by local id. */
  readonly tiles: ReadonlyMap<number, AtlasTile<I>>;
}

/** The selected variant of each dimension, such as `season` to `winter`; a dimension not named shows its base. */
export type VariantSelection = ReadonlyMap<string, string>;

/**
 * Picks the image of a variant image for a selection.
 *
 * @param image - the image and its variants
 * @param selection - the selected variants
 * @returns the first variant image whose dimension is selected with its value and that is loaded, else the base
 */
export function chooseImage(image: VariantImage, selection: VariantSelection): DrawableImage | null {
  for (const variant of image.variants ?? []) {
    if (variant.image !== null && selection.get(variant.dimension) === variant.value) {
      return variant.image;
    }
  }
  return image.base;
}

/**
 * Chooses the images of tilesets for a selection of variants, the step before an atlas is made.
 *
 * @param tilesets - the tilesets with their images and their variants
 * @param selection - the selected variants
 * @returns the tilesets with one image each
 */
export function resolveVariants(tilesets: readonly AtlasTileset<VariantImage>[], selection: VariantSelection): AtlasTileset[] {
  return tilesets.map((tileset) => {
    const tiles = new Map<number, AtlasTile>();
    for (const [id, tile] of tileset.tiles) {
      tiles.set(id, { ...tile, image: tile.image === undefined ? undefined : chooseImage(tile.image, selection) });
    }
    return { ...tileset, image: chooseImage(tileset.image, selection), tiles };
  });
}

/** What a gid resolves to: an image, the part of it, and where it lands relative to its cell. */
export interface TileSprite {
  /** The image. */
  readonly image: DrawableImage;
  /** The source rectangle's left edge in the image. */
  readonly sx: number;
  /** The source rectangle's top edge. */
  readonly sy: number;
  /** The source rectangle's width. */
  readonly sw: number;
  /** The source rectangle's height. */
  readonly sh: number;
  /** The drawn width in world pixels, before a diagonal flip swaps it with the height. */
  readonly width: number;
  /** The drawn height in world pixels. */
  readonly height: number;
  /** The tileset's offset across. */
  readonly offsetX: number;
  /** The tileset's offset down. */
  readonly offsetY: number;
  /** The tileset's alignment of tile objects. */
  readonly objectAlignment: ObjectAlignment;
}

/** A gid resolved once: the sprite, or `missing`, and the animation in gids. */
interface Resolved {
  /** The sprite, or `null` for a tile that cannot be drawn. */
  readonly sprite: TileSprite | null;
  /** The frames as gids with the cell's flip bits, and their start times, or `null` for a still tile. */
  readonly animation: CompiledAnimation | null;
}

/** An animation with its frames as gids and its total length. */
interface CompiledAnimation {
  /** The frames' gids, flip bits included. */
  readonly gids: readonly number[];
  /** Where each frame starts within the period, in milliseconds. */
  readonly starts: readonly number[];
  /** The length of one round, in milliseconds; greater than 0. */
  readonly period: number;
}

/**
 * The tiles of a map's tilesets, resolved from gids. Resolutions are kept, so a gid costs one lookup after the first.
 *
 * @remarks
 * Immutable: when an image loads, a variant changes or a tileset is edited, a new atlas is made and the renderer
 * bakes again. Its {@link TileAtlas.version} tells the two apart.
 */
export class TileAtlas {
  /** The tilesets, by first gid ascending. */
  readonly tilesets: readonly AtlasTileset[];
  /** Tells atlases apart; caches key their content by it. */
  readonly version: number;
  /** The resolved gids. */
  private readonly resolved = new Map<number, Resolved>();
  /** How many map pixels a tile reaches beyond its cell's bounding rectangle: left, right, up, down. */
  private readonly reach: { left: number; right: number; up: number; down: number };
  /** Whether a tile reaches further than {@link MAX_REACH_CELLS} cells, and is clipped where images meet. */
  private reachClipped = false;
  /** How tile objects are anchored when their tileset says nothing. */
  readonly defaultAlignment: ObjectAlignment;
  /** The size of a map cell, for tilesets drawn at the cell size. */
  private readonly cell: { readonly width: number; readonly height: number };
  /** The map's cell width the atlas was made for. */
  readonly cellWidth: number;
  /** The map's cell height the atlas was made for. */
  readonly cellHeight: number;

  /**
   * Makes an atlas.
   *
   * @param tilesets - the tilesets; their order does not matter
   * @param cellWidth - the map's cell width, for tilesets drawn at the cell size and for the reach of tiles
   * @param cellHeight - the map's cell height
   * @param version - tells this atlas from others of the same map
   * @param defaultAlignment - how tile objects are anchored when their tileset says nothing; Tiled's choice for the
   *   map's orientation
   */
  constructor(tilesets: readonly AtlasTileset[], cellWidth: number, cellHeight: number, version = 0, defaultAlignment: ObjectAlignment = "bottomleft") {
    this.tilesets = [...tilesets].sort((a, b) => a.firstGid - b.firstGid);
    this.version = version;
    this.defaultAlignment = defaultAlignment;
    this.cell = { width: cellWidth, height: cellHeight };
    this.cellWidth = cellWidth;
    this.cellHeight = cellHeight;
    this.reach = { left: 0, right: 0, up: 0, down: 0 };
    for (const tileset of this.tilesets) {
      const sizes: { width: number; height: number }[] = [{ width: tileset.tileWidth, height: tileset.tileHeight }];
      for (const tile of tileset.tiles.values()) {
        if (tile.rect !== undefined) {
          sizes.push({ width: tile.rect.width, height: tile.rect.height });
        } else if (tile.image !== undefined && tile.image !== null) {
          const own = imageDimensions(tile.image);
          sizes.push(own);
        }
      }
      for (const size of sizes) {
        const drawn = tileset.renderSize === "grid" ? this.cell : size;
        this.widen(drawn.width, drawn.height, tileset.offsetX, tileset.offsetY);
      }
    }
  }

  /**
   * Widens the reach by one tile size and offset.
   *
   * @param width - the drawn width
   * @param height - the drawn height
   * @param offsetX - the offset across
   * @param offsetY - the offset down
   */
  private widen(width: number, height: number, offsetX: number, offsetY: number): void {
    const { width: cw, height: ch } = this.cell;
    // A tile is anchored at the bottom left of its cell, so it reaches up and right; the diagonal flip swaps the sides.
    const span = Math.max(width, height);
    const reach = {
      left: Math.max(0, -offsetX),
      right: Math.max(0, offsetX + span - cw),
      up: Math.max(0, span - ch - offsetY),
      down: Math.max(0, offsetY),
    };
    const capX = MAX_REACH_CELLS * cw;
    const capY = MAX_REACH_CELLS * ch;
    if (reach.left > capX || reach.right > capX || reach.up > capY || reach.down > capY) {
      this.reachClipped = true;
    }
    this.reach.left = Math.min(capX, Math.max(this.reach.left, Math.ceil(reach.left)));
    this.reach.right = Math.min(capX, Math.max(this.reach.right, Math.ceil(reach.right)));
    this.reach.up = Math.min(capY, Math.max(this.reach.up, Math.ceil(reach.up)));
    this.reach.down = Math.min(capY, Math.max(this.reach.down, Math.ceil(reach.down)));
  }

  /**
   * Returns how far the largest tile reaches beyond its cell's bounding rectangle on each side, in map pixels, at most
   * {@link MAX_REACH_CELLS} cells. An image is drawn with the cells this far beyond it, clipped to itself, so large
   * tiles cross image edges seamlessly.
   *
   * @returns the reach in map pixels
   */
  overhang(): { readonly left: number; readonly right: number; readonly up: number; readonly down: number } {
    return this.reach;
  }

  /**
   * Returns whether a tile reaches further than the renderer follows, so it is cut where two images meet.
   *
   * @returns `true` when some tile is clipped
   */
  clipsTiles(): boolean {
    return this.reachClipped;
  }

  /**
   * Returns the tileset a gid belongs to.
   *
   * @param gid - the gid, flip bits allowed
   * @returns the tileset, or `null` for 0 and for gids below every tileset
   */
  tilesetOf(gid: number): AtlasTileset | null {
    const id = gid & GID_MASK;
    if (id === 0) {
      return null;
    }
    let low = 0;
    let high = this.tilesets.length - 1;
    let found: AtlasTileset | null = null;
    while (low <= high) {
      const middle = (low + high) >> 1;
      const tileset = this.tilesets[middle];
      if (tileset !== undefined && tileset.firstGid <= id) {
        found = tileset;
        low = middle + 1;
      } else {
        high = middle - 1;
      }
    }
    return found;
  }

  /**
   * Returns how a gid is drawn.
   *
   * @param gid - the gid, flip bits allowed
   * @returns the sprite, or `null` for 0 and for a tile that cannot be drawn (no tileset, an id beyond the tileset, an
   *   image not loaded), which is drawn as a placeholder
   */
  sprite(gid: number): TileSprite | null {
    return this.resolve(gid).sprite;
  }

  /**
   * Returns whether a gid is animated.
   *
   * @param gid - the gid
   * @returns `true` when its tile has an animation of positive length
   */
  isAnimated(gid: number): boolean {
    return gid !== 0 && this.resolve(gid).animation !== null;
  }

  /**
   * Returns the gid an animated tile shows at a moment.
   *
   * @param gid - the gid, flip bits allowed; they carry over to the frame
   * @param time - the animation time in milliseconds
   * @returns the frame's gid; the gid itself for a still tile
   */
  frameAt(gid: number, time: number): number {
    const animation = this.resolve(gid).animation;
    if (animation === null) {
      return gid;
    }
    return animation.gids[frameIndex(animation, time)] ?? gid;
  }

  /**
   * Returns when an animated tile next changes its frame.
   *
   * @param gid - the gid
   * @param time - the animation time in milliseconds
   * @returns the time of the next change, after `time`; `Infinity` for a still tile
   */
  nextChange(gid: number, time: number): number {
    const animation = this.resolve(gid).animation;
    if (animation === null) {
      return Infinity;
    }
    const round = Math.floor(time / animation.period);
    const within = time - round * animation.period;
    const index = frameIndex(animation, time);
    const end = animation.starts[index + 1] ?? animation.period;
    return round * animation.period + end + (end <= within ? animation.period : 0);
  }

  /**
   * Resolves a gid, once.
   *
   * @param gid - the gid
   * @returns the resolution
   */
  private resolve(gid: number): Resolved {
    let resolved = this.resolved.get(gid);
    if (resolved === undefined) {
      resolved = this.compute(gid);
      this.resolved.set(gid, resolved);
    }
    return resolved;
  }

  /**
   * Computes the resolution of a gid.
   *
   * @param gid - the gid
   * @returns the resolution
   */
  private compute(gid: number): Resolved {
    const tileset = this.tilesetOf(gid);
    if (tileset === null) {
      return { sprite: null, animation: null };
    }
    const local = (gid & GID_MASK) - tileset.firstGid;
    const flags = (gid & ~GID_MASK) >>> 0;
    const tile = tileset.tiles.get(local);
    let animation: CompiledAnimation | null = null;
    const frames = (tile?.animation ?? []).filter((frame) => frame.duration > 0);
    if (frames.length > 0) {
      const starts: number[] = [];
      let total = 0;
      for (const frame of frames) {
        starts.push(total);
        total += frame.duration;
      }
      animation = {
        gids: frames.map((frame) => ((tileset.firstGid + frame.tileId) | flags) >>> 0),
        starts,
        period: total,
      };
    }
    return { sprite: this.spriteOf(tileset, local, tile), animation };
  }

  /**
   * Builds the sprite of a local tile.
   *
   * @param tileset - the tileset
   * @param local - the local id
   * @param tile - the tile's own data, if any
   * @returns the sprite, or `null` when it cannot be drawn
   */
  private spriteOf(tileset: AtlasTileset, local: number, tile: AtlasTile | undefined): TileSprite | null {
    let image: DrawableImage | null;
    let sx: number;
    let sy: number;
    let sw: number;
    let sh: number;
    if (tile?.image !== undefined) {
      image = tile.image;
      if (image === null) {
        return null;
      }
      const own = imageDimensions(image);
      sx = tile.rect?.x ?? 0;
      sy = tile.rect?.y ?? 0;
      sw = tile.rect?.width ?? own.width;
      sh = tile.rect?.height ?? own.height;
    } else {
      image = tileset.image;
      if (image === null || tileset.columns <= 0 || local >= tileset.tileCount) {
        return null;
      }
      sx = tileset.margin + (local % tileset.columns) * (tileset.tileWidth + tileset.spacing);
      sy = tileset.margin + Math.floor(local / tileset.columns) * (tileset.tileHeight + tileset.spacing);
      sw = tileset.tileWidth;
      sh = tileset.tileHeight;
      if (tile?.rect !== undefined) {
        ({ x: sx, y: sy, width: sw, height: sh } = tile.rect);
      }
    }
    if (sw <= 0 || sh <= 0) {
      return null;
    }
    let width = sw;
    let height = sh;
    let offsetX = tileset.offsetX;
    let offsetY = tileset.offsetY;
    if (tileset.renderSize === "grid") {
      width = this.cell.width;
      height = this.cell.height;
      if (tileset.fillMode === "preserve-aspect-fit") {
        const scale = Math.min(this.cell.width / sw, this.cell.height / sh);
        width = sw * scale;
        height = sh * scale;
        // The fitted tile sits in the middle of its cell.
        offsetX += (this.cell.width - width) / 2;
        offsetY -= (this.cell.height - height) / 2;
      }
    }
    return {
      image,
      sx,
      sy,
      sw,
      sh,
      width,
      height,
      offsetX,
      offsetY,
      objectAlignment: tileset.objectAlignment ?? this.defaultAlignment,
    };
  }
}

/** The most cells a tile is taken to reach beyond its own; larger tiles are clipped where two images meet. */
export const MAX_REACH_CELLS = 8;

/**
 * Returns the index of an animation's frame at a time.
 *
 * @param animation - the animation
 * @param time - the time in milliseconds
 * @returns the index
 */
function frameIndex(animation: CompiledAnimation, time: number): number {
  const within = ((time % animation.period) + animation.period) % animation.period;
  let low = 0;
  let high = animation.starts.length - 1;
  while (low < high) {
    const middle = (low + high + 1) >> 1;
    if ((animation.starts[middle] ?? Infinity) <= within) {
      low = middle;
    } else {
      high = middle - 1;
    }
  }
  return low;
}

/**
 * Returns the size of an image, for tiles of image collections.
 *
 * @param image - the image
 * @returns the width and height in pixels
 */
function imageDimensions(image: DrawableImage): { readonly width: number; readonly height: number } {
  const sized = image as { width?: unknown; height?: unknown };
  return {
    width: typeof sized.width === "number" ? sized.width : 0,
    height: typeof sized.height === "number" ? sized.height : 0,
  };
}

/**
 * Returns how far a tile of a hexagonal map is turned, as Tiled draws it: the diagonal bit turns it by 60 degrees and
 * bit 28 by 120, clockwise, after its flips.
 *
 * @param gid - the gid with its flag bits
 * @returns the turn in degrees, 0, 60, 120 or 180
 */
export function hexTurn(gid: number): number {
  return ((gid & FLIP_DIAGONAL) !== 0 ? 60 : 0) + ((gid & ROTATE_HEXAGONAL) !== 0 ? 120 : 0);
}

/**
 * Returns the world rectangle a tile covers when drawn in a cell: anchored at the cell's bottom left, moved by the
 * tileset's offset, with width and height swapped by a diagonal flip. On a hexagonal map the diagonal bit is a turn,
 * not a flip: the tile keeps its size and turns about its middle (see {@link hexTurn}), and the rectangle is the box
 * around the turned tile.
 *
 * @param sprite - the sprite
 * @param gid - the gid with its flip bits
 * @param cellX - the cell's left edge in world pixels
 * @param cellBottom - the cell's bottom edge in world pixels
 * @param hexagonal - whether the map is hexagonal
 * @returns the covered rectangle
 */
export function tileBounds(sprite: TileSprite, gid: number, cellX: number, cellBottom: number, hexagonal = false): {
  readonly x: number;
  readonly y: number;
  readonly width: number;
  readonly height: number;
} {
  if (hexagonal) {
    const x = cellX + sprite.offsetX;
    const y = cellBottom - sprite.height + sprite.offsetY;
    const turn = hexTurn(gid);
    if (turn === 0) {
      return { x, y, width: sprite.width, height: sprite.height };
    }
    const radians = (turn * Math.PI) / 180;
    const cos = Math.abs(Math.cos(radians));
    const sin = Math.abs(Math.sin(radians));
    const width = sprite.width * cos + sprite.height * sin;
    const height = sprite.width * sin + sprite.height * cos;
    const middleX = x + sprite.width / 2;
    const middleY = y + sprite.height / 2;
    return { x: middleX - width / 2, y: middleY - height / 2, width, height };
  }
  const diagonal = (gid & FLIP_DIAGONAL) !== 0;
  const width = diagonal ? sprite.height : sprite.width;
  const height = diagonal ? sprite.width : sprite.height;
  return { x: cellX + sprite.offsetX, y: cellBottom - height + sprite.offsetY, width, height };
}

/**
 * Draws a tile into a rectangle, with the gid's flips applied in Tiled's order: the diagonal flip first, then the
 * horizontal and the vertical one.
 *
 * @param context - the context, in world pixels (its transform maps world pixels to its own)
 * @param sprite - the sprite
 * @param gid - the gid with its flip bits
 * @param x - the rectangle's left edge
 * @param y - the rectangle's top edge
 * @param width - the rectangle's width (after a diagonal flip)
 * @param height - the rectangle's height
 * @param hexagonal - whether the map is hexagonal: the rectangle is then the box {@link tileBounds} gives, and the tile
 *   is drawn at its own size about the box's middle, flipped and then turned as Tiled's renderer does
 */
export function drawSprite(
  context: Context2D,
  sprite: TileSprite,
  gid: number,
  x: number,
  y: number,
  width: number,
  height: number,
  hexagonal = false,
): void {
  const horizontal = (gid & FLIP_HORIZONTAL) !== 0;
  const vertical = (gid & FLIP_VERTICAL) !== 0;
  if (hexagonal) {
    // Tiled's fragment: translate to the middle, rotate, then scale by the flips, so the image is flipped first.
    const turn = hexTurn(gid);
    if (turn === 0 && !horizontal && !vertical) {
      context.drawImage(sprite.image, sprite.sx, sprite.sy, sprite.sw, sprite.sh, x, y, width, height);
      return;
    }
    context.save();
    context.translate(x + width / 2, y + height / 2);
    context.rotate((turn * Math.PI) / 180);
    context.scale(horizontal ? -1 : 1, vertical ? -1 : 1);
    context.drawImage(sprite.image, sprite.sx, sprite.sy, sprite.sw, sprite.sh, -sprite.width / 2, -sprite.height / 2, sprite.width, sprite.height);
    context.restore();
    return;
  }
  const diagonal = (gid & FLIP_DIAGONAL) !== 0;
  if (!horizontal && !vertical && !diagonal) {
    context.drawImage(sprite.image, sprite.sx, sprite.sy, sprite.sw, sprite.sh, x, y, width, height);
    return;
  }
  context.save();
  context.translate(x + width / 2, y + height / 2);
  context.scale(horizontal ? -1 : 1, vertical ? -1 : 1);
  if (diagonal) {
    context.transform(0, 1, 1, 0, 0, 0);
  }
  const drawnWidth = diagonal ? height : width;
  const drawnHeight = diagonal ? width : height;
  context.drawImage(sprite.image, sprite.sx, sprite.sy, sprite.sw, sprite.sh, -drawnWidth / 2, -drawnHeight / 2, drawnWidth, drawnHeight);
  context.restore();
}

/** The color of a missing tile, the interface's color for "missing". */
export const MISSING_COLOR = "#ea52a8";

/** The dark half of a missing tile's checks. */
export const MISSING_DARK = "#12161d";

/**
 * Draws the placeholder of a tile that cannot be drawn: magenta and dark checks, two by two, so a missing tile is seen
 * and never mistaken for an empty cell.
 *
 * @param context - the context, in world pixels
 * @param x - the cell's left edge
 * @param y - the cell's top edge
 * @param width - the cell's width
 * @param height - the cell's height
 */
export function drawPlaceholder(context: Context2D, x: number, y: number, width: number, height: number): void {
  const halfWidth = width / 2;
  const halfHeight = height / 2;
  context.fillStyle = MISSING_COLOR;
  context.fillRect(x, y, halfWidth, halfHeight);
  context.fillRect(x + halfWidth, y + halfHeight, width - halfWidth, height - halfHeight);
  context.fillStyle = MISSING_DARK;
  context.fillRect(x + halfWidth, y, width - halfWidth, halfHeight);
  context.fillRect(x, y + halfHeight, halfWidth, height - halfHeight);
}

/**
 * Returns where a tile object's sprite is drawn: its world rectangle before rotation, from the object's position and
 * size and the tileset's alignment.
 *
 * @param sprite - the sprite
 * @param at - the object's position
 * @param width - the object's width; the sprite's when 0
 * @param height - the object's height; the sprite's when 0
 * @returns the rectangle, relative to which the object turns around `at`
 */
export function objectSpriteRect(sprite: TileSprite, at: WorldPoint, width: number, height: number): {
  readonly x: number;
  readonly y: number;
  readonly width: number;
  readonly height: number;
} {
  const w = width > 0 ? width : sprite.width;
  const h = height > 0 ? height : sprite.height;
  const alignment = sprite.objectAlignment;
  const fx = alignment.endsWith("left") ? 0 : alignment.endsWith("right") ? 1 : 0.5;
  const fy = alignment.startsWith("top") ? 0 : alignment.startsWith("bottom") ? 1 : 0.5;
  return { x: at.x - w * fx + sprite.offsetX, y: at.y - h * fy + sprite.offsetY, width: w, height: h };
}
