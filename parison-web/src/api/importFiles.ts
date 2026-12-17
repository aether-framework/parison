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
 * Bringing files from elsewhere into a new project, and the files a project keeps as they are.
 *
 * @packageDocumentation
 */

import { uploadForm } from "@/api/client";
import type { PathLimitPlace } from "@/api/folders";
import type { ImportNote } from "@/api/types";

/** The choice that stores a file as it is, returned unchanged by every export. */
export const KEEP = "keep";

/** The choice that leaves a file out. */
export const SKIP = "skip";

/** The choice that makes a directory a module recognized as a whole into a folder of single files. */
export const AS_FOLDER = "folder";

/** A format that recognizes a file or directory of an upload. */
export interface LayoutClaim {
  /** The key a choice names it by, `<module>:<type>:<format>`. */
  readonly key: string;
  /** The module id. */
  readonly module: string;
  /** The document type's name within the module. */
  readonly type: string;
  /** The format's name. */
  readonly format: string;
}

/** A file or directory of an upload and what becomes of it. */
export interface LayoutItem {
  /** The path in the upload. */
  readonly path: string;
  /** Whether it is a directory a module takes as one document. */
  readonly directory: boolean;
  /** Its bytes, or those of every file below the directory. */
  readonly size: number;
  /** The path of the folder it lands in; empty at the top. */
  readonly folder: string;
  /** The name it gets in the tree. */
  readonly name: string;
  /** The formats that recognize it. */
  readonly claims: readonly LayoutClaim[];
  /** A claim's key, {@link KEEP}, {@link SKIP}, or `null` while several modules claim it and none is chosen. */
  readonly choice: string | null;
  /** Whether a module takes it, several claim it, or none. */
  readonly status: "recognized" | "conflict" | "unknown";
  /** Why it can only be left out (`name`) or why its module could not read it, or `null`. */
  readonly problem: string | null;
}

/** What an upload would become. */
export interface LayoutPreview {
  /** `layout` for files to bring in, `parison-archive` for a project archive exported by Parison. */
  readonly kind: "layout" | "parison-archive";
  /** The name of the folder everything lay in, or `null`. */
  readonly suggestedName: string | null;
  /** The folders that appear, by path. */
  readonly folders: readonly string[];
  /** The files and directories and what becomes of each. */
  readonly items: readonly LayoutItem[];
  /** The entries that cannot be read as files, such as symbolic links. */
  readonly skipped: readonly { readonly path: string; readonly reason: string }[];
  /** How many files operating systems and version control added were left out. */
  readonly systemFiles: number;
  /** Why the import cannot go on as planned, an English sentence, or `null`. */
  readonly problem: string | null;
  /** The problem type URI of {@link LayoutPreview.problem}, or `null`. */
  readonly problemType: string | null;
  /** For a `path-limit` problem, the places beyond the limits, sorted by path, at most 20; empty otherwise. */
  readonly problemPlaces: readonly PathLimitPlace[];
  /** How many candidates become what. */
  readonly counts: { readonly documents: number; readonly kept: number; readonly skipped: number; readonly conflicts: number };
}

/** The project an import of files created. */
export interface LayoutImported {
  /** The project id. */
  readonly id: string;
  /** The project name. */
  readonly name: string;
  /** How many documents it has. */
  readonly documents: number;
  /** How many folders it has. */
  readonly folders: number;
  /** How many files it keeps as they are. */
  readonly keptFiles: number;
  /** Everything the import changed, such as a name a number was added to. */
  readonly notes: readonly ImportNote[];
}

/**
 * Builds the parts of a preview or import.
 *
 * @param files - the ZIP
 * @param choices - the choices by path
 * @returns the form
 */
function form(files: Blob, choices: Readonly<Record<string, string>>): FormData {
  const data = new FormData();
  data.append("files", files, files instanceof File ? files.name : "files.zip");
  data.append("choices", JSON.stringify(choices));
  return data;
}

/**
 * Shows what an upload of files would become, without creating anything.
 *
 * @param files - the ZIP of the files
 * @param choices - the person's choices by path
 * @returns the preview
 * @throws {@link ApiError} if the upload is not a readable ZIP, breaks a limit or has an unsafe name
 */
export function previewFiles(files: Blob, choices: Readonly<Record<string, string>>): Promise<LayoutPreview> {
  return uploadForm("/api/v1/projects/import-files/preview", form(files, choices));
}

/**
 * Creates a project from an upload of files, as its preview with the same choices shows it.
 *
 * @param files - the ZIP of the files
 * @param choices - the person's choices by path
 * @param name - the project's name
 * @returns the new project
 * @throws {@link ApiError} if a conflict is open, a file cannot be read, or the layout breaks a limit
 */
export function importFiles(files: Blob, choices: Readonly<Record<string, string>>, name: string): Promise<LayoutImported> {
  const data = form(files, choices);
  data.append("name", name);
  return uploadForm("/api/v1/projects/import-files", data);
}
