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
 * One browser that several people use: its tabs share the session and the storage, as the tabs of a real one do.
 *
 * @packageDocumentation
 */

import type { FakeHost, FakeHostOptions } from "../contracts/testing.ts";

import { continueTab, createFakeHost, shareSession } from "./fakeHost.ts";

/** A tab of a {@link FakeBrowser}. */
export interface FakeTab {
  /** The host of the page in the tab; `null` while the tab shows the sign-in page. */
  readonly host: FakeHost | null;
  /**
   * Signs somebody in. The page goes on with its host when the same person only lost their session; otherwise it gets
   * a new one and the old one is gone for good.
   *
   * @param username - who signs in
   * @returns the host the page works with now
   */
  signIn(username: string): FakeHost;
  /**
   * Signs the person of the page out, as the button in the shell does.
   *
   * @param options - `discard` answers the question that names texts the server does not have yet
   * @returns `false` when texts wait and nobody agreed to discard them; the person stays signed in then
   */
  signOut(options?: { readonly discard?: boolean }): boolean;
  /**
   * Loads the page again: everything that ran in it ends, and what the browser keeps stays.
   *
   * @returns the new host, or `null` when the page shows the sign-in again because the session is somebody else's or
   *   nobody's
   */
  reload(): FakeHost | null;
}

/** A browser with the fake server it talks to. */
export interface FakeBrowser {
  /** A host that is no tab, for the server, the clock and the storage. */
  readonly world: FakeHost;
  /** Who is signed in, or `null`. */
  readonly session: string | null;
  /** Ends the session on the server. The pages learn of it with their next request. */
  expireSession(): void;
  /**
   * Opens a tab.
   *
   * @returns the tab, at the sign-in page until somebody signs in there or it is loaded again
   */
  openTab(): FakeTab;
}

/**
 * Creates a browser that several people use.
 *
 * @remarks
 * An action that a page runs while the session is somebody else's is refused as the server refuses it, with the status
 * `401`, and its person is away from then on. Everything else of a tab is a fake host of its own.
 *
 * @example
 * ```ts
 * const browser = createFakeBrowser({ prepare: (host) => host.setAction("acme.notes.add", add) });
 * const tab = browser.openTab();
 * const anna = tab.signIn("anna");
 * browser.openTab().signIn("ben"); // Anna's page now sends nothing more
 * ```
 *
 * @param options - the options of every host, and `prepare`, which is called with each new one
 * @returns the browser, with nobody signed in and no tab open
 */
export function createFakeBrowser(options: Omit<FakeHostOptions, "peer" | "user"> & { readonly prepare?: (host: FakeHost) => void } = {}): FakeBrowser {
  const { prepare, ...hostOptions } = options;
  const world = createFakeHost(hostOptions);
  let session: string | null = null;
  const setSession = (username: string | null): void => {
    session = username;
    shareSession(world, username);
  };
  setSession(null);

  return {
    world,
    get session() {
      return session;
    },
    expireSession: () => setSession(null),
    openTab() {
      let page: FakeHost | null = null;
      let shown = false;
      const load = (username: string): FakeHost => {
        const earlier = page;
        earlier?.person.close();
        page = createFakeHost({ ...hostOptions, peer: world, user: { username, displayName: username, administrator: false } });
        if (earlier !== null) {
          continueTab(page, earlier);
        }
        prepare?.(page);
        return page;
      };
      /**
       * Returns the host of the person whose session the page shows; somebody who is away sees the sign-in page.
       *
       * @returns the host, or `null`
       */
      const here = (): FakeHost | null => (shown && page?.person.presence() === "here" ? page : null);
      let owner: string | null = null;
      return {
        get host() {
          return here();
        },
        signIn(username) {
          setSession(username);
          shown = true;
          if (page === null || owner !== username || !page.person.comeBack()) {
            owner = username;
            return load(username);
          }
          return page;
        },
        signOut({ discard = false } = {}) {
          const host = here();
          if (host === null) {
            return true;
          }
          if (host.person.waiting() > 0 && !discard) {
            return false;
          }
          if (session === owner) {
            setSession(null);
          }
          host.person.signOut();
          shown = false;
          return true;
        },
        reload() {
          page?.person.close();
          shown = session !== null;
          owner = session;
          return session === null ? null : load(session);
        },
      };
    },
  };
}
