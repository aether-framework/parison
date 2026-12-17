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
 * The document protocol as the shell speaks it to the server for module editors: background reads, saves and
 * migrations, each answer turned into the typed result the document stores expect.
 *
 * @remarks
 * The functions read their answers themselves rather than through the shell's API client, because the stores need
 * what the client hides: a `304`, the problem `type` of a `409`, and a `401` that must not send the user to the login
 * page by itself. Every function resolves; none throws.
 *
 * @packageDocumentation
 */

import type { ContentChangeKind } from "@parison/module-sdk";
import { problemFromResponse } from "@parison/module-sdk/host";

import { signalProblem } from "../../api/client.ts";
import { CHANGE_KIND_HEADER } from "../../api/history.ts";
import type {
  DocumentRead,
  MigrationResult,
  ObjectSearchAnswer,
  ObjectSearchOutcome,
  ObjectSearchRequest,
  PartChanges,
  PartIndex,
  PartIndexPage,
  PartIndexResult,
  PartsRead,
  PartsReadRequest,
  PartsReadResult,
  PartsRestoreRequest,
  PartsSaved,
  PartsSaveResult,
  ProblemDocument,
  ProblemResult,
  ReadResult,
  SaveContentRequest,
  SaveResult,
} from "@parison/module-sdk/host";

/**
 * The sentences the protocol puts into a problem the server did not explain itself, in the interface language.
 */
export interface ProtocolMessages {
  /**
   * Explains a request that never reached the server.
   *
   * @returns the sentence
   */
  network(): string;
  /**
   * Explains an answer the shell could not read.
   *
   * @returns the sentence
   */
  malformed(): string;
  /**
   * Explains a refusal whose problem document names no detail and no title.
   *
   * @param status - the HTTP status, such as `413` for content that is too large or `429` for too many requests
   * @returns the sentence
   */
  status(status: number): string;
}

/**
 * What the protocol needs from its surroundings; the shell passes the browser's, tests their own.
 */
export interface ProtocolDependencies {
  /** Sends a request, as `window.fetch` does. */
  readonly fetch: (input: string, init: RequestInit) => Promise<Response>;
  /** Returns the CSRF token for changing requests, or `null` when the server has issued none yet. */
  readonly csrfToken: () => string | null;
  /** The sentences of problems the server did not explain. */
  readonly messages: ProtocolMessages;
  /**
   * Returns the current time, against which a `Retry-After` date is measured.
   *
   * @returns milliseconds since the epoch
   */
  readonly now: () => number;
}

/**
 * The document requests of module editors, as {@link createDocumentProtocol} makes them.
 */
export interface DocumentProtocol {
  /**
   * Reads a document without recording that the user opened it.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param ifNoneMatch - the version the caller has, sent as `If-None-Match: "v<version>"`, which matches the server's
   *   weak `W/"v<version>"` ETag, or `null` to always read
   * @param signal - aborts the request
   * @returns the outcome
   */
  read(projectId: string, documentId: string, ifNoneMatch: number | null, signal?: AbortSignal): Promise<ReadResult>;
  /**
   * Replaces a document's content.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param content - the whole content
   * @param version - the version the content is based on
   * @param dataVersion - the data version the content is in
   * @param kind - why the content changes, sent in the change kind header unless it is an ordinary edit
   * @param saveId - names this save, so that the server returns it in the summary and knows a repeat of the save
   * @returns the outcome
   */
  save(projectId: string, documentId: string, content: unknown, version: number, dataVersion: number, kind?: ContentChangeKind, saveId?: string): Promise<SaveResult>;
  /**
   * Has the server migrate content to the current data version without storing it.
   *
   * @param projectId - the project
   * @param documentId - the document whose type's data fixes apply
   * @param content - the content
   * @param dataVersion - the data version the content is in
   * @returns the outcome
   */
  migrate(projectId: string, documentId: string, content: unknown, dataVersion: number): Promise<MigrationResult>;
  /**
   * Reads one page of the part index of a document stored in parts, sent as `?after=<key>&limit=<n>`.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param page - where the page starts and how long it is; the server's first page when absent
   * @param signal - aborts the request
   * @returns the outcome; its `next` is the key to continue after, `null` on the last page
   */
  readPartIndex(projectId: string, documentId: string, page?: PartIndexPage, signal?: AbortSignal): Promise<PartIndexResult>;
  /**
   * Reads the head and some parts of a document stored in parts.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param request - the keys and whether to read the head
   * @param signal - aborts the request
   * @returns the outcome
   */
  readParts(projectId: string, documentId: string, request: PartsReadRequest, signal?: AbortSignal): Promise<PartsReadResult>;
  /**
   * Saves changed parts of a document stored in parts with `PATCH`.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param changes - the changes
   * @param kind - why the content changes, sent in the change kind header unless it is an ordinary edit
   * @returns the outcome; a version conflict carries the outdated keys in `conflicts`
   */
  saveParts(projectId: string, documentId: string, changes: PartChanges, kind?: ContentChangeKind): Promise<PartsSaveResult>;
  /**
   * Restores parts of a document stored in parts as they were at a time, with `POST .../parts/restore`.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param request - the time and, optionally, the part key or `@head`
   * @returns the outcome, shaped like a save's
   */
  restoreParts(projectId: string, documentId: string, request: PartsRestoreRequest): Promise<PartsSaveResult>;
  /**
   * Searches the objects of a document stored in parts, with `POST .../parts/objects/search`.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param request - the kind, the query, the layers and the limit
   * @param signal - aborts the request
   * @returns the outcome: the objects found, whether more matched, the document version and the skipped buckets
   */
  searchObjects(projectId: string, documentId: string, request: ObjectSearchRequest, signal?: AbortSignal): Promise<ObjectSearchOutcome>;
}

/**
 * Reads the problem document of a refused response and maps it with the SDK's table of problem kinds.
 *
 * @remarks
 * A body that is not a problem document, or one without a detail and a title, gets the shell's sentence for the
 * status, so the user never sees a bare status code. A `Retry-After` header, as a `429` or `503` sends it, becomes
 * the result's `retryAfterMs`.
 *
 * @example
 * ```ts
 * const problem = await problemOf(response, messages, Date.now()); // 429 → { problem: "server", retryAfterMs: 5000, … }
 * ```
 *
 * @param response - the response with an error status
 * @param messages - the sentences for problems the server did not explain
 * @param now - the current time in milliseconds since the epoch
 * @returns the problem result
 */
export async function problemOf(response: Response, messages: ProtocolMessages, now: number): Promise<ProblemResult> {
  let body: unknown = null;
  try {
    body = await response.json();
  } catch {
    // Not JSON: the shell's sentence explains the status.
  }
  const fields = typeof body === "object" && body !== null ? (body as Record<string, unknown>) : {};
  const text = (value: unknown): string | undefined => (typeof value === "string" && value !== "" ? value : undefined);
  const type = text(fields.type);
  const title = text(fields.title);
  const detail = text(fields.detail) ?? (title === undefined ? messages.status(response.status) : undefined);
  const problem: ProblemDocument = {
    status: response.status,
    ...(type === undefined ? {} : { type }),
    ...(title === undefined ? {} : { title }),
    ...(detail === undefined ? {} : { detail }),
    // As the server sent them: what reads the problem passes over entries it does not know.
    refused: fields.refused as ProblemDocument["refused"],
    usedLayers: fields.usedLayers as ProblemDocument["usedLayers"],
  };
  signalProblem(response.status, type);
  const result = problemFromResponse(response.status, problem, response.headers.get("retry-after"), now);
  const conflicts = Array.isArray(fields.conflicts) ? fields.conflicts.filter((key): key is string => typeof key === "string") : null;
  return conflicts === null || result.problem !== "version-conflict" ? result : { ...result, conflicts };
}

/**
 * Tells whether a value has the shape of a document read: a summary with an id, a version and a data version.
 *
 * @param value - the parsed answer
 * @returns `true` for a document read
 */
function isDocumentRead(value: unknown): value is DocumentRead {
  if (typeof value !== "object" || value === null || !("summary" in value) || !("content" in value)) {
    return false;
  }
  const summary: unknown = value.summary;
  return typeof summary === "object" && summary !== null
    && "id" in summary && typeof summary.id === "string"
    && "version" in summary && typeof summary.version === "number"
    && "dataVersion" in summary && typeof summary.dataVersion === "number";
}

/**
 * Creates the document requests of module editors.
 *
 * @remarks
 * Reads send `?open=false`, so a background check never moves the document up the user's recent documents, and
 * `If-None-Match` with the version the caller holds, so an unchanged document costs a `304` without a body. Saves send
 * the data version along with the version, and changing requests carry the CSRF token as `X-XSRF-TOKEN`.
 *
 * @example
 * ```ts
 * const protocol = createDocumentProtocol({ fetch: (url, init) => window.fetch(url, init), csrfToken, messages, now: Date.now });
 * const result = await protocol.read(projectId, documentId, 7); // { kind: "unchanged" } while it is still version 7
 * ```
 *
 * @param dependencies - the fetch function, the CSRF token, the sentences and the clock
 * @returns the requests
 */
export function createDocumentProtocol(dependencies: ProtocolDependencies): DocumentProtocol {
  const path = (projectId: string, documentId: string): string =>
    `/api/v1/projects/${encodeURIComponent(projectId)}/documents/${encodeURIComponent(documentId)}`;

  const network = (): ProblemResult => ({ kind: "problem", problem: "network", status: 0, message: dependencies.messages.network() });

  const malformed = (status: number): ProblemResult => ({
    kind: "problem",
    problem: "server",
    status,
    message: dependencies.messages.malformed(),
  });

  const send = async (url: string, init: RequestInit): Promise<Response | ProblemResult> => {
    const headers = new Headers(init.headers);
    headers.set("Accept", "application/json, application/problem+json");
    if (init.method !== "GET") {
      headers.set("Content-Type", "application/json");
      const token = dependencies.csrfToken();
      if (token !== null) {
        headers.set("X-XSRF-TOKEN", token);
      }
    }
    try {
      return await dependencies.fetch(url, { ...init, headers, credentials: "same-origin" });
    } catch {
      return network();
    }
  };

  const json = async (response: Response): Promise<unknown> => {
    try {
      return await response.json();
    } catch {
      return undefined;
    }
  };

  return {
    async read(projectId, documentId, ifNoneMatch, signal) {
      // A document stored in parts answers a head read with a tag of its own, so both tags of the version are named.
      const headers: Record<string, string> = ifNoneMatch === null ? {} : { "If-None-Match": `"v${ifNoneMatch}", "v${ifNoneMatch}-head"` };
      const response = await send(`${path(projectId, documentId)}?open=false&parts=head`, { method: "GET", headers, signal, cache: "no-store" });
      if (!(response instanceof Response)) {
        return response;
      }
      if (response.status === 304) {
        return { kind: "unchanged" };
      }
      if (!response.ok) {
        return problemOf(response, dependencies.messages, dependencies.now());
      }
      const body = await json(response);
      return isDocumentRead(body) ? { kind: "read", read: body } : malformed(response.status);
    },
    async save(projectId, documentId, content, version, dataVersion, kind, saveId) {
      const response = await send(`${path(projectId, documentId)}/content`, {
        method: "PUT",
        headers: kind === undefined || kind === "edit" ? {} : { [CHANGE_KIND_HEADER]: kind },
        body: JSON.stringify({ content, version, dataVersion, saveId } satisfies SaveContentRequest),
      });
      if (!(response instanceof Response)) {
        return response;
      }
      if (!response.ok) {
        return problemOf(response, dependencies.messages, dependencies.now());
      }
      const body = await json(response);
      return isDocumentRead(body) ? { kind: "saved", read: body } : malformed(response.status);
    },
    async migrate(projectId, documentId, content, dataVersion) {
      const response = await send(`${path(projectId, documentId)}/migrations`, {
        method: "POST",
        body: JSON.stringify({ content, dataVersion }),
      });
      if (!(response instanceof Response)) {
        return response;
      }
      if (!response.ok) {
        return problemOf(response, dependencies.messages, dependencies.now());
      }
      const body = await json(response);
      if (typeof body !== "object" || body === null || !("content" in body) || !("dataVersion" in body) || typeof body.dataVersion !== "number") {
        return malformed(response.status);
      }
      return { kind: "migrated", content: body.content, dataVersion: body.dataVersion };
    },
    async readPartIndex(projectId, documentId, page, signal) {
      const query = new URLSearchParams();
      if (page?.after !== undefined) {
        query.set("after", page.after);
      }
      if (page?.limit !== undefined) {
        query.set("limit", String(page.limit));
      }
      const suffix = query.size > 0 ? `?${query.toString()}` : "";
      const response = await send(`${path(projectId, documentId)}/parts${suffix}`, { method: "GET", signal, cache: "no-store" });
      if (!(response instanceof Response)) {
        return response;
      }
      if (!response.ok) {
        return problemOf(response, dependencies.messages, dependencies.now());
      }
      const body = await json(response);
      return hasFields(body, ["summary", "headRevision", "parts", "next"]) && Array.isArray(body.parts)
        ? { kind: "index", index: body as unknown as PartIndex }
        : malformed(response.status);
    },
    async readParts(projectId, documentId, request, signal) {
      const response = await send(`${path(projectId, documentId)}/parts/read`, {
        method: "POST",
        body: JSON.stringify({ keys: request.keys, head: request.head }),
        signal,
        cache: "no-store",
      });
      if (!(response instanceof Response)) {
        return response;
      }
      if (!response.ok) {
        return problemOf(response, dependencies.messages, dependencies.now());
      }
      const body = await json(response);
      return hasFields(body, ["summary", "dataVersion", "head", "parts", "absent", "omitted"]) && Array.isArray(body.parts)
        ? { kind: "parts", read: body as unknown as PartsRead }
        : malformed(response.status);
    },
    async saveParts(projectId, documentId, changes, kind) {
      const response = await send(`${path(projectId, documentId)}/parts`, {
        method: "PATCH",
        headers: kind === undefined || kind === "edit" ? {} : { [CHANGE_KIND_HEADER]: kind },
        body: JSON.stringify(changes),
      });
      if (!(response instanceof Response)) {
        return response;
      }
      if (!response.ok) {
        return problemOf(response, dependencies.messages, dependencies.now());
      }
      const body = await json(response);
      return hasFields(body, ["summary", "headRevision", "parts"]) && Array.isArray(body.parts)
        ? { kind: "saved", saved: body as unknown as PartsSaved }
        : malformed(response.status);
    },
    async restoreParts(projectId, documentId, request) {
      const response = await send(`${path(projectId, documentId)}/parts/restore`, {
        method: "POST",
        body: JSON.stringify(request.key === undefined ? { at: request.at } : { at: request.at, key: request.key }),
      });
      if (!(response instanceof Response)) {
        return response;
      }
      if (!response.ok) {
        return problemOf(response, dependencies.messages, dependencies.now());
      }
      const body = await json(response);
      return hasFields(body, ["summary", "headRevision", "parts"]) && Array.isArray(body.parts)
        ? { kind: "saved", saved: body as unknown as PartsSaved }
        : malformed(response.status);
    },
    async searchObjects(projectId, documentId, request, signal) {
      const response = await send(`${path(projectId, documentId)}/parts/objects/search`, {
        method: "POST",
        body: JSON.stringify(request),
        signal,
        cache: "no-store",
      });
      if (!(response instanceof Response)) {
        return response;
      }
      if (!response.ok) {
        return problemOf(response, dependencies.messages, dependencies.now());
      }
      const body = await json(response);
      return hasFields(body, ["results", "truncated", "version"]) && Array.isArray(body.results)
        ? { kind: "found", found: body as unknown as ObjectSearchAnswer }
        : malformed(response.status);
    },
  };
}

/**
 * Tells whether a parsed answer is an object with every named field.
 *
 * @param value - the parsed answer
 * @param fields - the fields it must have
 * @returns `true` for such an object
 */
function hasFields(value: unknown, fields: readonly string[]): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && fields.every((field) => field in value);
}
