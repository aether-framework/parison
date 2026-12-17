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
 * Folder templates: trees of folders a new project starts with, written in YAML. The templates the server offers,
 * checking a person's own file, starting a project from one, and the administration of the server's templates.
 *
 * @packageDocumentation
 */

import { ApiError, request } from "./client.ts";
import type { LocalizedText } from "./types.ts";

/** The address of the published JSON Schema, relative to the server. */
export const SCHEMA_PATH = "/api/v1/schemas/folder-template.schema.json";

/** The cache keys of the templates. */
export const templateKeys = {
  /** The templates people creating a project are offered. */
  offered: "/api/v1/folder-templates",
  /** Every template, for server administrators. */
  managed: "/api/v1/server/folder-templates",
} as const;

/**
 * One reason a template cannot be used, with where it is.
 */
export interface TemplateProblem {
  /** The line, from 1. */
  readonly line: number;
  /** The column in code points, from 1. */
  readonly column: number;
  /** The place in the template as a JSON Pointer, such as `/folders/1/name`; empty for the whole file. */
  readonly path: string;
  /** The stable code of the kind of problem, such as `name-taken`, which the catalog translates. */
  readonly kind: string;
  /** The details the sentence names, by name. */
  readonly arguments: Readonly<Record<string, string>>;
  /** The problem in one English sentence, for kinds the catalog does not know. */
  readonly message: string;
  /** The text of the line. */
  readonly excerpt: string;
}

/**
 * One folder of a template.
 */
export interface TemplateFolder {
  /** The folder's name, with its translations. */
  readonly name: LocalizedText;
  /** The ids of the modules whose documents usually go here. */
  readonly modules: readonly string[];
  /** The folders inside it. */
  readonly folders: readonly TemplateFolder[];
}

/**
 * A template that can be used.
 */
export interface FolderTemplate {
  /** A UUID for an uploaded template, `<module id>:<name>` for a shipped one, empty for a person's own file. */
  readonly id: string;
  /** Where it comes from; `null` for a person's own file. */
  readonly origin: "SERVER" | "MODULE" | null;
  /** The module that ships it, or `null`. */
  readonly module: { readonly id: string; readonly name: LocalizedText } | null;
  /** Its name, with its translations. */
  readonly name: LocalizedText;
  /** What it suits, or `null`. */
  readonly description: LocalizedText | null;
  /** The folders at the top. */
  readonly folders: readonly TemplateFolder[];
  /** How many folders it holds at every level. */
  readonly folderCount: number;
  /** Every module its folders name, each once. */
  readonly suggestedModules: readonly string[];
}

/**
 * The outcome of checking a template's text.
 */
export interface TemplateCheck {
  /** The template, or `null` if it has problems. */
  readonly template: FolderTemplate | null;
  /** The problems in file order. */
  readonly problems: readonly TemplateProblem[];
}

/**
 * A template as server administrators see it.
 */
export interface ManagedTemplate {
  /** The template's id. */
  readonly id: string;
  /** Where it comes from. */
  readonly origin: "SERVER" | "MODULE";
  /** The module that ships it, or `null` for an uploaded one. */
  readonly module: { readonly id: string; readonly name: LocalizedText } | null;
  /** The template's name in its module's jar, or `null` for an uploaded one. */
  readonly file: string | null;
  /** The template, or `null` if it has problems. */
  readonly template: FolderTemplate | null;
  /** Why it cannot be used. */
  readonly problems: readonly TemplateProblem[];
  /** Whether people creating a project are offered it. */
  readonly enabled: boolean;
  /** When it was uploaded or switched last, or `null`. */
  readonly updatedAt: string | null;
  /** The name of who did that, or `null`. */
  readonly updatedBy: string | null;
  /** The version to send with a change of an uploaded template, or `null`. */
  readonly version: number | null;
  /** The YAML of an uploaded template, or `null`. */
  readonly source: string | null;
}

/**
 * The outcome of an upload or a correction: the stored template, or the problems of the refused file.
 */
export interface TemplateUpload {
  /** The stored template, or `null` if the file was refused. */
  readonly template: ManagedTemplate | null;
  /** The problems of the refused file. */
  readonly problems: readonly TemplateProblem[];
}

/**
 * Reads the body of a refused file, which carries its problems.
 *
 * @param reason - what the request threw
 * @returns the body when the server refused the file with its problems
 * @throws the reason itself, for every other failure
 */
function refusedBody<T extends { readonly problems: readonly TemplateProblem[] }>(reason: unknown): T {
  if (reason instanceof ApiError && reason.status === 422 && typeof reason.body === "object" && reason.body !== null && Array.isArray((reason.body as { problems?: unknown }).problems)) {
    return reason.body as T;
  }
  throw reason;
}

/**
 * Lists the templates people creating a project are offered.
 *
 * @returns the templates
 */
export function getOfferedTemplates(): Promise<FolderTemplate[]> {
  return request<FolderTemplate[]>("GET", templateKeys.offered);
}

/**
 * Checks a template's text; stores nothing.
 *
 * @param source - the YAML
 * @returns the template, or its problems
 */
export function checkTemplate(source: string): Promise<TemplateCheck> {
  return request<TemplateCheck>("POST", "/api/v1/folder-templates/check", { source });
}

/**
 * Starts a new project's folders from a template the server offers or from the person's own file.
 *
 * @param projectId - the project
 * @param from - the id of an offered template, or the YAML of the person's own
 * @param language - the language to name the folders in
 * @returns how many folders were created, or the problems of the person's file
 */
export function applyTemplate(projectId: string, from: { readonly template: string } | { readonly source: string }, language: string): Promise<{ readonly folders: number; readonly problems: readonly TemplateProblem[] }> {
  return request<{ folders: number; problems: TemplateProblem[] }>("POST", `/api/v1/projects/${projectId}/folders/template`, { ...from, language }).catch((reason: unknown) =>
    refusedBody<{ folders: number; problems: TemplateProblem[] }>(reason),
  );
}

/**
 * Lists every template, for server administrators.
 *
 * @returns the templates
 */
export function getManagedTemplates(): Promise<ManagedTemplate[]> {
  return request<ManagedTemplate[]>("GET", templateKeys.managed);
}

/**
 * Uploads a template.
 *
 * @param source - the YAML
 * @returns the stored template, or the problems of the refused file
 */
export function uploadTemplate(source: string): Promise<TemplateUpload> {
  return request<TemplateUpload>("POST", templateKeys.managed, { source }).catch((reason: unknown) => refusedBody<TemplateUpload>(reason));
}

/**
 * Replaces an uploaded template's file with a corrected one.
 *
 * @param id - the template's id
 * @param source - the YAML
 * @param version - the version the correction is based on
 * @returns the stored template, or the problems of the refused file
 */
export function replaceTemplate(id: string, source: string, version: number): Promise<TemplateUpload> {
  return request<TemplateUpload>("PUT", `${templateKeys.managed}/${encodeURIComponent(id)}`, { source, version }).catch((reason: unknown) => refusedBody<TemplateUpload>(reason));
}

/**
 * Turns a template's offer on or off.
 *
 * @param id - the template's id
 * @param enabled - whether it is offered
 * @param version - the version of an uploaded template, or `null` for a shipped one
 * @returns the template after the change
 */
export function setTemplateEnabled(id: string, enabled: boolean, version: number | null): Promise<ManagedTemplate> {
  return request<ManagedTemplate>("PUT", `${templateKeys.managed}/${encodeURIComponent(id)}/enabled`, { enabled, version });
}

/**
 * Deletes an uploaded template.
 *
 * @param id - the template's id
 * @returns once it is deleted
 */
export function deleteTemplate(id: string): Promise<void> {
  return request<undefined>("DELETE", `${templateKeys.managed}/${encodeURIComponent(id)}`);
}
