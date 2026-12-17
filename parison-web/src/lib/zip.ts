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
 * A small ZIP writer for a folder the person picks in the browser, so bringing in a folder sends the same upload as
 * bringing in a ZIP.
 *
 * @packageDocumentation
 */

/** One file to put into a ZIP. */
export interface ZipFile {
  /** The path inside the ZIP, segments separated by `/`, for example `Sonnenbach/Signposts.csv`. */
  readonly path: string;
  /** The bytes. */
  readonly bytes: Uint8Array;
}

/** The CRC-32 table of the polynomial ZIP uses. */
const CRC_TABLE: Uint32Array = (() => {
  const table = new Uint32Array(256);
  for (let index = 0; index < 256; index++) {
    let value = index;
    for (let bit = 0; bit < 8; bit++) {
      value = (value & 1) === 1 ? 0xedb88320 ^ (value >>> 1) : value >>> 1;
    }
    table[index] = value >>> 0;
  }
  return table;
})();

/**
 * Computes the CRC-32 of bytes, as ZIP stores it.
 *
 * @example
 * ```ts
 * crc32(new TextEncoder().encode("123456789")); // 0xcbf43926
 * ```
 *
 * @param bytes - the bytes
 * @returns the checksum, an unsigned 32-bit number
 */
export function crc32(bytes: Uint8Array): number {
  let crc = 0xffffffff;
  for (const byte of bytes) {
    crc = (CRC_TABLE[(crc ^ byte) & 0xff] ?? 0) ^ (crc >>> 8);
  }
  return (crc ^ 0xffffffff) >>> 0;
}

/**
 * Writes files into a ZIP archive without compression.
 *
 * @remarks
 * Every entry is stored as it is, with its size and checksum in the local header, its name in UTF-8 (flagged as such)
 * and a fixed time, so any ZIP reader, the server's among them, reads it. Stored entries keep the writer small and
 * fast; the files a game repository holds are mostly text the upload's size limit allows anyway. ZIP64 is not
 * written, so the archive must stay below 4 GB and 65,535 entries, far above what the server accepts.
 *
 * @example
 * ```ts
 * const zip = writeZip([{ path: "texts/en.yaml", bytes: new TextEncoder().encode("start: Start\n") }]);
 * ```
 *
 * @param files - the files, in the order they are written
 * @returns the archive
 */
export function writeZip(files: readonly ZipFile[]): Uint8Array<ArrayBuffer> {
  const encoder = new TextEncoder();
  const chunks: Uint8Array[] = [];
  const central: Uint8Array[] = [];
  let offset = 0;
  for (const file of files) {
    const name = encoder.encode(file.path);
    const crc = crc32(file.bytes);
    const local = new Uint8Array(30 + name.length);
    const view = new DataView(local.buffer);
    view.setUint32(0, 0x04034b50, true);
    view.setUint16(4, 20, true);
    view.setUint16(6, 0x0800, true);
    view.setUint16(8, 0, true);
    view.setUint16(10, 0, true);
    view.setUint16(12, 0x5c21, true);
    view.setUint32(14, crc, true);
    view.setUint32(18, file.bytes.length, true);
    view.setUint32(22, file.bytes.length, true);
    view.setUint16(26, name.length, true);
    view.setUint16(28, 0, true);
    local.set(name, 30);
    const entry = new Uint8Array(46 + name.length);
    const entryView = new DataView(entry.buffer);
    entryView.setUint32(0, 0x02014b50, true);
    entryView.setUint16(4, 20, true);
    entryView.setUint16(6, 20, true);
    entryView.setUint16(8, 0x0800, true);
    entryView.setUint16(10, 0, true);
    entryView.setUint16(12, 0, true);
    entryView.setUint16(14, 0x5c21, true);
    entryView.setUint32(16, crc, true);
    entryView.setUint32(20, file.bytes.length, true);
    entryView.setUint32(24, file.bytes.length, true);
    entryView.setUint16(28, name.length, true);
    entryView.setUint32(42, offset, true);
    entry.set(name, 46);
    chunks.push(local, file.bytes);
    central.push(entry);
    offset += local.length + file.bytes.length;
  }
  const centralSize = central.reduce((sum, entry) => sum + entry.length, 0);
  const end = new Uint8Array(22);
  const endView = new DataView(end.buffer);
  endView.setUint32(0, 0x06054b50, true);
  endView.setUint16(8, files.length, true);
  endView.setUint16(10, files.length, true);
  endView.setUint32(12, centralSize, true);
  endView.setUint32(16, offset, true);
  const all = [...chunks, ...central, end];
  const result = new Uint8Array(all.reduce((sum, chunk) => sum + chunk.length, 0));
  let at = 0;
  for (const chunk of all) {
    result.set(chunk, at);
    at += chunk.length;
  }
  return result;
}

/**
 * Turns the files of a folder the person picked into a ZIP, with their paths inside the folder.
 *
 * @remarks
 * A browser gives each file of a picked folder a `webkitRelativePath` that starts with the folder's own name; the ZIP
 * keeps it, so the server sees the one folder everything lies in and suggests its name for the project.
 *
 * @param files - the picked files
 * @returns the ZIP as a file
 */
export async function zipFolder(files: readonly File[]): Promise<File> {
  const entries: ZipFile[] = [];
  for (const file of files) {
    const path = file.webkitRelativePath === "" ? file.name : file.webkitRelativePath;
    entries.push({ path, bytes: new Uint8Array(await file.arrayBuffer()) });
  }
  const first = files[0]?.webkitRelativePath.split("/")[0] ?? "files";
  return new File([writeZip(entries)], `${first === "" ? "files" : first}.zip`, { type: "application/zip" });
}
