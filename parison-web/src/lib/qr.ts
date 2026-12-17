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
 * A QR code encoder after ISO/IEC 18004, sized for what an authenticator app scans: an `otpauth://` enrollment URI.
 *
 * @remarks
 * The encoder writes the UTF-8 bytes of a text as one byte-mode segment at error correction level M, in the smallest
 * of the versions 1 to 10 that holds it (213 bytes at most). It builds the function patterns, the Reed-Solomon error
 * correction over GF(256), the interleaved block structure and the zig-zag data placement, evaluates all eight masks
 * with the four penalty rules and keeps the one with the lowest score. {@link qrPath} turns the result into a single
 * SVG path.
 *
 * @packageDocumentation
 */

/** How an encoding may be steered; everything is chosen automatically when left out. */
export interface QrOptions {
  /**
   * The mask pattern to use, `0` to `7`, instead of the one with the lowest penalty score.
   *
   * @remarks
   * Meant for tests and for comparing renderings; a scanner reads every mask, but the automatic choice is the one
   * that scans most reliably.
   */
  readonly mask?: number;
}

/** An encoded QR code: a square of dark and light modules, without the quiet zone around it. */
export interface QrCode {
  /** The symbol version, `1` to `10`; the side length grows by four modules with each version. */
  readonly version: number;
  /** The side length in modules, `17 + 4 * version`. */
  readonly size: number;
  /** The mask pattern applied to the data modules, `0` to `7`. */
  readonly mask: number;
  /**
   * Tells whether a module is dark.
   *
   * @param x - the column, `0` at the left edge
   * @param y - the row, `0` at the top edge
   * @returns `true` for a dark module; `false` for a light one and for every position outside the symbol, which is
   *   where the light quiet zone lies
   */
  isDark(x: number, y: number): boolean;
}

/** The width of the light margin, in modules, that a scanner needs around the symbol and that {@link qrPath} leaves. */
export const QR_QUIET_ZONE = 4;

/** The highest version the encoder produces. */
const MAX_VERSION = 10;

/** The mode indicator of a byte-mode segment. */
const BYTE_MODE = 0b0100;

/** The two pad codewords that fill the data capacity after the segment, alternating, the first one first. */
const PAD_CODEWORDS: readonly [number, number] = [0xec, 0x11];

/** The generator polynomial of the 10-bit BCH code that protects the format information, `x^10 + x^8 + x^5 + x^4 + x^2 + x + 1`. */
const FORMAT_GENERATOR = 0x537;

/** The mask XOR-ed over the format information so that it is never all light. */
const FORMAT_MASK = 0x5412;

/** The two error correction level bits of level M in the format information. */
const LEVEL_M_BITS = 0b00;

/** The generator polynomial of the 12-bit BCH code that protects the version information. */
const VERSION_GENERATOR = 0x1f25;

/** The reducing polynomial of GF(256), `x^8 + x^4 + x^3 + x^2 + 1`. */
const FIELD_POLYNOMIAL = 0x11d;

/** The weights of the four penalty rules: runs, 2x2 blocks, finder-like patterns and dark-module balance. */
const PENALTY = { runs: 3, blocks: 3, finderLike: 40, balance: 10 } as const;

/** A group of blocks that have the same number of data codewords. */
interface BlockGroup {
  /** How many blocks the group has. */
  readonly blocks: number;
  /** How many data codewords each block of the group carries. */
  readonly dataCodewords: number;
}

/** The error correction structure of one version at level M. */
interface VersionLayout {
  /** How many error correction codewords every block carries. */
  readonly ecCodewordsPerBlock: number;
  /** The block groups, the one with the shorter blocks first. */
  readonly groups: readonly BlockGroup[];
  /** The row and column coordinates of the alignment pattern centers; empty for version 1. */
  readonly alignmentCenters: readonly number[];
}

/** The layouts of versions 1 to 10 at level M, at index `version - 1`. */
const LAYOUTS: readonly VersionLayout[] = [
  { ecCodewordsPerBlock: 10, groups: [{ blocks: 1, dataCodewords: 16 }], alignmentCenters: [] },
  { ecCodewordsPerBlock: 16, groups: [{ blocks: 1, dataCodewords: 28 }], alignmentCenters: [6, 18] },
  { ecCodewordsPerBlock: 26, groups: [{ blocks: 1, dataCodewords: 44 }], alignmentCenters: [6, 22] },
  { ecCodewordsPerBlock: 18, groups: [{ blocks: 2, dataCodewords: 32 }], alignmentCenters: [6, 26] },
  { ecCodewordsPerBlock: 24, groups: [{ blocks: 2, dataCodewords: 43 }], alignmentCenters: [6, 30] },
  { ecCodewordsPerBlock: 16, groups: [{ blocks: 4, dataCodewords: 27 }], alignmentCenters: [6, 34] },
  { ecCodewordsPerBlock: 18, groups: [{ blocks: 4, dataCodewords: 31 }], alignmentCenters: [6, 22, 38] },
  {
    ecCodewordsPerBlock: 22,
    groups: [
      { blocks: 2, dataCodewords: 38 },
      { blocks: 2, dataCodewords: 39 },
    ],
    alignmentCenters: [6, 24, 42],
  },
  {
    ecCodewordsPerBlock: 22,
    groups: [
      { blocks: 3, dataCodewords: 36 },
      { blocks: 2, dataCodewords: 37 },
    ],
    alignmentCenters: [6, 26, 46],
  },
  {
    ecCodewordsPerBlock: 26,
    groups: [
      { blocks: 4, dataCodewords: 43 },
      { blocks: 1, dataCodewords: 44 },
    ],
    alignmentCenters: [6, 28, 50],
  },
];

/**
 * Reads one element of an array, failing loudly instead of yielding `undefined` for an index outside it.
 *
 * @param values - the array to read
 * @param index - the position to read
 * @returns the element at that position
 * @throws RangeError when the index lies outside the array, which would be a defect of this module
 */
function at(values: ArrayLike<number>, index: number): number {
  const value = values[index];
  if (value === undefined) {
    throw new RangeError(`Index ${index} lies outside an array of length ${values.length}.`);
  }
  return value;
}

/**
 * Looks up the layout of a version.
 *
 * @param version - the version, `1` to `10`
 * @returns its layout at level M
 */
function layoutOf(version: number): VersionLayout {
  const layout = LAYOUTS[version - 1];
  if (layout === undefined) {
    throw new RangeError(`Version ${version} is outside 1 to ${MAX_VERSION}.`);
  }
  return layout;
}

/**
 * Counts the data codewords of a version, over all its blocks.
 *
 * @param layout - the layout of the version
 * @returns the number of data codewords
 */
function dataCapacity(layout: VersionLayout): number {
  return layout.groups.reduce((sum, group) => sum + group.blocks * group.dataCodewords, 0);
}

/**
 * Tells how wide the character count indicator of a byte-mode segment is.
 *
 * @param version - the version
 * @returns `8` for versions 1 to 9, `16` from version 10 on
 */
function countIndicatorBits(version: number): number {
  return version <= 9 ? 8 : 16;
}

/**
 * Multiplies two elements of GF(256), reducing by {@link FIELD_POLYNOMIAL}.
 *
 * @param a - the first factor, `0` to `255`
 * @param b - the second factor, `0` to `255`
 * @returns the product
 */
function fieldMultiply(a: number, b: number): number {
  let product = 0;
  for (let bit = 7; bit >= 0; bit--) {
    product = (product << 1) ^ ((product >>> 7) * FIELD_POLYNOMIAL);
    product ^= ((b >>> bit) & 1) * a;
  }
  return product;
}

/**
 * Builds the Reed-Solomon generator polynomial `(x - α^0)(x - α^1)…(x - α^(degree-1))` with `α = 2`.
 *
 * @param degree - the number of error correction codewords
 * @returns the coefficients after the leading `1`, highest power first
 */
function generatorPolynomial(degree: number): number[] {
  // Start from the polynomial 1 and multiply in one root factor at a time.
  let polynomial = [1];
  let root = 1;
  for (let factor = 0; factor < degree; factor++) {
    const next = new Array<number>(polynomial.length + 1).fill(0);
    for (let index = 0; index < polynomial.length; index++) {
      const coefficient = at(polynomial, index);
      next[index] = at(next, index) ^ coefficient;
      next[index + 1] = at(next, index + 1) ^ fieldMultiply(coefficient, root);
    }
    polynomial = next;
    root = fieldMultiply(root, 2);
  }
  return polynomial.slice(1);
}

/**
 * Computes the error correction codewords of one block: the remainder of the data, shifted up by the degree, divided
 * by the generator polynomial.
 *
 * @param data - the data codewords of the block
 * @param generator - the generator coefficients after the leading `1`, as {@link generatorPolynomial} returns them
 * @returns the error correction codewords, as many as the generator's degree
 */
function errorCorrection(data: readonly number[], generator: readonly number[]): number[] {
  const remainder = new Array<number>(generator.length).fill(0);
  for (const codeword of data) {
    const factor = codeword ^ at(remainder, 0);
    remainder.shift();
    remainder.push(0);
    for (let index = 0; index < generator.length; index++) {
      remainder[index] = at(remainder, index) ^ fieldMultiply(at(generator, index), factor);
    }
  }
  return remainder;
}

/**
 * Builds the data codewords: mode, character count, the bytes, terminator, padding to a byte and pad codewords.
 *
 * @param bytes - the bytes of the segment
 * @param version - the version the codewords are for
 * @param capacity - the number of data codewords of that version
 * @returns exactly `capacity` data codewords
 */
function dataCodewords(bytes: Uint8Array, version: number, capacity: number): number[] {
  const bits: number[] = [];
  const append = (value: number, width: number): void => {
    for (let bit = width - 1; bit >= 0; bit--) {
      bits.push((value >>> bit) & 1);
    }
  };
  append(BYTE_MODE, 4);
  append(bytes.length, countIndicatorBits(version));
  for (const byte of bytes) {
    append(byte, 8);
  }
  const capacityBits = capacity * 8;
  append(0, Math.min(4, capacityBits - bits.length));
  append(0, (8 - (bits.length % 8)) % 8);
  const codewords: number[] = [];
  for (let offset = 0; offset < bits.length; offset += 8) {
    let codeword = 0;
    for (let bit = 0; bit < 8; bit++) {
      codeword = (codeword << 1) | at(bits, offset + bit);
    }
    codewords.push(codeword);
  }
  for (let pad = 0; codewords.length < capacity; pad++) {
    codewords.push(PAD_CODEWORDS[pad % 2 === 0 ? 0 : 1]);
  }
  return codewords;
}

/**
 * Splits the data codewords into blocks, computes each block's error correction and interleaves the result: the data
 * codewords column by column across the blocks, then the error correction codewords the same way.
 *
 * @param data - all data codewords of the version
 * @param layout - the layout of the version
 * @returns the final codeword sequence in placement order
 */
function interleave(data: readonly number[], layout: VersionLayout): number[] {
  const generator = generatorPolynomial(layout.ecCodewordsPerBlock);
  const dataBlocks: number[][] = [];
  const ecBlocks: number[][] = [];
  let offset = 0;
  for (const group of layout.groups) {
    for (let block = 0; block < group.blocks; block++) {
      const blockData = data.slice(offset, offset + group.dataCodewords);
      offset += group.dataCodewords;
      dataBlocks.push(blockData);
      ecBlocks.push(errorCorrection(blockData, generator));
    }
  }
  const longest = Math.max(...dataBlocks.map((block) => block.length));
  const result: number[] = [];
  for (let index = 0; index < longest; index++) {
    for (const block of dataBlocks) {
      if (index < block.length) {
        result.push(at(block, index));
      }
    }
  }
  for (let index = 0; index < layout.ecCodewordsPerBlock; index++) {
    for (const block of ecBlocks) {
      result.push(at(block, index));
    }
  }
  return result;
}

/**
 * Computes the 15 format information bits for level M and a mask: five data bits, ten BCH bits, masked.
 *
 * @param mask - the mask pattern, `0` to `7`
 * @returns the format bits, the most significant bit first in placement order
 */
function formatBits(mask: number): number {
  const data = (LEVEL_M_BITS << 3) | mask;
  let remainder = data << 10;
  for (let bit = 14; bit >= 10; bit--) {
    if (((remainder >>> bit) & 1) === 1) {
      remainder ^= FORMAT_GENERATOR << (bit - 10);
    }
  }
  return ((data << 10) | remainder) ^ FORMAT_MASK;
}

/**
 * Computes the 18 version information bits: six version bits followed by twelve BCH bits.
 *
 * @param version - the version, `7` or higher
 * @returns the version bits
 */
function versionBits(version: number): number {
  let remainder = version << 12;
  for (let bit = 17; bit >= 12; bit--) {
    if (((remainder >>> bit) & 1) === 1) {
      remainder ^= VERSION_GENERATOR << (bit - 12);
    }
  }
  return (version << 12) | remainder;
}

/**
 * Tells whether a mask pattern inverts the module at a position.
 *
 * @param mask - the mask pattern, `0` to `7`
 * @param x - the column
 * @param y - the row
 * @returns `true` where the mask inverts the module
 */
function masked(mask: number, x: number, y: number): boolean {
  switch (mask) {
    case 0:
      return (x + y) % 2 === 0;
    case 1:
      return y % 2 === 0;
    case 2:
      return x % 3 === 0;
    case 3:
      return (x + y) % 3 === 0;
    case 4:
      return (Math.floor(x / 3) + Math.floor(y / 2)) % 2 === 0;
    case 5:
      return ((x * y) % 2) + ((x * y) % 3) === 0;
    case 6:
      return (((x * y) % 2) + ((x * y) % 3)) % 2 === 0;
    case 7:
      return (((x + y) % 2) + ((x * y) % 3)) % 2 === 0;
    default:
      throw new RangeError(`Mask ${mask} is outside 0 to 7.`);
  }
}

/** A square of modules under construction, with the function modules marked so that data placement skips them. */
class Grid {
  /** The side length in modules. */
  readonly size: number;
  /** One entry per module, row by row: `1` for dark. */
  readonly dark: Uint8Array;
  /** One entry per module, row by row: `1` for a function module, which data and masks leave alone. */
  readonly reserved: Uint8Array;

  /**
   * Creates an all-light grid without function modules.
   *
   * @param size - the side length in modules
   */
  constructor(size: number) {
    this.size = size;
    this.dark = new Uint8Array(size * size);
    this.reserved = new Uint8Array(size * size);
  }

  /**
   * Tells whether a module is dark.
   *
   * @param x - the column
   * @param y - the row
   * @returns `true` for dark
   */
  isDark(x: number, y: number): boolean {
    return at(this.dark, y * this.size + x) === 1;
  }

  /**
   * Tells whether a module belongs to a function pattern.
   *
   * @param x - the column
   * @param y - the row
   * @returns `true` for a function module
   */
  isReserved(x: number, y: number): boolean {
    return at(this.reserved, y * this.size + x) === 1;
  }

  /**
   * Sets a function module, which marks it reserved.
   *
   * @param x - the column
   * @param y - the row
   * @param dark - whether the module is dark
   */
  setFunction(x: number, y: number, dark: boolean): void {
    this.dark[y * this.size + x] = dark ? 1 : 0;
    this.reserved[y * this.size + x] = 1;
  }

  /**
   * Sets a data module, leaving it unreserved.
   *
   * @param x - the column
   * @param y - the row
   * @param dark - whether the module is dark
   */
  setData(x: number, y: number, dark: boolean): void {
    this.dark[y * this.size + x] = dark ? 1 : 0;
  }

  /**
   * Copies the grid, so that each mask can be tried on its own copy.
   *
   * @returns an independent copy
   */
  copy(): Grid {
    const result = new Grid(this.size);
    result.dark.set(this.dark);
    result.reserved.set(this.reserved);
    return result;
  }
}

/**
 * Draws a finder pattern with its separator: a 7x7 ring around a 3x3 core, inside a light border of one module, clipped
 * to the grid.
 *
 * @param grid - the grid to draw on
 * @param centerX - the column of the pattern's center
 * @param centerY - the row of the pattern's center
 */
function drawFinder(grid: Grid, centerX: number, centerY: number): void {
  for (let dy = -4; dy <= 4; dy++) {
    for (let dx = -4; dx <= 4; dx++) {
      const x = centerX + dx;
      const y = centerY + dy;
      if (x < 0 || y < 0 || x >= grid.size || y >= grid.size) {
        continue;
      }
      const ring = Math.max(Math.abs(dx), Math.abs(dy));
      grid.setFunction(x, y, ring !== 2 && ring !== 4);
    }
  }
}

/**
 * Draws an alignment pattern: a 5x5 dark ring, a light ring and a dark center module.
 *
 * @param grid - the grid to draw on
 * @param centerX - the column of the pattern's center
 * @param centerY - the row of the pattern's center
 */
function drawAlignment(grid: Grid, centerX: number, centerY: number): void {
  for (let dy = -2; dy <= 2; dy++) {
    for (let dx = -2; dx <= 2; dx++) {
      grid.setFunction(centerX + dx, centerY + dy, Math.max(Math.abs(dx), Math.abs(dy)) !== 1);
    }
  }
}

/**
 * Draws both copies of the format information, and the dark module beside the lower-left finder.
 *
 * @param grid - the grid to draw on
 * @param mask - the mask pattern the format information announces
 */
function drawFormat(grid: Grid, mask: number): void {
  const bits = formatBits(mask);
  const bit = (index: number): boolean => ((bits >>> index) & 1) === 1;
  const size = grid.size;
  // The copy around the upper-left finder: bits 0 to 7 down column 8 (skipping the timing row), bits 8 to 14 along
  // row 8 from the right (skipping the timing column).
  for (let index = 0; index <= 5; index++) {
    grid.setFunction(8, index, bit(index));
  }
  grid.setFunction(8, 7, bit(6));
  grid.setFunction(8, 8, bit(7));
  grid.setFunction(7, 8, bit(8));
  for (let index = 9; index <= 14; index++) {
    grid.setFunction(14 - index, 8, bit(index));
  }
  // The second copy: bits 0 to 7 along row 8 under the upper-right finder, bits 8 to 14 down column 8 beside the
  // lower-left one.
  for (let index = 0; index <= 7; index++) {
    grid.setFunction(size - 1 - index, 8, bit(index));
  }
  for (let index = 8; index <= 14; index++) {
    grid.setFunction(8, size - 15 + index, bit(index));
  }
  grid.setFunction(8, size - 8, true);
}

/**
 * Draws both copies of the version information, for versions 7 and higher.
 *
 * @param grid - the grid to draw on
 * @param version - the version
 */
function drawVersion(grid: Grid, version: number): void {
  if (version < 7) {
    return;
  }
  const bits = versionBits(version);
  for (let index = 0; index < 18; index++) {
    const dark = ((bits >>> index) & 1) === 1;
    const along = Math.floor(index / 3);
    const across = grid.size - 11 + (index % 3);
    grid.setFunction(across, along, dark);
    grid.setFunction(along, across, dark);
  }
}

/**
 * Draws every function pattern of a version; the format information is drawn with a placeholder mask, so that its
 * modules are reserved before the data is placed.
 *
 * @param version - the version
 * @returns a grid with all function modules set and reserved
 */
function functionPatterns(version: number): Grid {
  const size = 17 + 4 * version;
  const grid = new Grid(size);
  for (let index = 0; index < size; index++) {
    grid.setFunction(6, index, index % 2 === 0);
    grid.setFunction(index, 6, index % 2 === 0);
  }
  drawFinder(grid, 3, 3);
  drawFinder(grid, size - 4, 3);
  drawFinder(grid, 3, size - 4);
  const centers = layoutOf(version).alignmentCenters;
  const last = centers.length - 1;
  centers.forEach((x, column) => {
    centers.forEach((y, row) => {
      const overlapsFinder = (column === 0 && row === 0) || (column === 0 && row === last) || (column === last && row === 0);
      if (!overlapsFinder) {
        drawAlignment(grid, x, y);
      }
    });
  });
  drawFormat(grid, 0);
  drawVersion(grid, version);
  return grid;
}

/**
 * Places the codewords in the zig-zag order: two columns at a time from the right edge, alternately upward and
 * downward, skipping the vertical timing column and every function module. Modules left over stay light.
 *
 * @param grid - the grid with its function patterns drawn
 * @param codewords - the interleaved codewords
 */
function placeCodewords(grid: Grid, codewords: readonly number[]): void {
  const size = grid.size;
  const totalBits = codewords.length * 8;
  let bitIndex = 0;
  let upward = true;
  for (let right = size - 1; right >= 1; right -= 2, upward = !upward) {
    if (right === 6) {
      right = 5;
    }
    for (let step = 0; step < size; step++) {
      const y = upward ? size - 1 - step : step;
      for (let offset = 0; offset < 2; offset++) {
        const x = right - offset;
        if (grid.isReserved(x, y)) {
          continue;
        }
        let dark = false;
        if (bitIndex < totalBits) {
          dark = ((at(codewords, bitIndex >>> 3) >>> (7 - (bitIndex & 7))) & 1) === 1;
          bitIndex++;
        }
        grid.setData(x, y, dark);
      }
    }
  }
}

/**
 * Inverts the data modules of a grid where a mask pattern says so.
 *
 * @param grid - the grid to mask in place
 * @param mask - the mask pattern
 */
function applyMask(grid: Grid, mask: number): void {
  for (let y = 0; y < grid.size; y++) {
    for (let x = 0; x < grid.size; x++) {
      if (!grid.isReserved(x, y) && masked(mask, x, y)) {
        grid.setData(x, y, !grid.isDark(x, y));
      }
    }
  }
}

/**
 * Scores one row or column for the run rule and the finder-like rule.
 *
 * @remarks
 * A run of five or more modules of one color scores `3 + (length - 5)`. Every occurrence of dark-light-dark-dark-dark-
 * light-dark with four light modules on either side scores 40; the light quiet zone outside the symbol counts as light
 * modules.
 *
 * @param line - the modules of the line, `1` for dark
 * @returns the line's penalty
 */
function linePenalty(line: readonly number[]): number {
  let score = 0;
  let runLength = 0;
  let runColor = -1;
  for (const module of line) {
    if (module === runColor) {
      runLength++;
    } else {
      if (runLength >= 5) {
        score += PENALTY.runs + runLength - 5;
      }
      runColor = module;
      runLength = 1;
    }
  }
  if (runLength >= 5) {
    score += PENALTY.runs + runLength - 5;
  }
  const padded = [0, 0, 0, 0, ...line, 0, 0, 0, 0];
  const core = [1, 0, 1, 1, 1, 0, 1];
  for (let start = 0; start + 7 <= padded.length; start++) {
    if (!core.every((module, index) => at(padded, start + index) === module)) {
      continue;
    }
    const lightBefore = start >= 4 && [1, 2, 3, 4].every((distance) => at(padded, start - distance) === 0);
    const lightAfter = start + 11 <= padded.length && [7, 8, 9, 10].every((distance) => at(padded, start + distance) === 0);
    score += (lightBefore ? PENALTY.finderLike : 0) + (lightAfter ? PENALTY.finderLike : 0);
  }
  return score;
}

/**
 * Computes the penalty score of a finished, masked grid with the four rules of the standard.
 *
 * @param grid - the grid to score
 * @returns the total penalty; lower scans better
 */
function penalty(grid: Grid): number {
  const size = grid.size;
  const module = (x: number, y: number): number => (grid.isDark(x, y) ? 1 : 0);
  let score = 0;
  for (let index = 0; index < size; index++) {
    const row: number[] = [];
    const column: number[] = [];
    for (let other = 0; other < size; other++) {
      row.push(module(other, index));
      column.push(module(index, other));
    }
    score += linePenalty(row) + linePenalty(column);
  }
  let darkCount = 0;
  for (let y = 0; y < size; y++) {
    for (let x = 0; x < size; x++) {
      darkCount += module(x, y);
      if (x + 1 < size && y + 1 < size) {
        const color = module(x, y);
        if (module(x + 1, y) === color && module(x, y + 1) === color && module(x + 1, y + 1) === color) {
          score += PENALTY.blocks;
        }
      }
    }
  }
  const total = size * size;
  // How many whole steps of 5 percent the share of dark modules lies away from 50 percent.
  const steps = Math.floor(Math.abs(darkCount * 20 - total * 10) / total);
  return score + steps * PENALTY.balance;
}

/**
 * Encodes a text as a QR code: its UTF-8 bytes in byte mode, error correction level M, the smallest version from 1 to
 * 10 that holds it, and the mask with the lowest penalty score unless one is given.
 *
 * @example
 * ```ts
 * const code = encodeQr("otpauth://totp/Parison:aiko.tanaka?secret=JBSWY3DPEHPK3PXP&issuer=Parison");
 * code.version; // 5
 * code.size; // 37
 * ```
 *
 * @param text - the text to encode; it may hold any Unicode characters, which count by their UTF-8 bytes
 * @param options - an optional fixed mask
 * @returns the encoded symbol
 * @throws RangeError when the text takes more than 213 bytes in UTF-8, the capacity of version 10 at level M, or when
 *   the given mask is not an integer from 0 to 7
 */
export function encodeQr(text: string, options: QrOptions = {}): QrCode {
  const forcedMask = options.mask;
  if (forcedMask !== undefined && !(Number.isInteger(forcedMask) && forcedMask >= 0 && forcedMask <= 7)) {
    throw new RangeError(`The mask must be an integer from 0 to 7, not ${forcedMask}.`);
  }
  const bytes = new TextEncoder().encode(text);
  let version = 1;
  while (version <= MAX_VERSION && 4 + countIndicatorBits(version) + bytes.length * 8 > dataCapacity(layoutOf(version)) * 8) {
    version++;
  }
  if (version > MAX_VERSION) {
    const limit = Math.floor((dataCapacity(layoutOf(MAX_VERSION)) * 8 - 4 - countIndicatorBits(MAX_VERSION)) / 8);
    throw new RangeError(
      `The text takes ${bytes.length} bytes in UTF-8, more than the ${limit} bytes a QR code of version ${MAX_VERSION} at error correction level M holds.`,
    );
  }
  const layout = layoutOf(version);
  const codewords = interleave(dataCodewords(bytes, version, dataCapacity(layout)), layout);
  const unmasked = functionPatterns(version);
  placeCodewords(unmasked, codewords);

  let best: Grid | undefined;
  let bestMask = 0;
  let bestScore = Number.POSITIVE_INFINITY;
  for (const mask of forcedMask === undefined ? [0, 1, 2, 3, 4, 5, 6, 7] : [forcedMask]) {
    const candidate = unmasked.copy();
    applyMask(candidate, mask);
    drawFormat(candidate, mask);
    const score = forcedMask === undefined ? penalty(candidate) : 0;
    if (score < bestScore) {
      best = candidate;
      bestMask = mask;
      bestScore = score;
    }
  }
  if (best === undefined) {
    throw new RangeError("No mask was evaluated.");
  }
  const grid = best;
  const size = grid.size;
  return Object.freeze({
    version,
    size,
    mask: bestMask,
    isDark: (x: number, y: number): boolean =>
      Number.isInteger(x) && Number.isInteger(y) && x >= 0 && y >= 0 && x < size && y < size && grid.isDark(x, y),
  });
}

/**
 * Builds the SVG path of a code's dark modules, one rectangle per horizontal run of dark modules, shifted by the
 * quiet zone.
 *
 * @example
 * ```tsx
 * const code = encodeQr(uri);
 * const extent = code.size + 2 * QR_QUIET_ZONE;
 * <svg viewBox={`0 0 ${extent} ${extent}`} shapeRendering="crispEdges">
 *   <rect width={extent} height={extent} fill="white" />
 *   <path d={qrPath(code)} fill="black" />
 * </svg>;
 * ```
 *
 * @param code - the code to draw
 * @returns a path `d` attribute for a view box of `size + 8` modules, the symbol starting at `(4, 4)`
 */
export function qrPath(code: QrCode): string {
  const parts: string[] = [];
  for (let y = 0; y < code.size; y++) {
    let x = 0;
    while (x < code.size) {
      if (!code.isDark(x, y)) {
        x++;
        continue;
      }
      const start = x;
      while (x < code.size && code.isDark(x, y)) {
        x++;
      }
      const length = x - start;
      parts.push(`M${start + QR_QUIET_ZONE} ${y + QR_QUIET_ZONE}h${length}v1h-${length}z`);
    }
  }
  return parts.join("");
}
