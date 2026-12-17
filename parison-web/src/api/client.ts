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
 * The HTTP layer every call to the Parison server goes through.
 *
 * @remarks
 * Requests carry the session cookie and, for every changing method, the CSRF token the server keeps in the
 * `XSRF-TOKEN` cookie, sent back as the `X-XSRF-TOKEN` header. A refused request becomes an {@link ApiError} with the
 * fields of the server's RFC 9457 problem document, so screens can show the server's own explanation.
 *
 * @packageDocumentation
 */

import { isLegalAgreementRequired } from "@parison/module-sdk/host";

/**
 * A request the server refused, or a server that could not be reached.
 */
export class ApiError extends Error {
  /** The HTTP status; `0` if the server could not be reached. */
  readonly status: number;

  /** The short title of the problem, for example `Conflict`. */
  readonly title: string;

  /** The sentence that says what went wrong and what to change, if the server sent one. */
  readonly detail: string | null;

  /**
   * The problem type the server named, such as `urn:parison:problem:module-missing`, or `null` when it named none
   * (`about:blank`).
   */
  readonly type: string | null;

  /**
   * The parsed JSON body of the refusal, for answers that carry more than a problem document, such as a refused file
   * with every problem it has; `undefined` if the body was no JSON.
   */
  readonly body: unknown;

  /**
   * Creates the error.
   *
   * @param status - the HTTP status, or `0` if the server could not be reached
   * @param title - the short title of the problem
   * @param detail - the explanation of the server, if any
   * @param type - the problem type the server named, if any
   * @param body - the parsed JSON body, if any
   */
  constructor(status: number, title: string, detail: string | null, type: string | null = null, body: unknown = undefined) {
    super(detail ?? title);
    this.name = "ApiError";
    this.status = status;
    this.title = title;
    this.detail = detail;
    this.type = type;
    this.body = body;
  }
}

/**
 * The problem type of a change based on an outdated version: someone else changed the resource in the meantime, and
 * the client reads it again before trying once more.
 */
export const VERSION_CONFLICT = "urn:parison:problem:version-conflict";

/**
 * The problem type of an archive import whose upload has no `project.json` at its top: it holds files from elsewhere
 * rather than a project exported by Parison, and the import of files is the way to bring them in.
 */
export const NOT_PARISON_ARCHIVE = "urn:parison:problem:not-parison-archive";

/**
 * The function called whenever the server answers `401`, set by the session.
 */
let unauthorizedHandler: (() => void) | null = null;

/** The header in which a request names the person it is sent for; the server refuses it under anybody else's session. */
const PERSON_HEADER = "X-Parison-Person";

/**
 * The person a request is sent for, as they were when it started.
 */
export interface Writer {
  /** The headers that name the person; none while nobody is signed in. */
  readonly headers: Readonly<Record<string, string>>;
  /**
   * Tells the session that the server refused the request with `401`. Does nothing once the page works for somebody
   * else or nobody: a late answer says nothing about whoever came after.
   */
  refused(): void;
  /**
   * Tells whether the page works for the same person now, also after they left and came back.
   *
   * @returns `false` once nobody or somebody else is signed in
   */
  here(): boolean;
  /**
   * Tells whether the page works for somebody else now. While nobody is signed in it does not, so what failed because
   * the session ran out can still be said.
   *
   * @returns `true` once another person is signed in
   */
  followed(): boolean;
}

/**
 * Makes the writer of a person.
 *
 * @param username - the login name, or `null` for nobody
 * @returns the writer
 */
function writerOf(username: string | null): Writer {
  const made: Writer = {
    headers: username === null ? {} : { [PERSON_HEADER]: encodeURIComponent(username) },
    refused() {
      if (username !== null && made === writer) {
        unauthorizedHandler?.();
      }
    },
    here: () => writer.headers[PERSON_HEADER] === made.headers[PERSON_HEADER],
    followed: () => writer.headers[PERSON_HEADER] !== undefined && !made.here(),
  };
  return made;
}

/** The person requests are sent for now. */
let writer = writerOf(null);

/**
 * Names the person every further request is sent for.
 *
 * @param username - the login name, or `null` once nobody is signed in
 */
export function setWriter(username: string | null): void {
  writer = writerOf(username);
}

/**
 * Returns the person a request is sent for, for code that calls `fetch` itself.
 *
 * @example
 * ```ts
 * const writer = requestWriter();
 * const response = await fetch(path, { headers: writer.headers });
 * if (response.status === 401) writer.refused();
 * ```
 *
 * @returns the writer; to be taken before the request and asked again with its answer
 */
export function requestWriter(): Writer {
  return writer;
}

/**
 * Registers what happens when a request answers `401`, typically showing the login again.
 *
 * @param handler - the function to call, or `null` to remove it
 */
export function setUnauthorizedHandler(handler: (() => void) | null): void {
  unauthorizedHandler = handler;
}

/**
 * The function called whenever the server answers that the person has to agree to its legal documents first, set by
 * the consent step.
 */
let legalAgreementHandler: (() => void) | null = null;

/**
 * Registers what happens when a request answers `403` with the problem type of a missing legal agreement: the consent
 * step is shown.
 *
 * @param handler - the function to call, or `null` to remove it
 */
export function setLegalAgreementHandler(handler: (() => void) | null): void {
  legalAgreementHandler = handler;
}

/**
 * Tells the consent step that a request was refused until the person agrees to the server's legal documents.
 *
 * @remarks
 * Called by this layer itself, and by requests that read their answers themselves, such as module editors' document
 * requests.
 *
 * @param status - the HTTP status of the answer
 * @param type - the problem's `type`, if any
 */
export function signalProblem(status: number, type: string | null | undefined): void {
  if (isLegalAgreementRequired(status, type)) {
    legalAgreementHandler?.();
  }
}

/**
 * Tells the session that the server no longer knows the user, as a `401` answer would.
 *
 * @remarks
 * For requests that do not go through this layer, such as the document requests of module editors, which read their
 * answers themselves.
 */
export function signalUnauthorized(): void {
  unauthorizedHandler?.();
}

/**
 * Reads the CSRF token the server keeps in a cookie.
 *
 * @returns the token, or `null` if the server has not issued one yet
 */
export function csrfToken(): string | null {
  const match = /(?:^|;\s*)XSRF-TOKEN=([^;]*)/.exec(document.cookie);
  return match?.[1] === undefined ? null : decodeURIComponent(match[1]);
}

/**
 * Tells whether a request names the person it is sent for. One that asks who is signed in, or signs somebody in, is
 * sent for whoever that is.
 *
 * @param method - the HTTP method
 * @param path - the absolute path
 * @returns `true` for everything else, signing out among it
 */
function namesWriter(method: string, path: string): boolean {
  return !path.startsWith("/api/v1/setup") && (!path.startsWith("/api/v1/session") || method === "DELETE");
}

/**
 * Sends a request and turns a network failure or a refusal into an {@link ApiError}.
 *
 * @param method - the HTTP method
 * @param path - the absolute path, for example `/api/v1/projects`
 * @param init - the body and extra headers
 * @returns the successful response
 * @throws {@link ApiError} if the server is unreachable or answers with an error status
 */
async function send(method: string, path: string, init: RequestInit = {}): Promise<Response> {
  const headers = new Headers(init.headers);
  if (!headers.has("Accept")) {
    headers.set("Accept", "application/json, application/problem+json");
  }
  if (method !== "GET" && method !== "HEAD") {
    const token = csrfToken();
    if (token !== null) {
      headers.set("X-XSRF-TOKEN", token);
    }
  }
  const sender = requestWriter();
  if (namesWriter(method, path)) {
    for (const [name, value] of Object.entries(sender.headers)) {
      headers.set(name, value);
    }
  }
  let response: Response;
  try {
    response = await fetch(path, { ...init, method, headers, credentials: "same-origin" });
  } catch (reason) {
    if (init.signal?.aborted === true) {
      throw reason;
    }
    throw new ApiError(0, "Network error", null);
  }
  if (response.ok) {
    return response;
  }
  if (response.status === 401 && !path.startsWith("/api/v1/session")) {
    sender.refused();
  }
  const problem = await problemOf(response);
  signalProblem(problem.status, problem.type);
  throw problem;
}

/**
 * Reads the problem document of a refused request.
 *
 * @param response - the response with an error status
 * @returns the error to throw
 */
async function problemOf(response: Response): Promise<ApiError> {
  let detail: string | null = null;
  let type: string | null = null;
  let title = response.statusText;
  let body: unknown = undefined;
  if ((response.headers.get("Content-Type") ?? "").includes("json")) {
    try {
      body = await response.json();
      const problem = (body ?? {}) as { title?: unknown; detail?: unknown; type?: unknown };
      if (typeof problem.type === "string" && problem.type !== "about:blank") {
        type = problem.type;
      }
      if (typeof problem.title === "string") {
        title = problem.title;
      }
      if (typeof problem.detail === "string") {
        detail = problem.detail;
      }
    } catch {
      // A body that is not JSON leaves the status text as the explanation.
    }
  }
  return new ApiError(response.status, title, detail, type, body);
}

/**
 * Sends a JSON request and reads the JSON answer.
 *
 * @example
 * ```ts
 * const project = await request<Project>("POST", "/api/v1/projects", { name: "Starely" });
 * ```
 *
 * @param method - the HTTP method
 * @param path - the absolute path
 * @param body - the request body, serialized as JSON; omitted if `undefined`
 * @param signal - aborts the request
 * @param headers - further request headers
 * @param options - `keepalive` to let the request outlive the page, for a small write when the page goes away
 * @returns the parsed answer, or `undefined` for `204 No Content`
 * @throws {@link ApiError} if the server is unreachable or refuses the request
 */
export async function request<T>(
  method: string,
  path: string,
  body?: unknown,
  signal?: AbortSignal,
  headers?: Readonly<Record<string, string>>,
  options?: { readonly keepalive?: boolean },
): Promise<T> {
  const init: RequestInit = { signal, ...(options?.keepalive === true ? { keepalive: true } : {}) };
  const sent: Record<string, string> = { ...headers };
  if (body !== undefined) {
    init.body = JSON.stringify(body);
    sent["Content-Type"] = "application/json";
  }
  init.headers = sent;
  const response = await send(method, path, init);
  if (response.status === 204) {
    return undefined as T;
  }
  return (await response.json()) as T;
}

/**
 * An answer whose meaning depends on its status as well as its body, such as a sign-in that is done (`200`) or waits
 * for a second step (`202`).
 */
export interface StatusAnswer<T> {
  /** The HTTP status of the successful answer. */
  readonly status: number;
  /** The parsed body, or `undefined` for `204 No Content`. */
  readonly body: T;
}

/**
 * Sends a JSON request and reads the JSON answer together with its status.
 *
 * @example
 * ```ts
 * const answer = await requestWithStatus<User | SignInStep>("GET", "/api/v1/session");
 * if (answer.status === 202) {
 *   // a second step is pending
 * }
 * ```
 *
 * @param method - the HTTP method
 * @param path - the absolute path
 * @param body - the request body, serialized as JSON; omitted if `undefined`
 * @param signal - aborts the request
 * @returns the status and the parsed answer
 * @throws {@link ApiError} if the server is unreachable or refuses the request
 */
export async function requestWithStatus<T>(method: string, path: string, body?: unknown, signal?: AbortSignal): Promise<StatusAnswer<T>> {
  const init: RequestInit = { signal };
  if (body !== undefined) {
    init.body = JSON.stringify(body);
    init.headers = { "Content-Type": "application/json" };
  }
  const response = await send(method, path, init);
  return { status: response.status, body: (response.status === 204 ? undefined : await response.json()) as T };
}

/**
 * A file the server sent.
 */
export interface DownloadedFile {
  /** The file name from `Content-Disposition`, or the fallback. */
  fileName: string;
  /** The content. */
  blob: Blob;
  /** The response's headers, for what a download says about itself beyond its content. */
  headers: Headers;
}

/**
 * Loads a text that is not JSON, such as a CSV export.
 *
 * @param path - the absolute path
 * @param accept - the media type asked for, for example `text/csv`
 * @returns the text
 * @throws {@link ApiError} if the server is unreachable or answers with an error status
 */
export async function requestText(path: string, accept: string): Promise<string> {
  const response = await send("GET", path, { headers: { Accept: accept } });
  return response.text();
}

/**
 * Sends a JSON request whose answer is a file, for example an export.
 *
 * @param path - the absolute path
 * @param body - the request body, serialized as JSON
 * @param fallbackName - the file name if the server sends none
 * @returns the file
 * @throws {@link ApiError} if the server is unreachable or refuses the request
 */
export async function download(path: string, body: unknown, fallbackName: string): Promise<DownloadedFile> {
  const response = await send("POST", path, {
    body: JSON.stringify(body),
    headers: { "Content-Type": "application/json", Accept: "application/zip, application/problem+json" },
  });
  const disposition = response.headers.get("Content-Disposition") ?? "";
  const fileName = /filename="([^"]+)"/.exec(disposition)?.[1] ?? fallbackName;
  return { fileName, blob: await response.blob(), headers: response.headers };
}

/**
 * Sends a file as the raw request body and reads the JSON answer, for example an archive import.
 *
 * @param path - the absolute path, including any query
 * @param file - the file to send
 * @param contentType - the media type of the file
 * @returns the parsed answer
 * @throws {@link ApiError} if the server is unreachable or refuses the request
 */
export async function upload<T>(path: string, file: Blob, contentType: string): Promise<T> {
  const response = await send("POST", path, { body: file, headers: { "Content-Type": contentType } });
  return (await response.json()) as T;
}

/**
 * Sends form data, such as a file with fields beside it, and reads the JSON answer.
 *
 * @remarks
 * The browser sets the multipart content type with its boundary.
 *
 * @param path - the absolute path
 * @param form - the parts
 * @returns the parsed answer
 * @throws {@link ApiError} if the server is unreachable or refuses the request
 */
export async function uploadForm<T>(path: string, form: FormData): Promise<T> {
  const response = await send("POST", path, { body: form });
  return (await response.json()) as T;
}

/**
 * How far an upload has come.
 */
export interface UploadProgress {
  /** The bytes sent so far. */
  readonly sent: number;
  /** The bytes to send in all, or `null` while the browser does not know. */
  readonly total: number | null;
}

/**
 * Sends form data and reports how far the bytes have gone, then reads the JSON answer.
 *
 * @remarks
 * `fetch` cannot report the progress of a request body, so this goes through `XMLHttpRequest`, with the same session
 * cookie, CSRF token and problem documents as every other request. Progress counts the request body only; the server's
 * work after the last byte (checking an image, storing it) shows as "all sent".
 *
 * @param path - the absolute path
 * @param form - the parts
 * @param onProgress - called as the bytes go, at most once per browser progress event
 * @param signal - aborts the upload; the promise then rejects with an `AbortError`
 * @returns the parsed answer
 * @throws {@link ApiError} if the server is unreachable or refuses the request
 */
export function uploadFormWithProgress<T>(path: string, form: FormData, onProgress: (progress: UploadProgress) => void, signal?: AbortSignal): Promise<T> {
  return new Promise<T>((resolve, reject) => {
    const request = new XMLHttpRequest();
    request.open("POST", path);
    request.withCredentials = true;
    request.setRequestHeader("Accept", "application/json, application/problem+json");
    const token = csrfToken();
    if (token !== null) {
      request.setRequestHeader("X-XSRF-TOKEN", token);
    }
    const sender = requestWriter();
    for (const [name, value] of Object.entries(sender.headers)) {
      request.setRequestHeader(name, value);
    }
    const abort = (): void => request.abort();
    const done = (): void => signal?.removeEventListener("abort", abort);
    request.upload.onprogress = (event) => onProgress({ sent: event.loaded, total: event.lengthComputable ? event.total : null });
    request.onerror = () => {
      done();
      reject(new ApiError(0, "Network error", null));
    };
    request.onabort = () => {
      done();
      reject(new DOMException("The upload was aborted", "AbortError"));
    };
    request.onload = () => {
      done();
      const json = (): unknown => {
        try {
          return JSON.parse(request.responseText) as unknown;
        } catch {
          return undefined;
        }
      };
      if (request.status >= 200 && request.status < 300) {
        resolve(json() as T);
        return;
      }
      if (request.status === 401) {
        sender.refused();
      }
      const body = (request.getResponseHeader("Content-Type") ?? "").includes("json") ? json() : undefined;
      const problem = (body ?? {}) as { title?: unknown; detail?: unknown; type?: unknown };
      signalProblem(request.status, typeof problem.type === "string" ? problem.type : null);
      reject(
        new ApiError(
          request.status,
          typeof problem.title === "string" ? problem.title : request.statusText,
          typeof problem.detail === "string" ? problem.detail : null,
          typeof problem.type === "string" && problem.type !== "about:blank" ? problem.type : null,
          body,
        ),
      );
    };
    if (signal !== undefined) {
      if (signal.aborted) {
        reject(new DOMException("The upload was aborted", "AbortError"));
        return;
      }
      signal.addEventListener("abort", abort, { once: true });
    }
    request.send(form);
  });
}
