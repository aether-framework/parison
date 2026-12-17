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
 * Tests of the ZIP writer against a reader written here from the ZIP specification, and of the CRC-32 against its
 * published check value.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { crc32, writeZip } from "./zip.ts";

/**
 * Reads the entries of a ZIP through its central directory, as a reader that trusts nothing else would.
 *
 * @param zip - the archive
 * @returns the entries by name with their bytes
 */
function readZip(zip: Uint8Array): Map<string, Uint8Array> {
  const view = new DataView(zip.buffer, zip.byteOffset, zip.byteLength);
  const end = zip.length - 22;
  assert.equal(view.getUint32(end, true), 0x06054b50);
  const count = view.getUint16(end + 10, true);
  let at = view.getUint32(end + 16, true);
  const entries = new Map<string, Uint8Array>();
  for (let index = 0; index < count; index++) {
    assert.equal(view.getUint32(at, true), 0x02014b50);
    assert.equal(view.getUint16(at + 10, true), 0, "stored");
    const size = view.getUint32(at + 20, true);
    const nameLength = view.getUint16(at + 28, true);
    const local = view.getUint32(at + 42, true);
    const name = new TextDecoder().decode(zip.subarray(at + 46, at + 46 + nameLength));
    assert.equal(view.getUint32(local, true), 0x04034b50);
    const localName = view.getUint16(local + 26, true);
    const data = zip.subarray(local + 30 + localName, local + 30 + localName + size);
    assert.equal(crc32(data), view.getUint32(at + 16, true));
    entries.set(name, data);
    at += 46 + nameLength;
  }
  return entries;
}

describe("crc32", () => {
  it("gives the check value of the standard for 123456789 and 0 for nothing", () => {
    assert.equal(crc32(new TextEncoder().encode("123456789")), 0xcbf43926);
    assert.equal(crc32(new Uint8Array()), 0);
  });
});

describe("writeZip", () => {
  it("writes every file with its UTF-8 path and bytes, readable through the central directory", () => {
    const encoder = new TextEncoder();
    const zip = writeZip([
      { path: "Sonnenbach/Signposts.csv", bytes: encoder.encode("key,en\nsign,Harbor\n") },
      { path: "Größen/ü.txt", bytes: encoder.encode("") },
      { path: "art/logo.png", bytes: new Uint8Array([137, 80, 78, 71, 0, 255]) },
    ]);

    const entries = readZip(zip);

    assert.deepEqual([...entries.keys()], ["Sonnenbach/Signposts.csv", "Größen/ü.txt", "art/logo.png"]);
    assert.equal(new TextDecoder().decode(entries.get("Sonnenbach/Signposts.csv")), "key,en\nsign,Harbor\n");
    assert.deepEqual([...(entries.get("art/logo.png") ?? [])], [137, 80, 78, 71, 0, 255]);
    assert.equal(new DataView(zip.buffer).getUint16(6, true) & 0x0800, 0x0800, "names flagged as UTF-8");
  });

  it("writes an empty archive as its end record alone", () => {
    const zip = writeZip([]);

    assert.equal(zip.length, 22);
    assert.equal(readZip(zip).size, 0);
  });
});
