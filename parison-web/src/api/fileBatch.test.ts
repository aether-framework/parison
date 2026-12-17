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
 * Tests of taking a batch answer apart.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { parseFileBatch } from "./fileBatch.ts";

/**
 * Builds an answer as the server writes it.
 *
 * @param index - the index
 * @param body - the bytes after the index
 * @param lengthOverride - a length prefix to write instead of the real one
 * @returns the answer
 */
function answer(index: unknown, body: readonly number[], lengthOverride?: number): ArrayBuffer {
  const json = new TextEncoder().encode(JSON.stringify(index));
  const bytes = new Uint8Array(4 + json.length + body.length);
  new DataView(bytes.buffer).setUint32(0, lengthOverride ?? json.length, false);
  bytes.set(json, 4);
  bytes.set(body, 4 + json.length);
  return bytes.buffer;
}

describe("parseFileBatch", () => {
  it("cuts each file at its offset after the index and keeps the skipped ones with their reasons", async () => {
    const batch = parseFileBatch(
      answer(
        {
          files: [
            { id: "a", revision: 2, mediaType: "image/png", preview: true, offset: 0, length: 3 },
            { id: "b", revision: 1, mediaType: "image/gif", preview: false, offset: 3, length: 2 },
          ],
          skipped: [
            { id: "c", reason: "pending" },
            { id: "d", reason: "something-new" },
          ],
        },
        [1, 2, 3, 9, 8],
      ),
    );
    assert.deepEqual(
      batch.files.map((file) => [file.id, file.revision, file.mediaType, file.preview, file.blob.size, file.blob.type]),
      [
        ["a", 2, "image/png", true, 3, "image/png"],
        ["b", 1, "image/gif", false, 2, "image/gif"],
      ],
    );
    const second = batch.files[1];
    assert.ok(second !== undefined);
    assert.deepEqual([...new Uint8Array(await second.blob.arrayBuffer())], [9, 8]);
    assert.deepEqual(batch.skipped, [
      { id: "c", reason: "pending" },
      { id: "d", reason: "no-preview" },
    ]);
  });

  it("reads an empty answer", () => {
    assert.deepEqual(parseFileBatch(answer({ files: [], skipped: [] }, [])), { files: [], skipped: [] });
  });

  it("refuses an answer cut short, an index of another shape, and bytes outside the answer", () => {
    assert.throws(() => parseFileBatch(new ArrayBuffer(3)), /length prefix/);
    assert.throws(() => parseFileBatch(answer({ files: [], skipped: [] }, [], 500)), /shorter than its index/);
    assert.throws(() => parseFileBatch(answer({ files: "no" }, [])), /no files and skipped/);
    assert.throws(
      () => parseFileBatch(answer({ files: [{ id: "a", revision: 1, mediaType: "image/png", offset: 0, length: 4 }], skipped: [] }, [1, 2])),
      /outside the batch answer/,
    );
    assert.throws(() => parseFileBatch(answer({ files: [{ id: "a" }], skipped: [] }, [])), /lacks its id/);
  });
});
