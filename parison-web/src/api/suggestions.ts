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
 * The suggestions agents leave on a project's documents: reading them and deciding them.
 *
 * @packageDocumentation
 */

import type { Suggestion, SuggestionAcceptance } from "@parison/module-sdk";
import { request } from "./client.ts";

/**
 * Returns the address of the project's suggestions.
 *
 * @param projectId - the project id
 * @returns the path of the resource
 */
function projectPath(projectId: string): string {
  return `/api/v1/projects/${encodeURIComponent(projectId)}/suggestions`;
}

/**
 * Reads a document's open and stale suggestions, oldest first.
 *
 * @param projectId - the project id
 * @param documentId - the document id
 * @param signal - aborts the request
 * @returns the suggestions
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export function getDocumentSuggestions(projectId: string, documentId: string, signal?: AbortSignal): Promise<Suggestion[]> {
  return request("GET", `/api/v1/projects/${encodeURIComponent(projectId)}/documents/${encodeURIComponent(documentId)}/suggestions`, undefined, signal);
}

/**
 * Accepts a suggestion: applies exactly its proposal, or nothing.
 *
 * @param projectId - the project id
 * @param id - the suggestion id
 * @returns what became of it: accepted with the new version, stale, or refused with the reason
 * @throws {@link ApiError} when the server cannot be reached or refuses the request itself
 */
export function acceptSuggestion(projectId: string, id: string): Promise<SuggestionAcceptance> {
  return request("POST", `${projectPath(projectId)}/${encodeURIComponent(id)}/accept`);
}

/**
 * Rejects a suggestion, open or stale; no document changes.
 *
 * @param projectId - the project id
 * @param id - the suggestion id
 * @returns a promise that settles when it is rejected
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export async function rejectSuggestion(projectId: string, id: string): Promise<void> {
  await request("POST", `${projectPath(projectId)}/${encodeURIComponent(id)}/reject`);
}

/**
 * Builds the query that names a tool call and, optionally, one document.
 *
 * @param callId - the tool call id
 * @param documentId - the document id, or `null` for every document of the project
 * @returns the query, without the question mark
 */
function callQuery(callId: string, documentId: string | null): string {
  const query = new URLSearchParams({ call: callId });
  if (documentId !== null) {
    query.set("document", documentId);
  }
  return query.toString();
}

/**
 * Reads the project's inbox: the open and stale suggestions of every document the person may read, proposed
 * creations of documents included, oldest first.
 *
 * @param projectId - the project id
 * @param signal - aborts the request
 * @returns the suggestions, at most 500
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export function getProjectSuggestions(projectId: string, signal?: AbortSignal): Promise<Suggestion[]> {
  return request("GET", `${projectPath(projectId)}?limit=500`, undefined, signal);
}

/**
 * Accepts every open suggestion of one tool call, each on its own: in one document, or in the whole project.
 *
 * @param projectId - the project id
 * @param documentId - the document id, or `null` for every document of the project
 * @param callId - the tool call id
 * @returns what became of each suggestion, by id
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export function acceptCallSuggestions(projectId: string, documentId: string | null, callId: string): Promise<Record<string, SuggestionAcceptance>> {
  return request("POST", `${projectPath(projectId)}/accept?${callQuery(callId, documentId)}`);
}

/**
 * Rejects every open and stale suggestion of one tool call: in one document, or in the whole project.
 *
 * @param projectId - the project id
 * @param documentId - the document id, or `null` for every document of the project
 * @param callId - the tool call id
 * @returns how many were rejected
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export async function rejectCallSuggestions(projectId: string, documentId: string | null, callId: string): Promise<number> {
  const answer = await request<{ rejected: number }>("POST", `${projectPath(projectId)}/reject?${callQuery(callId, documentId)}`);
  return answer.rejected;
}

/**
 * Rejects every stale suggestion at once: of one document, or of the whole project.
 *
 * @remarks
 * A stale suggestion can never be accepted; clearing them changes no document.
 *
 * @param projectId - the project id
 * @param documentId - the document id, or `null` for every document of the project
 * @returns how many were rejected
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export async function clearStaleSuggestions(projectId: string, documentId: string | null): Promise<number> {
  const query = documentId === null ? "" : `?${new URLSearchParams({ document: documentId }).toString()}`;
  const answer = await request<{ cleared: number }>("POST", `${projectPath(projectId)}/clear-stale${query}`);
  return answer.cleared;
}
