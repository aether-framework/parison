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
 * Synchronous zlib for grid chunks: inflate (RFC 1950 and 1951) and a deflate that writes stored blocks.
 *
 * @remarks
 * The browser's `DecompressionStream` is asynchronous, and a grid chunk is decoded where a renderer or a fake server
 * needs its cells at once; a chunk inflates to 4 KiB, which this code does in well under a millisecond. Writing needs no
 * compression of its own: the server stores every chunk in its canonical, compressed form whatever the client sent.
 *
 * @packageDocumentation
 */

/** The base lengths of the length codes 257 to 285. */
const LENGTH_BASE = [3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31, 35, 43, 51, 59, 67, 83, 99, 115, 131, 163, 195, 227, 258];

/** The extra bits of the length codes 257 to 285. */
const LENGTH_EXTRA = [0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0];

/** The base distances of the distance codes 0 to 29. */
const DISTANCE_BASE = [
  1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193, 257, 385, 513, 769, 1025, 1537, 2049, 3073, 4097, 6145, 8193, 12289, 16385, 24577,
];

/** The extra bits of the distance codes 0 to 29. */
const DISTANCE_EXTRA = [0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 13, 13];

/** The order in which the code length code lengths are stored. */
const CODE_LENGTH_ORDER = [16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15];

/**
 * Reads an element of a numeric array, with zero where there is none.
 *
 * @param array - the array
 * @param index - the index
 * @returns the element, or 0 beyond the array's end
 */
function at(array: ArrayLike<number>, index: number): number {
  return array[index] ?? 0;
}

/**
 * A canonical Huffman code: how many codes each length has, and the symbols in code order.
 */
interface Huffman {
  /** The number of codes of each length, 0 to 15. */
  readonly counts: Uint16Array;
  /** The symbols, ordered by code. */
  readonly symbols: Uint16Array;
}

/**
 * Builds a canonical Huffman code from code lengths.
 *
 * @param lengths - the code length of each symbol, 0 for an unused symbol
 * @returns the code
 * @throws Error if the lengths over-subscribe the code space
 */
function huffman(lengths: ArrayLike<number>): Huffman {
  const counts = new Uint16Array(16);
  for (let symbol = 0; symbol < lengths.length; symbol++) {
    const length = lengths[symbol] ?? 0;
    counts[length] = at(counts, length) + 1;
  }
  counts[0] = 0;
  let left = 1;
  for (let length = 1; length < 16; length++) {
    left = (left << 1) - at(counts, length);
    if (left < 0) {
      throw new Error("The deflate data has an over-subscribed code");
    }
  }
  const offsets = new Uint16Array(16);
  for (let length = 1; length < 15; length++) {
    offsets[length + 1] = at(offsets, length) + at(counts, length);
  }
  const symbols = new Uint16Array(lengths.length);
  for (let symbol = 0; symbol < lengths.length; symbol++) {
    const length = lengths[symbol] ?? 0;
    if (length !== 0) {
      symbols[at(offsets, length)] = symbol;
      offsets[length] = at(offsets, length) + 1;
    }
  }
  return { counts, symbols };
}

/** The fixed literal and length code of RFC 1951 section 3.2.6. */
const FIXED_LITERALS = huffman(Array.from({ length: 288 }, (_, symbol) => (symbol < 144 ? 8 : symbol < 256 ? 9 : symbol < 280 ? 7 : 8)));

/** The fixed distance code. */
const FIXED_DISTANCES = huffman(Array.from({ length: 30 }, () => 5));

/**
 * Reads the bits of deflate data, least significant first.
 */
class Bits {
  /** The data. */
  private readonly data: Uint8Array;
  /** The next byte to read. */
  position: number;
  /** The bits not consumed yet. */
  private buffer = 0;
  /** How many bits the buffer holds. */
  private count = 0;

  /**
   * Starts reading.
   *
   * @param data - the data
   * @param position - the first byte
   */
  constructor(data: Uint8Array, position: number) {
    this.data = data;
    this.position = position;
  }

  /**
   * Reads bits.
   *
   * @param needed - how many, at most 16
   * @returns the bits as a number
   * @throws Error if the data ends
   */
  read(needed: number): number {
    while (this.count < needed) {
      if (this.position >= this.data.length) {
        throw new Error("The deflate data ends early");
      }
      this.buffer |= at(this.data, this.position++) << this.count;
      this.count += 8;
    }
    const value = this.buffer & ((1 << needed) - 1);
    this.buffer >>>= needed;
    this.count -= needed;
    return value;
  }

  /**
   * Drops the bits up to the next byte boundary.
   */
  align(): void {
    this.buffer = 0;
    this.count = 0;
  }

  /**
   * Decodes one symbol.
   *
   * @param code - the Huffman code
   * @returns the symbol
   * @throws Error if the bits form no code
   */
  decode(code: Huffman): number {
    let value = 0;
    let first = 0;
    let index = 0;
    for (let length = 1; length < 16; length++) {
      value |= this.read(1);
      const count = at(code.counts, length);
      if (value - count < first) {
        return at(code.symbols, index + (value - first));
      }
      index += count;
      first += count;
      first <<= 1;
      value <<= 1;
    }
    throw new Error("The deflate data has an invalid code");
  }
}

/**
 * Inflates data in the zlib format.
 *
 * @param data - the zlib stream: a two-byte header, deflate blocks and the Adler-32 checksum
 * @param limit - the most bytes the result may have; more is an error, so a small input cannot claim much memory
 * @returns the inflated bytes
 * @throws Error if the data is not a valid zlib stream, its checksum differs, or it inflates to more than `limit`
 */
export function inflate(data: Uint8Array, limit: number): Uint8Array {
  if (data.length < 6 || (at(data, 0) & 0x0f) !== 8 || ((at(data, 0) << 8) | at(data, 1)) % 31 !== 0 || (at(data, 1) & 0x20) !== 0) {
    throw new Error("The data is not a zlib stream");
  }
  const out = new Uint8Array(limit);
  let length = 0;
  const bits = new Bits(data, 2);
  const put = (byte: number): void => {
    if (length >= limit) {
      throw new Error(`The data inflates to more than ${limit} bytes`);
    }
    out[length++] = byte;
  };
  let last = 0;
  while (last === 0) {
    last = bits.read(1);
    const type = bits.read(2);
    if (type === 0) {
      bits.align();
      const offset = bits.position;
      if (offset + 4 > data.length) {
        throw new Error("The deflate data ends early");
      }
      const size = at(data, offset) | (at(data, offset + 1) << 8);
      const check = at(data, offset + 2) | (at(data, offset + 3) << 8);
      if ((size ^ 0xffff) !== check) {
        throw new Error("A stored deflate block has an invalid length");
      }
      if (offset + 4 + size > data.length) {
        throw new Error("The deflate data ends early");
      }
      for (let index = 0; index < size; index++) {
        put(at(data, offset + 4 + index));
      }
      bits.position = offset + 4 + size;
      continue;
    }
    let literals: Huffman;
    let distances: Huffman;
    if (type === 1) {
      literals = FIXED_LITERALS;
      distances = FIXED_DISTANCES;
    } else if (type === 2) {
      const literalCount = bits.read(5) + 257;
      const distanceCount = bits.read(5) + 1;
      const codeCount = bits.read(4) + 4;
      if (literalCount > 286 || distanceCount > 30) {
        throw new Error("A deflate block has too many codes");
      }
      const codeLengths = new Uint8Array(19);
      for (let index = 0; index < codeCount; index++) {
        codeLengths[at(CODE_LENGTH_ORDER, index)] = bits.read(3);
      }
      const lengthCode = huffman(codeLengths);
      const lengths = new Uint8Array(literalCount + distanceCount);
      let index = 0;
      while (index < lengths.length) {
        const symbol = bits.decode(lengthCode);
        if (symbol < 16) {
          lengths[index++] = symbol;
          continue;
        }
        let repeat: number;
        let value = 0;
        if (symbol === 16) {
          if (index === 0) {
            throw new Error("A deflate block repeats a length before the first");
          }
          value = at(lengths, index - 1);
          repeat = 3 + bits.read(2);
        } else if (symbol === 17) {
          repeat = 3 + bits.read(3);
        } else {
          repeat = 11 + bits.read(7);
        }
        if (index + repeat > lengths.length) {
          throw new Error("A deflate block has too many code lengths");
        }
        lengths.fill(value, index, index + repeat);
        index += repeat;
      }
      literals = huffman(lengths.subarray(0, literalCount));
      distances = huffman(lengths.subarray(literalCount));
    } else {
      throw new Error("The deflate data has a block of the reserved type");
    }
    for (;;) {
      const symbol = bits.decode(literals);
      if (symbol < 256) {
        put(symbol);
        continue;
      }
      if (symbol === 256) {
        break;
      }
      const code = symbol - 257;
      if (code >= 29) {
        throw new Error("The deflate data has an invalid length code");
      }
      const size = at(LENGTH_BASE, code) + bits.read(at(LENGTH_EXTRA, code));
      const distanceCode = bits.decode(distances);
      if (distanceCode >= 30) {
        throw new Error("The deflate data has an invalid distance code");
      }
      const distance = at(DISTANCE_BASE, distanceCode) + bits.read(at(DISTANCE_EXTRA, distanceCode));
      if (distance > length) {
        throw new Error("The deflate data refers back before its start");
      }
      for (let index = 0; index < size; index++) {
        put(at(out, length - distance));
      }
    }
  }
  bits.align();
  const offset = bits.position;
  if (offset + 4 !== data.length) {
    throw new Error("The zlib stream has no checksum or bytes after it");
  }
  const result = out.slice(0, length);
  const expected = ((at(data, offset) << 24) | (at(data, offset + 1) << 16) | (at(data, offset + 2) << 8) | at(data, offset + 3)) >>> 0;
  if (adler32(result) !== expected) {
    throw new Error("The zlib stream's checksum does not match");
  }
  return result;
}

/**
 * Wraps bytes in the zlib format without compressing them: stored deflate blocks of at most 65,535 bytes.
 *
 * @param data - the bytes
 * @returns the zlib stream
 */
export function deflateStored(data: Uint8Array): Uint8Array {
  const blocks = Math.max(1, Math.ceil(data.length / 0xffff));
  const out = new Uint8Array(2 + blocks * 5 + data.length + 4);
  out[0] = 0x78;
  out[1] = 0x01;
  let cursor = 2;
  for (let block = 0; block < blocks; block++) {
    const start = block * 0xffff;
    const size = Math.min(0xffff, data.length - start);
    out[cursor++] = block === blocks - 1 ? 1 : 0;
    out[cursor++] = size & 0xff;
    out[cursor++] = size >>> 8;
    out[cursor++] = ~size & 0xff;
    out[cursor++] = (~size >>> 8) & 0xff;
    out.set(data.subarray(start, start + size), cursor);
    cursor += size;
  }
  const sum = adler32(data);
  out[cursor++] = sum >>> 24;
  out[cursor++] = (sum >>> 16) & 0xff;
  out[cursor++] = (sum >>> 8) & 0xff;
  out[cursor] = sum & 0xff;
  return out;
}

/**
 * Computes the Adler-32 checksum of RFC 1950.
 *
 * @param data - the bytes
 * @returns the checksum as an unsigned 32-bit number
 */
export function adler32(data: Uint8Array): number {
  let a = 1;
  let b = 0;
  for (let index = 0; index < data.length; index++) {
    a = (a + at(data, index)) % 65521;
    b = (b + a) % 65521;
  }
  return ((b << 16) | a) >>> 0;
}
