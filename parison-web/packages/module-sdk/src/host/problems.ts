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
 * The mapping of the shell's HTTP responses to the problem kinds of the document protocol.
 *
 * @packageDocumentation
 */

import {
  PROBLEM_TYPE_PREFIX,
  PROBLEM_TYPES,
  WRITE_REFUSED_TYPE,
  type ProblemDocument,
  type ProblemKind,
  type ProblemResult,
  type RefusedChangeView,
  type ServerProblemKind,
  type UsedLayerView,
} from "../contracts/protocol.ts";

/**
 * The server problem kinds by their problem `type`.
 */
const KINDS_BY_TYPE: ReadonlyMap<string, ServerProblemKind> = new Map(
  (Object.entries(PROBLEM_TYPES) as [ServerProblemKind, string][]).map(([kind, type]) => [type, kind]),
);

/**
 * The 409 problem types that sending the same request again cannot resolve, so they are `rejected`: a whole save of a
 * document stored in parts that lacks its parts, and a save the document's module refuses by its rules.
 */
const REJECTED_CONFLICTS: ReadonlySet<string> = new Set([
  `${PROBLEM_TYPE_PREFIX}parts-removed`,
  `${PROBLEM_TYPE_PREFIX}edit-refused`,
]);

/**
 * The problem `type` of a 403 the shell receives when the signed-in person has to agree to the server's current legal
 * documents (a privacy policy or terms of use the operator published) before anything else is answered.
 *
 * @remarks
 * The body carries `pending`, the documents and labels still to agree to. Nothing was done; the request succeeds once
 * the person agreed, so the document store treats it as `forbidden`: it keeps every change and retries. The shell shows
 * the consent step when it sees this type.
 */
export const LEGAL_AGREEMENT_REQUIRED_TYPE = `${PROBLEM_TYPE_PREFIX}legal-agreement-required`;

/**
 * The problem `type` of a 409 to an agreement whose label or text is no longer the current one: the operator published
 * a new version between showing and agreeing. Nothing was recorded; the body's `current` names the current labels.
 */
export const LEGAL_STALE_TYPE = `${PROBLEM_TYPE_PREFIX}legal-stale`;

/**
 * The problem `type` of a 422 to publishing a legal document's draft that cannot be published yet; the body's `errors`
 * name each problem with its code, its language (where it has one) and a sentence.
 */
export const LEGAL_PUBLISH_INVALID_TYPE = `${PROBLEM_TYPE_PREFIX}legal-publish-invalid`;

/**
 * The problem `type` of a 409 to saving, deleting or publishing a legal document's draft that somebody else saved or
 * published since: nothing was changed, and the body's `current` holds the version as it is now.
 */
export const LEGAL_DRAFT_STALE_TYPE = `${PROBLEM_TYPE_PREFIX}legal-draft-stale`;

/**
 * Tells whether a response asks the person to agree to the server's legal documents first.
 *
 * @example
 * ```ts
 * if (isLegalAgreementRequired(response.status, body?.type)) {
 *   showConsentStep();
 * }
 * ```
 *
 * @param status - the HTTP status
 * @param type - the problem's `type`, if any
 * @returns `true` for a 403 with {@link LEGAL_AGREEMENT_REQUIRED_TYPE}
 */
export function isLegalAgreementRequired(status: number, type: string | null | undefined): boolean {
  return status === 403 && type === LEGAL_AGREEMENT_REQUIRED_TYPE;
}

/**
 * Turns a failed response of a document request into the problem the store understands.
 *
 * @remarks
 * The table is that of `ProblemKind`: a 409 by its problem `type` (`parts-removed` is `rejected`, a 409 of an unknown
 * type is `server`); 400, 413,
 * 415, 422 and every other 4xx not named here `rejected`; 401 `unauthenticated`; 403 `forbidden`, or `write-refused`
 * with that problem `type` and at least one readable entry in `refused`, which are copied, or `server` with
 * {@link LEGAL_AGREEMENT_REQUIRED_TYPE}, because the person keeps their access and only has to agree first; 404 and 410 `gone`;
 * 408 `network`; 429 and every 5xx `server`. A `Retry-After` header, in seconds or as an HTTP date, becomes
 * `retryAfterMs`. A `rejected` save of a head that drops layers in use carries them in `usedLayers`. The message is
 * the problem's `detail`, else its `title`, else a sentence with the status.
 *
 * @example
 * ```ts
 * const response = await fetch(url, { method: "PUT", body });
 * if (!response.ok) {
 *   const body = response.headers.get("content-type")?.includes("json") ? await response.json() : null;
 *   return problemFromResponse(response.status, body, response.headers.get("retry-after"), Date.now());
 * }
 * ```
 *
 * @param status - the HTTP status, at least 400
 * @param problem - the problem document of the response, or `null` when it sent none
 * @param retryAfter - the `Retry-After` header, or `null`
 * @param now - the current instant, for a `Retry-After` date, in milliseconds since the epoch
 * @returns the problem
 */
export function problemFromResponse(status: number, problem: ProblemDocument | null, retryAfter: string | null, now: number): ProblemResult {
  let kind = problemKindOf(status, problem?.type);
  const message = problem?.detail ?? problem?.title ?? `The server answered ${status}.`;
  const wait = retryAfterMs(retryAfter, now);
  const refused = kind === "write-refused" ? refusedChanges(problem?.refused) : [];
  const used = kind === "rejected" ? usedLayersOf(problem?.usedLayers) : [];
  // A refusal that names nothing the store can keep is a plain 403: the store keeps everything and retries.
  if (kind === "write-refused" && refused.length === 0) {
    kind = "forbidden";
  }
  return {
    kind: "problem",
    problem: kind,
    status,
    message,
    ...(wait === null ? {} : { retryAfterMs: wait }),
    ...(refused.length === 0 ? {} : { refused }),
    ...(used.length === 0 ? {} : { usedLayers: used }),
  };
}

/**
 * Reads the layers in use of a problem, passing over entries that name no layer and documents that name no document.
 *
 * @param value - the problem's `usedLayers`, as the server sent it
 * @returns the readable entries
 */
function usedLayersOf(value: unknown): readonly UsedLayerView[] {
  if (!Array.isArray(value)) {
    return [];
  }
  const text = (each: unknown): string => (typeof each === "string" ? each : "");
  return (value as unknown[]).flatMap((entry) => {
    if (typeof entry !== "object" || entry === null) {
      return [];
    }
    const record = entry as { readonly kind?: unknown; readonly layer?: unknown; readonly documents?: unknown };
    if (typeof record.layer !== "string") {
      return [];
    }
    const documents = (Array.isArray(record.documents) ? (record.documents as unknown[]) : []).flatMap((each) => {
      const user = (typeof each === "object" && each !== null ? each : {}) as Readonly<Record<string, unknown>>;
      return typeof user["id"] === "string" && typeof user["name"] === "string"
        ? [{ id: user["id"], module: text(user["module"]), type: text(user["type"]), name: user["name"], location: text(user["location"]) }]
        : [];
    });
    return [{ kind: text(record.kind), layer: record.layer, documents }];
  });
}

/**
 * Reads the refused changes of a problem, passing over entries that are neither a path nor a part.
 *
 * @param value - the problem's `refused`, as the server sent it
 * @returns the readable entries
 */
function refusedChanges(value: unknown): readonly RefusedChangeView[] {
  if (!Array.isArray(value)) {
    return [];
  }
  const changes: RefusedChangeView[] = [];
  for (const entry of value as unknown[]) {
    if (typeof entry !== "object" || entry === null) {
      continue;
    }
    const record = entry as { readonly path?: unknown; readonly part?: unknown; readonly objectId?: unknown };
    if (typeof record.path === "string") {
      changes.push({ path: record.path });
    } else if (typeof record.part === "string") {
      changes.push({ part: record.part, objectId: typeof record.objectId === "string" ? record.objectId : null });
    }
  }
  return changes;
}

/**
 * Returns the problem kind of a failed response.
 *
 * @param status - the HTTP status
 * @param type - the problem `type`, or `undefined`
 * @returns the kind
 */
export function problemKindOf(status: number, type: string | undefined): ProblemKind {
  switch (status) {
    case 0:
    case 408:
      return "network";
    case 401:
      return "unauthenticated";
    case 403:
      if (isLegalAgreementRequired(status, type)) {
        // The person lost nothing: the same request goes through once they agreed, so it is kept and tried again.
        return "server";
      }
      return type === WRITE_REFUSED_TYPE ? "write-refused" : "forbidden";
    case 404:
    case 410:
      return "gone";
    case 409:
      if (type !== undefined && REJECTED_CONFLICTS.has(type)) {
        return "rejected";
      }
      return (type === undefined ? undefined : KINDS_BY_TYPE.get(type)) ?? "server";
    case 429:
      return "server";
    default:
      return status >= 400 && status < 500 ? "rejected" : "server";
  }
}

/**
 * Reads a `Retry-After` header.
 *
 * @param header - the header: a number of seconds or an HTTP date; or `null`
 * @param now - the current instant, in milliseconds since the epoch
 * @returns the pause in milliseconds, at least 0, or `null` when the header is absent or cannot be read
 */
export function retryAfterMs(header: string | null, now: number): number | null {
  if (header === null) {
    return null;
  }
  const text = header.trim();
  if (/^\d+$/.test(text)) {
    return Number(text) * 1_000;
  }
  const date = Date.parse(text);
  return Number.isNaN(date) ? null : Math.max(0, date - now);
}
