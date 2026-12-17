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
 * Stamps: the block of tiles the brush paints with, taken from the tileset dock, the map or a copy; turned and flipped
 * as Tiled does, and drawn from at random in random mode.
 *
 * @remarks
 * A stamp's cells are gids with Tiled's flag bits; 0 is a hole the stamp does not paint. On orthogonal, isometric and
 * staggered maps a cell's look is its tile, transposed when the diagonal bit is set, then mirrored by the horizontal
 * and the vertical bit, so flipping toggles a bit and a quarter turn maps the three bits through a table. On hexagonal
 * maps Tiled reads the diagonal bit as a turn of 60 degrees and bit 28 as one of 120, after the flips, so a stamp
 * turns by sixths of a circle there.
 *
 * @packageDocumentation
 */

import { FLIP_DIAGONAL, FLIP_HORIZONTAL, FLIP_VERTICAL, GID_MASK } from "../render/layers/tiles.ts";

/** The gid bit Tiled turns a hexagonal tile by 120 degrees with. */
export const ROTATE_120 = 0x10000000;

/** Every flag bit of a cell. */
const FLAGS = FLIP_HORIZONTAL | FLIP_VERTICAL | FLIP_DIAGONAL | ROTATE_120;

/** A block of tiles to paint with. */
export interface Stamp {
  /** The columns. */
  readonly width: number;
  /** The rows. */
  readonly height: number;
  /** The cells, row by row; a gid with its flags, or 0 for a hole. */
  readonly cells: Uint32Array;
  /**
   * On a staggered or hexagonal map, the parity of the row (stagger axis y) or column (axis x) the stamp's first row or
   * column was taken from, so it is laid down on the same parity and keeps its shape; absent for stamps that were not
   * taken from a map.
   */
  readonly parity?: number;
}

/** How a staggered or hexagonal map shifts its rows or columns. */
export interface Stagger {
  /** The axis whose rows (`y`) or columns (`x`) alternate. */
  readonly axis: "x" | "y";
  /** Whether the even rows or columns are the shifted ones. */
  readonly even: boolean;
}

/**
 * Returns how a grid staggers, from its shape.
 *
 * @param shape - the grid's orientation, stagger axis and index
 * @returns the stagger, or `null` for orthogonal and isometric maps
 */
export function staggerOf(shape: { readonly orientation?: string; readonly staggerAxis?: "x" | "y"; readonly staggerIndex?: "odd" | "even" }): Stagger | null {
  if (shape.orientation !== "staggered" && shape.orientation !== "hexagonal") {
    return null;
  }
  return { axis: shape.staggerAxis === "x" ? "x" : "y", even: shape.staggerIndex === "even" };
}

/**
 * Moves a stamp's top left by one row or column where needed, so a stamp taken from a staggered or hexagonal map lands
 * on the parity it was taken at and keeps its shape.
 *
 * @param stamp - the stamp
 * @param x - the column its top left would land on
 * @param y - the row
 * @param stagger - how the map staggers, or `null`
 * @returns the top left to use
 */
export function snapOrigin(stamp: Stamp, x: number, y: number, stagger: Stagger | null): { readonly x: number; readonly y: number } {
  if (stagger === null || stamp.parity === undefined) {
    return { x, y };
  }
  if (stagger.axis === "y" && stamp.height > 1 && (y & 1) !== stamp.parity) {
    return { x, y: y + 1 };
  }
  if (stagger.axis === "x" && stamp.width > 1 && (x & 1) !== stamp.parity) {
    return { x: x + 1, y };
  }
  return { x, y };
}

/** The empty stamp: nothing to paint. */
export const NO_STAMP: Stamp = Object.freeze({ width: 0, height: 0, cells: new Uint32Array(0) });

/**
 * Makes a stamp of one tile.
 *
 * @param gid - the gid, with its flags
 * @returns the stamp
 */
export function singleStamp(gid: number): Stamp {
  return { width: 1, height: 1, cells: Uint32Array.of(gid >>> 0) };
}

/**
 * Makes a stamp from a rectangle of a tileset's sheet: the tiles from one corner to the other, as dragged over in the
 * dock.
 *
 * @param firstGid - the tileset's first gid in the map
 * @param columns - the tiles in a row of the sheet; 0 for a collection, whose stamp is the one tile given
 * @param from - one corner's local tile id
 * @param to - the other corner's local tile id
 * @param tileCount - the tiles the tileset has; places past it are holes
 * @returns the stamp
 */
export function sheetStamp(firstGid: number, columns: number, from: number, to: number, tileCount = Number.MAX_SAFE_INTEGER): Stamp {
  if (columns <= 0) {
    return singleStamp(firstGid + to);
  }
  const x0 = Math.min(from % columns, to % columns);
  const x1 = Math.max(from % columns, to % columns);
  const y0 = Math.min(Math.floor(from / columns), Math.floor(to / columns));
  const y1 = Math.max(Math.floor(from / columns), Math.floor(to / columns));
  const width = x1 - x0 + 1;
  const height = y1 - y0 + 1;
  const cells = new Uint32Array(width * height);
  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      const local = (y0 + y) * columns + x0 + x;
      // A short last row of the sheet has no tiles past the count: those places are holes.
      cells[y * width + x] = local < tileCount ? firstGid + local : 0;
    }
  }
  return { width, height, cells };
}

/**
 * Returns how many cells a stamp paints.
 *
 * @param stamp - the stamp
 * @returns the cells that are no hole
 */
export function stampSize(stamp: Stamp): number {
  let count = 0;
  for (const cell of stamp.cells) {
    if (cell !== 0) {
      count++;
    }
  }
  return count;
}

/**
 * Returns the cell of a stamp, repeated in both directions, as the fills lay a stamp out.
 *
 * @param stamp - the stamp
 * @param dx - the column from the stamp's origin, any integer
 * @param dy - the row from its origin
 * @returns the gid, or 0
 */
export function stampAt(stamp: Stamp, dx: number, dy: number): number {
  if (stamp.width === 0 || stamp.height === 0) {
    return 0;
  }
  const x = ((dx % stamp.width) + stamp.width) % stamp.width;
  const y = ((dy % stamp.height) + stamp.height) % stamp.height;
  return stamp.cells[y * stamp.width + x] ?? 0;
}

/**
 * The look of a cell on a square grid as a 2 by 2 matrix `[a, b, c, d]` of the tile's own axes, x right and y down.
 *
 * @param flags - the horizontal, vertical and diagonal bits
 * @returns the matrix
 */
function squareMatrix(flags: number): readonly [number, number, number, number] {
  // The tile is transposed first, then mirrored: M = F_H · F_V · T.
  let m: [number, number, number, number] = (flags & FLIP_DIAGONAL) !== 0 ? [0, 1, 1, 0] : [1, 0, 0, 1];
  if ((flags & FLIP_HORIZONTAL) !== 0) {
    m = [-m[0], -m[1], m[2], m[3]];
  }
  if ((flags & FLIP_VERTICAL) !== 0) {
    m = [m[0], m[1], -m[2], -m[3]];
  }
  return m;
}

/** The eight looks of a square cell, by their three bits. */
const SQUARE_LOOKS: readonly number[] = [0, FLIP_DIAGONAL, FLIP_VERTICAL, FLIP_VERTICAL | FLIP_DIAGONAL, FLIP_HORIZONTAL, FLIP_HORIZONTAL | FLIP_DIAGONAL, FLIP_HORIZONTAL | FLIP_VERTICAL, FLIP_HORIZONTAL | FLIP_VERTICAL | FLIP_DIAGONAL];

/**
 * Finds the bits whose look is a matrix.
 *
 * @param m - the matrix
 * @returns the bits
 */
function squareFlags(m: readonly [number, number, number, number]): number {
  for (const flags of SQUARE_LOOKS) {
    const look = squareMatrix(flags);
    if (look[0] === m[0] && look[1] === m[1] && look[2] === m[2] && look[3] === m[3]) {
      return flags;
    }
  }
  return 0;
}

/**
 * Turns a cell of a square grid a quarter to the right or the left, keeping its tile.
 *
 * @param gid - the gid with its flags
 * @param right - `true` for clockwise
 * @returns the turned gid
 */
export function turnSquareCell(gid: number, right: boolean): number {
  if (gid === 0) {
    return 0;
  }
  const m = squareMatrix(gid);
  // A clockwise quarter turn on a y-down screen maps (x, y) to (-y, x): R = [0, -1, 1, 0], applied after M.
  const turned: [number, number, number, number] = right ? [-m[2], -m[3], m[0], m[1]] : [m[2], m[3], -m[0], -m[1]];
  return ((gid & GID_MASK) | squareFlags(turned)) >>> 0;
}

/**
 * Reads the look of a hexagonal cell as a mirror and a turn in sixths.
 *
 * @param gid - the gid with its flags
 * @returns whether it is mirrored and its clockwise turn, 0 to 5
 */
function hexLook(gid: number): { readonly mirror: boolean; readonly turn: number } {
  const horizontal = (gid & FLIP_HORIZONTAL) !== 0;
  const vertical = (gid & FLIP_VERTICAL) !== 0;
  const sixths = ((gid & FLIP_DIAGONAL) !== 0 ? 1 : 0) + ((gid & ROTATE_120) !== 0 ? 2 : 0);
  // Both flips are a half turn; one of them is a mirror, the vertical one a mirror and a half turn.
  return { mirror: horizontal !== vertical, turn: (sixths + (vertical ? 3 : 0)) % 6 };
}

/**
 * Writes a hexagonal look back as Tiled's bits.
 *
 * @param gid - the gid whose tile to keep
 * @param mirror - whether it is mirrored
 * @param turn - its clockwise turn in sixths
 * @returns the gid with the new flags
 */
function hexGid(gid: number, mirror: boolean, turn: number): number {
  const sixths = ((turn % 6) + 6) % 6;
  const half = sixths >= 3;
  const rest = half ? sixths - 3 : sixths;
  let flags = (rest & 1 ? FLIP_DIAGONAL : 0) | (rest & 2 ? ROTATE_120 : 0);
  if (mirror) {
    flags |= half ? FLIP_VERTICAL : FLIP_HORIZONTAL;
  } else if (half) {
    flags |= FLIP_HORIZONTAL | FLIP_VERTICAL;
  }
  return ((gid & GID_MASK) | flags) >>> 0;
}

/**
 * Turns a cell of a hexagonal grid by a sixth to the right or the left.
 *
 * @param gid - the gid with its flags
 * @param right - `true` for clockwise
 * @returns the turned gid
 */
export function turnHexCell(gid: number, right: boolean): number {
  if (gid === 0) {
    return 0;
  }
  const look = hexLook(gid);
  return hexGid(gid, look.mirror, look.turn + (right ? 1 : -1));
}

/**
 * Mirrors a cell across the vertical axis (left to right) or the horizontal one.
 *
 * @param gid - the gid with its flags
 * @param horizontal - `true` to mirror left to right
 * @param hexagonal - whether the map is hexagonal
 * @returns the mirrored gid
 */
export function flipCell(gid: number, horizontal: boolean, hexagonal: boolean): number {
  if (gid === 0) {
    return 0;
  }
  if (hexagonal) {
    // Mirroring after a turn reverses the turn; a vertical mirror is a horizontal one and a half turn.
    const look = hexLook(gid);
    return hexGid(gid, !look.mirror, -look.turn + (horizontal ? 0 : 3));
  }
  return (gid ^ (horizontal ? FLIP_HORIZONTAL : FLIP_VERTICAL)) >>> 0;
}

/**
 * Mirrors a stamp left to right or top to bottom: its layout and every cell.
 *
 * @param stamp - the stamp
 * @param horizontal - `true` to mirror left to right (X in Tiled), `false` top to bottom (Y)
 * @param hexagonal - whether the map is hexagonal
 * @param stagger - how a staggered or hexagonal map staggers, to keep a taken stamp's shape; `null` elsewhere
 * @returns the mirrored stamp
 */
export function flipStamp(stamp: Stamp, horizontal: boolean, hexagonal: boolean, stagger: Stagger | null = null): Stamp {
  const { width, height } = stamp;
  const across = stagger !== null && stamp.parity !== undefined && ((stagger.axis === "y" && horizontal && height > 1) || (stagger.axis === "x" && !horizontal && width > 1));
  if (!across) {
    const cells = new Uint32Array(width * height);
    for (let y = 0; y < height; y++) {
      for (let x = 0; x < width; x++) {
        const from = stamp.cells[y * width + x] ?? 0;
        const tx = horizontal ? width - 1 - x : x;
        const ty = horizontal ? y : height - 1 - y;
        cells[ty * width + tx] = flipCell(from, horizontal, hexagonal);
      }
    }
    // Rows reversed along the stagger axis: an even count swaps the parity of the first row, which keeps the shape.
    const swaps = stagger !== null && stamp.parity !== undefined && ((stagger.axis === "y" && !horizontal && height % 2 === 0) || (stagger.axis === "x" && horizontal && width % 2 === 0));
    return { width, height, cells, ...(stamp.parity === undefined ? {} : { parity: swaps ? stamp.parity ^ 1 : stamp.parity }) };
  }
  // Mirroring across the stagger: shifted rows mirror about another middle, so they move by one more cell.
  const placed: [number, number, number][] = [];
  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      const gid = stamp.cells[y * width + x] ?? 0;
      if (gid === 0) {
        continue;
      }
      const line = stagger.axis === "y" ? y : x;
      const shifted = (((line + (stamp.parity ?? 0)) & 1) === 1) !== stagger.even;
      placed.push(stagger.axis === "y" ? [width - 1 - x - (shifted ? 1 : 0), y, flipCell(gid, horizontal, hexagonal)] : [x, height - 1 - y - (shifted ? 1 : 0), flipCell(gid, horizontal, hexagonal)]);
    }
  }
  return layoutOf(placed, stamp.parity ?? 0, stagger);
}

/**
 * Lays cells placed at any coordinates out as a stamp: its box, shifted to start at 0, with the parity of its first
 * row or column.
 *
 * @param placed - the cells as column, row and gid, relative to a first row or column of parity `parity`
 * @param parity - the parity the coordinates are relative to
 * @param stagger - how the map staggers
 * @returns the stamp
 */
function layoutOf(placed: readonly (readonly [number, number, number])[], parity: number, stagger: Stagger): Stamp {
  if (placed.length === 0) {
    return NO_STAMP;
  }
  const minX = Math.min(...placed.map(([x]) => x));
  const minY = Math.min(...placed.map(([, y]) => y));
  const width = Math.max(...placed.map(([x]) => x)) - minX + 1;
  const height = Math.max(...placed.map(([, y]) => y)) - minY + 1;
  const cells = new Uint32Array(width * height);
  for (const [x, y, gid] of placed) {
    cells[(y - minY) * width + (x - minX)] = gid;
  }
  const first = stagger.axis === "y" ? minY : minX;
  return { width, height, cells, parity: (parity + first) & 1 };
}

/**
 * Turns a stamp to the right or the left (Z and Shift+Z in Tiled): a quarter turn of the layout and every cell on
 * square grids; on hexagonal maps each cell turns by a sixth, and the layout turns with it in cube coordinates.
 *
 * @param stamp - the stamp
 * @param right - `true` for clockwise
 * @param hexagonal - whether the map is hexagonal
 * @param stagger - how a hexagonal map staggers, to turn the layout; `null` turns the cells in place
 * @returns the turned stamp
 */
export function turnStamp(stamp: Stamp, right: boolean, hexagonal: boolean, stagger: Stagger | null = null): Stamp {
  const { width, height } = stamp;
  if (hexagonal) {
    if (stagger === null || width * height <= 1) {
      return { ...stamp, cells: stamp.cells.map((gid) => turnHexCell(gid, right)) };
    }
    // The layout turns too, by a sixth about the first cell, in cube coordinates, as Tiled's rotateHexagonal does.
    const parity = stamp.parity ?? 0;
    const placed: [number, number, number][] = [];
    for (let y = 0; y < height; y++) {
      for (let x = 0; x < width; x++) {
        const gid = stamp.cells[y * width + x] ?? 0;
        if (gid === 0) {
          continue;
        }
        const ax = stagger.axis === "x" ? x + parity : x;
        const ay = stagger.axis === "y" ? y + parity : y;
        const [q, r] = toCube(ax, ay, stagger);
        const s = -q - r;
        const [tq, tr] = right ? [-r, -s] : [-s, -q];
        const [bx, by] = fromCube(tq, tr, stagger);
        placed.push([bx, by, turnHexCell(gid, right)]);
      }
    }
    return layoutOf(placed, 0, stagger);
  }
  const cells = new Uint32Array(width * height);
  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      const from = stamp.cells[y * width + x] ?? 0;
      // Clockwise: the new width is the old height; (x, y) goes to (height - 1 - y, x).
      const tx = right ? height - 1 - y : y;
      const ty = right ? x : width - 1 - x;
      cells[ty * height + tx] = turnSquareCell(from, right);
    }
  }
  return { width: height, height: width, cells };
}

/**
 * Returns the local tile id and flags of a gid, for words.
 *
 * @param gid - the gid
 * @returns the gid without its flags
 */
export function plainGid(gid: number): number {
  return (gid & ~FLAGS & GID_MASK) >>> 0;
}

/**
 * Chooses a gid at random from a stamp's cells, weighted as Tiled weighs them: how often a tile is in the stamp
 * times its probability.
 *
 * @param stamp - the stamp
 * @param probability - a tile's probability by gid without flags; 1 where the tileset sets none
 * @param random - a number in [0, 1)
 * @returns the gid with its flags, or 0 for an empty stamp or one whose tiles all have probability 0
 */
export function randomCell(stamp: Stamp, probability: (gid: number) => number, random: number): number {
  let total = 0;
  for (const gid of stamp.cells) {
    if (gid !== 0) {
      total += Math.max(0, probability(plainGid(gid)));
    }
  }
  if (total <= 0) {
    return 0;
  }
  let pick = random * total;
  for (const gid of stamp.cells) {
    if (gid === 0) {
      continue;
    }
    pick -= Math.max(0, probability(plainGid(gid)));
    if (pick < 0) {
      return gid;
    }
  }
  return stamp.cells.findLast((gid) => gid !== 0) ?? 0;
}

/**
 * Lays a stamp down with its middle at a cell, as Tiled's brush does.
 *
 * @param stamp - the stamp
 * @returns the offset of the stamp's top left from the cell under the pointer
 */
export function stampOrigin(stamp: Stamp): { readonly dx: number; readonly dy: number } {
  return { dx: -Math.floor((stamp.width - 1) / 2), dy: -Math.floor((stamp.height - 1) / 2) };
}

/**
 * Turns offset coordinates of a staggered grid into the first two cube coordinates.
 *
 * @param x - the column
 * @param y - the row
 * @param stagger - how the grid staggers
 * @returns `q` and `r`
 */
function toCube(x: number, y: number, stagger: Stagger): readonly [number, number] {
  if (stagger.axis === "y") {
    const shift = stagger.even ? (y + (y & 1)) / 2 : (y - (y & 1)) / 2;
    return [x - shift, y];
  }
  const shift = stagger.even ? (x + (x & 1)) / 2 : (x - (x & 1)) / 2;
  return [x, y - shift];
}

/**
 * Turns cube coordinates back into offset coordinates of a staggered grid.
 *
 * @param q - the cube's q
 * @param r - the cube's r
 * @param stagger - how the grid staggers
 * @returns the column and the row
 */
function fromCube(q: number, r: number, stagger: Stagger): readonly [number, number] {
  if (stagger.axis === "y") {
    const shift = stagger.even ? (r + (r & 1)) / 2 : (r - (r & 1)) / 2;
    return [q + shift, r];
  }
  const shift = stagger.even ? (q + (q & 1)) / 2 : (q - (q & 1)) / 2;
  return [q, r + shift];
}
