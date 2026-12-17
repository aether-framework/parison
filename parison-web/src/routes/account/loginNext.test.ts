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
 * Tests of where the login returns to: pages of the shell, the authorization endpoint of agents' sign-ins, and every
 * address that would lead off the server.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { loginTarget } from "./loginNext.ts";

describe("loginTarget", () => {
  it("returns to the page of the shell that asked, inside the shell", () => {
    assert.deepEqual(loginTarget("", "/projects/42?tab=files"), { path: "/projects/42?tab=files", wholePage: false });
  });

  it("prefers the shell's router state over the address", () => {
    assert.deepEqual(loginTarget("?next=%2Foauth2%2Fauthorize%3Fclient_id%3Dabc", "/account"), { path: "/account", wholePage: false });
  });

  it("hands an agent's authorization request back to the server as a whole page, its parameters untouched", () => {
    const authorize = "/oauth2/authorize?response_type=code&client_id=abc&redirect_uri=https%3A%2F%2Fclaude.ai%2Fapi%2Fmcp%2Fauth_callback&state=s+1";
    assert.deepEqual(loginTarget(`?next=${encodeURIComponent(authorize)}`, undefined), { path: authorize, wholePage: true });
  });

  it("opens any other path of the address inside the shell", () => {
    assert.deepEqual(loginTarget("?next=%2Fprojects", undefined), { path: "/projects", wholePage: false });
    assert.deepEqual(loginTarget("?next=%2Foauth2%2Ftoken", undefined), { path: "/oauth2/token", wholePage: false });
  });

  it("refuses every address that leads off the server and returns to the start page", () => {
    for (const next of [
      "https://evil.example/oauth2/authorize",
      "//evil.example/oauth2/authorize",
      "/\\evil.example",
      "\\\\evil.example",
      "javascript:alert(1)",
      "oauth2/authorize",
      "/oauth2/authorize\n",
      "/\u0000x",
      "",
      " /projects",
    ]) {
      assert.deepEqual(loginTarget(`?next=${encodeURIComponent(next)}`, undefined), { path: "/", wholePage: false }, next);
      assert.deepEqual(loginTarget("", next), { path: "/", wholePage: false }, next);
    }
  });

  it("returns to the start page without any hint", () => {
    assert.deepEqual(loginTarget("", undefined), { path: "/", wholePage: false });
  });
});
