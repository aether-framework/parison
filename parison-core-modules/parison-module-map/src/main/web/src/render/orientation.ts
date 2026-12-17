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
 * The shape of a map's grid in every orientation Tiled knows: orthogonal, isometric, staggered and hexagonal. It maps
 * cells to map pixels and back, orders cells for drawing, and projects the positions of objects.
 *
 * @remarks
 * Map pixels are Tiled's screen coordinates of the map: where a cell lands when the whole map is drawn at zoom 1.
 * Every cell has a bounding rectangle of the map's cell size in map pixels; a tile is drawn with its bottom left at
 * that rectangle's bottom left, moved by its tileset's offset. The formulas are Tiled's: an isometric map puts its
 * first cell's top corner half the map's height in cells times half a cell to the right; staggered and hexagonal maps
 * shift every other row or column (the stagger axis and index) by half a cell, and hexagons have a straight side of
 * the hex side length along the axis that is not staggered.
 *
 * Cells are any integers: an infinite map has cells at negative coordinates and beyond its nominal size.
 *
 * @packageDocumentation
 */

import type { Cell, WorldPoint, WorldRect } from "./geometry.ts";
import type { ObjectAlignment } from "./layers/tiles.ts";

/** How a map's cells are laid out. */
export type Orientation = "orthogonal" | "isometric" | "staggered" | "hexagonal";

/** The order in which an orthogonal map's tiles are drawn, as Tiled's `renderorder` names it. */
export type RenderOrder = "right-down" | "right-up" | "left-down" | "left-up";

/** A map's grid. */
export interface GridShape {
  /** The columns of the map; for an infinite map, the size Tiled stores, which bounds nothing. */
  readonly width: number;
  /** The rows of the map. */
  readonly height: number;
  /** The width of a cell in map pixels. */
  readonly tileWidth: number;
  /** The height of a cell in map pixels. */
  readonly tileHeight: number;
  /** The orientation; `orthogonal` when absent. */
  readonly orientation?: Orientation;
  /** The drawing order of an orthogonal map; `right-down` when absent. Tiled ignores it for other orientations. */
  readonly renderOrder?: RenderOrder;
  /** The axis that is staggered on staggered and hexagonal maps; `y` when absent. */
  readonly staggerAxis?: "x" | "y";
  /** Whether the odd or the even rows or columns are shifted; `odd` when absent. */
  readonly staggerIndex?: "odd" | "even";
  /** The length of a hexagon's straight side in map pixels; 0 when absent. */
  readonly hexSideLength?: number;
  /** Whether the map is infinite: cells outside its nominal size exist. */
  readonly infinite?: boolean;
}

/** An affine matrix `[a, b, c, d, e, f]`, as a canvas's `setTransform` takes it. */
export type Affine = readonly [number, number, number, number, number, number];

/**
 * The geometry of one map's grid. Immutable and cheap to make.
 */
export class MapGeometry {
  /** The shape it was made from. */
  readonly shape: GridShape;
  /** The orientation. */
  readonly orientation: Orientation;
  /** The width of a cell's bounding rectangle in map pixels (even on staggered and hexagonal maps, as in Tiled). */
  readonly cellWidth: number;
  /** The height of a cell's bounding rectangle. */
  readonly cellHeight: number;
  /** Whether the x axis is staggered. */
  private readonly staggerX: boolean;
  /** Whether even rows or columns are shifted. */
  private readonly staggerEven: boolean;
  /** The straight side across, on hexagons staggered along x. */
  private readonly sideLengthX: number;
  /** The straight side down, on hexagons staggered along y. */
  private readonly sideLengthY: number;
  /** Half of what is left of the width beside the straight side. */
  private readonly sideOffsetX: number;
  /** Half of what is left of the height beside the straight side. */
  private readonly sideOffsetY: number;
  /** The distance between two columns of a map staggered along x. */
  private readonly columnWidth: number;
  /** The distance between two rows of a map staggered along y. */
  private readonly rowHeight: number;

  /**
   * Makes the geometry of a grid.
   *
   * @param shape - the grid
   * @throws Error if a cell has no positive size
   */
  constructor(shape: GridShape) {
    if (!(shape.tileWidth > 0 && shape.tileHeight > 0)) {
      throw new Error(`A map's cells need a positive size, not ${shape.tileWidth} by ${shape.tileHeight}`);
    }
    this.shape = shape;
    this.orientation = shape.orientation ?? "orthogonal";
    const staggered = this.orientation === "staggered" || this.orientation === "hexagonal";
    this.cellWidth = staggered ? Math.max(2, shape.tileWidth & ~1) : shape.tileWidth;
    this.cellHeight = staggered ? Math.max(2, shape.tileHeight & ~1) : shape.tileHeight;
    this.staggerX = shape.staggerAxis === "x";
    this.staggerEven = shape.staggerIndex === "even";
    const side = this.orientation === "hexagonal" ? Math.max(0, shape.hexSideLength ?? 0) : 0;
    this.sideLengthX = this.staggerX ? side : 0;
    this.sideLengthY = this.staggerX ? 0 : side;
    this.sideOffsetX = (this.cellWidth - this.sideLengthX) / 2;
    this.sideOffsetY = (this.cellHeight - this.sideLengthY) / 2;
    this.columnWidth = this.sideOffsetX + this.sideLengthX;
    this.rowHeight = this.sideOffsetY + this.sideLengthY;
  }

  /**
   * Returns whether a column is shifted down, on a map staggered along x.
   *
   * @param x - the column
   * @returns `true` when shifted
   */
  private shiftedColumn(x: number): boolean {
    return this.staggerX && ((x & 1) === 1) !== this.staggerEven;
  }

  /**
   * Returns whether a row is shifted right, on a map staggered along y.
   *
   * @param y - the row
   * @returns `true` when shifted
   */
  private shiftedRow(y: number): boolean {
    return !this.staggerX && ((y & 1) === 1) !== this.staggerEven;
  }

  /**
   * Returns the top left of a cell's bounding rectangle in map pixels.
   *
   * @param x - the column, any integer
   * @param y - the row, any integer
   * @returns the point
   */
  cellOrigin(x: number, y: number): WorldPoint {
    const tw = this.cellWidth;
    const th = this.cellHeight;
    switch (this.orientation) {
      case "orthogonal":
        return { x: x * tw, y: y * th };
      case "isometric":
        return { x: (x - y) * (tw / 2) + this.shape.height * (tw / 2) - tw / 2, y: (x + y) * (th / 2) };
      default:
        if (this.staggerX) {
          return { x: x * this.columnWidth, y: y * (th + this.sideLengthY) + (this.shiftedColumn(x) ? this.rowHeight : 0) };
        }
        return { x: x * (tw + this.sideLengthX) + (this.shiftedRow(y) ? this.columnWidth : 0), y: y * this.rowHeight };
    }
  }

  /**
   * Returns a cell's bounding rectangle in map pixels.
   *
   * @param x - the column
   * @param y - the row
   * @returns the rectangle
   */
  cellRect(x: number, y: number): WorldRect {
    const origin = this.cellOrigin(x, y);
    return { x: origin.x, y: origin.y, width: this.cellWidth, height: this.cellHeight };
  }

  /**
   * Returns the outline of a cell in map pixels: a rectangle, a diamond or a hexagon.
   *
   * @param x - the column
   * @param y - the row
   * @returns the corners, clockwise from the top
   */
  cellPolygon(x: number, y: number): WorldPoint[] {
    const { x: left, y: top } = this.cellOrigin(x, y);
    const tw = this.cellWidth;
    const th = this.cellHeight;
    if (this.orientation === "orthogonal") {
      return [{ x: left, y: top }, { x: left + tw, y: top }, { x: left + tw, y: top + th }, { x: left, y: top + th }];
    }
    if (this.orientation === "isometric" || (this.sideLengthX === 0 && this.sideLengthY === 0)) {
      return [{ x: left + tw / 2, y: top }, { x: left + tw, y: top + th / 2 }, { x: left + tw / 2, y: top + th }, { x: left, y: top + th / 2 }];
    }
    if (this.staggerX) {
      const a = this.sideOffsetX;
      const b = this.sideOffsetX + this.sideLengthX;
      return [
        { x: left + a, y: top }, { x: left + b, y: top }, { x: left + tw, y: top + th / 2 },
        { x: left + b, y: top + th }, { x: left + a, y: top + th }, { x: left, y: top + th / 2 },
      ];
    }
    const a = this.sideOffsetY;
    const b = this.sideOffsetY + this.sideLengthY;
    return [
      { x: left + tw / 2, y: top }, { x: left + tw, y: top + a }, { x: left + tw, y: top + b },
      { x: left + tw / 2, y: top + th }, { x: left, y: top + b }, { x: left, y: top + a },
    ];
  }

  /**
   * Returns the cell under a point in map pixels: the cell whose outline holds it.
   *
   * @param point - the point
   * @returns the cell; any integers, so on a finite map check {@link MapGeometry.contains}
   */
  cellAt(point: WorldPoint): Cell {
    const tw = this.cellWidth;
    const th = this.cellHeight;
    if (this.orientation === "orthogonal") {
      return { x: Math.floor(point.x / tw), y: Math.floor(point.y / th) };
    }
    if (this.orientation === "isometric") {
      const px = point.x - this.shape.height * (tw / 2);
      const ty = point.y / th;
      const tx = px / tw;
      return { x: Math.floor(ty + tx), y: Math.floor(ty - tx) };
    }
    // Staggered and hexagonal: the estimate from the pitch of the grid is off by at most one or two cells; the cell
    // whose outline holds the point decides, and on an edge the nearest center.
    const pitchX = this.staggerX ? this.columnWidth : tw + this.sideLengthX;
    const pitchY = this.staggerX ? th + this.sideLengthY : this.rowHeight;
    const ex = Math.floor(point.x / pitchX);
    const ey = Math.floor(point.y / pitchY);
    let best: Cell = { x: ex, y: ey };
    let bestDistance = Infinity;
    for (let y = ey - 2; y <= ey + 1; y++) {
      for (let x = ex - 2; x <= ex + 1; x++) {
        if (insidePolygon(this.cellPolygon(x, y), point)) {
          return { x, y };
        }
        const origin = this.cellOrigin(x, y);
        const distance = Math.hypot(point.x - origin.x - tw / 2, point.y - origin.y - th / 2);
        if (distance < bestDistance) {
          bestDistance = distance;
          best = { x, y };
        }
      }
    }
    return best;
  }

  /**
   * Returns whether a cell lies on the map: always on an infinite map, within its size on a finite one.
   *
   * @param cell - the cell
   * @returns `true` when on the map
   */
  contains(cell: Cell): boolean {
    if (this.shape.infinite === true) {
      return Number.isFinite(cell.x) && Number.isFinite(cell.y);
    }
    return cell.x >= 0 && cell.y >= 0 && cell.x < this.shape.width && cell.y < this.shape.height;
  }

  /**
   * Returns the map's size in map pixels, for a finite map.
   *
   * @returns the rectangle from the origin, or `null` for an infinite map
   */
  pixelBounds(): WorldRect | null {
    if (this.shape.infinite === true) {
      return null;
    }
    const { width, height } = this.shape;
    const tw = this.cellWidth;
    const th = this.cellHeight;
    switch (this.orientation) {
      case "orthogonal":
        return { x: 0, y: 0, width: width * tw, height: height * th };
      case "isometric":
        return { x: 0, y: 0, width: ((width + height) * tw) / 2, height: ((width + height) * th) / 2 };
      default:
        if (this.staggerX) {
          return { x: 0, y: 0, width: width * this.columnWidth + this.sideOffsetX, height: height * (th + this.sideLengthY) + (width > 1 ? this.rowHeight : 0) };
        }
        return { x: 0, y: 0, width: width * (tw + this.sideLengthX) + (height > 1 ? this.columnWidth : 0), height: height * this.rowHeight + this.sideOffsetY };
    }
  }

  /**
   * Returns a range of cells that holds every cell whose bounding rectangle meets an area; it may hold more.
   *
   * @param area - the area in map pixels
   * @returns the inclusive range
   */
  cellRange(area: WorldRect): { readonly x0: number; readonly y0: number; readonly x1: number; readonly y1: number } {
    const tw = this.cellWidth;
    const th = this.cellHeight;
    const right = area.x + area.width;
    const bottom = area.y + area.height;
    if (this.orientation === "orthogonal") {
      return { x0: Math.floor(area.x / tw), y0: Math.floor(area.y / th), x1: Math.ceil(right / tw) - 1, y1: Math.ceil(bottom / th) - 1 };
    }
    if (this.orientation === "isometric") {
      const corners = [
        this.cellAt({ x: area.x - tw, y: area.y - th }),
        this.cellAt({ x: right + tw, y: area.y - th }),
        this.cellAt({ x: area.x - tw, y: bottom + th }),
        this.cellAt({ x: right + tw, y: bottom + th }),
      ];
      return {
        x0: Math.min(...corners.map((cell) => cell.x)),
        y0: Math.min(...corners.map((cell) => cell.y)),
        x1: Math.max(...corners.map((cell) => cell.x)),
        y1: Math.max(...corners.map((cell) => cell.y)),
      };
    }
    const pitchX = this.staggerX ? this.columnWidth : tw + this.sideLengthX;
    const pitchY = this.staggerX ? th + this.sideLengthY : this.rowHeight;
    return {
      x0: Math.floor(area.x / pitchX) - 2,
      y0: Math.floor(area.y / pitchY) - 2,
      x1: Math.floor(right / pitchX) + 1,
      y1: Math.floor(bottom / pitchY) + 1,
    };
  }

  /**
   * Visits the cells of a range in Tiled's drawing order: by the render order on an orthogonal map; along the rows of
   * the screen, left to right, on an isometric one; row by row on staggered and hexagonal ones, the columns shifted
   * down after the others when the x axis is staggered.
   *
   * @param range - the inclusive range
   * @param visit - called with each cell
   */
  forEachCell(range: { readonly x0: number; readonly y0: number; readonly x1: number; readonly y1: number }, visit: (x: number, y: number) => void): void {
    const { x0, y0, x1, y1 } = range;
    if (x1 < x0 || y1 < y0) {
      return;
    }
    if (this.orientation === "orthogonal") {
      const order = this.shape.renderOrder ?? "right-down";
      const down = order.endsWith("down");
      const right = order.startsWith("right");
      for (let i = 0; i <= y1 - y0; i++) {
        const y = down ? y0 + i : y1 - i;
        for (let j = 0; j <= x1 - x0; j++) {
          visit(right ? x0 + j : x1 - j, y);
        }
      }
      return;
    }
    if (this.orientation === "isometric") {
      for (let sum = x0 + y0; sum <= x1 + y1; sum++) {
        const from = Math.max(x0, sum - y1);
        const to = Math.min(x1, sum - y0);
        for (let x = from; x <= to; x++) {
          visit(x, sum - x);
        }
      }
      return;
    }
    for (let y = y0; y <= y1; y++) {
      if (this.staggerX) {
        for (const shifted of [false, true]) {
          for (let x = x0; x <= x1; x++) {
            if (this.shiftedColumn(x) === shifted) {
              visit(x, y);
            }
          }
        }
      } else {
        for (let x = x0; x <= x1; x++) {
          visit(x, y);
        }
      }
    }
  }

  /**
   * Returns how an object's stored position maps to map pixels. Tiled stores the objects of an isometric map in a
   * space where both axes count cell heights along the grid's diagonals; every other orientation stores map pixels.
   *
   * @returns the matrix from object space to map pixels
   */
  objectMatrix(): Affine {
    if (this.orientation !== "isometric") {
      return [1, 0, 0, 1, 0, 0];
    }
    const ratio = this.cellWidth / (2 * this.cellHeight);
    return [ratio, 0.5, -ratio, 0.5, this.shape.height * (this.cellWidth / 2), 0];
  }

  /**
   * Returns how tile objects are anchored when their tileset says nothing: at the bottom center on an isometric map,
   * at the bottom left on every other.
   *
   * @returns the alignment
   */
  defaultObjectAlignment(): ObjectAlignment {
    return this.orientation === "isometric" ? "bottom" : "bottomleft";
  }
}

/**
 * Applies an affine matrix to a point.
 *
 * @param matrix - the matrix
 * @param point - the point
 * @returns the mapped point
 */
export function applyAffine(matrix: Affine, point: WorldPoint): WorldPoint {
  const [a, b, c, d, e, f] = matrix;
  return { x: a * point.x + c * point.y + e, y: b * point.x + d * point.y + f };
}

/**
 * Returns the inverse of an affine matrix.
 *
 * @param matrix - the matrix, invertible
 * @returns the inverse
 */
export function invertAffine(matrix: Affine): Affine {
  const [a, b, c, d, e, f] = matrix;
  const det = a * d - b * c;
  return [d / det, -b / det, -c / det, a / det, (c * f - d * e) / det, (b * e - a * f) / det];
}

/**
 * Returns whether a point lies in a polygon, by the even-odd rule.
 *
 * @param points - the corners
 * @param point - the point
 * @returns `true` when inside
 */
export function insidePolygon(points: readonly WorldPoint[], point: WorldPoint): boolean {
  let result = false;
  for (let i = 0, j = points.length - 1; i < points.length; j = i++) {
    const a = points[i];
    const b = points[j];
    if (a === undefined || b === undefined) {
      continue;
    }
    if (a.y > point.y !== b.y > point.y && point.x < ((b.x - a.x) * (point.y - a.y)) / (b.y - a.y) + a.x) {
      result = !result;
    }
  }
  return result;
}
