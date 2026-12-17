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
 * Tests of the QR code encoder against references that do not share its code.
 *
 * @remarks
 * The file carries a decoder of its own, written from ISO/IEC 18004 with its own tables, field arithmetic, function
 * pattern map, mask formulas (in the row and column form of the standard) and placement walk. Every symbol the encoder
 * produces is decoded: the format information must be a valid BCH codeword announcing level M and the chosen mask,
 * the version information (from version 7) must be valid and match the size, every block's Reed-Solomon syndromes
 * must vanish, and the byte-mode segment, its terminator and its pad codewords must give back exactly the input
 * bytes. The format and version bit strings are compared with the tables published in the standard, and the chosen
 * mask is checked against a separate implementation of the four penalty rules.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { encodeQr, QR_QUIET_ZONE, qrPath, type QrCode } from "./qr.ts";

/** The byte capacity of versions 1 to 10 at level M, at index `version - 1`, from the standard's capacity table. */
const BYTE_CAPACITY = [14, 26, 42, 62, 84, 106, 122, 152, 180, 213];

/** The format information bit strings of level M for masks 0 to 7, as the standard's table lists them. */
const FORMAT_TABLE_M = [
  "101010000010010",
  "101000100100101",
  "101111001111100",
  "101101101001011",
  "100010111111001",
  "100000011001110",
  "100111110010111",
  "100101010100000",
];

/** The version information bit strings of versions 7 to 10, as the standard's table lists them. */
const VERSION_TABLE: Readonly<Record<number, string>> = {
  7: "000111110010010100",
  8: "001000010110111100",
  9: "001001101010011001",
  10: "001010010011010011",
};

/** The block structure of one version at level M, for the decoder. */
interface Blocks {
  /** The error correction codewords of every block. */
  readonly ec: number;
  /** The data codewords of each block, in block order. */
  readonly data: readonly number[];
  /** The alignment pattern center coordinates. */
  readonly align: readonly number[];
}

/** The decoder's block structures for versions 1 to 10 at level M, keyed by version. */
const BLOCKS: Readonly<Record<number, Blocks>> = {
  1: { ec: 10, data: [16], align: [] },
  2: { ec: 16, data: [28], align: [6, 18] },
  3: { ec: 26, data: [44], align: [6, 22] },
  4: { ec: 18, data: [32, 32], align: [6, 26] },
  5: { ec: 24, data: [43, 43], align: [6, 30] },
  6: { ec: 16, data: [27, 27, 27, 27], align: [6, 34] },
  7: { ec: 18, data: [31, 31, 31, 31], align: [6, 22, 38] },
  8: { ec: 22, data: [38, 38, 39, 39], align: [6, 24, 42] },
  9: { ec: 22, data: [36, 36, 36, 37, 37], align: [6, 26, 46] },
  10: { ec: 26, data: [43, 43, 43, 43, 44], align: [6, 28, 50] },
};

/** The remainder bits of versions 1 to 10, at index `version - 1`, which follow the last codeword. */
const REMAINDER_BITS = [0, 7, 7, 7, 7, 7, 0, 0, 0, 0];

/**
 * Reads an array element that the test knows to exist.
 *
 * @param values - the array
 * @param index - the position
 * @returns the element
 */
function el<T>(values: ArrayLike<T>, index: number): T {
  const value = values[index];
  if (value === undefined) {
    throw new Error(`No element at ${index} of ${values.length}.`);
  }
  return value;
}

/**
 * Looks up the decoder's block structure of a version.
 *
 * @param version - the version
 * @returns its block structure
 */
function blocksOf(version: number): Blocks {
  const blocks = BLOCKS[version];
  if (blocks === undefined) {
    throw new Error(`No block structure for version ${version}.`);
  }
  return blocks;
}

/** The antilogarithm table of GF(256) under 0x11D, doubled in length so that sums of two logarithms index it. */
const EXP: number[] = [];
/** The logarithm table of GF(256) under 0x11D; entry 0 is unused. */
const LOG: number[] = new Array<number>(256).fill(0);
for (let power = 0, value = 1; power < 255; power++) {
  EXP[power] = value;
  LOG[value] = power;
  value <<= 1;
  if (value & 0x100) {
    value ^= 0x11d;
  }
}
for (let power = 255; power < 512; power++) {
  EXP[power] = el(EXP, power - 255);
}

/**
 * Multiplies in GF(256) by logarithms.
 *
 * @param a - the first factor
 * @param b - the second factor
 * @returns the product
 */
function mul(a: number, b: number): number {
  return a === 0 || b === 0 ? 0 : el(EXP, el(LOG, a) + el(LOG, b));
}

/**
 * Computes the remainder of a value under a BCH generator by long division over GF(2).
 *
 * @param value - the dividend
 * @param generator - the generator polynomial
 * @returns the remainder
 */
function gf2Remainder(value: number, generator: number): number {
  const degree = Math.floor(Math.log2(generator));
  let rest = value;
  while (rest !== 0 && Math.floor(Math.log2(rest)) >= degree) {
    rest ^= generator << (Math.floor(Math.log2(rest)) - degree);
  }
  return rest;
}

/**
 * Reads a module as a bit, by row and column as the standard writes coordinates.
 *
 * @param code - the symbol
 * @param row - the row
 * @param column - the column
 * @returns `1` for dark
 */
function bitAt(code: QrCode, row: number, column: number): number {
  return code.isDark(column, row) ? 1 : 0;
}

/**
 * Reads both copies of the format information as bit strings, most significant bit first.
 *
 * @param code - the symbol
 * @returns the copy around the upper-left finder and the split copy
 */
function readFormatStrings(code: QrCode): [string, string] {
  const n = code.size;
  const first: number[] = [];
  for (const column of [0, 1, 2, 3, 4, 5, 7, 8]) {
    first.push(bitAt(code, 8, column));
  }
  for (const row of [7, 5, 4, 3, 2, 1, 0]) {
    first.push(bitAt(code, row, 8));
  }
  const second: number[] = [];
  for (let row = n - 1; row >= n - 7; row--) {
    second.push(bitAt(code, row, 8));
  }
  for (let column = n - 8; column <= n - 1; column++) {
    second.push(bitAt(code, 8, column));
  }
  return [first.join(""), second.join("")];
}

/**
 * Reads both copies of the version information as bit strings, most significant bit first.
 *
 * @param code - the symbol
 * @returns the lower-left and the upper-right copy
 */
function readVersionStrings(code: QrCode): [string, string] {
  const n = code.size;
  const lowerLeft: number[] = [];
  const upperRight: number[] = [];
  // Bit k (from the least significant) of the lower-left block sits at row n - 11 + k mod 3, column k div 3; the
  // upper-right block is its transpose.
  for (let k = 17; k >= 0; k--) {
    lowerLeft.push(bitAt(code, n - 11 + (k % 3), Math.floor(k / 3)));
    upperRight.push(bitAt(code, Math.floor(k / 3), n - 11 + (k % 3)));
  }
  return [lowerLeft.join(""), upperRight.join("")];
}

/**
 * Builds the decoder's own map of function modules from rectangles.
 *
 * @param version - the version
 * @returns a predicate over row and column that is true for function modules
 */
function functionMap(version: number): (row: number, column: number) => boolean {
  const n = 17 + 4 * version;
  const marks = new Set<number>();
  const fill = (row0: number, column0: number, rows: number, columns: number): void => {
    for (let row = row0; row < row0 + rows; row++) {
      for (let column = column0; column < column0 + columns; column++) {
        marks.add(row * n + column);
      }
    }
  };
  // Finders with separators and the format areas next to them.
  fill(0, 0, 9, 9);
  fill(0, n - 8, 9, 8);
  fill(n - 8, 0, 8, 9);
  // Timing patterns.
  fill(6, 0, 1, n);
  fill(0, 6, n, 1);
  // Alignment patterns, except where they would overlap a finder.
  const align = blocksOf(version).align;
  for (const row of align) {
    for (const column of align) {
      const nearFinder = (row < 10 && column < 10) || (row < 10 && column > n - 10) || (row > n - 10 && column < 10);
      if (!nearFinder) {
        fill(row - 2, column - 2, 5, 5);
      }
    }
  }
  if (version >= 7) {
    fill(n - 11, 0, 3, 6);
    fill(0, n - 11, 6, 3);
  }
  return (row, column) => marks.has(row * n + column);
}

/**
 * Evaluates a mask condition in the standard's form, with `i` the row and `j` the column.
 *
 * @param mask - the mask reference
 * @param i - the row
 * @param j - the column
 * @returns `true` where the mask inverts the module
 */
function maskCondition(mask: number, i: number, j: number): boolean {
  const conditions = [
    () => (i + j) % 2 === 0,
    () => i % 2 === 0,
    () => j % 3 === 0,
    () => (i + j) % 3 === 0,
    () => (Math.floor(i / 2) + Math.floor(j / 3)) % 2 === 0,
    () => ((i * j) % 2) + ((i * j) % 3) === 0,
    () => (((i * j) % 2) + ((i * j) % 3)) % 2 === 0,
    () => (((i * j) % 3) + ((i + j) % 2)) % 2 === 0,
  ];
  return el(conditions, mask)();
}

/** What the decoder found in a symbol. */
interface Decoded {
  /** The version, from the size and, from version 7, the version information. */
  readonly version: number;
  /** The mask announced by the format information. */
  readonly mask: number;
  /** The bytes of the byte-mode segment. */
  readonly bytes: Uint8Array;
}

/**
 * Decodes a symbol fully, asserting every structural rule along the way.
 *
 * @param code - the symbol
 * @returns the version, mask and payload
 */
function decode(code: QrCode): Decoded {
  const n = code.size;
  const version = (n - 17) / 4;
  assert.ok(Number.isInteger(version) && version >= 1 && version <= 10, `size ${n} is no version 1 to 10`);
  assert.equal(code.version, version);

  const [formatA, formatB] = readFormatStrings(code);
  assert.equal(formatA, formatB, "both format copies agree");
  const format = parseInt(formatA, 2) ^ 0x5412;
  assert.equal(gf2Remainder(format, 0x537), 0, "the format information is a BCH codeword");
  assert.equal(format >> 13, 0b00, "the format information says level M");
  const mask = (format >> 10) & 7;
  assert.equal(mask, code.mask, "the format information names the reported mask");

  if (version >= 7) {
    const [versionA, versionB] = readVersionStrings(code);
    assert.equal(versionA, versionB, "both version copies agree");
    const value = parseInt(versionA, 2);
    assert.equal(gf2Remainder(value, 0x1f25), 0, "the version information is a BCH codeword");
    assert.equal(value >> 12, version, "the version information matches the size");
  }

  const isFunction = functionMap(version);
  const bits: number[] = [];
  let column = n - 1;
  let goingUp = true;
  while (column > 0) {
    if (column === 6) {
      column--;
    }
    for (let k = 0; k < n; k++) {
      const row = goingUp ? n - 1 - k : k;
      for (const c of [column, column - 1]) {
        if (!isFunction(row, c)) {
          bits.push(bitAt(code, row, c) ^ (maskCondition(mask, row, c) ? 1 : 0));
        }
      }
    }
    goingUp = !goingUp;
    column -= 2;
  }

  const structure = blocksOf(version);
  const dataTotal = structure.data.reduce((sum, count) => sum + count, 0);
  const total = dataTotal + structure.ec * structure.data.length;
  assert.equal(bits.length, total * 8 + el(REMAINDER_BITS, version - 1), "data modules hold the codewords and remainder");
  assert.ok(bits.slice(total * 8).every((bit) => bit === 0), "remainder bits are zero");

  const codewords: number[] = [];
  for (let index = 0; index < total; index++) {
    codewords.push(parseInt(bits.slice(index * 8, index * 8 + 8).join(""), 2));
  }

  const blocks = structure.data.map((): number[] => []);
  let cursor = 0;
  const longest = Math.max(...structure.data);
  for (let index = 0; index < longest + structure.ec; index++) {
    structure.data.forEach((count, block) => {
      if (index < count || index >= longest) {
        el(blocks, block).push(el(codewords, cursor++));
      }
    });
  }
  assert.equal(cursor, total);

  const data: number[] = [];
  blocks.forEach((block, index) => {
    for (let power = 0; power < structure.ec; power++) {
      // Evaluate the block polynomial, first codeword highest, at alpha^power by Horner's rule.
      const point = el(EXP, power);
      const syndrome = block.reduce((sum, codeword) => mul(sum, point) ^ codeword, 0);
      assert.equal(syndrome, 0, `syndrome ${power} of block ${index} vanishes`);
    }
    data.push(...block.slice(0, el(structure.data, index)));
  });

  const stream = data.flatMap((codeword) => [7, 6, 5, 4, 3, 2, 1, 0].map((shift) => (codeword >> shift) & 1));
  let position = 0;
  const take = (width: number): number => {
    const value = parseInt(stream.slice(position, position + width).join(""), 2);
    position += width;
    return value;
  };
  assert.equal(take(4), 0b0100, "the segment is in byte mode");
  const count = take(version <= 9 ? 8 : 16);
  const bytes = new Uint8Array(count);
  for (let index = 0; index < count; index++) {
    bytes[index] = take(8);
  }
  const terminator = Math.min(4, stream.length - position);
  assert.equal(terminator === 0 ? 0 : take(terminator), 0, "the terminator is zero");
  const toByte = (8 - (position % 8)) % 8;
  assert.equal(toByte === 0 ? 0 : take(toByte), 0, "the bits up to the byte boundary are zero");
  for (let pad = 0; position < stream.length; pad++) {
    assert.equal(take(8), pad % 2 === 0 ? 0xec : 0x11, "pad codewords alternate 0xEC and 0x11");
  }
  return { version, mask, bytes };
}

/**
 * Scores a symbol with the four penalty rules, written separately from the encoder: runs of five or more (3 plus the
 * excess), 2x2 blocks of one color (3 each), the 1:1:3:1:1 finder-like pattern with four light modules on one side
 * (40 each, the quiet zone counting as light) and the dark share (10 per whole 5 percent step away from 50 percent).
 *
 * @param code - the symbol
 * @returns the penalty score
 */
function referencePenalty(code: QrCode): number {
  const n = code.size;
  const lines: string[] = [];
  for (let a = 0; a < n; a++) {
    let row = "";
    let column = "";
    for (let b = 0; b < n; b++) {
      row += String(bitAt(code, a, b));
      column += String(bitAt(code, b, a));
    }
    lines.push(row, column);
  }
  let score = 0;
  for (const line of lines) {
    for (const run of line.match(/0{5,}|1{5,}/g) ?? []) {
      score += 3 + run.length - 5;
    }
    const padded = `0000${line}0000`;
    for (const pattern of ["10111010000", "00001011101"]) {
      for (let from = padded.indexOf(pattern); from !== -1; from = padded.indexOf(pattern, from + 1)) {
        score += 40;
      }
    }
  }
  let dark = 0;
  for (let row = 0; row < n; row++) {
    for (let column = 0; column < n; column++) {
      dark += bitAt(code, row, column);
      if (row < n - 1 && column < n - 1) {
        const sum = bitAt(code, row, column) + bitAt(code, row, column + 1) + bitAt(code, row + 1, column) + bitAt(code, row + 1, column + 1);
        if (sum === 0 || sum === 4) {
          score += 3;
        }
      }
    }
  }
  const percent = (dark * 100) / (n * n);
  return score + Math.floor(Math.abs(percent - 50) / 5) * 10;
}

/**
 * Builds a deterministic printable ASCII text of a given length, varied enough to exercise every mask.
 *
 * @param length - the number of characters
 * @param seed - the generator's seed
 * @returns the text
 */
function sampleText(length: number, seed: number): string {
  let state = seed >>> 0 || 1;
  let text = "";
  for (let index = 0; index < length; index++) {
    state = (Math.imul(state, 1103515245) + 12345) >>> 0;
    text += String.fromCharCode(32 + ((state >>> 16) % 95));
  }
  return text;
}

/**
 * Encodes a text and asserts that the independent decoder gives back its UTF-8 bytes.
 *
 * @param text - the text
 * @param mask - an optional fixed mask
 * @returns the encoded symbol
 */
function roundTrip(text: string, mask?: number): QrCode {
  const code = encodeQr(text, mask === undefined ? {} : { mask });
  const decoded = decode(code);
  assert.deepEqual(decoded.bytes, new TextEncoder().encode(text));
  return code;
}

/** A realistic enrollment URI. */
const OTPAUTH =
  "otpauth://totp/Parison:aiko.tanaka?secret=JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP&issuer=Parison&algorithm=SHA1&digits=6&period=30";

describe("encodeQr", () => {
  it("picks the smallest version at each capacity boundary and decodes back to the input", () => {
    for (let version = 1; version <= 10; version++) {
      const capacity = el(BYTE_CAPACITY, version - 1);
      const smallest = version === 1 ? 0 : el(BYTE_CAPACITY, version - 2) + 1;
      for (const [length, seed] of [
        [smallest, version * 7],
        [capacity, version * 13],
      ] as const) {
        const code = roundTrip(sampleText(length, seed), undefined);
        assert.equal(code.version, version, `${length} bytes need version ${version}`);
        assert.equal(code.size, 17 + 4 * version);
      }
    }
  });

  it("decodes many texts of every length, under every mask", () => {
    for (let length = 0; length <= 213; length += 3) {
      const text = sampleText(length, length + 101);
      roundTrip(text);
      roundTrip(text, length % 8);
    }
  });

  it("encodes text by its UTF-8 bytes", () => {
    roundTrip("Grüße aus Köln, 東京 und 🎮 – ünïcödé");
    assert.equal(roundTrip("ü".repeat(90)).version, 9, "90 two-byte characters fill version 9 exactly");
    assert.equal(roundTrip("ü".repeat(91)).version, 10, "91 two-byte characters spill into version 10");
    assert.equal(roundTrip("€".repeat(71)).version, 10);
  });

  it("encodes a realistic enrollment URI, also with a long host in the label", () => {
    const code = roundTrip(OTPAUTH);
    assert.equal(code.version, 8, "123 bytes need version 8");
    const longHost = OTPAUTH.replace("Parison:", "parison.studio-of-a-very-long-name.example.com:");
    assert.ok(roundTrip(longHost).version <= 10);
  });

  it("writes the format information exactly as the standard's table lists it for level M", () => {
    for (let mask = 0; mask < 8; mask++) {
      const code = roundTrip(OTPAUTH, mask);
      assert.equal(code.mask, mask);
      assert.deepEqual(readFormatStrings(code), [el(FORMAT_TABLE_M, mask), el(FORMAT_TABLE_M, mask)]);
    }
  });

  it("writes the version information exactly as the standard's table lists it", () => {
    for (let version = 7; version <= 10; version++) {
      const code = roundTrip(sampleText(el(BYTE_CAPACITY, version - 1), version));
      assert.equal(code.version, version);
      const expected = VERSION_TABLE[version];
      assert.deepEqual(readVersionStrings(code), [expected, expected]);
    }
  });

  it("chooses a mask with the lowest penalty of all eight", () => {
    const texts = [OTPAUTH, "", "a", ...[14, 26, 62, 106, 122, 152, 213].map((length) => sampleText(length, length))];
    for (const text of texts) {
      const chosen = encodeQr(text);
      const scores = [0, 1, 2, 3, 4, 5, 6, 7].map((mask) => referencePenalty(encodeQr(text, { mask })));
      assert.equal(referencePenalty(chosen), Math.min(...scores), `mask ${chosen.mask} of "${text}" scores lowest`);
      assert.equal(chosen.mask, scores.indexOf(Math.min(...scores)), "ties go to the lowest mask");
    }
  });

  it("draws finders, separators, timing patterns, alignment patterns and the dark module", () => {
    for (let version = 1; version <= 10; version++) {
      const code = encodeQr(sampleText(el(BYTE_CAPACITY, version - 1), version));
      const n = code.size;
      for (const [top, left] of [
        [0, 0],
        [0, n - 7],
        [n - 7, 0],
      ] as const) {
        for (let dr = -1; dr <= 7; dr++) {
          for (let dc = -1; dc <= 7; dc++) {
            const row = top + dr;
            const column = left + dc;
            if (row < 0 || column < 0 || row >= n || column >= n) {
              continue;
            }
            const ring = Math.max(Math.abs(dr - 3), Math.abs(dc - 3));
            assert.equal(code.isDark(column, row), ring <= 1 || ring === 3, `finder module (${column}, ${row})`);
          }
        }
      }
      for (let index = 8; index < n - 8; index++) {
        assert.equal(code.isDark(index, 6), index % 2 === 0, `horizontal timing at ${index}`);
        assert.equal(code.isDark(6, index), index % 2 === 0, `vertical timing at ${index}`);
      }
      const align = blocksOf(version).align;
      for (const row of align) {
        for (const column of align) {
          if ((row < 10 && column < 10) || (row < 10 && column > n - 10) || (row > n - 10 && column < 10)) {
            continue;
          }
          for (let dr = -2; dr <= 2; dr++) {
            for (let dc = -2; dc <= 2; dc++) {
              const ring = Math.max(Math.abs(dr), Math.abs(dc));
              assert.equal(code.isDark(column + dc, row + dr), ring !== 1, `alignment module (${column + dc}, ${row + dr})`);
            }
          }
        }
      }
      assert.equal(code.isDark(8, 4 * version + 9), true, "the dark module");
      assert.equal(code.isDark(-1, 0), false);
      assert.equal(code.isDark(0, n), false);
    }
  });

  it("is checked by a decoder that notices a single wrong module", () => {
    const code = encodeQr(OTPAUTH);
    const flipped = (column: number, row: number): QrCode => ({
      version: code.version,
      size: code.size,
      mask: code.mask,
      isDark: (x, y) => (x === column && y === row ? !code.isDark(x, y) : code.isDark(x, y)),
    });
    assert.doesNotThrow(() => decode(code));
    assert.throws(() => decode(flipped(code.size - 1, code.size - 1)), /syndrome/, "a data module");
    assert.throws(() => decode(flipped(2, 8)), /format/, "a format module");
    assert.throws(() => decode(flipped(0, code.size - 10)), /version/, "a version module");
  });

  it("rejects text beyond the capacity of version 10 at level M, and an invalid mask", () => {
    assert.doesNotThrow(() => encodeQr("x".repeat(213)));
    assert.throws(() => encodeQr("x".repeat(214)), RangeError);
    assert.throws(() => encodeQr("ü".repeat(107)), /214 bytes/);
    assert.throws(() => encodeQr("a", { mask: 8 }), RangeError);
    assert.throws(() => encodeQr("a", { mask: 1.5 }), RangeError);
  });
});

describe("qrPath", () => {
  it("covers exactly the dark modules, shifted by the quiet zone", () => {
    const code = encodeQr(OTPAUTH);
    const covered = new Set<string>();
    const commands = [...qrPath(code).matchAll(/M(\d+) (\d+)h(\d+)v1h-(\d+)z/g)];
    assert.equal(commands.map((command) => command[0]).join(""), qrPath(code), "the path consists of run rectangles only");
    for (const command of commands) {
      const [x, y, length, back] = [1, 2, 3, 4].map((group) => Number(el(command, group)));
      if (x === undefined || y === undefined || length === undefined || back === undefined) {
        throw new Error(`Malformed command ${command[0]}.`);
      }
      assert.equal(back, length);
      assert.ok(length > 0);
      for (let offset = 0; offset < length; offset++) {
        const key: string = `${x + offset - QR_QUIET_ZONE},${y - QR_QUIET_ZONE}`;
        assert.ok(!covered.has(key), `module ${key} is drawn once`);
        covered.add(key);
      }
    }
    for (let y = 0; y < code.size; y++) {
      for (let x = 0; x < code.size; x++) {
        assert.equal(covered.has(`${x},${y}`), code.isDark(x, y), `module (${x}, ${y})`);
      }
    }
    assert.equal(QR_QUIET_ZONE, 4);
  });
});
