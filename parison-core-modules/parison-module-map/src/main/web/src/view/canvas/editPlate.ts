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
 * The editing plate: a canvas over the map that shows what a tool would do before it does it (the stamp's tiles under
 * the pointer, the area a fill takes, a shape between two clicks) and the selection, without making the renderer draw.
 *
 * @remarks
 * The plate draws only when its content or the camera changed, in the next frame, and only the cells in view: a
 * preview is a few cells, a selection may be thousands, and neither costs the map a frame. Tiles are drawn as the
 * renderer draws them, anchored at the bottom left of their cell's bounding rectangle with Tiled's flips, half
 * transparent; a preview larger than {@link MAX_PREVIEW_TILES} cells is drawn as a tint, which reads as well at the
 * zoom such an area needs.
 *
 * @packageDocumentation
 */

import { drawSprite, resolveVariants, tileBounds, TileAtlas } from "../../render/layers/tiles.ts";
import type { Camera, Cell, WorldPoint } from "../../render/geometry.ts";
import type { AtlasTileset, VariantImage, VariantSelection } from "../../render/layers/tiles.ts";
import type { MapGeometry } from "../../render/orientation.ts";
import type { Context2D } from "../../render/surface.ts";
import type { Preview } from "../../edit/session.ts";
import { CellSelection } from "../../edit/selection.ts";
import type { CellBox } from "../../edit/shapes.ts";
import type { Stamp } from "../../edit/stamp.ts";
import type { Size } from "./camera.ts";

/** The most preview cells drawn with their tiles; more are drawn as a tint. */
export const MAX_PREVIEW_TILES = 4096;

/** The colors of the plate, read from the theme. */
interface PlateColors {
  /** The accent: the selection and what a tool selects. */
  readonly primary: string;
  /** The ink: outlines and what an eraser takes. */
  readonly ink: string;
  /** The paper behind the ink. */
  readonly paper: string;
}

/**
 * Draws previews and the selection over the map.
 */
export class EditPlate {
  /** The canvas, or `null` while detached. */
  private canvas: HTMLCanvasElement | null = null;
  /** Makes the canvas's context. */
  private readonly contextOf: (canvas: HTMLCanvasElement) => Context2D | null;
  /** Schedules a frame. */
  private readonly frame: (callback: () => void) => number;
  /** The scheduled frame, or `null`. */
  private scheduled: number | null = null;
  /** The preview. */
  private preview: Preview | null = null;
  /** The selection. */
  private selection: CellSelection = CellSelection.EMPTY;
  /** The view. */
  private view: { readonly camera: Camera; readonly size: Size; readonly ratio: number; readonly geometry: MapGeometry } | null = null;
  /** The tilesets and variants the atlas is made from. */
  private tilesets: { readonly tilesets: readonly AtlasTileset<VariantImage>[]; readonly variants: VariantSelection } | null = null;
  /** The atlas, made when first needed after the tilesets changed. */
  private atlas: TileAtlas | null = null;
  /** Whether something is drawn now, so an empty plate is cleared once. */
  private drawn = false;
  /** The theme's colors, read once and again after the theme changes. */
  private colors: PlateColors | null = null;

  /**
   * Draws a stamp as a small swatch: its tiles side by side in square cells, at most four across and two down, the
   * rest left out, for the bar of painting options.
   *
   * @param canvas - the swatch's canvas
   * @param stamp - the stamp
   * @param height - the swatch's height in CSS pixels
   */
  drawStamp(canvas: HTMLCanvasElement, stamp: Stamp, height: number): void {
    const view = this.view;
    const across = Math.max(1, Math.min(4, stamp.width));
    const down = Math.max(1, Math.min(2, stamp.height));
    const cell = height / down;
    const ratio = typeof window === "undefined" ? 1 : window.devicePixelRatio || 1;
    canvas.width = Math.round(across * cell * ratio);
    canvas.height = Math.round(height * ratio);
    canvas.style.width = `${String(across * cell)}px`;
    const context = this.contextOf(canvas);
    const atlas = view === null ? null : this.atlasOf(view.geometry);
    if (context === null || atlas === null) {
      return;
    }
    context.setTransform(ratio, 0, 0, ratio, 0, 0);
    context.clearRect(0, 0, across * cell, height);
    context.imageSmoothingEnabled = false;
    for (let y = 0; y < down; y++) {
      for (let x = 0; x < across; x++) {
        const gid = stamp.cells[y * stamp.width + x] ?? 0;
        const sprite = gid === 0 ? null : atlas.sprite(gid);
        if (sprite !== null) {
          drawSprite(context, sprite, gid, x * cell, y * cell, cell, cell, view?.geometry.orientation === "hexagonal");
        }
      }
    }
  }

  /**
   * Reads the theme's colors again at the next frame, after the theme changed.
   */
  refreshColors(): void {
    this.colors = null;
    this.request();
  }

  /**
   * Makes a plate.
   *
   * @param contextOf - makes a canvas's context
   * @param frame - schedules a callback before the next paint
   */
  constructor(contextOf: (canvas: HTMLCanvasElement) => Context2D | null, frame: (callback: () => void) => number) {
    this.contextOf = contextOf;
    this.frame = frame;
  }

  /**
   * Attaches the canvas, or detaches it with `null`.
   *
   * @param canvas - the canvas
   */
  attach(canvas: HTMLCanvasElement | null): void {
    this.canvas = canvas;
    this.drawn = true;
    this.request();
  }

  /**
   * Takes the camera and the view's size.
   *
   * @param camera - the camera
   * @param size - the size in CSS pixels
   * @param ratio - the device pixel ratio
   * @param geometry - the map's geometry
   */
  setView(camera: Camera, size: Size, ratio: number, geometry: MapGeometry): void {
    this.view = { camera, size, ratio, geometry };
    if (this.preview !== null || this.selection.size > 0 || this.drawn) {
      this.request();
    }
  }

  /**
   * Takes the tilesets the stamp's tiles are drawn from.
   *
   * @param tilesets - the tilesets with their images
   * @param variants - the chosen variants
   */
  setTilesets(tilesets: readonly AtlasTileset<VariantImage>[], variants: VariantSelection): void {
    this.tilesets = { tilesets, variants };
    this.atlas = null;
    if (this.preview !== null) {
      this.request();
    }
  }

  /**
   * Shows a preview, or none.
   *
   * @param preview - the preview
   */
  setPreview(preview: Preview | null): void {
    if (preview === this.preview) {
      return;
    }
    this.preview = preview;
    this.request();
  }

  /**
   * Shows the selection.
   *
   * @param selection - the selection
   */
  setSelection(selection: CellSelection): void {
    if (selection === this.selection) {
      return;
    }
    this.selection = selection;
    this.request();
  }

  /**
   * Marks a box of cells, and the cells inside it when known, as "Show" on a notice or a stroke of the history does;
   * the mark stays until the view clears it, at the next move of the pointer, so it never depends on motion.
   *
   * @param box - the box, or `null` to clear the mark
   * @param cells - the cells to mark inside it
   */
  setFlash(box: CellBox | null, cells: readonly Cell[] = []): void {
    this.flash = box;
    this.flashCells = box === null ? [] : cells;
    this.request();
  }

  /** The box marked for a moment, or `null`. */
  private flash: CellBox | null = null;
  /** The cells marked inside it, when they are known. */
  private flashCells: readonly Cell[] = [];

  /**
   * Returns whether something is marked by "Show".
   *
   * @returns `true` while a mark shows
   */
  get flashing(): boolean {
    return this.flash !== null;
  }

  /**
   * Draws in the next frame, once.
   */
  private request(): void {
    if (this.scheduled !== null || this.canvas === null) {
      return;
    }
    this.scheduled = this.frame(() => {
      this.scheduled = null;
      this.draw();
    });
  }

  /**
   * Returns the atlas, made from the current tilesets.
   *
   * @param geometry - the map's geometry
   * @returns the atlas, or `null` without tilesets
   */
  private atlasOf(geometry: MapGeometry): TileAtlas | null {
    if (this.atlas === null && this.tilesets !== null) {
      this.atlas = new TileAtlas(resolveVariants(this.tilesets.tilesets, this.tilesets.variants), geometry.cellWidth, geometry.cellHeight);
    }
    return this.atlas;
  }

  /**
   * Draws the plate.
   */
  private draw(): void {
    const canvas = this.canvas;
    const view = this.view;
    if (canvas === null || view === null) {
      return;
    }
    const { camera, size, ratio, geometry } = view;
    const width = Math.max(1, Math.round(size.width * ratio));
    const height = Math.max(1, Math.round(size.height * ratio));
    if (canvas.width !== width || canvas.height !== height) {
      canvas.width = width;
      canvas.height = height;
    }
    const context = this.contextOf(canvas);
    if (context === null) {
      return;
    }
    context.setTransform(1, 0, 0, 1, 0, 0);
    context.clearRect(0, 0, width, height);
    this.drawn = false;
    if (this.preview === null && this.selection.size === 0 && this.flash === null) {
      return;
    }
    this.drawn = true;
    const scale = camera.zoom * ratio;
    context.setTransform(scale, 0, 0, scale, -camera.x * scale, -camera.y * scale);
    this.colors ??= colorsOf(canvas);
    const colors = this.colors;
    const visible = geometry.cellRange({ x: camera.x, y: camera.y, width: size.width / camera.zoom, height: size.height / camera.zoom });
    const inView = (x: number, y: number): boolean => x >= visible.x0 && x <= visible.x1 && y >= visible.y0 && y <= visible.y1;
    const shape = (cell: Cell): void => {
      const points = geometry.orientation === "orthogonal" ? null : geometry.cellPolygon(cell.x, cell.y);
      if (points === null) {
        const rect = geometry.cellRect(cell.x, cell.y);
        context.rect(rect.x, rect.y, rect.width, rect.height);
        return;
      }
      points.forEach((point, index) => (index === 0 ? context.moveTo(point.x, point.y) : context.lineTo(point.x, point.y)));
      context.closePath();
    };

    if (this.flash !== null) {
      const outline = boxOutline(geometry, this.flash);
      context.beginPath();
      outline.forEach((point, index) => (index === 0 ? context.moveTo(point.x, point.y) : context.lineTo(point.x, point.y)));
      context.closePath();
      context.lineJoin = "round";
      context.lineWidth = 6 / scale;
      context.strokeStyle = colors.paper;
      context.stroke();
      context.lineWidth = 3 / scale;
      context.strokeStyle = colors.primary;
      context.stroke();
      if (this.flashCells.length > 0 && this.flashCells.length <= MAX_PREVIEW_TILES) {
        // The very cells, tinted and outlined, so the eye finds which ones it was.
        context.beginPath();
        for (const cell of this.flashCells) {
          shape(cell);
        }
        context.globalAlpha = 0.35;
        context.fillStyle = colors.primary;
        context.fill();
        context.globalAlpha = 1;
        context.lineWidth = 1.5 / scale;
        context.strokeStyle = colors.primary;
        context.stroke();
      }
    }
    // The selection: a tint over its cells, with the cells' edges where the zoom leaves room for them.
    if (this.selection.size > 0) {
      context.beginPath();
      // Only the cells in view, read by the view's box when the selection is larger than it.
      for (const cell of this.selection.cellsIn(visible)) {
        shape(cell);
      }
      context.globalAlpha = 0.22;
      context.fillStyle = colors.primary;
      context.fill();
      if (scale * Math.min(geometry.cellWidth, geometry.cellHeight) >= 8) {
        context.globalAlpha = 0.55;
        context.lineWidth = 1 / scale;
        context.strokeStyle = colors.primary;
        context.stroke();
      }
      context.globalAlpha = 1;
    }

    const preview = this.preview;
    if (preview === null) {
      return;
    }
    const cells = preview.cells.filter(([x, y]) => inView(x, y));
    const atlas = preview.mode === "paint" && preview.cells.length <= MAX_PREVIEW_TILES ? this.atlasOf(geometry) : null;
    if (atlas !== null) {
      // The tiles at full color, so the result can be judged; the outline says it is a preview.
      for (const [x, y, gid] of cells) {
        const sprite = gid === 0 ? null : atlas.sprite(gid);
        if (sprite === null) {
          continue;
        }
        const rect = geometry.cellRect(x, y);
        const hexagonal = geometry.orientation === "hexagonal";
        const bounds = tileBounds(sprite, gid, rect.x, rect.y + rect.height, hexagonal);
        drawSprite(context, sprite, gid, bounds.x, bounds.y, bounds.width, bounds.height, hexagonal);
      }
    }
    context.beginPath();
    for (const [x, y] of cells) {
      shape({ x, y });
    }
    if (preview.mode === "erase" || atlas === null) {
      context.globalAlpha = preview.mode === "erase" ? 0.4 : 0.28;
      context.fillStyle = preview.mode === "erase" ? colors.paper : colors.primary;
      context.fill();
      context.globalAlpha = 1;
    }
    // Two strokes, dark and light, so the outline holds against any tile.
    context.lineJoin = "round";
    context.lineWidth = 3 / scale;
    context.strokeStyle = colors.paper;
    context.stroke();
    context.lineWidth = 1.25 / scale;
    context.strokeStyle = preview.mode === "erase" ? colors.ink : colors.primary;
    context.stroke();
    if (preview.anchor !== null && inView(preview.anchor.x, preview.anchor.y)) {
      context.beginPath();
      shape(preview.anchor);
      context.lineWidth = 2.5 / scale;
      context.strokeStyle = colors.ink;
      context.stroke();
    }
  }
}

/**
 * Returns the outline of a box of cells in map pixels: a diamond on an isometric map, the rectangle around its corner
 * cells otherwise.
 *
 * @param geometry - the map's geometry
 * @param box - the box
 * @returns the corners
 */
export function boxOutline(geometry: MapGeometry, box: CellBox): WorldPoint[] {
  if (geometry.orientation === "isometric") {
    const top = geometry.cellPolygon(box.x0, box.y0)[0];
    const right = geometry.cellPolygon(box.x1, box.y0)[1];
    const bottom = geometry.cellPolygon(box.x1, box.y1)[2];
    const left = geometry.cellPolygon(box.x0, box.y1)[3];
    if (top !== undefined && right !== undefined && bottom !== undefined && left !== undefined) {
      return [top, right, bottom, left];
    }
  }
  const rects = [geometry.cellRect(box.x0, box.y0), geometry.cellRect(box.x1, box.y0), geometry.cellRect(box.x0, box.y1), geometry.cellRect(box.x1, box.y1)];
  const x0 = Math.min(...rects.map((rect) => rect.x));
  const y0 = Math.min(...rects.map((rect) => rect.y));
  const x1 = Math.max(...rects.map((rect) => rect.x + rect.width));
  const y1 = Math.max(...rects.map((rect) => rect.y + rect.height));
  return [{ x: x0, y: y0 }, { x: x1, y: y0 }, { x: x1, y: y1 }, { x: x0, y: y1 }];
}

/**
 * Reads the plate's colors from the theme's custom properties.
 *
 * @param canvas - the canvas, in the themed document
 * @returns the colors
 */
function colorsOf(canvas: HTMLCanvasElement): PlateColors {
  const style = typeof getComputedStyle === "function" ? getComputedStyle(canvas) : null;
  const read = (name: string, fallback: string): string => style?.getPropertyValue(name).trim() || fallback;
  return { primary: read("--primary", "#145ec1"), ink: read("--foreground", "#12161d"), paper: read("--background", "#ffffff") };
}
