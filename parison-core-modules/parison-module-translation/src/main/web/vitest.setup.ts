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
 * @packageDocumentation
 */

import { configure } from "@testing-library/react";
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
