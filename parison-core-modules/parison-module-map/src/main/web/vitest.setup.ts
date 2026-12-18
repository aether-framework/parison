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
 * Setup of the component tests: how long Testing Library waits for the page to reach an expected state, and that no
 * request leaves the test process.
 *
 * @remarks
 * Testing Library's `waitFor` and `findBy…` give up after one second by default. The first test of a file that renders
 * a lazily loaded view waits for Vite to transform that view and everything it imports, which takes longer than a
 * second on a machine that runs the rest of the build at the same time, and the test then fails although the page is
 * right. Five seconds covers that transform; the test's own ten-second bound still ends a page that never gets there.
 * On CI both are as much longer as `patience` says.
 *
 * happy-dom's `fetch` is a real HTTP client, and the page's address is `http://localhost:3000`. A view that loads
 * something its test does not mock would open a connection there, which fails with `ECONNREFUSED` (or reaches whatever
 * else listens on that port) and prints the error into the test output after the test has ended. The interceptor
 * answers every such request in the process instead, with a `503` that names the request, exactly as a server that
 * is down would: the view shows its error state, and nothing goes out. A test that cares about a request still mocks
 * its API module or stubs `fetch`; both replace this answer.
 *
 * After every test the setup lets what the test left behind run out while the page still exists. A view that was just
 * unmounted ends its map stage one task later, and React keeps updates it has queued in a task of its own; both
 * reach for `window`, and a machine under load can run them only after the test environment is gone, which fails the
 * whole run with `window is not defined` although every test passed. This hook is registered before the test files'
 * own, so it runs after their cleanup.
 *
 * @packageDocumentation
 */

import { configure } from "@testing-library/react";
import { afterEach, vi } from "vitest";
import type { IFetchInterceptor } from "happy-dom";

import { patience } from "../../../../../parison-web/packages/module-sdk/src/testing/patience.ts";

configure({ asyncUtilTimeout: patience(5_000) });

/** The part of happy-dom's window that holds the browser settings. */
interface HappyDomWindow {
  readonly happyDOM: { readonly settings: { readonly fetch: { interceptor: IFetchInterceptor | null } } };
}

(globalThis as unknown as HappyDomWindow).happyDOM.settings.fetch.interceptor = {
  beforeAsyncRequest: ({ request, window }) =>
    Promise.resolve(new window.Response(`No server in the component tests: ${request.method} ${request.url}`, {
      status: 503,
      statusText: "Service Unavailable",
      headers: { "Content-Type": "text/plain" },
    })),
};

/**
 * Lets the tasks a finished test left queued run, while the page is still there.
 *
 * @returns a promise that settles after the timers and the immediates queued so far have run
 */
function settle(): Promise<void> {
  return new Promise((resolve) => {
    setTimeout(() => setImmediate(() => setTimeout(resolve, 0)), 0);
  });
}

afterEach(async () => {
  // A test that left fake timers installed has no real tasks to wait for, and its own timers would never fire.
  if (vi.isFakeTimers()) {
    return;
  }
  await settle();
  await settle();
});
