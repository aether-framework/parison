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
 * Reads named entries out of a zip archive (a jar) with nothing but `node:zlib`.
 *
 * @remarks
 * Only what the license collector needs: the central directory is read from the end of the archive, entries are
 * selected by name, and stored (method 0) or deflated (method 8) entries are returned as UTF-8 text. Zip64 archives
 * and other compression methods are refused with an error that names the archive, so a jar the reader cannot handle
 * fails the build instead of silently losing its license file.
 *
 * @packageDocumentation
 */

import { inflateRawSync } from "node:zlib";

/** Signature of the end of central directory record. */
const END_OF_CENTRAL_DIRECTORY = 0x06054b50;
/** Signature of a central directory file header. */
const CENTRAL_FILE_HEADER = 0x02014b50;
/** Signature of a local file header. */
const LOCAL_FILE_HEADER = 0x04034b50;
/** The end record is 22 bytes plus a comment of at most 65535 bytes. */
const MAX_END_SEARCH = 22 + 0xffff;

/**
 * One entry read out of an archive.
 *
 * @typedef {object} ZipEntry
 * @property {string} name the entry's path inside the archive, with forward slashes
 * @property {string} text the entry's content decoded as UTF-8
 */

/**
 * Returns the entries of a zip archive whose names the predicate accepts, decoded as UTF-8 text.
 *
 * @param {Buffer} archive the bytes of the whole archive
 * @param {(name: string) => boolean} accept decides by entry name which entries are read
 * @param {string} label the archive's name for error messages
 * @returns {ZipEntry[]} the accepted entries in central directory order
 * @throws {Error} if the archive is not a zip file, is a Zip64 archive, or holds an accepted entry with a
 *     compression method other than stored or deflated
 */
export function readZipEntries(archive, accept, label) {
    const end = findEndOfCentralDirectory(archive, label);
    const count = archive.readUInt16LE(end + 10);
    const directoryOffset = archive.readUInt32LE(end + 16);
    if (count === 0xffff || directoryOffset === 0xffffffff) {
        throw new Error(`${label}: Zip64 archives are not supported by the license collector`);
    }
    const entries = [];
    let position = directoryOffset;
    for (let index = 0; index < count; index++) {
        if (archive.readUInt32LE(position) !== CENTRAL_FILE_HEADER) {
            throw new Error(`${label}: broken central directory at entry ${index}`);
        }
        const method = archive.readUInt16LE(position + 10);
        const compressedSize = archive.readUInt32LE(position + 20);
        const nameLength = archive.readUInt16LE(position + 28);
        const extraLength = archive.readUInt16LE(position + 30);
        const commentLength = archive.readUInt16LE(position + 32);
        const localOffset = archive.readUInt32LE(position + 42);
        const name = archive.toString("utf8", position + 46, position + 46 + nameLength);
        position += 46 + nameLength + extraLength + commentLength;
        if (name.endsWith("/") || !accept(name)) {
            continue;
        }
        if (archive.readUInt32LE(localOffset) !== LOCAL_FILE_HEADER) {
            throw new Error(`${label}: broken local header of ${name}`);
        }
        const dataStart = localOffset + 30 + archive.readUInt16LE(localOffset + 26)
            + archive.readUInt16LE(localOffset + 28);
        const data = archive.subarray(dataStart, dataStart + compressedSize);
        let content;
        if (method === 0) {
            content = data;
        } else if (method === 8) {
            content = inflateRawSync(data);
        } else {
            throw new Error(`${label}: entry ${name} uses compression method ${method}, which is not supported`);
        }
        entries.push({ name, text: stripByteOrderMark(content.toString("utf8")) });
    }
    return entries;
}

/**
 * Finds the end of central directory record by scanning backwards over the archive comment.
 *
 * @param {Buffer} archive the bytes of the archive
 * @param {string} label the archive's name for error messages
 * @returns {number} the offset of the record
 * @throws {Error} if no record is found
 */
function findEndOfCentralDirectory(archive, label) {
    const lowest = Math.max(0, archive.length - MAX_END_SEARCH);
    for (let offset = archive.length - 22; offset >= lowest; offset--) {
        if (archive.readUInt32LE(offset) === END_OF_CENTRAL_DIRECTORY) {
            return offset;
        }
    }
    throw new Error(`${label}: not a zip archive`);
}

/**
 * Removes a leading byte order mark, which some license files carry.
 *
 * @param {string} text the decoded text
 * @returns {string} the text without a leading U+FEFF
 */
export function stripByteOrderMark(text) {
    return text.charCodeAt(0) === 0xfeff ? text.slice(1) : text;
}
