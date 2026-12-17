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
 * Typed functions for the endpoints of the Parison REST API the shell uses, and the cache keys of their answers.
 *
 * @remarks
 * Every key in {@link keys} is the path of the resource, so invalidating a prefix such as `/api/v1/projects/<id>`
 * refreshes everything below that project.
 *
 * @packageDocumentation
 */

import { ApiError, download, request, upload, type DownloadedFile } from "@/api/client";
import { rememberModuleNames } from "@/lib/moduleNames";
import type {
  ActivityGroup,
  DailyActivity,
  DocumentChange,
  ExportProfile,
  ExportRecord,
  DocumentSummary,
  DocumentWithContent,
  ImportResult,
  LocalizedText,
  ModuleInfo,
  ModuleName,
  ModulePlan,
  ModulesEnabled,
  NewUser,
  SetupResult,
  Project,
  ProjectMember,
  RecentDocument,
  Role,
  SetupStatus,
  SystemInfo,
  PersonToAdd,
} from "@/api/types";

/**
 * The cache keys of the resources the shell reads.
 */
export const keys = {
  /** The running server. */
  system: "/api/v1/system",
  /** The installed modules. */
  modules: "/api/v1/modules",
  /** The name of every module the server has loaded, installed now or not. */
  moduleNames: "/api/v1/modules/names",
  /** The projects the user can see. */
  projects: "/api/v1/projects",
  /**
   * One project.
   *
   * @param id - the project id
   * @returns the key
   */
  project: (id: string): string => `/api/v1/projects/${id}`,
  /**
   * The members of a project.
   *
   * @param id - the project id
   * @returns the key
   */
  members: (id: string): string => `/api/v1/projects/${id}/members`,
  /**
   * The documents of a project.
   *
   * @param id - the project id
   * @returns the key
   */
  documents: (id: string): string => `/api/v1/projects/${id}/documents`,
  /**
   * The export settings of a project.
   *
   * @param id - the project id
   * @returns the key
   */
  exportProfile: (id: string): string => `/api/v1/projects/${id}/export-profile`,
  exportRefusals: (id: string): string => `/api/v1/projects/${id}/export-refusals`,
  /**
   * One document with its content.
   *
   * @param id - the project id
   * @param documentId - the document id
   * @returns the key
   */
  document: (id: string, documentId: string): string => `/api/v1/projects/${id}/documents/${documentId}`,
  /** The documents the user recently opened or changed. */
  recentDocuments: "/api/v1/me/recent-documents",
  /** The latest changes to documents, across the projects the user can see. */
  changes: "/api/v1/changes",
  /** The latest exports of the projects the user can see. */
  exports: "/api/v1/exports",
  /** Changes per day. */
  dailyActivity: "/api/v1/activity/daily",
} as const;

/**
 * Describes the running server.
 *
 * @param signal - aborts the request
 * @returns the product name and version
 */
export function getSystem(signal?: AbortSignal): Promise<SystemInfo> {
  return request("GET", keys.system, undefined, signal);
}

/**
 * Tells whether the server still waits for its first administrator.
 *
 * @param signal - aborts the request
 * @returns the setup status
 */
export function getSetup(signal?: AbortSignal): Promise<SetupStatus> {
  return request("GET", "/api/v1/setup", undefined, signal);
}

/**
 * Creates the first administrator; only possible while no account exists.
 *
 * @param user - the new account and the server's public address
 * @returns the created account and the recovery command
 */
export function completeSetup(user: NewUser): Promise<SetupResult> {
  return request("POST", "/api/v1/setup", user);
}


/**
 * Logs out.
 *
 * @remarks
 * The server answers `204`, or `200` with the address of the provider the person signed in through when its
 * administrator chose to sign out there too; the browser then goes to that address.
 *
 * A session that ended meanwhile, or that is somebody else's after a sign-in in another tab, counts as signed out.
 *
 * @returns the address to sign out of the provider at, or `null` when the session is closed and nothing follows
 */
export async function logOut(): Promise<string | null> {
  try {
    const answer = await request<{ providerLogoutUrl?: string } | undefined>("DELETE", "/api/v1/session");
    return typeof answer?.providerLogoutUrl === "string" ? answer.providerLogoutUrl : null;
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) {
      return null;
    }
    throw error;
  }
}

/**
 * Lists the installed modules, and remembers the name of every module the server has loaded with
 * {@link rememberModuleNames}.
 *
 * @remarks
 * Both answers are awaited together, so whoever renders the modules can already name a module that is no longer
 * installed. The names are a fallback only: when they cannot be read, the modules are returned all the same.
 *
 * @param signal - aborts the request
 * @returns the modules
 */
export async function getModules(signal?: AbortSignal): Promise<ModuleInfo[]> {
  const [modules] = await Promise.all([
    request<ModuleInfo[]>("GET", keys.modules, undefined, signal),
    getModuleNames(signal).then(rememberModuleNames, () => undefined),
  ]);
  return modules;
}

/**
 * Lists the name of every module the server has loaded, installed now or not.
 *
 * @param signal - aborts the request
 * @returns the names
 */
export function getModuleNames(signal?: AbortSignal): Promise<ModuleName[]> {
  return request("GET", keys.moduleNames, undefined, signal);
}

/**
 * Lists the projects the user can see.
 *
 * @param signal - aborts the request
 * @returns the projects
 */
export function getProjects(signal?: AbortSignal): Promise<Project[]> {
  return request("GET", keys.projects, undefined, signal);
}

/**
 * Creates a project owned by the user, or one that belongs to an organization the user owns.
 *
 * @param name - the project name
 * @param organization - the short name of the organization, or left out for a personal project
 * @returns the project
 */
export function createProject(name: string, organization?: string): Promise<Project> {
  return request("POST", keys.projects, organization === undefined ? { name } : { name, organization });
}

/**
 * Gives a project to an organization the user owns, or back to the people who own it.
 *
 * @param id - the project id
 * @param organization - the short name of the organization, or `null` to give it back to people, which makes the user
 *   one of its owners
 * @param version - the version the change is based on
 * @returns the project where it now belongs
 */
export function moveProject(id: string, organization: string | null, version: number): Promise<Project> {
  return request("PUT", `${keys.project(id)}/organization`, { organization, version });
}

/**
 * Reads one project.
 *
 * @param id - the project id
 * @param signal - aborts the request
 * @returns the project
 */
export function getProject(id: string, signal?: AbortSignal): Promise<Project> {
  return request("GET", keys.project(id), undefined, signal);
}

/**
 * Enables a module in a project.
 *
 * @param id - the project id
 * @param module - the module id
 * @returns when the module is enabled
 */
export async function enableModule(id: string, module: string): Promise<void> {
  await request("PUT", `${keys.project(id)}/modules/${encodeURIComponent(module)}`);
}

/**
 * Describes what turning a module on would do, without doing it: the modules that go on with it and why, and the
 * documents it creates, with their names and folder.
 *
 * @param id - the project id
 * @param module - the module id
 * @param folder - the folder created documents would go into; `null` for the top of the project
 * @param signal - aborts the request
 * @returns the plan; empty lists if the project uses the module already
 */
export function getEnablePlan(id: string, module: string, folder: string | null, signal?: AbortSignal): Promise<ModulePlan> {
  const query = folder === null ? "" : `?folder=${encodeURIComponent(folder)}`;
  return request("GET", `${keys.project(id)}/modules/${encodeURIComponent(module)}/plan${query}`, undefined, signal);
}

/**
 * Turns a module on with the modules it needs and creates the documents its plan lists, in one change.
 *
 * @remarks
 * Does exactly what {@link getEnablePlan} answered for the same folder, unless the project changed in between; refused
 * as a whole if a step fails.
 *
 * @param id - the project id
 * @param module - the module id
 * @param folder - the folder created documents go into; `null` for the top of the project
 * @returns what happened: the modules turned on and the documents created
 */
export function enableModuleWithPlan(id: string, module: string, folder: string | null): Promise<ModulesEnabled> {
  return request("POST", `${keys.project(id)}/modules/${encodeURIComponent(module)}/enable`, { folder });
}

/**
 * Disables a module in a project; refused while another enabled module requires it. Its documents stay, read only.
 *
 * @param id - the project id
 * @param module - the module id
 * @returns when the module is disabled
 */
export function disableModule(id: string, module: string): Promise<void> {
  return request("DELETE", `${keys.project(id)}/modules/${encodeURIComponent(module)}`);
}

/**
 * Lists the members of a project.
 *
 * @param id - the project id
 * @param signal - aborts the request
 * @returns the members
 */
export function getMembers(id: string, signal?: AbortSignal): Promise<ProjectMember[]> {
  return request("GET", keys.members(id), undefined, signal);
}

/**
 * Finds the people a project's administrator can add, whose login name or display name contains the query: active
 * accounts, members marked as such, and for the project's owner also invited accounts that have not joined yet.
 *
 * @param id - the project id
 * @param query - at least two characters of a name
 * @param signal - aborts the request
 * @returns at most eight people, by display name, with their login and display names only
 */
export function findPeople(id: string, query: string, signal?: AbortSignal): Promise<PersonToAdd[]> {
  return request("GET", `${keys.project(id)}/people?query=${encodeURIComponent(query)}`, undefined, signal);
}

/**
 * Adds a member to a project or changes the role of one.
 *
 * @param id - the project id
 * @param username - the login name of the member
 * @param role - the role
 * @param suggestion - what the member is suggested to do, activities as `<module id>:<activity id>`; left out to keep
 *   the current suggestion
 * @returns the member
 */
export function setMember(
  id: string,
  username: string,
  role: Role,
  suggestion?: { activities: readonly string[]; language: string | null },
): Promise<ProjectMember> {
  return request("PUT", `${keys.members(id)}/${encodeURIComponent(username)}`, suggestion === undefined ? { role } : { role, suggestion });
}

/**
 * Removes a member from a project.
 *
 * @param id - the project id
 * @param username - the login name of the member
 * @returns when the member is removed
 */
export function removeMember(id: string, username: string): Promise<void> {
  return request("DELETE", `${keys.members(id)}/${encodeURIComponent(username)}`);
}

/**
 * Lists the documents of a project.
 *
 * @param id - the project id
 * @param signal - aborts the request
 * @returns the documents without content
 */
export function getDocuments(id: string, signal?: AbortSignal): Promise<DocumentSummary[]> {
  return request("GET", keys.documents(id), undefined, signal);
}

/**
 * Creates an empty document.
 *
 * @param id - the project id
 * @param module - the module that owns the type
 * @param type - the document type
 * @param name - the document name
 * @param folder - the folder to create it in; `null` or left out for the top of the project
 * @returns the new document
 */
export function createDocument(id: string, module: string, type: string, name: string, folder: string | null = null): Promise<DocumentWithContent> {
  return request("POST", keys.documents(id), { module, type, name, folder });
}

/** The response header of an export that names each contribution it left out, `<contributor> <extension point>`. */
export const SKIPPED_CONTRIBUTION_HEADER = "Parison-Skipped-Contribution";

/**
 * A contribution of another module that an export left out because it failed while the formats wrote.
 */
export interface SkippedContribution {
  /** The id of the module that contributed. */
  readonly contributor: string;
  /** The id of the module whose extension point it contributed to. */
  readonly host: string;
  /** The id of that extension point, `<owner>/<name>@<major>`. */
  readonly point: string;
}

/** The response header of an export that names each format that refused documents, one form-encoded value each. */
export const REFUSED_FORMAT_HEADER = "Parison-Refused-Format";

/** The response header of an export that counts the refused documents its {@link REFUSED_FORMAT_HEADER} leaves out. */
export const REFUSED_OMITTED_HEADER = "Parison-Refused-Format-Omitted";

/**
 * A format that cannot write a document, as its module says before an export.
 */
export interface FormatRefusal {
  /** The document type, `module:type`. */
  readonly type: string;
  /** The refusing format's name. */
  readonly format: string;
  /** The module that contributes the format, or `null` for one of the type's own module. */
  readonly contributor: string | null;
  /** The document's id. */
  readonly document: string;
  /** The document's name. */
  readonly name: string;
  /** Why the format cannot write the document, in the module's words and their translations. */
  readonly reason: LocalizedText;
  /** Another format of the type that writes the document, or `null`. */
  readonly instead: string | null;
}

/**
 * A format an export left out for some documents because it refused them, for one reason.
 */
export interface RefusedFormat {
  /** The document type, `module:type`. */
  readonly type: string;
  /** The refusing format's name. */
  readonly format: string;
  /** The number of documents it refused for this reason. */
  readonly count: number;
  /** The ids of up to ten of those documents. */
  readonly documents: readonly string[];
  /** Why, in the module's words and their translations. */
  readonly reason: LocalizedText;
  /** Another format of the type that writes the documents, or `null`. */
  readonly instead: string | null;
}

/**
 * An exported project archive.
 */
export interface ExportedArchive extends DownloadedFile {
  /** What the format files are missing because a contribution failed; empty when nothing is. */
  readonly skipped: readonly SkippedContribution[];
  /** The formats that refused documents and wrote no files for them; empty when every format wrote everything. */
  readonly refused: readonly RefusedFormat[];
  /** The refused documents {@link ExportedArchive.refused} does not list. */
  readonly refusedOmitted: number;
}

/**
 * Reads the refused formats from an export's header.
 *
 * @remarks
 * Each value is form-encoded, so it holds neither a comma nor a space, and fetch's joining of repeated values with a
 * comma and a space splits back cleanly.
 *
 * @param header - the header's value, or `null` when the export sent none
 * @returns the refusals, in the server's order
 */
export function refusedFormats(header: string | null): RefusedFormat[] {
  const refused: RefusedFormat[] = [];
  for (const value of (header ?? "").split(",")) {
    const form = new URLSearchParams(value.trim());
    const type = form.get("type");
    const format = form.get("format");
    const text = form.get("reason");
    if (type === null || format === null || text === null) {
      continue;
    }
    const translations: Record<string, string> = {};
    for (const [key, translated] of form) {
      if (key.startsWith("reason.")) {
        translations[key.slice("reason.".length)] = translated;
      }
    }
    const documents = (form.get("documents") ?? "").split(" ").filter((id) => id !== "");
    const count = Number.parseInt(form.get("count") ?? "", 10);
    refused.push({
      type,
      format,
      count: Number.isFinite(count) ? count : documents.length,
      documents,
      reason: { text, translations },
      instead: form.get("instead"),
    });
  }
  return refused;
}

/**
 * Reads the skipped contributions from an export's header.
 *
 * @remarks
 * Fetch joins the values of a repeated header with a comma and a space; the ids themselves contain neither.
 *
 * @param header - the header's value, or `null` when the export sent none
 * @returns the contributions, each once, in the server's order
 */
export function skippedContributions(header: string | null): SkippedContribution[] {
  const skipped: SkippedContribution[] = [];
  for (const value of (header ?? "").split(",")) {
    const [contributor, point] = value.trim().split(/\s+/);
    if (contributor === undefined || point === undefined || contributor === "") {
      continue;
    }
    const slash = point.indexOf("/");
    const host = slash < 0 ? point : point.slice(0, slash);
    if (!skipped.some((known) => known.contributor === contributor && known.point === point)) {
      skipped.push({ contributor, host, point });
    }
  }
  return skipped;
}

/**
 * Exports a project as a ZIP archive.
 *
 * @param id - the project id
 * @param profile - the formats per document type, keyed `module:type`, in the order to write them; an empty list
 *   exports Parison's data only, and a type left out goes out as the project's export settings say
 * @returns the archive, with the contributions its format files are missing
 */
export async function exportProject(id: string, profile: Record<string, readonly string[]>): Promise<ExportedArchive> {
  const file = await download(`${keys.project(id)}/export`, { profile }, "project.zip");
  const omitted = Number.parseInt(file.headers.get(REFUSED_OMITTED_HEADER) ?? "0", 10);
  return {
    ...file,
    skipped: skippedContributions(file.headers.get(SKIPPED_CONTRIBUTION_HEADER)),
    refused: refusedFormats(file.headers.get(REFUSED_FORMAT_HEADER)),
    refusedOmitted: Number.isFinite(omitted) ? omitted : 0,
  };
}

/**
 * Lists the formats that cannot write a document of a project, as their modules say before an export.
 *
 * @param id - the project id
 * @param signal - aborts the request
 * @returns the refusals, by document
 */
export function getExportRefusals(id: string, signal?: AbortSignal): Promise<FormatRefusal[]> {
  return request("GET", keys.exportRefusals(id), undefined, signal);
}

/**
 * Reads the export settings of a project.
 *
 * @param id - the project id
 * @param signal - aborts the request
 * @returns the saved formats and those an export writes now
 */
export function getExportProfile(id: string, signal?: AbortSignal): Promise<ExportProfile> {
  return request("GET", keys.exportProfile(id), undefined, signal);
}

/**
 * Replaces the export settings of a project; editors and above may.
 *
 * @remarks
 * Two formats of one type that would write the same path are refused with the problem type `format-collision`.
 *
 * @param id - the project id
 * @param formats - the formats per document type, keyed `module:type`
 * @returns the settings as saved
 */
export function saveExportProfile(id: string, formats: Record<string, readonly string[]>): Promise<ExportProfile> {
  return request("PUT", keys.exportProfile(id), { formats });
}

/**
 * Saves the formats of one document type in a project's export settings and keeps every other type's; editors and
 * above may.
 *
 * @remarks
 * The server applies the saves of one project one after another, so two people who change two types keep both changes.
 *
 * @param id - the project id
 * @param type - the document type, `module:type`
 * @param formats - the formats in the order to write them; empty for Parison's data only
 * @returns the settings as saved
 */
export function saveExportFormats(id: string, type: string, formats: readonly string[]): Promise<ExportProfile> {
  return request("PUT", `${keys.exportProfile(id)}/${encodeURIComponent(type)}`, { formats });
}

/**
 * Creates a project from an archive.
 *
 * @param archive - the ZIP file
 * @returns the new project
 */
export function importProject(archive: Blob): Promise<ImportResult> {
  return upload("/api/v1/projects/import", archive, "application/zip");
}

/**
 * Lists the documents the user recently opened or changed, across all projects they can still open.
 *
 * @param signal - aborts the request
 * @returns the documents, most recently touched first, at most ten
 */
export function getRecentDocuments(signal?: AbortSignal): Promise<RecentDocument[]> {
  return request("GET", keys.recentDocuments, undefined, signal);
}

/**
 * Lists changes to documents across the projects the user can see, newest first, one page at a time.
 *
 * @param page - how many to return (at most 200) and the id of the change to continue after
 * @param signal - aborts the request
 * @returns the changes; a page shorter than the limit is the last one
 */
export function getChanges(page: { limit?: number; before?: string } = {}, signal?: AbortSignal): Promise<DocumentChange[]> {
  const query = new URLSearchParams();
  if (page.limit !== undefined) {
    query.set("limit", String(page.limit));
  }
  if (page.before !== undefined) {
    query.set("before", page.before);
  }
  const suffix = query.size === 0 ? "" : `?${query.toString()}`;
  return request("GET", `${keys.changes}${suffix}`, undefined, signal);
}

/**
 * Collects all changes since a moment, reading page after page until a change is older.
 *
 * @param since - the earliest moment of interest, in milliseconds since the epoch
 * @param signal - aborts the requests
 * @returns the changes since then, newest first; at most a thousand
 */
export async function getChangesSince(since: number, signal?: AbortSignal): Promise<DocumentChange[]> {
  const collected: DocumentChange[] = [];
  let before: string | undefined;
  for (let pageNumber = 0; pageNumber < 5; pageNumber++) {
    const page = await getChanges({ limit: 200, before }, signal);
    for (const change of page) {
      if (new Date(change.at).getTime() < since) {
        return collected;
      }
      collected.push(change);
    }
    const last = page.at(-1);
    if (page.length < 200 || last === undefined) {
      break;
    }
    before = last.id;
  }
  return collected;
}

/**
 * Lists the latest exports of the projects the user can see.
 *
 * @param limit - how many, at most 200
 * @param signal - aborts the request
 * @returns the exports, newest first
 */
export function getExports(limit = 50, signal?: AbortSignal): Promise<ExportRecord[]> {
  return request("GET", `${keys.exports}?limit=${limit}`, undefined, signal);
}

/**
 * Counts the changes per day in the browser's time zone, split by module, project, person or kind.
 *
 * @param days - how many days, ending today
 * @param group - how to split the counts
 * @param signal - aborts the request
 * @returns the days and one series per group
 */
export function getDailyActivity(days: number, group: ActivityGroup, signal?: AbortSignal): Promise<DailyActivity> {
  const zone = Intl.DateTimeFormat().resolvedOptions().timeZone;
  const query = new URLSearchParams({ days: String(days), group, zone });
  return request("GET", `${keys.dailyActivity}?${query.toString()}`, undefined, signal);
}

/**
 * Opens a document: its summary and its content. The server remembers that the user opened it.
 *
 * @remarks
 * A document stored in parts is opened with its head alone (`parts: "head"`), so a large map opens as fast as a small
 * one; its view reads the parts it shows through the parts endpoints.
 *
 * @param id - the project id
 * @param documentId - the document id
 * @param signal - aborts the request
 * @returns the document with its content
 */
export function getDocument(id: string, documentId: string, signal?: AbortSignal): Promise<DocumentWithContent> {
  return request("GET", `${keys.document(id, documentId)}?parts=head`, undefined, signal);
}

/**
 * Renames a document.
 *
 * @param id - the project id
 * @param documentId - the document id
 * @param name - the new name
 * @param version - the version the user saw, so a concurrent change is refused instead of overwritten
 * @returns the renamed document
 */
export function renameDocument(id: string, documentId: string, name: string, version: number): Promise<DocumentSummary> {
  return request("PATCH", keys.document(id, documentId), { name, version });
}

/**
 * Deletes a document.
 *
 * @param id - the project id
 * @param documentId - the document id
 * @returns when the document is gone
 */
export function deleteDocument(id: string, documentId: string): Promise<void> {
  return request("DELETE", keys.document(id, documentId));
}
