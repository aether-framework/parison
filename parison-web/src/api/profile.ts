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
 * The person's profile in a project, their preferences, and the project's languages, as the server's API serves
 * them.
 *
 * @packageDocumentation
 */

import { readDocumentPreferenceScope } from "@parison/module-sdk";
import type { MessageRefValue } from "@parison/module-sdk";

import { request } from "./client.ts";

/**
 * The header in which a preference write names the module that writes.
 */
export const MODULE_HEADER = "Parison-Module";

/**
 * The stored preferences of a scope, one JSON object per namespace.
 */
export type PreferenceNamespaces = Readonly<Record<string, Readonly<Record<string, unknown>>>>;

/**
 * Where a person was last working in a project, as a module's view reported it.
 */
export interface ResumePointView {
  /** The module whose view reported it. */
  readonly module: string;
  /** The document. */
  readonly document: string;
  /** The view's words: a key in the module's strings with its values. */
  readonly label: { readonly key: string; readonly values?: Readonly<Record<string, MessageRefValue>> };
  /** What to open the view with to come back. */
  readonly intent: Readonly<Record<string, string>>;
  /** When it was reported, as an ISO instant; absent in a request. */
  readonly at?: string | null;
}

/**
 * What the person who added a member suggested they would do.
 */
export interface SuggestionView {
  /** The suggested activities, each `<module id>:<activity id>`. */
  readonly activities: readonly string[];
  /** The suggested language focus, or `null`. */
  readonly language: string | null;
  /** The name of the team the suggestion comes from; absent when someone made it in person. */
  readonly team?: string;
}

/**
 * The signed-in person's profile in a project.
 */
export interface ProjectProfile {
  /** The chosen activities, or `null` while the person has not chosen (everything is open then). */
  readonly activities: readonly string[] | null;
  /** The person's preferences in the project, by namespace. */
  readonly preferences: PreferenceNamespaces;
  /** The latest resume point, or `null`. */
  readonly resume: ResumePointView | null;
  /** How far onboarding got. */
  readonly onboarding: {
    /** When the person finished it, or `null`. */
    readonly completedAt: string | null;
    /** The activities it asked about. */
    readonly asked: readonly string[];
    /** The modules whose questions it showed. */
    readonly askedModules: readonly string[];
  };
  /** What the inviter suggested, or `null`. */
  readonly suggestion: SuggestionView | null;
  /** When the profile last changed, or `null` if never. */
  readonly updatedAt: string | null;
}

/**
 * The languages of a project, with the version to send with a change.
 */
export interface ProjectLanguagesView {
  /** The source language, or `null`. */
  readonly source: string | null;
  /** Every language, the source among them. */
  readonly languages: readonly string[];
  /** The version to send with a change. */
  readonly version: number;
}

/**
 * A document whose type works in languages, compared with the project's languages.
 */
export interface LanguageDocumentView {
  /** The document id. */
  readonly id: string;
  /** The module id. */
  readonly module: string;
  /** The document type name. */
  readonly type: string;
  /** The document name. */
  readonly name: string;
  /** The document's languages, or `null` if they could not be read. */
  readonly languages: readonly string[] | null;
  /** The project's languages the document lacks. */
  readonly missing: readonly string[];
  /** The document's languages the project does not have. */
  readonly extra: readonly string[];
  /** Why the document could not be read or did not take the languages on, or `null`. */
  readonly problem: string | null;
}

/**
 * The project's languages and how its documents differ from them.
 */
export interface LanguageOverview {
  /** The project's languages. */
  readonly languages: ProjectLanguagesView;
  /** The documents that work in languages. */
  readonly documents: readonly LanguageDocumentView[];
  /** How many documents the change updated; 0 for a read. */
  readonly changed: number;
}

/**
 * The cache keys of the profile resources.
 */
export const profileKeys = {
  /**
   * The key of a project's languages.
   *
   * @param projectId - the project
   * @returns the key
   */
  languages: (projectId: string): string => `projects/${projectId}/languages`,
  /**
   * The key of the person's profile in a project.
   *
   * @param projectId - the project
   * @returns the key
   */
  profile: (projectId: string): string => `/api/v1/projects/${projectId}/me/profile`,
};

/**
 * Returns the path of a scope's preferences of one namespace.
 *
 * @param projectId - the project, `null` for every project, or a document's scope from `documentPreferenceScope`
 * @param namespace - the namespace
 * @returns the path
 */
function preferencePath(projectId: string | null, namespace: string): string {
  const document = readDocumentPreferenceScope(projectId);
  const base =
    document !== null
      ? documentPreferencesPath(document.projectId, document.documentId)
      : projectId === null
        ? "/api/v1/me/preferences"
        : `/api/v1/projects/${encodeURIComponent(projectId)}/me/preferences`;
  return `${base}/${encodeURIComponent(namespace)}`;
}

/**
 * Returns the path of a person's preferences of one document.
 *
 * @param projectId - the project
 * @param documentId - the document
 * @returns the path
 */
function documentPreferencesPath(projectId: string, documentId: string): string {
  return `/api/v1/projects/${encodeURIComponent(projectId)}/documents/${encodeURIComponent(documentId)}/preferences`;
}

/**
 * Reads the signed-in person's preferences of one document: how they look at it.
 *
 * @param projectId - the project
 * @param documentId - the document
 * @param signal - aborts the request
 * @returns the preferences by namespace
 * @throws ApiError with status 404 when the document is gone or hidden from the person
 */
export async function getDocumentPreferences(projectId: string, documentId: string, signal?: AbortSignal): Promise<PreferenceNamespaces> {
  const answer = await request<{ readonly namespaces: PreferenceNamespaces }>("GET", documentPreferencesPath(projectId, documentId), undefined, signal);
  return answer.namespaces;
}

/**
 * Reads the signed-in person's profile in a project.
 *
 * @param projectId - the project
 * @param signal - aborts the request
 * @returns the profile
 */
export function getProfile(projectId: string, signal?: AbortSignal): Promise<ProjectProfile> {
  return request("GET", `/api/v1/projects/${encodeURIComponent(projectId)}/me/profile`, undefined, signal);
}

/**
 * Changes the person's activities, onboarding state or both; absent fields stay.
 *
 * @param projectId - the project
 * @param change - the change
 * @returns the profile after it
 */
export function updateProfile(
  projectId: string,
  change: {
    readonly activities?: readonly string[];
    readonly onboarding?: {
      readonly completed?: boolean;
      readonly asked?: readonly string[];
      readonly askedModules?: readonly string[];
    };
  },
): Promise<ProjectProfile> {
  return request("PUT", `/api/v1/projects/${encodeURIComponent(projectId)}/me/profile`, change);
}

/**
 * Whether the signed-in person was welcomed on the server.
 */
export interface WelcomeView {
  /** When the person was first welcomed, as an ISO instant, or `null` while they were not. */
  readonly firstWelcomedAt: string | null;
}

/**
 * What a project's onboarding can take over from the project the person worked in last.
 */
export interface OnboardingPrefillView {
  /** The project the answers come from, or `null` when no earlier answer fits. */
  readonly from: { readonly id: string; readonly name: string } | null;
  /** The activities that fit this project, each `<module id>:<activity id>`. */
  readonly activities: readonly string[];
  /** The language, when this project ships it, or `null`. */
  readonly language: string | null;
}

/**
 * Reads whether the signed-in person was welcomed on the server.
 *
 * @param signal - aborts the request
 * @returns the welcome
 */
export function getWelcome(signal?: AbortSignal): Promise<WelcomeView> {
  return request("GET", "/api/v1/me/welcome", undefined, signal);
}

/**
 * Marks the signed-in person welcomed; later calls keep the first time.
 *
 * @returns the welcome
 */
export function markWelcomed(): Promise<WelcomeView> {
  return request("PUT", "/api/v1/me/welcome");
}

/**
 * Reads the answers of the project the person worked in last that fit a project, for its onboarding to propose.
 *
 * @param projectId - the project the person is entering
 * @param signal - aborts the request
 * @returns the proposal
 */
export function getOnboardingPrefill(projectId: string, signal?: AbortSignal): Promise<OnboardingPrefillView> {
  return request("GET", `/api/v1/projects/${encodeURIComponent(projectId)}/me/onboarding/prefill`, undefined, signal);
}

/**
 * Replaces the person's resume point in a project.
 *
 * @param projectId - the project
 * @param point - the point
 * @returns the profile after it
 */
export function putResumePoint(projectId: string, point: ResumePointView): Promise<ProjectProfile> {
  return request("PUT", `/api/v1/projects/${encodeURIComponent(projectId)}/me/profile/resume`, point);
}

/**
 * Reads the person's preferences for every project.
 *
 * @param signal - aborts the request
 * @returns the preferences by namespace
 */
export async function getPersonPreferences(signal?: AbortSignal): Promise<PreferenceNamespaces> {
  const answer = await request<{ readonly namespaces: PreferenceNamespaces }>("GET", "/api/v1/me/preferences", undefined, signal);
  return answer.namespaces;
}

/**
 * Merges a change into one namespace of the person's preferences.
 *
 * @param projectId - the project, `null` for every project, or a document's scope from `documentPreferenceScope`
 * @param namespace - the namespace
 * @param patch - the keys to set, `null` for those to remove
 * @param module - the module that writes: the namespace, or `shell`
 * @param options - `keepalive` to let the request outlive the page, when the page is hidden or goes away, and `age`,
 *   how many milliseconds ago the change was made, so the server never lets a late change undo a newer one
 * @returns the namespace's preferences after the change
 * @throws ApiError with status 413 when the namespace would exceed 16 KiB, 403 when `module` is not the namespace
 */
export function patchPreferences(
  projectId: string | null,
  namespace: string,
  patch: Readonly<Record<string, unknown>>,
  module: string,
  options?: { readonly keepalive?: boolean; readonly age?: number },
): Promise<Readonly<Record<string, unknown>>> {
  const headers: Record<string, string> = { [MODULE_HEADER]: module };
  if (options?.age !== undefined && options.age > 0) {
    headers[CHANGE_AGE_HEADER] = String(Math.round(options.age));
  }
  return request("PATCH", preferencePath(projectId, namespace), patch, undefined, headers, options?.keepalive === true ? { keepalive: true } : undefined);
}

/**
 * The header that says how many milliseconds ago a preference change was made, for one written late.
 */
const CHANGE_AGE_HEADER = "Parison-Change-Age";

/**
 * Reads a project's languages and how its documents differ from them.
 *
 * @param projectId - the project
 * @param signal - aborts the request
 * @returns the overview
 */
export function getLanguages(projectId: string, signal?: AbortSignal): Promise<LanguageOverview> {
  return request("GET", `/api/v1/projects/${encodeURIComponent(projectId)}/languages`, undefined, signal);
}

/**
 * Replaces a project's languages; the server adds them to every document that works in languages.
 *
 * @param projectId - the project
 * @param source - the source language, or `null` for an empty list
 * @param languages - every language
 * @param version - the version the change is based on
 * @returns the overview after the change
 */
export function setLanguages(
  projectId: string,
  source: string | null,
  languages: readonly string[],
  version: number,
): Promise<LanguageOverview> {
  return request("PUT", `/api/v1/projects/${encodeURIComponent(projectId)}/languages`, { source, languages, version });
}
