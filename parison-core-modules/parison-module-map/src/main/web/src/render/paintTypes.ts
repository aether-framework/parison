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
 * The types of the painter, the only way anything is drawn over a map besides the map itself: the points and
 * rectangles it draws at, its colors and styles, and its draw calls.
 *
 * @remarks
 * Types only, so the Map module's types package carries them to other modules, whose overlays, tools and embedded
 * stages draw through a painter the map hands them. The painter itself lives in `painter.ts`.
 *
 * @packageDocumentation
 */

export {};

/** A point in world pixels. */
export interface WorldPoint {
  /** The distance from the map's left edge, in world pixels. */
  readonly x: number;
  /** The distance from the map's top edge, in world pixels. */
  readonly y: number;
}

/** An axis-aligned rectangle in world pixels. */
export interface WorldRect {
  /** The left edge. */
  readonly x: number;
  /** The top edge. */
  readonly y: number;
  /** The width, at least 0. */
  readonly width: number;
  /** The height, at least 0. */
  readonly height: number;
}

/**
 * An image tile of the render cache and its rectangle in world pixels, as overlays receive it: a square of 512 world
 * pixels, the column `chunkX` and row `chunkY` counted from the world's origin.
 */
export interface ChunkRect extends WorldRect {
  /** The image tile's column; negative left of the origin. */
  readonly chunkX: number;
  /** The image tile's row. */
  readonly chunkY: number;
}

/**
 * The colors a painter offers, by meaning: `accent` for "you, here, go", `ink` and `paper` for neutral marks and their
 * halo, and the states `done`, `missing`, `outdated`, `problem`, `progress` and `danger`.
 */
export type SemanticColor = "accent" | "ink" | "paper" | "done" | "missing" | "outdated" | "problem" | "progress" | "danger";

/** A color: semantic, or CSS for colors that are data (a forage item's own color, a person's presence color). */
export type PaintColor = SemanticColor | { readonly css: string };

/** What every draw call carries. */
export interface Described {
  /**
   * What the item shows, in the reader's language, for screen readers and hover cards: "Forage area: apples", not
   * "green rectangle". Never empty.
   */
  readonly description: string;
}

/** How a shape is filled and outlined. */
export interface ShapeStyle extends Described {
  /** The fill, or none. */
  readonly fill?: PaintColor;
  /** The outline, or none. */
  readonly stroke?: PaintColor;
  /** The outline's width in screen pixels; 1 by default. */
  readonly lineWidth?: number;
  /** The opacity from 0 to 1; 1 by default. */
  readonly opacity?: number;
  /** Whether the outline is dashed. */
  readonly dashed?: boolean;
}

/** An icon: paths in a 24 by 24 box, as Lucide's icons are drawn, or an image. */
export type PaintIcon =
  | {
      /** SVG path data in a 24 by 24 box, stroked with a width of 2. */
      readonly paths: readonly string[];
    }
  | {
      /** An image, drawn into the icon's square. */
      readonly image: CanvasImageSource;
    };

/** How an icon is drawn. */
export interface IconStyle extends Described {
  /** The size in screen pixels; 16 by default. */
  readonly size?: number;
  /** The color of a path icon; `ink` by default. */
  readonly color?: PaintColor;
}

/** How a sprite is drawn. */
export interface SpriteStyle extends Described {
  /** The width in world pixels; the tile's own when absent. */
  readonly width?: number;
  /** The height in world pixels; the tile's own when absent. */
  readonly height?: number;
  /** The opacity from 0 to 1; 1 by default. */
  readonly opacity?: number;
}

/**
 * An image a painter draws frames of: a bitmap the contributor holds, such as one it composed itself, or the state of
 * a referenced image exactly as `useAssetBitmap` and `useAssetBitmaps` return it.
 *
 * @remarks
 * A state that is still loading draws nothing; a state without a bitmap, `null`, and a bitmap that was closed or has
 * no pixels draw the placeholder the map shows for a missing image, at the frame's place and size. Hand the state on
 * as it is rather than unwrapping it: the painter then shows each case as the map shows it everywhere else. Never
 * close a bitmap the painter was given while the overlay may still draw it.
 */
export type PaintImage =
  | CanvasImageSource
  | {
      /** Whether the bitmap is there; `loading` draws nothing yet. */
      readonly status: string;
      /** The bitmap, or `null` without one. */
      readonly bitmap: CanvasImageSource | null;
    }
  | null;

/** The part of an image a frame shows, in the image's own pixels: one cell of a character sheet. */
export interface ImageFrame {
  /** The left edge, at least 0. */
  readonly x: number;
  /** The top edge, at least 0. */
  readonly y: number;
  /** The width, more than 0. */
  readonly width: number;
  /** The height, more than 0. */
  readonly height: number;
}

/** How an image frame is drawn and where it stands. */
export interface ImageStyle extends Described {
  /** The width in world pixels; the frame's own when absent (the image's for a whole image, 16 without one). */
  readonly width?: number;
  /** The height in world pixels; the frame's own when absent (the image's for a whole image, 16 without one). */
  readonly height?: number;
  /**
   * The point of the drawn frame that lands on the anchor, as fractions of its width and height: `{ x: 0.5, y: 1 }`,
   * the bottom center where a figure's feet are, by default; `{ x: 0.5, y: 0.5 }` centers it.
   */
  readonly anchor?: {
    /** The fraction across, 0 at the left edge, 1 at the right. */
    readonly x: number;
    /** The fraction down, 0 at the top edge, 1 at the bottom. */
    readonly y: number;
  };
  /** The opacity from 0 to 1; 1 by default. */
  readonly opacity?: number;
  /** Whether the frame is mirrored left to right around its own middle, such as a figure facing the other way. */
  readonly flipX?: boolean;
}

/** How a tile is drawn in a cell. */
export interface TileStyle extends Described {
  /** The opacity from 0 to 1; 1 by default. */
  readonly opacity?: number;
}

/** How a label is drawn and placed. */
export interface LabelStyle {
  /** The words for screen readers; the text itself when absent. */
  readonly description?: string;
  /** The text color; `ink` by default, on a halo of `paper`. */
  readonly color?: PaintColor;
  /** The size in screen pixels, at least 11; 12 by default. */
  readonly size?: number;
  /** Labels of higher priority are placed first; 0 by default. */
  readonly priority?: number;
  /** Below this zoom the label is hidden; 0.25 by default. */
  readonly minZoom?: number;
}

/**
 * The painter an overlay, a tool's preview or an embedded stage's live drawing draws with: typed draw calls in world
 * pixels, each with words for people who cannot see the map.
 *
 * @remarks
 * Calls are recorded, not drawn at once; the map decides how and when they reach the screen. Shapes, sprites and
 * images have world sizes and follow the zoom; icons and labels keep their screen size. Every call but `label` needs a
 * description, which the keyboard cursor reads out; a call without one throws, and the drawing that made it is
 * switched off.
 *
 * @example
 * ```ts
 * function drawSpots(painter: MapPainter, spots: readonly Spot[]): void {
 *   for (const spot of spots) {
 *     painter.circle(spot.at, 24, { fill: "progress", opacity: 0.25, description: `Patrol radius of ${spot.name}` });
 *     painter.label(spot.name, spot.at, { priority: 1 });
 *   }
 * }
 * ```
 */
export interface MapPainter {
  /**
   * Draws a cell of the grid in its own shape: a rectangle, a diamond on isometric and staggered maps, a hexagon on
   * hexagonal ones.
   *
   * @param x - the column
   * @param y - the row
   * @param style - the fill, outline and description
   * @throws Error if the description is empty
   */
  cell(x: number, y: number, style: ShapeStyle): void;
  /**
   * Draws a rectangle.
   *
   * @param rect - the rectangle in world pixels
   * @param style - the fill, outline and description
   * @throws Error if the description is empty
   */
  rect(rect: WorldRect, style: ShapeStyle): void;
  /**
   * Draws a closed polygon.
   *
   * @param points - the corners in world pixels, at least three
   * @param style - the fill, outline and description
   * @throws Error if the description is empty or there are fewer than three points
   */
  polygon(points: readonly WorldPoint[], style: ShapeStyle): void;
  /**
   * Draws an open path, such as a route; only its outline is drawn.
   *
   * @param points - the points in world pixels, at least two
   * @param style - the outline and description; a fill is ignored
   * @throws Error if the description is empty or there are fewer than two points
   */
  path(points: readonly WorldPoint[], style: ShapeStyle): void;
  /**
   * Draws a circle, such as a light's radius.
   *
   * @param center - the center in world pixels
   * @param radius - the radius in world pixels, at least 0
   * @param style - the fill, outline and description
   * @throws Error if the description is empty or the radius is negative
   */
  circle(center: WorldPoint, radius: number, style: ShapeStyle): void;
  /**
   * Draws an icon centered on a point, at the same screen size at every zoom.
   *
   * @param icon - the icon
   * @param at - the center in world pixels
   * @param style - the size, color and description
   * @throws Error if the description is empty
   */
  icon(icon: PaintIcon, at: WorldPoint, style: IconStyle): void;
  /**
   * Draws a tile of the map's tilesets as a sprite, anchored as the tileset anchors tile objects.
   *
   * @param gid - the tile's gid, flip bits allowed
   * @param at - the anchor in world pixels
   * @param style - the size, opacity and description
   * @throws Error if the description is empty
   */
  sprite(gid: number, at: WorldPoint, style: SpriteStyle): void;
  /**
   * Draws a frame of an image, such as one cell of a character sheet, standing on a point: by default its bottom
   * center lands on the point, so a figure's feet stand where it is.
   *
   * @remarks
   * Images have a world size and follow the zoom, as sprites do. The map draws only the frames that meet the part of
   * the map in view and counts their time against its frame budget, so a crowd of figures in `drawLive` stays smooth;
   * draw what is there, without culling yourself. An image that is still loading draws nothing; one that is missing,
   * closed or cannot be drawn shows the map's placeholder at its place instead, and the overlay stays on.
   *
   * @example
   * ```ts
   * const sheet = useAssetBitmap(character.sheet);
   * // In drawLive: the walking frame of the current step, facing the way the figure goes.
   * painter.image(sheet, { x: step * 16, y: 0, width: 16, height: 32 }, figure.at, {
   *   description: `${figure.name}, walking`,
   *   flipX: figure.facing === "left",
   * });
   * ```
   *
   * @param source - the image: a bitmap, or the state of a referenced image as the SDK returns it
   * @param frame - the part of the image to draw, in its own pixels; `null` for the whole image
   * @param at - the anchor in world pixels
   * @param style - the size, anchor, opacity, mirroring and description
   * @throws Error if the description is empty, the frame is not a rectangle of finite numbers with a positive size,
   *   the point is not finite, or a size or the anchor is not a finite number (a size also more than 0)
   */
  image(source: PaintImage, frame: ImageFrame | null, at: WorldPoint, style: ImageStyle): void;
  /**
   * Draws a tile of the map's tilesets in a cell, exactly where and as large as a tile layer draws it there: anchored
   * at the cell's bottom left, moved by the tileset's offset, flipped by the gid's flip bits, in any orientation. A
   * tile the tilesets do not have is drawn as the placeholder the map shows for it. Use it to preview cells, such as a
   * stamp under the pointer or cells someone proposed.
   *
   * @param x - the column
   * @param y - the row
   * @param gid - the tile's gid, flip bits allowed; 0 draws nothing
   * @param style - the opacity and description
   * @throws Error if the description is empty
   */
  tile(x: number, y: number, gid: number, style: TileStyle): void;
  /**
   * Draws a label above a point, at the same screen size at every zoom, where it does not cover another label.
   *
   * @param text - the text, already translated
   * @param at - the label's bottom center in world pixels
   * @param style - the color, size, priority and zoom limit
   */
  label(text: string, at: WorldPoint, style?: LabelStyle): void;
}
