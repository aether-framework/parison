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
 * Tests of asking the explorer to show a folder or a document: a request waits for a tree of its project and is taken once.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { requestReveal, subscribeReveal, takeReveal } from "./reveal.ts";

describe("requestReveal", () => {
  it("tells every listener and waits for one tree of the project to take it", () => {
    const heard: string[] = [];
    const stop = subscribeReveal((request) => heard.push(`${request.projectId}/${request.folderId}`));
    requestReveal("p1", "f-son");
    stop();
    requestReveal("p1", "f-caves");
    assert.deepEqual(heard, ["p1/f-son"]);
    assert.equal(takeReveal("p2"), null);
    assert.deepEqual(takeReveal("p1"), { folderId: "f-caves" });
    assert.equal(takeReveal("p1"), null);
  });

  it("carries a document to show inside its folder, also at the top of the project", () => {
    requestReveal("p1", "f-son", "cave");
    assert.deepEqual(takeReveal("p1"), { folderId: "f-son", documentId: "cave" });
    requestReveal("p1", null, "grove");
    assert.deepEqual(takeReveal("p1"), { folderId: null, documentId: "grove" });
  });
});
