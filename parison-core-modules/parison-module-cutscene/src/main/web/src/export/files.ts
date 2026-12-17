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
 * Reads what an export brings back: the answer, the bytes of its files, the notes of the open format, and the download.
 *
 * @packageDocumentation
 */

import { wordsIn } from "./requests.ts";
import type { ExportedFiles, WrittenFile } from "./requests.ts";
import { zip } from "./zip.ts";

/** How long a download's address is kept before it is let go. */
export const REVOKE_MS = 60_000;

/** What an export answered, told apart. */
export type ExportAnswer =
  /** The scene was written. */
  | { readonly kind: "written"; readonly files: readonly WrittenFile[] }
  /** The scene flashes strongly; the person must agree first, and `token` is the yes to send. */
  | { readonly kind: "flashing"; readonly token: string; readonly reason: Readonly<Record<string, string>> }
  /** The format refused the scene. */
  | { readonly kind: "refused"; readonly reason: Readonly<Record<string, string>>; readonly instead: string | null; readonly steps: readonly string[] };

/** Something the open format noticed and wrote down: missing words, unknown kinds, steps nothing plays. */
export interface ExportNote {
  /** The code, such as `text-missing`. */
  readonly code: string;
  /** The words in the person's language; empty when the file has none. */
  readonly text: string;
  /** The ids of the steps it is about. */
  readonly steps: readonly string[];
}

/**
 * Tells apart what an export answered.
 *
 * @param answer - the answer
 * @returns written, flashing or refused
 */
export function answerOf(answer: ExportedFiles): ExportAnswer {
  const refused = answer.refused;
  if (refused === null || refused === undefined) return { kind: "written", files: answer.files };
  if (typeof refused.flashing === "string") return { kind: "flashing", token: refused.flashing, reason: refused.reason };
  return { kind: "refused", reason: refused.reason, instead: refused.instead ?? null, steps: refused.steps ?? [] };
}

/**
 * Returns the bytes of a written file.
 *
 * @param file - the file
 * @returns its content as bytes
 */
export function bytesOf(file: WrittenFile): Uint8Array {
  if (file.encoding !== "base64") return new TextEncoder().encode(file.content);
  return Uint8Array.from(atob(file.content), (letter) => letter.charCodeAt(0));
}

/**
 * Reads the notes of an export in the open format. Any other format, and a file that cannot be read, has none.
 *
 * @param files - the files written
 * @param language - the person's language
 * @returns the notes in the file's order
 */
export function notesOf(files: readonly WrittenFile[], language: string): readonly ExportNote[] {
  const scene = files.find((file) => file.path === "scene.json");
  if (scene === undefined) return [];
  let read: unknown;
  try {
    read = JSON.parse(new TextDecoder().decode(bytesOf(scene)));
  } catch {
    return [];
  }
  if (!isRecord(read) || read.format !== "parison.scene" || !Array.isArray(read.problems)) return [];
  const notes: ExportNote[] = [];
  for (const problem of read.problems as unknown[]) {
    if (!isRecord(problem) || typeof problem.code !== "string") continue;
    const message = isRecord(problem.message) ? Object.fromEntries(Object.entries(problem.message).filter((entry): entry is [string, string] => typeof entry[1] === "string")) : {};
    const steps = Array.isArray(problem.steps) ? problem.steps.filter((step): step is string => typeof step === "string") : [];
    notes.push({ code: problem.code, text: wordsIn(message, language), steps });
  }
  return notes;
}

/**
 * Names the archive of an export after the scene and the format, without letters a file system refuses.
 *
 * @param scene - the scene's key or name
 * @param format - the format's name
 * @returns the file name
 */
export function archiveName(scene: string, format: string): string {
  const safe = (text: string): string => [...text.trim()].map((letter) => (letter < " " || '<>:"/\\|?*'.includes(letter) ? "-" : letter)).join("");
  return `${safe(scene) === "" ? "scene" : safe(scene)}-${safe(format)}.zip`;
}

/**
 * Packs the files and hands them to the browser as one download.
 *
 * @param name - the file name of the archive
 * @param files - the files written
 */
export function download(name: string, files: readonly WrittenFile[]): void {
  const packed = zip(files.map((file) => ({ path: file.path, bytes: bytesOf(file) })));
  const address = URL.createObjectURL(new Blob([packed as Uint8Array<ArrayBuffer>], { type: "application/zip" }));
  const link = document.createElement("a");
  link.href = address;
  link.download = name;
  link.click();
  setTimeout(() => URL.revokeObjectURL(address), REVOKE_MS);
}

/**
 * Tells whether a value is a plain object.
 *
 * @param value - the value
 * @returns whether it is one
 */
function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}
