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
 * The folder tree of a project: its folders, their changes, access per folder and the limits on exported paths.
 *
 * @remarks
 * Folders hold documents of any module. A document names its folder in {@link DocumentSummary.folder}; the tree
 * lists the folders the person sees, so the explorer builds its rows from both lists. A folder or document the person
 * may not see is missing from both and answers 404 like one that does not exist.
 *
 * Every change carries the version it was based on; an outdated one fails with `409` and the problem type
 * `urn:parison:problem:version-conflict`. A taken name fails with `urn:parison:problem:name-taken`, a change beyond
 * the limits with `urn:parison:problem:path-limit`, and a folder moved into itself with
 * `urn:parison:problem:move-cycle`.
 *
 * @packageDocumentation
 */

import { ApiError, request } from "./client.ts";
import type { DocumentSummary, UserReference } from "./types.ts";

/** A folder of a project's tree. */
export interface Folder {
  /** The folder id; it never changes. */
  readonly id: string;
  /** The folder it sits in; `null` at the top of the project. */
  readonly parent: string | null;
  /** The name people see. */
  readonly name: string;
  /** The version to send with a change. */
  readonly version: number;
  /** Whether only chosen teams and people, and the project's owners and administrators, see it and what is below. */
  readonly viewRestricted: boolean;
  /** Whether only chosen teams and people, and the project's owners and administrators, change it. */
  readonly changeRestricted: boolean;
  /** Whether the person may create, change, move and delete things in this folder. */
  readonly canChange: boolean;
}

/** The limits that keep a project's export usable on Windows. */
export interface PathLimits {
  /** How deep folders may be nested; a folder at the top has depth 1. */
  readonly maxDepth: number;
  /** How many characters an exported path may have: its escaped folders and name joined by `/`. */
  readonly maxLength: number;
  /** Whether the project lifted the limits; then nothing is refused and an export may fail on Windows. */
  readonly lifted: boolean;
  /** When the limits were lifted, as an ISO 8601 instant; `null` while they apply. */
  readonly liftedAt: string | null;
  /** Who lifted them; `null` while they apply or if the account was removed. */
  readonly liftedBy: UserReference | null;
}

/** The folders of a project a person sees: `GET /api/v1/projects/{p}/folders`. */
export interface FolderTree {
  /** The folders, in id order; a hidden folder is left out with everything below it. */
  readonly folders: readonly Folder[];
  /** Whether the person may create and change things at the top of the project. */
  readonly canChange: boolean;
  /** The limits on exported paths. */
  readonly limits: PathLimits;
}

/** How much a folder holds, counting everything below it, as far as the person sees it. */
export interface FolderContents {
  /** How many documents are in the folder and its subfolders. */
  readonly documents: number;
  /** How many folders are below it. */
  readonly folders: number;
  /** How many files (files brought in as they are, which no module reads) are in the folder and below it. */
  readonly files: number;
}

/** What happens to the contents of a deleted folder. */
export type FolderDeleteMode = "KEEP" | "EVERYTHING";

/** A folder or document a deletion renamed because its name was taken where it moved. */
export interface RenamedEntry {
  /** The id of the folder or document. */
  readonly id: string;
  /** Whether it is a folder; `false` for a document. */
  readonly folder: boolean;
  /** The name before. */
  readonly name: string;
  /** The name now, with a number added, such as `Harbor (2)`. */
  readonly renamed: string;
}

/** What a folder deletion did. */
export interface FolderDeleted {
  /** The id that undoes the deletion with {@link undoFolderDeletion}, for a day. */
  readonly deletion: string;
  /** What happened to the contents. */
  readonly mode: FolderDeleteMode;
  /** How many documents moved up (`KEEP`) or were deleted (`EVERYTHING`). */
  readonly documents: number;
  /** How many folders moved up or were deleted, not counting the deleted folder itself. */
  readonly folders: number;
  /** What was renamed when it moved up; empty for `EVERYTHING`. */
  readonly renamed: readonly RenamedEntry[];
  /** How many more things were renamed when they moved up and are not listed, because the person does not see them. */
  readonly notListed: number;
}

/** Something a deletion moved up that its undo left as it was changed since. */
export interface RestoreKept {
  /** The id of the folder, document or file. */
  readonly id: string;
  /** What it is. */
  readonly entry: "folder" | "document" | "file";
  /** Its name now. */
  readonly name: string;
  /** `RENAMED`: it moved back but keeps the name it was given since; `MOVED`: it was moved elsewhere, by a person or another deletion, and stays there. */
  readonly why: "RENAMED" | "MOVED";
}

/** The folder an undo brought back. */
export interface FolderRestored {
  /** The folder, with its id and access as before. */
  readonly folder: Folder;
  /** How many documents came back or moved back into it. */
  readonly documents: number;
  /** Whether it came back with a number added to its name, because the name was taken meanwhile. */
  readonly renamed: boolean;
  /** What the deletion moved up and was renamed or moved elsewhere since; the undo kept those changes. Only what the person sees. */
  readonly kept: readonly RestoreKept[];
  /** How many more things the deletion moved up were changed since and are not listed, because the person does not see them or they are gone. */
  readonly notListed: number;
}

/** A team an access rule names. */
export interface FolderTeam {
  /** The team id. */
  readonly id: string;
  /** The team's name. */
  readonly name: string;
}

/** Who is admitted to see, or to change, a folder and everything below it. */
export interface FolderRestriction {
  /** Whether only the named teams and people, and owners and administrators, are admitted. */
  readonly restricted: boolean;
  /** The teams admitted. */
  readonly teams: readonly FolderTeam[];
  /** The people admitted. */
  readonly people: readonly UserReference[];
}

/** Who sees and who changes a folder: `GET /api/v1/projects/{p}/folders/{f}/access`, for owners and administrators. */
export interface FolderAccess {
  /** The folder, with the version to send with a change of its access. */
  readonly folder: Folder;
  /** Who sees it. */
  readonly view: FolderRestriction;
  /** Who changes what is in it; someone who may not see it cannot change it either. */
  readonly change: FolderRestriction;
  /** The folders above that restrict this one too, nearest first. */
  readonly inherited: readonly Folder[];
}

/** One side of a folder's access in a request. */
export interface FolderRestrictionRequest {
  /** Whether only the named teams and people are admitted; `false` ignores the lists. */
  readonly restricted: boolean;
  /** The ids of teams with a role in the project. */
  readonly teams?: readonly string[];
  /** The usernames of people who reach the project. */
  readonly people?: readonly string[];
}

/** Which limit on exported paths something breaks: nested too deep, or a path too long. */
export type PathProblemKind = "too-deep" | "too-long";

/** A folder, document or file whose exported path breaks a limit. */
export interface PathViolation {
  /** The id of the folder, document or file. */
  readonly id: string;
  /** Whether it is a folder; `false` for a document or a file. */
  readonly folder: boolean;
  /** What it is. */
  readonly entry: "folder" | "document" | "file";
  /** Its name. */
  readonly name: string;
  /** The folders it sits in, for people, joined by ` › `; empty at the top. */
  readonly location: string;
  /** Its exported path. */
  readonly path: string;
  /** Which limit it breaks, in English words, for logs; show {@link PathViolation.kind} instead. */
  readonly problem: string;
  /** Which limit it breaks. */
  readonly kind: PathProblemKind;
  /** The measured depth in folders or length in characters. */
  readonly value: number;
  /** The limit {@link PathViolation.value} breaks. */
  readonly limit: number;
}

/** A place beyond the limits, as a `path-limit` refusal lists it. */
export interface PathLimitPlace {
  /** The exported path: the escaped names joined by `/`. */
  readonly path: string;
  /** Which limit it breaks. */
  readonly kind: PathProblemKind;
  /** The measured depth in folders or length in characters. */
  readonly value: number;
  /** The limit {@link PathLimitPlace.value} breaks. */
  readonly limit: number;
}

/** The places a `path-limit` refusal lists. */
export interface PathLimitRefusal {
  /** The places beyond the limits, sorted by path, at most 20. */
  readonly places: readonly PathLimitPlace[];
  /** How many places the refusal leaves out of {@link PathLimitRefusal.places}. */
  readonly more: number;
}

/** The problem type of a refusal beyond the limits on exported paths. */
export const PATH_LIMIT_TYPE = "urn:parison:problem:path-limit";

/**
 * Reads the places out of a `path-limit` refusal, from the problem document's `places` and `more` members.
 *
 * @example
 * ```ts
 * exportProject(id, formats).catch((reason) => {
 *   const refusal = pathLimitRefusal(reason); // { places: [{ path: "L1/…/L13", kind: "too-deep", … }], more: 0 }
 * });
 * ```
 *
 * @param error - what a request failed with
 * @returns the places, or `null` when the error is no `path-limit` refusal that lists places
 */
export function pathLimitRefusal(error: unknown): PathLimitRefusal | null {
  if (!(error instanceof ApiError) || error.type !== PATH_LIMIT_TYPE || typeof error.body !== "object" || error.body === null) {
    return null;
  }
  const { places, more } = error.body as { places?: unknown; more?: unknown };
  if (!Array.isArray(places)) {
    return null;
  }
  return { places: places.filter(isPlace), more: typeof more === "number" ? more : 0 };
}

/**
 * Tells whether a value is a well-formed place of a `path-limit` refusal.
 *
 * @param value - a value from the refusal's body
 * @returns whether it has a path, a known kind and numbers
 */
function isPlace(value: unknown): value is PathLimitPlace {
  if (typeof value !== "object" || value === null) {
    return false;
  }
  const { path, kind, value: measured, limit } = value as Record<string, unknown>;
  return typeof path === "string" && (kind === "too-deep" || kind === "too-long") && typeof measured === "number" && typeof limit === "number";
}

/** The cache keys of the folder resources. */
export const folderKeys = {
  /**
   * The folder tree of a project.
   *
   * @param projectId - the project id
   * @returns the key
   */
  tree: (projectId: string): string => `/api/v1/projects/${projectId}/folders`,
  /**
   * The access of one folder.
   *
   * @param projectId - the project id
   * @param folderId - the folder id
   * @returns the key
   */
  access: (projectId: string, folderId: string): string => `/api/v1/projects/${projectId}/folders/${folderId}/access`,
  /**
   * The path limits of a project.
   *
   * @param projectId - the project id
   * @returns the key
   */
  limits: (projectId: string): string => `/api/v1/projects/${projectId}/path-limits`,
} as const;

/**
 * Lists the folders a person sees.
 *
 * @param projectId - the project id
 * @param signal - aborts the request
 * @returns the tree
 */
export function getFolders(projectId: string, signal?: AbortSignal): Promise<FolderTree> {
  return request("GET", folderKeys.tree(projectId), undefined, signal);
}

/**
 * Creates an empty folder.
 *
 * @param projectId - the project id
 * @param parent - the folder to create it in, `null` for the top
 * @param name - the name, unique in its folder ignoring case
 * @returns the new folder
 */
export function createFolder(projectId: string, parent: string | null, name: string): Promise<Folder> {
  return request("POST", folderKeys.tree(projectId), { parent, name });
}

/**
 * Renames a folder, moves it, or both, as one change.
 *
 * @example
 * ```ts
 * const moved = await changeFolder(projectId, harbor.id, { parent: shared.id }, harbor.version);
 * // Undo: move it back with the new version.
 * await changeFolder(projectId, harbor.id, { parent: harbor.parent }, moved.version);
 * ```
 *
 * @param projectId - the project id
 * @param folderId - the folder id
 * @param change - the new name, the new parent (`null` for the top), or both; a missing key leaves it as it is
 * @param version - the version the change is based on
 * @returns the folder after the change
 */
export function changeFolder(
  projectId: string,
  folderId: string,
  change: { readonly name?: string; readonly parent?: string | null },
  version: number,
): Promise<Folder> {
  return request("PATCH", `${folderKeys.tree(projectId)}/${folderId}`, { ...change, version });
}

/**
 * Counts what a folder holds, for the question before a deletion.
 *
 * @param projectId - the project id
 * @param folderId - the folder id
 * @param signal - aborts the request
 * @returns the counts
 */
export function getFolderContents(projectId: string, folderId: string, signal?: AbortSignal): Promise<FolderContents> {
  return request("GET", `${folderKeys.tree(projectId)}/${folderId}/contents`, undefined, signal);
}

/**
 * Deletes a folder.
 *
 * @param projectId - the project id
 * @param folderId - the folder id
 * @param mode - `KEEP` moves the contents to the folder above; `EVERYTHING` deletes them too
 * @param version - the folder's version the person saw
 * @param force - with `EVERYTHING`, delete files inside that documents outside use; only owners and administrators
 *   may
 * @returns what happened, with the id that undoes it
 * @throws `ApiError` with 409 `file-in-use` when, with `EVERYTHING`, documents outside the folder use a file inside it
 *   and `force` is not set
 */
export function deleteFolder(projectId: string, folderId: string, mode: FolderDeleteMode, version: number, force: boolean = false): Promise<FolderDeleted> {
  const query = new URLSearchParams({ mode, version: String(version), force: String(force) });
  return request("DELETE", `${folderKeys.tree(projectId)}/${folderId}?${query.toString()}`);
}

/**
 * Undoes a folder deletion, once, within a day.
 *
 * @param projectId - the project id
 * @param deletion - the id from {@link FolderDeleted.deletion}
 * @returns the folder, back again
 */
export function undoFolderDeletion(projectId: string, deletion: string): Promise<FolderRestored> {
  return request("POST", `${folderKeys.tree(projectId)}/deletions/${deletion}/undo`);
}

/**
 * Returns who sees and who changes a folder; for owners and administrators of the project.
 *
 * @param projectId - the project id
 * @param folderId - the folder id
 * @param signal - aborts the request
 * @returns the access
 */
export function getFolderAccess(projectId: string, folderId: string, signal?: AbortSignal): Promise<FolderAccess> {
  return request("GET", folderKeys.access(projectId, folderId), undefined, signal);
}

/**
 * Sets who sees and who changes a folder and everything below it; for owners and administrators of the project.
 *
 * @param projectId - the project id
 * @param folderId - the folder id
 * @param access - who sees it and who changes it; a missing side is open
 * @param version - the folder's version the person saw
 * @returns the access after the change
 */
export function setFolderAccess(
  projectId: string,
  folderId: string,
  access: { readonly view?: FolderRestrictionRequest; readonly change?: FolderRestrictionRequest },
  version: number,
): Promise<FolderAccess> {
  return request("PUT", folderKeys.access(projectId, folderId), { ...access, version });
}

/**
 * Returns a project's limits on exported paths.
 *
 * @param projectId - the project id
 * @param signal - aborts the request
 * @returns the limits
 */
export function getPathLimits(projectId: string, signal?: AbortSignal): Promise<PathLimits> {
  return request("GET", folderKeys.limits(projectId), undefined, signal);
}

/**
 * Lifts the limits, after the person confirmed that an export may then fail on Windows, or makes them apply again,
 * which the server refuses while {@link getPathViolations} lists anything.
 *
 * @param projectId - the project id
 * @param lifted - whether to lift them
 * @param acknowledged - the person's confirmation; needed to lift them
 * @returns the limits after the change
 */
export function setPathLimits(projectId: string, lifted: boolean, acknowledged: boolean): Promise<PathLimits> {
  return request("PUT", folderKeys.limits(projectId), { lifted, acknowledged });
}

/**
 * Lists the folders and documents the person sees whose exported path breaks a limit.
 *
 * @param projectId - the project id
 * @param signal - aborts the request
 * @returns the violations, ordered by path
 */
export function getPathViolations(projectId: string, signal?: AbortSignal): Promise<PathViolation[]> {
  return request("GET", `${folderKeys.limits(projectId)}/violations`, undefined, signal);
}

/**
 * Renames a document, moves it into another folder, or both, as one change.
 *
 * @param projectId - the project id
 * @param documentId - the document id
 * @param change - the new name, the new folder (`null` for the top), or both; a missing key leaves it as it is
 * @param version - the version the change is based on
 * @returns the document after the change
 */
export function changeDocument(
  projectId: string,
  documentId: string,
  change: { readonly name?: string; readonly folder?: string | null },
  version: number,
): Promise<DocumentSummary> {
  return request("PATCH", `/api/v1/projects/${projectId}/documents/${documentId}`, { ...change, version });
}
