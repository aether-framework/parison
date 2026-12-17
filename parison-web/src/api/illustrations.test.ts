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
 * Tests of finding an illustration: a module's and Parison's own are followed, any other listed path is not.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { findIllustration } from "./illustrations.ts";

/**
 * Lists one illustration at a path.
 *
 * @param url - the listed path
 * @returns the listing
 */
function listed(url: string): { illustrations: { name: string; url: string; scene: boolean }[] } {
  return { illustrations: [{ name: "news", url, scene: false }] };
}

describe("finding an illustration", () => {
  it("follows a module's path and the releases' path, where Parison's own pictures are served", () => {
    assert.notEqual(findIllustration(listed("/api/v1/modules/acme.tilemap/illustrations/news"), "news"), null);
    assert.notEqual(findIllustration(listed("/api/v1/releases/shell/illustrations/news"), "news"), null);
  });

  it("follows no other path, and nothing without a module or a name", () => {
    for (const url of [
      "/api/v1/me",
      "https://example.com/api/v1/releases/shell/illustrations/news",
      "/api/v1/releases/shell/screenshots/news",
      "/api/v1/releases/shell/illustrations/news?x=1",
      "/api/v1/releases/a/b/illustrations/news",
      "/api/v1/projects/p/illustrations/news",
    ]) {
      assert.equal(findIllustration(listed(url), "news"), null, url);
    }
    assert.equal(findIllustration(undefined, "news"), null);
    assert.equal(findIllustration(listed("/api/v1/releases/shell/illustrations/news"), undefined), null);
    assert.equal(findIllustration(listed("/api/v1/releases/shell/illustrations/news"), "other"), null);
  });
});
