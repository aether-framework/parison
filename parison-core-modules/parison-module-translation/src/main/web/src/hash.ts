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
 * The hash of a text, the same as the server's: it tells whether a translation was written against the current source
 * text and whether an approval still holds.
 *
 * @remarks
 * The hash is the first {@link HASH_LENGTH} characters of the lower-case hexadecimal SHA-256 of the text's UTF-8 bytes,
 * exactly as stored: no normalization, so `"é"` and `"é"` differ, and so do `"\n"` and `"\r\n"`. A lone
 * surrogate is encoded as U+FFFD, as `TextEncoder` does and the server does too.
 *
 * The SHA-256 here is synchronous, because states are derived while a view renders; `crypto.subtle` only offers a
 * promise. Hashes are remembered for the texts seen last, so deriving the state of a table again costs little.
 *
 * @packageDocumentation
 */

/** The number of hexadecimal characters of a hash. */
export const HASH_LENGTH = 16;

/** The pattern of a hash. */
const HASH_PATTERN = /^[0-9a-f]{16}$/;

/** The round constants of SHA-256: the first 32 bits of the fractional parts of the cube roots of the first 64 primes. */
const K = new Uint32Array([
  0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5, 0xd807aa98,
  0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174, 0xe49b69c1, 0xefbe4786,
  0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da, 0x983e5152, 0xa831c66d, 0xb00327c8,
  0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967, 0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13,
  0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85, 0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819,
  0xd6990624, 0xf40e3585, 0x106aa070, 0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a,
  0x5b9cca4f, 0x682e6ff3, 0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7,
  0xc67178f2,
]);

/** The initial hash value of SHA-256: the first 32 bits of the fractional parts of the square roots of the first 8 primes. */
const H0 = [0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19];

/** The most hashes {@link textHash} remembers before it starts over. */
const CACHE_LIMIT = 20_000;

/** The hashes of the texts seen last, by text. */
const cache = new Map<string, string>();

/** Encodes texts as UTF-8, with U+FFFD for lone surrogates. */
const encoder = new TextEncoder();

/**
 * Returns the hash of a text.
 *
 * @example
 * ```ts
 * textHash("Fire!"); // "685d84c2e78e8ec9"
 * ```
 *
 * @param text - the text, possibly empty
 * @returns the hash, {@link HASH_LENGTH} lower-case hexadecimal characters
 */
export function textHash(text: string): string {
  let hash = cache.get(text);
  if (hash === undefined) {
    hash = sha256Hex(encoder.encode(text)).slice(0, HASH_LENGTH);
    if (cache.size >= CACHE_LIMIT) {
      cache.clear();
    }
    cache.set(text, hash);
  }
  return hash;
}

/**
 * Tells whether a text has the form of a hash: exactly {@link HASH_LENGTH} characters `0-9` and `a-f`.
 *
 * @param value - the text to check
 * @returns `true` if `value` has the form of a hash
 */
export function isValidHash(value: string): boolean {
  return HASH_PATTERN.test(value);
}

/**
 * Computes the SHA-256 of bytes, by FIPS 180-4.
 *
 * @param bytes - the message
 * @returns the 64 lower-case hexadecimal characters of the digest
 */
export function sha256Hex(bytes: Uint8Array): string {
  // The message, a 0x80 byte, zeros up to 56 modulo 64, and the bit length as a 64-bit big-endian number.
  const blocks = Math.ceil((bytes.length + 9) / 64);
  const padded = new Uint8Array(blocks * 64);
  padded.set(bytes);
  padded[bytes.length] = 0x80;
  const view = new DataView(padded.buffer);
  const bits = bytes.length * 8;
  view.setUint32(padded.length - 8, Math.floor(bits / 0x1_0000_0000));
  view.setUint32(padded.length - 4, bits >>> 0);
  const h = Uint32Array.from(H0);
  const w = new Uint32Array(64);
  for (let block = 0; block < blocks; block++) {
    for (let t = 0; t < 16; t++) {
      w[t] = view.getUint32(block * 64 + t * 4);
    }
    for (let t = 16; t < 64; t++) {
      const w15 = w[t - 15] as number;
      const w2 = w[t - 2] as number;
      const s0 = rotr(w15, 7) ^ rotr(w15, 18) ^ (w15 >>> 3);
      const s1 = rotr(w2, 17) ^ rotr(w2, 19) ^ (w2 >>> 10);
      w[t] = ((w[t - 16] as number) + s0 + (w[t - 7] as number) + s1) >>> 0;
    }
    let a = h[0] as number;
    let b = h[1] as number;
    let c = h[2] as number;
    let d = h[3] as number;
    let e = h[4] as number;
    let f = h[5] as number;
    let g = h[6] as number;
    let k = h[7] as number;
    for (let t = 0; t < 64; t++) {
      const s1 = rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25);
      const choose = (e & f) ^ (~e & g);
      const t1 = (k + s1 + choose + (K[t] as number) + (w[t] as number)) >>> 0;
      const s0 = rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22);
      const majority = (a & b) ^ (a & c) ^ (b & c);
      const t2 = (s0 + majority) >>> 0;
      k = g;
      g = f;
      f = e;
      e = (d + t1) >>> 0;
      d = c;
      c = b;
      b = a;
      a = (t1 + t2) >>> 0;
    }
    h[0] = ((h[0] as number) + a) >>> 0;
    h[1] = ((h[1] as number) + b) >>> 0;
    h[2] = ((h[2] as number) + c) >>> 0;
    h[3] = ((h[3] as number) + d) >>> 0;
    h[4] = ((h[4] as number) + e) >>> 0;
    h[5] = ((h[5] as number) + f) >>> 0;
    h[6] = ((h[6] as number) + g) >>> 0;
    h[7] = ((h[7] as number) + k) >>> 0;
  }
  let hex = "";
  for (const word of h) {
    hex += word.toString(16).padStart(8, "0");
  }
  return hex;
}

/**
 * Rotates a 32-bit word to the right.
 *
 * @param word - the word
 * @param count - how many bits, from 1 to 31
 * @returns the rotated word
 */
function rotr(word: number, count: number): number {
  return (word >>> count) | (word << (32 - count));
}
