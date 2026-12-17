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
 * Reading the server's answer to a batch of files: an index, then the bytes back to back.
 *
 * @packageDocumentation
 */

/** Why a batch left a visible file out. */
export type BatchSkipReason = "not-image" | "too-large" | "no-preview" | "pending";

/** One file whose bytes a batch carries. */
export interface BatchFile {
  /** The file id. */
  readonly id: string;
  /** The revision the bytes are of. */
  readonly revision: number;
  /** The media type of the bytes. */
  readonly mediaType: string;
  /** Whether the bytes are a preview rather than the original. */
  readonly preview: boolean;
  /** The bytes. */
  readonly blob: Blob;
}

/** A batch answer, taken apart. */
export interface FileBatch {
  /** The files whose bytes came, in order. */
  readonly files: readonly BatchFile[];
  /** The visible files left out, and why. */
  readonly skipped: readonly { readonly id: string; readonly reason: BatchSkipReason }[];
}

/** The reasons the client knows; anything else counts as `no-preview`. */
const REASONS: ReadonlySet<string> = new Set(["not-image", "too-large", "no-preview", "pending"]);

/**
 * Takes a batch answer apart: 4 bytes of index length (unsigned, big-endian), the JSON index, then the bytes of each
 * listed file at its offset, counted from the first byte after the index.
 *
 * @example
 * ```ts
 * const batch = parseFileBatch(await response.arrayBuffer());
 * batch.files[0]; // { id: "…", revision: 2, mediaType: "image/png", preview: false, blob: Blob }
 * ```
 *
 * @param bytes - the whole answer
 * @returns the files and the skipped ones
 * @throws Error if the answer is cut short, its index is no JSON of the expected shape, or a file lies outside it
 */
export function parseFileBatch(bytes: ArrayBuffer): FileBatch {
  if (bytes.byteLength < 4) {
    throw new Error("The batch answer is shorter than its length prefix");
  }
  const length = new DataView(bytes).getUint32(0, false);
  const start = 4 + length;
  if (start > bytes.byteLength) {
    throw new Error("The batch answer is shorter than its index");
  }
  const index = JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(new Uint8Array(bytes, 4, length))) as unknown;
  if (typeof index !== "object" || index === null || !Array.isArray((index as { files?: unknown }).files) || !Array.isArray((index as { skipped?: unknown }).skipped)) {
    throw new Error("The batch index has no files and skipped lists");
  }
  const parts = (index as { files: unknown[] }).files;
  const files: BatchFile[] = [];
  for (const part of parts) {
    const { id, revision, mediaType, preview, offset, length: size } = (part ?? {}) as Record<string, unknown>;
    if (typeof id !== "string" || typeof revision !== "number" || typeof mediaType !== "string" || typeof offset !== "number" || typeof size !== "number") {
      throw new Error("A batch part lacks its id, revision, media type, offset or length");
    }
    if (offset < 0 || size < 0 || start + offset + size > bytes.byteLength) {
      throw new Error(`The bytes of ${id} lie outside the batch answer`);
    }
    files.push({ id, revision, mediaType, preview: preview === true, blob: new Blob([bytes.slice(start + offset, start + offset + size)], { type: mediaType }) });
  }
  const skipped = (index as { skipped: unknown[] }).skipped.flatMap((entry) => {
    const { id, reason } = (entry ?? {}) as Record<string, unknown>;
    return typeof id === "string" ? [{ id, reason: (typeof reason === "string" && REASONS.has(reason) ? reason : "no-preview") as BatchSkipReason }] : [];
  });
  return { files, skipped };
}
