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
 * The files of a project's tree: everything in it that is not a document, with their revisions.
 *
 * @remarks
 * The explorer reads the list under {@link filesKey}, so a change here shows in every view of it. A revision's
 * content and preview have addresses of their own that never change, so the browser caches them for good and a new
 * revision is a new address.
 *
 * @packageDocumentation
 */

import { ApiError, csrfToken, request, requestWriter, uploadForm, uploadFormWithProgress, type UploadProgress } from "@/api/client";
import { parseFileBatch, type FileBatch } from "@/api/fileBatch";
import type { UserReference } from "@/api/types";

/** A file in a project's tree. */
export interface ProjectFile {
  /** The file id; it never changes. */
  readonly id: string;
  /** The folder it sits in, or `null` at the top. */
  readonly folder: string | null;
  /** Its name with its extension. */
  readonly name: string;
  /** The number of the revision it shows now. */
  readonly revision: number;
  /** How many revisions it has. */
  readonly revisions: number;
  /** The size of the current revision in bytes. */
  readonly size: number;
  /** What the current revision's bytes are: `image/png`, `image/jpeg`, `image/gif`, `image/webp`, `audio/wav`, `audio/ogg`, `audio/mpeg` or `application/octet-stream`. */
  readonly mediaType: string;
  /** The image's width in pixels, or `null` for a file that is no image. */
  readonly width: number | null;
  /** The image's height in pixels, or `null` for a file that is no image. */
  readonly height: number | null;
  /** The image's frames, or `null` for a file that is no image. */
  readonly frames: number | null;
  /** The sound's length in milliseconds, or `null` for a file that is no sound the server checked. */
  readonly durationMs: number | null;
  /** When it was added, last replaced, renamed or moved. */
  readonly updatedAt: string;
  /** The version to send with a change. */
  readonly version: number;
  /** Whether the person may replace, rename, move and delete it. */
  readonly canChange: boolean;
  /** The ids of the documents the person sees that use the file, by name; documents they do not see are not counted. */
  readonly usedBy: readonly string[];
  /**
   * Only in the answer of a replacement or a restore: the image's width or height changed while documents show the
   * file's current revision; `null` or absent otherwise.
   */
  readonly sizeChange?: SizeChange | null;
}

/** A document that refers to a file, one the person sees. */
export interface ReferencingDocument {
  /** The document id. */
  readonly id: string;
  /** Its module id. */
  readonly module: string;
  /** Its document type. */
  readonly type: string;
  /** Its name. */
  readonly name: string;
  /** Its folder, or `null` at the top. */
  readonly folder: string | null;
  /** The folder names from the top down, joined by " › "; empty at the top. */
  readonly location: string;
}

/**
 * Where a file is used, as far as the person may know.
 *
 * @remarks
 * When documents the person does not see use the file, {@link FileUses.inUse} is `true` and nothing more is said
 * about them, not even how many there are; word it as "documents you cannot see use it", never with a number.
 */
export interface FileUses {
  /** Whether any document uses the file, seen by the person or not. */
  readonly inUse: boolean;
  /** The documents the person sees that use it, each once, by name. */
  readonly documents: readonly ReferencingDocument[];
  /** Whether a deleted document that an undo may still bring back uses it. */
  readonly inTrash: boolean;
}

/** A file a deletion refused to delete because documents use it. */
export interface FileInUse {
  /** The file id. */
  readonly id: string;
  /** The file's name. */
  readonly name: string;
  /** The documents the person sees that use it; empty when they see none of them. */
  readonly documents: readonly ReferencingDocument[];
  /** Whether a deleted document that an undo may still bring back uses it. */
  readonly inTrash: boolean;
}

/** How a replacement or restore changed the size of an image that documents show. */
export interface SizeChange {
  /** The width before, or `null` if it was no image. */
  readonly width: number | null;
  /** The height before, or `null`. */
  readonly height: number | null;
  /** The width now, or `null` if it is no image now. */
  readonly newWidth: number | null;
  /** The height now, or `null`. */
  readonly newHeight: number | null;
  /** The documents the person sees that show the file's current revision; empty when they see none of them. */
  readonly documents: readonly ReferencingDocument[];
}

/** The problem type of a deletion refused because documents use a file it would delete. */
export const FILE_IN_USE = "urn:parison:problem:file-in-use";

/**
 * Reads the files a deletion was refused for because documents use them.
 *
 * @example
 * ```ts
 * deleteFile(projectId, file.id, file.version).catch((reason: unknown) => {
 *   const blocked = filesInUse(reason);   // [{ name: "forest.png", documents: [...] }] or null
 * });
 * ```
 *
 * @param reason - what a deletion failed with
 * @returns the files, each with the documents the person sees that use it, or `null` for any other failure and for a
 *   refusal that names no file, which is then worded like any other failure
 */
export function filesInUse(reason: unknown): readonly FileInUse[] | null {
  if (!(reason instanceof ApiError) || reason.type !== FILE_IN_USE) {
    return null;
  }
  const files = (reason.body as { files?: unknown } | undefined)?.files;
  return Array.isArray(files) && files.length > 0 ? (files as FileInUse[]) : null;
}

/**
 * Reads where a file is used.
 *
 * @param projectId - the project
 * @param fileId - the file
 * @param signal - aborts the request
 * @returns the uses, as far as the person may know them
 * @throws `ApiError` with 404 if the file does not exist or the person does not see it
 */
export function getFileUses(projectId: string, fileId: string, signal?: AbortSignal): Promise<FileUses> {
  return request("GET", `${filesKey(projectId)}/${fileId}/uses`, undefined, signal);
}

/**
 * Makes an earlier revision of a file the one it shows, as a new revision.
 *
 * @param projectId - the project
 * @param fileId - the file
 * @param revision - the revision to restore
 * @param version - the version the client read
 * @returns the file as it is now, with {@link ProjectFile.sizeChange} as for a replacement
 * @throws `ApiError` with 409 `version-conflict` if the file changed meanwhile
 */
export function restoreFileRevision(projectId: string, fileId: string, revision: number, version: number): Promise<ProjectFile> {
  return request("POST", `${filesKey(projectId)}/${fileId}/revisions/${revision}/restore`, { version });
}

/** The sizes the server makes previews in, as the longest side in pixels. */
export type PreviewSize = 64 | 256;

/**
 * Returns the cache key and address of a project's files.
 *
 * @param projectId - the project
 * @returns the address of the list
 */
export function filesKey(projectId: string): string {
  return `/api/v1/projects/${projectId}/assets`;
}

/**
 * Lists the files a person sees in a project.
 *
 * @param projectId - the project
 * @returns the files in id order
 */
export function getFiles(projectId: string): Promise<ProjectFile[]> {
  return request("GET", filesKey(projectId));
}

/** One revision of a file. */
export interface FileRevision {
  /** Its number, from 1. */
  readonly number: number;
  /** Whether the file shows it now. */
  readonly current: boolean;
  /** Its size in bytes. */
  readonly size: number;
  /** What its bytes are. */
  readonly mediaType: string;
  /** The image's width in pixels, or `null` for no image. */
  readonly width: number | null;
  /** The image's height in pixels, or `null`. */
  readonly height: number | null;
  /** The image's frames, or `null`. */
  readonly frames: number | null;
  /** The sound's length in milliseconds, or `null`. */
  readonly durationMs: number | null;
  /** The name of the file it was made from, as it was uploaded. */
  readonly originalName: string;
  /** When it was added. */
  readonly createdAt: string;
  /** Who added it, or `null` if the account no longer exists. */
  readonly createdBy: UserReference | null;
  /** The earliest revision with exactly the same content, as after a restore; `null` when this one is the first. */
  readonly sameAs: number | null;
}

/** The extensions that name each type the server shows or plays, the one to add first. */
const EXTENSIONS: Readonly<Record<string, readonly [string, ...string[]]>> = {
  "image/png": ["png"],
  "image/jpeg": ["jpg", "jpeg"],
  "image/gif": ["gif"],
  "image/webp": ["webp"],
  "audio/wav": ["wav", "wave"],
  "audio/ogg": ["ogg", "oga", "opus"],
  "audio/mpeg": ["mp3"],
};

/**
 * Returns the name to save a revision under: the file's name, with the extension of the revision's own type where it
 * is an image or a sound of another type, so a saved file opens as what it is.
 *
 * @example
 * ```ts
 * downloadName("hero.png", "image/png"); // "hero.png"
 * downloadName("hero.png", "image/webp"); // "hero.webp"
 * downloadName("notes.txt", "application/octet-stream"); // "notes.txt"
 * ```
 *
 * @param name - the file's name
 * @param mediaType - the revision's media type
 * @returns the name
 */
export function downloadName(name: string, mediaType: string): string {
  const extensions = EXTENSIONS[mediaType];
  if (extensions === undefined) {
    return name;
  }
  const dot = name.lastIndexOf(".");
  const own = dot > 0 ? name.slice(dot + 1).toLowerCase() : "";
  if (extensions.includes(own)) {
    return name;
  }
  return `${dot > 0 ? name.slice(0, dot) : name}.${extensions[0]}`;
}

/**
 * Returns the cache key and address of a file's revisions.
 *
 * @param projectId - the project
 * @param fileId - the file
 * @returns the address
 */
export function revisionsKey(projectId: string, fileId: string): string {
  return `${filesKey(projectId)}/${fileId}/revisions`;
}

/**
 * Lists a file's revisions, newest first.
 *
 * @param projectId - the project
 * @param fileId - the file
 * @returns the revisions
 * @throws `ApiError` with 404 if the file does not exist or the person does not see it
 */
export function getFileRevisions(projectId: string, fileId: string): Promise<FileRevision[]> {
  return request("GET", revisionsKey(projectId, fileId));
}

/**
 * Returns the address of any revision's preview.
 *
 * @param projectId - the project
 * @param fileId - the file
 * @param revision - the revision
 * @param size - the preview's longest side
 * @returns the address
 */
export function revisionPreview(projectId: string, fileId: string, revision: number, size: PreviewSize): string {
  return `${filesKey(projectId)}/${fileId}/revisions/${revision}/preview?size=${size}`;
}

/**
 * Uploads files into one folder, all of them or none, reporting how far the bytes have gone.
 *
 * @remarks
 * One file goes to the single upload, which can give it another name; several go to the upload of many, which keeps
 * their names and names the refused file in the problem's `file` member.
 *
 * @param projectId - the project
 * @param files - the files, at least one and at most 2,000
 * @param folder - the folder, or `null` for the top
 * @param onProgress - called as the bytes go
 * @param name - the name to give a single file
 * @param signal - aborts the upload
 * @returns the new files, in the order given
 * @throws `ApiError` with 403, 404, 409 `name-taken`, 413 `file-too-large`, or 422 for a refused image, name or path
 */
export async function uploadFiles(
  projectId: string,
  files: readonly File[],
  folder: string | null,
  onProgress: (progress: UploadProgress) => void,
  name?: string,
  signal?: AbortSignal,
): Promise<ProjectFile[]> {
  const data = new FormData();
  if (files.length === 1 && files[0] !== undefined) {
    data.append("file", files[0], files[0].name);
    if (name !== undefined) {
      data.append("name", name);
    }
  } else {
    for (const file of files) {
      data.append("files", file, file.name);
    }
  }
  const query = folder === null ? "" : `?${new URLSearchParams({ folder }).toString()}`;
  if (files.length === 1) {
    return [await uploadFormWithProgress<ProjectFile>(`${filesKey(projectId)}${query}`, data, onProgress, signal)];
  }
  return uploadFormWithProgress<ProjectFile[]>(`${filesKey(projectId)}/many${query}`, data, onProgress, signal);
}

/**
 * Names the file an upload of several files was refused for.
 *
 * @param reason - what the upload failed with
 * @returns the file's name, or `null` when the refusal names none
 */
export function refusedFileName(reason: unknown): string | null {
  if (!(reason instanceof ApiError)) {
    return null;
  }
  const file = (reason.body as { file?: unknown } | undefined)?.file;
  return typeof file === "string" ? file : null;
}

/**
 * Reads many images at once, at most 500, and takes the answer apart.
 *
 * @param projectId - the project
 * @param items - the files, each at a revision
 * @param preview - the preview size, or `null` for the originals
 * @param signal - aborts the read
 * @returns the files that came and those left out
 * @throws `ApiError` with 422 for more than 500 files or a size the server does not offer
 */
export async function readFileBatch(
  projectId: string,
  items: readonly { readonly id: string; readonly revision: number }[],
  preview: PreviewSize | null,
  signal?: AbortSignal,
): Promise<FileBatch> {
  const sender = requestWriter();
  const response = await fetch(`${filesKey(projectId)}/batch`, {
    method: "POST",
    credentials: "same-origin",
    signal,
    headers: { "Content-Type": "application/json", Accept: "application/octet-stream, application/problem+json", ...sender.headers, ...xsrfHeader() },
    body: JSON.stringify({ files: items.map((item) => ({ id: item.id, revision: item.revision })), preview }),
  });
  if (!response.ok) {
    if (response.status === 401) {
      sender.refused();
    }
    throw new ApiError(response.status, response.statusText, null);
  }
  return parseFileBatch(await response.arrayBuffer());
}

/**
 * Returns the CSRF header for a changing request made with `fetch` directly.
 *
 * @returns the header, or none before the server issued a token
 */
function xsrfHeader(): Record<string, string> {
  const token = csrfToken();
  return token === null ? {} : { "X-XSRF-TOKEN": token };
}

/**
 * Returns the address of a revision's content: an image the server checked inline, anything else as a download.
 *
 * @param projectId - the project
 * @param file - the file
 * @param revision - the revision; the current one when left out
 * @returns the address
 */
export function fileContent(projectId: string, file: Pick<ProjectFile, "id" | "revision">, revision: number = file.revision): string {
  return `${filesKey(projectId)}/${file.id}/revisions/${revision}/content`;
}

/**
 * Returns the address of a revision's preview: a PNG that fits the size, or the image itself where it is no larger.
 *
 * @param projectId - the project
 * @param file - the file, an image
 * @param size - the preview's longest side
 * @returns the address
 */
export function filePreview(projectId: string, file: Pick<ProjectFile, "id" | "revision">, size: PreviewSize): string {
  return `${filesKey(projectId)}/${file.id}/revisions/${file.revision}/preview?size=${size}`;
}

/**
 * Tells whether a file is an image the server checked, so it can be shown and previewed.
 *
 * @param file - the file
 * @returns `true` for PNG, JPEG, GIF and WebP
 */
export function isImage(file: Pick<ProjectFile, "width">): boolean {
  return file.width !== null;
}

/**
 * Tells whether a file is a sound the server checked, so it can be played.
 *
 * @param file - the file
 * @returns `true` for WAV, Ogg and MP3
 */
export function isSound(file: Pick<ProjectFile, "durationMs">): boolean {
  return file.durationMs !== null;
}

/**
 * Replaces a file's content with a new revision; the file keeps its id, name and folder.
 *
 * @param projectId - the project
 * @param fileId - the file
 * @param content - the new content
 * @param version - the version the client read
 * @returns the file as it is now
 * @throws `ApiError` with 409 `version-conflict` if the file changed meanwhile, 413 `file-too-large`, or 422
 *   `image-too-large`, `image-invalid` or `image-polyglot` for an image the server refuses,
 *   or `sound-too-long` for a sound over the limit
 */
export function replaceFile(projectId: string, fileId: string, content: File, version: number): Promise<ProjectFile> {
  const data = new FormData();
  data.append("file", content, content.name);
  data.append("version", String(version));
  return uploadForm(`${filesKey(projectId)}/${fileId}/revisions`, data);
}

/**
 * Renames a file, moves it into another folder, or both.
 *
 * @param projectId - the project
 * @param fileId - the file
 * @param change - the new name with its extension, and the folder to move into (`null` for the top); leave a part out
 *   to keep it
 * @param version - the version the client read
 * @returns the file as it is now
 * @throws `ApiError` with 409 `version-conflict` if the file changed meanwhile, `name-taken` if the name is used
 *   in the folder, or 422 `path-limit` if the new place breaks the project's limits
 */
export function changeFile(
  projectId: string,
  fileId: string,
  change: { readonly name?: string; readonly folder?: string | null },
  version: number,
): Promise<ProjectFile> {
  return request("PATCH", `${filesKey(projectId)}/${fileId}`, { ...change, version });
}

/**
 * Deletes a file with all its revisions for good; the next export no longer carries it.
 *
 * @param projectId - the project
 * @param fileId - the file
 * @param version - the version the client read
 * @param force - delete it even if documents use it; only owners and administrators may
 * @returns when the file is gone
 * @throws `ApiError` with 409 `version-conflict` if the file changed meanwhile, or `file-in-use` if documents use it
 *   and `force` is not set (read it with {@link filesInUse})
 */
export function deleteFile(projectId: string, fileId: string, version: number, force: boolean = false): Promise<void> {
  return request("DELETE", `${filesKey(projectId)}/${fileId}?${new URLSearchParams({ version: String(version), force: String(force) }).toString()}`);
}
