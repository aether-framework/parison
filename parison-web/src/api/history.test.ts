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

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { CHANGE_KIND_HEADER, historyKey, historyPath, lastChangesPath } from "./history.ts";

describe("history addresses", () => {
  it("names the history resource of a document", () => {
    assert.equal(historyKey("p1", "d1"), "/api/v1/projects/p1/documents/d1/history");
  });

  it("encodes the path, the cursor and the page size, and leaves out what is absent", () => {
    assert.equal(historyPath("p", "d"), "/api/v1/projects/p/documents/d/history");
    assert.equal(historyPath("p", "d", { path: "" }), "/api/v1/projects/p/documents/d/history");
    assert.equal(historyPath("p", "d", { path: "/entries/{019a}/texts/ja", before: "c1", limit: 20 }),
      "/api/v1/projects/p/documents/d/history?path=%2Fentries%2F%7B019a%7D%2Ftexts%2Fja&before=c1&limit=20");
    assert.equal(historyPath("p", "d", { path: "/a~1b c" }), "/api/v1/projects/p/documents/d/history?path=%2Fa%7E1b+c");
  });

  it("asks for the latest changes under a prefix or of the whole content", () => {
    assert.equal(lastChangesPath("p", "d"), "/api/v1/projects/p/documents/d/history/latest");
    assert.equal(lastChangesPath("p", "d", "/entries"), "/api/v1/projects/p/documents/d/history/latest?prefix=%2Fentries");
  });

  it("names the header the server reads the change kind from", () => {
    assert.equal(CHANGE_KIND_HEADER, "Parison-Change-Kind");
  });
});
