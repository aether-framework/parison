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
 * Where the login goes once the person is signed in: back to the page that asked for it.
 *
 * @packageDocumentation
 */

/**
 * The page the login returns to.
 */
export interface LoginTarget {
  /** The path with its query, always on this server, such as `/projects/42` or `/oauth2/authorize?client_id=…`. */
  readonly path: string;
  /**
   * Whether the path belongs to the server rather than to the shell, so the browser has to load it as a whole page:
   * the authorization endpoint an agent's sign-in returns to.
   */
  readonly wholePage: boolean;
}

/** The server paths the login may hand the whole page to: the authorization endpoint of agents' sign-ins. */
const SERVER_PATHS = ["/oauth2/authorize"];

/**
 * Decides where the login returns to.
 *
 * @remarks
 * A page of the shell that sent the person to the login passes itself as router state; the server's authorization
 * endpoint, which cannot set router state, passes itself as `?next=` in the login's address. The router state wins.
 * Either is used only when it is a path on this server: it starts with a single `/`, has no backslash, no control
 * character and no scheme or host of its own, so a crafted link to the login can never send a signed-in person to
 * another site. Anything else returns to the start page.
 *
 * A path of the shell is opened inside the shell; the authorization endpoint is loaded as a whole page, so the server
 * can answer it.
 *
 * @param search - the login's query string, such as `?next=%2Foauth2%2Fauthorize%3F…`
 * @param statePath - the path a page of the shell passed as router state, if any
 * @returns the target
 *
 * @example
 * ```ts
 * loginTarget("?next=%2Foauth2%2Fauthorize%3Fclient_id%3Dabc", undefined);
 * // { path: "/oauth2/authorize?client_id=abc", wholePage: true }
 * loginTarget("?next=https%3A%2F%2Fevil.example", undefined);
 * // { path: "/", wholePage: false }
 * ```
 */
export function loginTarget(search: string, statePath: string | undefined): LoginTarget {
  const fromState = statePath === undefined ? null : onThisServer(statePath);
  if (fromState !== null) {
    return { path: fromState, wholePage: false };
  }
  const next = new URLSearchParams(search).get("next");
  const fromQuery = next === null ? null : onThisServer(next);
  if (fromQuery === null) {
    return { path: "/", wholePage: false };
  }
  const pathname = fromQuery.split(/[?#]/u, 1)[0] ?? "";
  return { path: fromQuery, wholePage: SERVER_PATHS.includes(pathname) };
}

/**
 * Checks that a path stays on this server.
 *
 * @param path - the path
 * @returns the path as given, or `null` if it could lead anywhere else
 */
function onThisServer(path: string): string | null {
  // eslint-disable-next-line no-control-regex -- control characters are exactly what is refused here
  if (!path.startsWith("/") || path.startsWith("//") || /[\\\u0000-\u001f\u007f]/u.test(path)) {
    return null;
  }
  const base = "http://parison.invalid";
  let resolved: URL;
  try {
    resolved = new URL(path, base);
  } catch {
    return null;
  }
  return resolved.origin === base ? path : null;
}
