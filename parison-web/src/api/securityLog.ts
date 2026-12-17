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
 * The security log as server administrators read it: who did what, when and from where.
 *
 * @packageDocumentation
 */

import { request } from "@/api/client";

/** Through what an entry happened. */
export type SecurityEventVia = "BROWSER" | "API_TOKEN" | "AGENT" | "HOST" | "SERVER";

/** A person named in an entry. */
export interface SecurityEventPerson {
  /** The username the account had when the entry was written. */
  readonly username: string;
  /** The account's display name now, `null` if the account no longer exists. */
  readonly displayName: string | null;
}

/** One entry of the security log. */
export interface SecurityEvent {
  /** The entry number, higher for later entries. */
  readonly id: number;
  /** When it happened, as an ISO-8601 instant. */
  readonly occurredAt: string;
  /** What happened, such as `SIGN_IN_FAILED`. */
  readonly kind: string;
  /** Through what it happened. */
  readonly via: SecurityEventVia;
  /** Who acted, `null` if nobody signed in acted. */
  readonly actor: SecurityEventPerson | null;
  /** Whose account it concerns, `null` if none. */
  readonly subject: SecurityEventPerson | null;
  /** The network address of the request, `null` outside a request. */
  readonly address: string | null;
  /** The user agent of the request, `null` outside a request. */
  readonly userAgent: string | null;
  /** Further short facts by name, such as the sign-in method; never a secret. */
  readonly details: Readonly<Record<string, string>>;
}

/** A page of the security log, newest entry first. */
export interface SecurityEventPage {
  /** The entries, newest first. */
  readonly events: readonly SecurityEvent[];
  /** The value of `before` that reads the next, older page, `null` on the last page. */
  readonly next: number | null;
}

/** What a page of the log is limited to; every part is optional. */
export interface SecurityEventQuery {
  /** The username of a person who acted or whose account the entries concern. */
  readonly person?: string;
  /** The kinds to return; empty or absent for every kind. */
  readonly kinds?: readonly string[];
  /** Only entries after this instant, ISO-8601. */
  readonly since?: string;
  /** Only entries numbered below this one: the `next` of the previous page. */
  readonly before?: number;
  /** The largest number of entries, 1 to 200. */
  readonly limit?: number;
}

/** The address of the security log. */
export const SECURITY_EVENTS = "/api/v1/security-events";

/**
 * Builds the address of one page of the log, so the same query is the same resource key.
 *
 * @param query - what the page is limited to
 * @returns the address with its query string
 */
export function securityEventsPath(query: SecurityEventQuery): string {
  const parameters = new URLSearchParams();
  if (query.person !== undefined) {
    parameters.set("person", query.person);
  }
  for (const kind of query.kinds ?? []) {
    parameters.append("kind", kind);
  }
  if (query.since !== undefined) {
    parameters.set("since", query.since);
  }
  if (query.before !== undefined) {
    parameters.set("before", String(query.before));
  }
  if (query.limit !== undefined) {
    parameters.set("limit", String(query.limit));
  }
  const text = parameters.toString();
  return text === "" ? SECURITY_EVENTS : `${SECURITY_EVENTS}?${text}`;
}

/**
 * Reads one page of the security log.
 *
 * @param query - what the page is limited to
 * @param signal - aborts the request
 * @returns the page, newest entry first
 */
export function getSecurityEvents(query: SecurityEventQuery, signal?: AbortSignal): Promise<SecurityEventPage> {
  return request("GET", securityEventsPath(query), undefined, signal);
}
