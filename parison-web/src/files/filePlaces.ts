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
 * Where a file's tab lives: its path in the editor, and how the editor's tab row recognizes it.
 *
 * @packageDocumentation
 */

/** The path segment of a file's tab, after the project's path. */
export const FILE_SEGMENT = "files";

/** The part of a file's tab that a link can ask to show first. */
export type FileSection = "revisions";

/** The query parameter that names the section. */
export const SECTION_PARAMETER = "show";

/** A file's tab path after the project's path: `files/<id>`. */
const FILE_REST = /^files\/[^/]+$/;

/**
 * Returns the path of a file's tab.
 *
 * @example
 * ```ts
 * filePath("p", "f1"); // "/projects/p/files/f1"
 * filePath("p", "f1", "revisions"); // "/projects/p/files/f1?show=revisions"
 * ```
 *
 * @param projectId - the project
 * @param fileId - the file
 * @param section - the part to show first
 * @returns the path
 */
export function filePath(projectId: string, fileId: string, section?: FileSection): string {
  const base = `/projects/${projectId}/${FILE_SEGMENT}/${encodeURIComponent(fileId)}`;
  return section === undefined ? base : `${base}?${SECTION_PARAMETER}=${section}`;
}

/**
 * Tells whether the part of a path after the project's is a file's tab.
 *
 * @param rest - the path after `/projects/<id>/`, without a trailing slash
 * @returns whether it is
 */
export function isFileRest(rest: string): boolean {
  return FILE_REST.test(rest);
}

/**
 * Returns the file id of a file's tab path after the project's.
 *
 * @param rest - the path after `/projects/<id>/`
 * @returns the id, or `null` when it is no file's tab
 */
export function fileIdOf(rest: string): string | null {
  return isFileRest(rest) ? decodeURIComponent(rest.slice(FILE_SEGMENT.length + 1)) : null;
}
