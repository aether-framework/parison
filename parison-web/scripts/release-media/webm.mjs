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
 * Reads and repairs the WebM files Chromium's `MediaRecorder` writes, by their EBML headers alone.
 *
 * @remarks
 * Parison accepts a clip only with a duration in its segment information, one video track and no audio. Some
 * versions of Chromium write no `Duration`; {@link withDuration} inserts it, fixing the sizes and the positions that
 * point past it (the segment's size, the seek head and the cues), so the file stays valid. {@link describeWebm} reads
 * what the server checks, so the recorder can refuse a clip before it is written.
 */

/**
 * Reads a variable-length integer.
 *
 * @param {Buffer} bytes - the file
 * @param {number} at - where it starts
 * @param {boolean} marker - whether to keep the length marker, as element ids do
 * @returns {{ value: number, length: number, unknown: boolean }} the value, its length in bytes, and whether it is
 *   the "unknown size" value
 */
function vint(bytes, at, marker) {
  const first = bytes[at];
  let length = 1;
  while (length <= 8 && !(first & (0x80 >> (length - 1)))) {
    length++;
  }
  if (length > 8) {
    throw new Error(`no EBML number at byte ${at}`);
  }
  let value = marker ? first : first & (0xff >> length);
  let ones = (first & (0xff >> length)) === 0xff >> length;
  for (let i = 1; i < length; i++) {
    value = value * 256 + bytes[at + i];
    ones = ones && bytes[at + i] === 0xff;
  }
  return { value, length, unknown: !marker && ones };
}

/**
 * Lists the elements between two positions.
 *
 * @param {Buffer} bytes - the file
 * @param {number} start - the first byte
 * @param {number} end - the byte after the last
 * @returns {Array<{ id: string, at: number, sizeAt: number, sizeLength: number, data: number, end: number, unknown: boolean }>}
 *   the elements, each with where its size and data are
 */
function children(bytes, start, end) {
  const list = [];
  let at = start;
  while (at < end) {
    const id = vint(bytes, at, true);
    const size = vint(bytes, at + id.length, false);
    const data = at + id.length + size.length;
    const stop = size.unknown ? end : Math.min(end, data + size.value);
    list.push({ id: id.value.toString(16), at, sizeAt: at + id.length, sizeLength: size.length, data, end: stop, unknown: size.unknown });
    at = stop;
  }
  return list;
}

/**
 * Reads an unsigned big-endian integer.
 *
 * @param {Buffer} bytes - the file
 * @param {number} at - the first byte
 * @param {number} length - the number of bytes
 * @returns {number} the value
 */
function uint(bytes, at, length) {
  let value = 0;
  for (let i = 0; i < length; i++) {
    value = value * 256 + bytes[at + i];
  }
  return value;
}

/**
 * Reads what Parison checks of a WebM file.
 *
 * @param {Buffer} bytes - the file
 * @returns {{ durationMs: number | null, tracks: Array<{ type: number, codec: string, width: number, height: number }> }}
 *   the duration in milliseconds, or `null` without one, and every track
 */
export function describeWebm(bytes) {
  const top = children(bytes, 0, bytes.length);
  const segment = top.find((element) => element.id === "18538067");
  if (top[0]?.id !== "1a45dfa3" || segment === undefined) {
    throw new Error("not a WebM file");
  }
  let durationMs = null;
  let scale = 1000000;
  const tracks = [];
  for (const element of children(bytes, segment.data, segment.end)) {
    if (element.id === "1549a966") {
      for (const field of children(bytes, element.data, element.end)) {
        if (field.id === "2ad7b1") {
          scale = uint(bytes, field.data, field.end - field.data);
        } else if (field.id === "4489") {
          durationMs = field.end - field.data === 4 ? bytes.readFloatBE(field.data) : bytes.readDoubleBE(field.data);
        }
      }
    } else if (element.id === "1654ae6b") {
      for (const entry of children(bytes, element.data, element.end).filter((child) => child.id === "ae")) {
        const track = { type: 0, codec: "", width: 0, height: 0 };
        for (const field of children(bytes, entry.data, entry.end)) {
          if (field.id === "83") {
            track.type = bytes[field.data];
          } else if (field.id === "86") {
            track.codec = bytes.subarray(field.data, field.end).toString("latin1");
          } else if (field.id === "e0") {
            for (const video of children(bytes, field.data, field.end)) {
              if (video.id === "b0") {
                track.width = uint(bytes, video.data, video.end - video.data);
              } else if (video.id === "ba") {
                track.height = uint(bytes, video.data, video.end - video.data);
              }
            }
          }
        }
        tracks.push(track);
      }
    }
  }
  return { durationMs: durationMs === null ? null : (durationMs * scale) / 1000000, tracks };
}

/**
 * Writes a number as an eight-byte EBML size.
 *
 * @param {number} value - the size
 * @returns {Buffer} the eight bytes
 */
function size8(value) {
  const out = Buffer.alloc(8);
  out[0] = 0x01;
  let rest = value;
  for (let i = 7; i >= 1; i--) {
    out[i] = rest % 256;
    rest = Math.floor(rest / 256);
  }
  return out;
}

/**
 * Returns the file with a `Duration` in its segment information, inserting one if it has none.
 *
 * @param {Buffer} bytes - the file as `MediaRecorder` wrote it
 * @param {number} durationMs - the duration to write, in milliseconds
 * @returns {Buffer} the file with a duration
 */
export function withDuration(bytes, durationMs) {
  if (describeWebm(bytes).durationMs !== null) {
    return bytes;
  }
  const segment = children(bytes, 0, bytes.length).find((element) => element.id === "18538067");
  const parts = children(bytes, segment.data, segment.end);
  const info = parts.find((element) => element.id === "1549a966");
  const scale = children(bytes, info.data, info.end).find((field) => field.id === "2ad7b1");
  const ticks = (durationMs * 1000000) / (scale === undefined ? 1000000 : uint(bytes, scale.data, scale.end - scale.data));
  const duration = Buffer.alloc(11);
  duration.writeUInt16BE(0x4489, 0);
  duration[2] = 0x88;
  duration.writeDoubleBE(ticks, 3);
  const infoBody = Buffer.concat([bytes.subarray(info.data, info.end), duration]);
  const newInfo = Buffer.concat([bytes.subarray(info.at, info.sizeAt), size8(infoBody.length), infoBody]);
  const grown = newInfo.length - (info.end - info.at);
  const out = Buffer.concat([bytes.subarray(0, info.at), newInfo, bytes.subarray(info.end)]);
  const shift = (at) => (at > info.at - segment.data ? at + grown : at);
  const rewrite = (field, base) => {
    const length = field.end - field.data;
    const value = shift(uint(bytes, field.data, length));
    if (value >= 2 ** (8 * length)) {
      throw new Error("a seek position no longer fits its field");
    }
    let rest = value;
    for (let i = length - 1; i >= 0; i--) {
      out[field.data + base + i] = rest % 256;
      rest = Math.floor(rest / 256);
    }
  };
  for (const part of parts) {
    const base = part.at > info.at ? grown : 0;
    if (part.id === "114d9b74") {
      for (const seek of children(bytes, part.data, part.end)) {
        for (const field of children(bytes, seek.data, seek.end).filter((child) => child.id === "53ac")) {
          rewrite(field, base);
        }
      }
    } else if (part.id === "1c53bb6b") {
      for (const point of children(bytes, part.data, part.end)) {
        for (const positions of children(bytes, point.data, point.end).filter((child) => child.id === "b7")) {
          for (const field of children(bytes, positions.data, positions.end).filter((child) => child.id === "f1")) {
            rewrite(field, base);
          }
        }
      }
    }
  }
  if (!segment.unknown) {
    const total = segment.end - segment.data + grown;
    const length = segment.sizeLength;
    if (total >= 2 ** (7 * length) - 1) {
      throw new Error("the segment's size no longer fits its field");
    }
    let rest = total;
    for (let i = length - 1; i >= 0; i--) {
      out[segment.sizeAt + i] = rest % 256;
      rest = Math.floor(rest / 256);
    }
    out[segment.sizeAt] |= 0x80 >> (length - 1);
  }
  return out;
}
