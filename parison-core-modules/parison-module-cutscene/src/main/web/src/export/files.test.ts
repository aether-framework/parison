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
 * Tests what an export brings back: the ZIP it is packed in, the answer read from the server and the notes of the
 * open format, including damaged and foreign files that must not break the editor.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { answerOf, archiveName, bytesOf, notesOf } from "./files.ts";
import type { ExportedFiles } from "./requests.ts";
import { crc32, zip } from "./zip.ts";

const TEXT = new TextEncoder();
const READ = new TextDecoder();

/**
 * Reads a ZIP the way an unpacker does: from the central directory, checking every local header against it.
 *
 * @param bytes - the archive
 * @returns the files by path
 */
function unzip(bytes: Uint8Array): Map<string, Uint8Array> {
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  const end = bytes.byteLength - 22;
  assert.equal(view.getUint32(end, true), 0x06054b50, "end of central directory");
  const count = view.getUint16(end + 10, true);
  let at = view.getUint32(end + 16, true);
  const files = new Map<string, Uint8Array>();
  for (let index = 0; index < count; index += 1) {
    assert.equal(view.getUint32(at, true), 0x02014b50, "central header");
    assert.equal(view.getUint16(at + 10, true), 0, "stored, not compressed");
    const crc = view.getUint32(at + 16, true);
    const size = view.getUint32(at + 20, true);
    const nameLength = view.getUint16(at + 28, true);
    const local = view.getUint32(at + 42, true);
    const name = READ.decode(bytes.subarray(at + 46, at + 46 + nameLength));
    assert.equal(view.getUint32(local, true), 0x04034b50, "local header");
    assert.equal(view.getUint32(local + 14, true), crc, "same checksum in both headers");
    const localName = view.getUint16(local + 26, true);
    const extra = view.getUint16(local + 28, true);
    const content = bytes.subarray(local + 30 + localName + extra, local + 30 + localName + extra + size);
    assert.equal(crc32(content), crc, `checksum of ${name}`);
    files.set(name, content);
    at += 46 + nameLength;
  }
  return files;
}

test("the checksum is the one every unpacker computes", () => {
  assert.equal(crc32(TEXT.encode("hello")), 0x3610a686);
  assert.equal(crc32(new Uint8Array()), 0);
});

test("a packed export unpacks to the same files, names with any letters included", () => {
  const files = [
    { path: "scene.json", bytes: TEXT.encode('{"format":"parison.scene"}') },
    { path: "strings/ja.json", bytes: TEXT.encode('{"a":"こんにちは"}') },
    { path: "pictures/ö.bin", bytes: new Uint8Array([0, 255, 7]) },
  ];
  const unpacked = unzip(zip(files, new Date(2026, 11, 15, 10, 30)));
  assert.deepEqual([...unpacked.keys()], files.map((file) => file.path));
  for (const file of files) assert.deepEqual([...(unpacked.get(file.path) ?? [])], [...file.bytes]);
});

test("the same files pack to the same bytes at any time, dated 1980-01-01 as reproducible archives are", async () => {
  const files = [{ path: "scene.json", bytes: TEXT.encode('{"format":"parison.scene"}') }];
  const first = zip(files);
  await new Promise((resolve) => setTimeout(resolve, 2100));
  const second = zip(files);
  assert.deepEqual([...second], [...first]);
  const head = new DataView(first.buffer, first.byteOffset, first.byteLength);
  assert.equal(head.getUint16(10, true), 0);
  assert.equal(head.getUint16(12, true), (1 << 5) | 1);
});

test("an empty export is still a ZIP", () => {
  assert.equal(unzip(zip([], new Date(2026, 0, 1))).size, 0);
});

test("text comes back as its utf-8 bytes and anything else from base64", () => {
  assert.equal(READ.decode(bytesOf({ path: "a", encoding: "utf-8", content: "Grüße" })), "Grüße");
  assert.deepEqual([...bytesOf({ path: "b", encoding: "base64", content: "AP8H" })], [0, 255, 7]);
});

test("the answer tells written, flashing and refused apart", () => {
  const written: ExportedFiles = { format: "parison-scene", files: [{ path: "scene.json", encoding: "utf-8", content: "{}" }], refused: null };
  assert.deepEqual(answerOf(written), { kind: "written", files: written.files });
  const flashing: ExportedFiles = { format: "parison-scene", files: [], refused: { reason: { en: "Flashes" }, instead: null, flashing: "3f2a", steps: [] } };
  assert.deepEqual(answerOf(flashing), { kind: "flashing", token: "3f2a", reason: { en: "Flashes" } });
  const refused: ExportedFiles = { format: "toy", files: [], refused: { reason: { en: "No" }, instead: "parison-scene", flashing: null, steps: ["b", "a"] } };
  assert.deepEqual(answerOf(refused), { kind: "refused", reason: { en: "No" }, instead: "parison-scene", steps: ["b", "a"] });
  const older = { format: "toy", files: [], refused: { reason: { en: "No" } } } as unknown as ExportedFiles;
  assert.deepEqual(answerOf(older), { kind: "refused", reason: { en: "No" }, instead: null, steps: [] });
});

test("the notes of the open format are its problems, in the person's language with English as fallback", () => {
  const scene = {
    format: "parison.scene",
    problems: [
      { code: "text-missing", severity: "warning", steps: ["a"], message: { en: "No words", de: "Keine Wörter", ja: "言葉なし" } },
      { code: "kind-unknown", severity: "info", steps: [], message: { en: "Unknown kind" } },
    ],
  };
  const files = [{ path: "scene.json", encoding: "utf-8", content: JSON.stringify(scene) }];
  assert.deepEqual(notesOf(files, "de"), [
    { code: "text-missing", text: "Keine Wörter", steps: ["a"] },
    { code: "kind-unknown", text: "Unknown kind", steps: [] },
  ]);
});

test("foreign and damaged files give no notes and never throw", () => {
  assert.deepEqual(notesOf([{ path: "toy.txt", encoding: "utf-8", content: "hello" }], "en"), []);
  assert.deepEqual(notesOf([{ path: "scene.json", encoding: "utf-8", content: "{broken" }], "en"), []);
  assert.deepEqual(notesOf([{ path: "scene.json", encoding: "utf-8", content: '{"format":"other","problems":[{"message":{"en":"x"}}]}' }], "en"), []);
  const odd = { format: "parison.scene", problems: [null, 3, { code: 1, message: "x" }, { code: "c", message: { fr: "Bonjour" }, steps: ["a", 2] }] };
  assert.deepEqual(notesOf([{ path: "scene.json", encoding: "utf-8", content: JSON.stringify(odd) }], "en"), [{ code: "c", text: "", steps: ["a"] }]);
});

test("the archive is named after the scene and the format, safe for every file system", () => {
  assert.equal(archiveName("festival_opening", "parison-scene"), "festival_opening-parison-scene.zip");
  assert.equal(archiveName('Fest: "Opening"/2?', "toy"), "Fest- -Opening--2--toy.zip");
  assert.equal(archiveName("   ", "toy"), "scene-toy.zip");
});
