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
 * The server actions that export a scene and list the formats it can leave in.
 *
 * @packageDocumentation
 */

import { actionRef } from "@parison/module-sdk";

/** What an export asks for. */
export interface ExportScene {
  /** The id of the scene's document. */
  readonly scene: string;
  /** The name of the format; the open format when left out. The server refuses `null`: leave it out instead. */
  readonly format?: string;
  /** The yes to the scene's flashing, as an earlier answer asked for it. The server refuses `null`: leave it out. */
  readonly flashing?: string;
}

/** One file of an export. */
export interface WrittenFile {
  /** The path in the export, such as `strings/en.json`. */
  readonly path: string;
  /** `utf-8` for text, `base64` for anything else. */
  readonly encoding: string;
  /** The content in that encoding. */
  readonly content: string;
}

/** Why a scene was not written. */
export interface Refused {
  /** Why, by language: `en`, `de` and `ja`. */
  readonly reason: Readonly<Record<string, string>>;
  /** A format that would write the scene, or `null`. */
  readonly instead?: string | null;
  /** When the scene flashes strongly: the yes to send with the next export, after the person agreed. */
  readonly flashing?: string | null;
  /** The ids of the steps the refusal is about. */
  readonly steps?: readonly string[];
}

/** What an export answers. */
export interface ExportedFiles {
  /** The name of the format. */
  readonly format: string;
  /** The files written; empty when refused. */
  readonly files: readonly WrittenFile[];
  /** Why the scene was not written, or `null` when it was. */
  readonly refused: Refused | null;
}

/** One format a scene can leave in. */
export interface ExportFormat {
  /** The name the export is asked with, such as `parison-scene`. */
  readonly name: string;
  /** The name people read, by language; always with `en`. */
  readonly title: Readonly<Record<string, string>>;
  /** What the format is for, by language; empty when the format says nothing. */
  readonly description: Readonly<Record<string, string>>;
}

/** Every format of the project, the open one first. */
export interface ExportFormats {
  /** The formats. */
  readonly formats: readonly ExportFormat[];
}

/** The name of the open format, which writes every scene. */
export const OPEN_FORMAT = "parison-scene";

/** Exports one scene, as it is stored, in one format. */
export const EXPORT = actionRef<ExportScene, ExportedFiles>("core.cutscene.export", 1);

/** Lists the formats a scene can be exported in. */
export const FORMATS = actionRef<Record<string, never>, ExportFormats>("core.cutscene.export_formats", 1);

/**
 * Picks the words for the person's language.
 *
 * @param words - the words by language
 * @param language - the person's language
 * @returns the words in that language, else in English, else empty
 */
export function wordsIn(words: Readonly<Record<string, string>> | undefined, language: string): string {
  if (words === undefined) return "";
  return words[language] ?? words[language.split("-")[0] ?? ""] ?? words.en ?? "";
}
