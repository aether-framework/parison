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
 * Tests of the grid chunk codec and its zlib: chunks the server wrote decode, chunks written here round-trip, bad
 * input is refused, and the keys and coordinates.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";
import { deflateSync, inflateSync } from "node:zlib";

import { patience } from "../testing/patience.ts";
import { bucketOf, cellIndex, chunkOf, coordinatesOf, decodeGridChunk, encodeGridChunk, GRID_CHUNK_CELLS, gridChunkKey, isLayerId, objectBucketKey } from "./chunks.ts";
import { adler32, deflateStored, inflate } from "./zlib.ts";

/** A chunk the server wrote, compressed with fixed Huffman codes: the first cell is 1. */
const FIXED = "eJztwQEJAAAAAqD6f7ofoTYAAADAuwEgAAAC";

/** A chunk the server wrote, compressed with dynamic Huffman codes: varied cells, some with the high bit set. */
const DYNAMIC =
  "eJy1ltuSozAMRJULAwlgbiE7n+tPX5jpLtrCUJWHeVBZErIlG5+SL2Z2Ebn+SsRoNyd3J4WTLyelk8rJRfLcf+dExl0lB9d6LPIUP2PpbyS2gq+Gv3WxNfLfZC3V13MoJO/d6V/Qa+iV05+Sk7WpHrDHAv67jEueeEO+p+TiyDmN5C1lZG6OD8Ry7BB7xZkzVyF5blhbfbXzleJrkE99rCHA93C+K/53gXxcM2c/T+zmxA4nNnNUOPMS+yzwH2qZV21xPzENRGMYF7DP1sWs0uP8gyVsxb/g6+Hk6eRmKWPKx91SlnjXl/1EzyMZC7bnsYW/sz2Pd0t5Ub2wlBfc69hIbuZkbaq3OGvqndMH25hmbmWtkBxkTFlbawmWMqasdZayFmQcZP9HPPGO53ha72qOp8b5WEMPX+18zFHZdqczdmRu/a52d2IPJ3ZheX7IWIv/rfwoY8FSxhhHxjoXs8qIGrj/D/iKn/JVO2mcHPD1U6/jK/Kud3bM1+DW6LDPAfvW2N5S3nx/KkUnVznelDHokbmZk7WpPtnGGnPn+pky5vtZbyljHbggY8paL+OEObn+FWzPG3297Xmjj/dafHGEb4Iv4Ezo015VWdqbvN2d2MPejrQn913t0vL8kLEcP8oYOIu+35GxwdJ+t8oLNYz2eb/K8BSVp9ZJcNI58e9B5cPzyLuujClL65lPtudxxH5ftufRvwePeCNjOd7AWMzx9rKUN9VnS3tVLSNrOeKHc7jmaNvdDpKbI5nDGN+IzfUvZcz3r9H5PE+D87GGGb5lTlSffw/2J/ZwYk8n9nxsR/8e9P1Me5XvZ5NtHDGGcTP2/nIxq/xbZDn/ONvn/epTvlBTZG2DE/8eVD48j7zrypiyxDuta0z43/Pvnnc8+veg6o2lvASn95KTtan+wllTf6MfQLdv278HlbVGcpAxZY13WBlT1t4yjvjfrPEbsf8Bl20/Vg==";

describe("grid chunks", () => {
  test("decode chunks the server compressed with fixed and with dynamic codes", () => {
    const fixed = decodeGridChunk(FIXED);
    assert.equal(fixed.length, GRID_CHUNK_CELLS);
    assert.equal(fixed[0], 1);
    assert.equal(fixed.reduce((sum, cell) => sum + cell, 0), 1);
    const dynamic = decodeGridChunk(DYNAMIC);
    assert.equal(dynamic.reduce((sum, cell) => sum + cell, 0), 68719488853);
    assert.equal(dynamic[5], 0x80000002);
  });

  test("encode cells that decode to the same cells, and nothing for an empty chunk", () => {
    const cells = new Uint32Array(GRID_CHUNK_CELLS);
    cells[0] = 7;
    cells[GRID_CHUNK_CELLS - 1] = 0xffffffff;
    const text = encodeGridChunk(cells);
    assert.notEqual(text, null);
    assert.deepEqual(decodeGridChunk(text ?? ""), cells);
    assert.equal(encodeGridChunk(new Uint32Array(GRID_CHUNK_CELLS)), null);
    assert.throws(() => encodeGridChunk(new Uint32Array(3)), RangeError);
  });

  test("refuse text that is not Base64, not zlib, of another length, or with a wrong checksum", () => {
    assert.throws(() => decodeGridChunk("!!"), /not Base64/u);
    assert.throws(() => decodeGridChunk(btoa("plain text")), /not a zlib stream/u);
    const short = deflateStored(new Uint8Array(100));
    assert.throws(() => decodeGridChunk(btoa(String.fromCharCode(...short))), /hold 100 bytes/u);
    const long = deflateStored(new Uint8Array(5000));
    assert.throws(() => inflate(long, 4096), /more than 4096 bytes/u);
    const broken = deflateStored(new Uint8Array([1, 2, 3]));
    broken[broken.length - 1] = (broken[broken.length - 1] ?? 0) ^ 1;
    assert.throws(() => inflate(broken, 10), /checksum/u);
  });

  test("Adler-32 matches the values of RFC 1950", () => {
    assert.equal(adler32(new TextEncoder().encode("Wikipedia")), 0x11e60398);
    assert.equal(adler32(new Uint8Array(0)), 1);
  });

  test("name keys and read coordinates, rounding toward negative infinity", () => {
    assert.equal(gridChunkKey("tiles", "ground", -1, 2), "tiles/ground/-1,2");
    assert.equal(objectBucketKey("pins", "markers", 0, -3), "pins/markers/0,-3");
    assert.deepEqual(coordinatesOf("tiles/ground/-1,2", "tiles/ground/"), [-1, 2]);
    assert.equal(coordinatesOf("tiles/roof/0,0", "tiles/ground/"), null);
    assert.equal(chunkOf(-1), -1);
    assert.equal(chunkOf(31), 0);
    assert.equal(chunkOf(32), 1);
    assert.equal(cellIndex(-1, -1), 1023);
    assert.equal(cellIndex(33, 1), 33);
    assert.equal(bucketOf(511.9), 0);
    assert.equal(bucketOf(-0.1), -1);
    assert.equal(isLayerId("ground_1:a.b-c"), true);
    assert.equal(isLayerId("a/b"), false);
  });

  test("inflate agrees with zlib on every stream it accepts, and only ever throws an Error", () => {
    let seed = 12345;
    const random = (): number => {
      seed = (seed * 1103515245 + 12345) & 0x7fffffff;
      return seed / 0x7fffffff;
    };
    let compared = 0;
    for (let sample = 0; sample < 24; sample++) {
      const raw = new Uint8Array(4096);
      for (let index = 0; index < raw.length; index++) {
        raw[index] = random() < 0.5 ? 0 : Math.floor(random() * (sample % 4 === 0 ? 256 : 8));
      }
      const level = [0, 1, 6, 9][sample % 4] ?? 6;
      const strategy = Math.floor(sample / 4) % 5;
      const base = deflateSync(raw, { level, strategy });
      assert.deepEqual(Buffer.from(inflate(new Uint8Array(base), 4096)), inflateSync(base));
      compared++;
      for (let round = 0; round < 150; round++) {
        const mutated = Buffer.from(base);
        const flips = 1 + Math.floor(random() * 3);
        for (let flip = 0; flip < flips; flip++) {
          const at = Math.floor(random() * mutated.length);
          mutated[at] = random() < 0.5 ? (mutated[at] ?? 0) ^ (1 << Math.floor(random() * 8)) : Math.floor(random() * 256);
        }
        let ours: Uint8Array | null = null;
        try {
          ours = inflate(new Uint8Array(mutated), 4096);
        } catch (error) {
          assert.ok(error instanceof Error, "only Errors are thrown");
        }
        let theirs: Buffer | null;
        try {
          theirs = inflateSync(mutated, { maxOutputLength: 4097 });
        } catch {
          theirs = null;
        }
        if (ours !== null && theirs !== null && theirs.length <= 4096) {
          compared++;
          assert.deepEqual(Buffer.from(ours), theirs);
        }
      }
    }
    assert.ok(compared >= 24);
  });

  test("decode the chunks of a large map quickly", () => {
    const start = performance.now();
    let filled = 0;
    for (let index = 0; index < 1171; index++) {
      filled += decodeGridChunk(DYNAMIC)[index % GRID_CHUNK_CELLS] === 0 ? 0 : 1;
    }
    const elapsed = performance.now() - start;
    process.stdout.write(`Decoded 1171 chunks in ${elapsed.toFixed(1)} ms, ${((1171 * GRID_CHUNK_CELLS * 4) / 1048576).toFixed(1)} MiB of cells\n`);
    assert.equal(filled, 1171);
    assert.ok(elapsed < patience(5000), `decoding took ${elapsed} ms`);
  });
});
