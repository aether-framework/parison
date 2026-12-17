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
 * Tests of what the Server settings say about the public address hosted AI clients need.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { reachabilityOf } from "./reach.ts";

describe("what the public address is", () => {
  it("says when no public address is set", () => {
    for (const unset of [null, undefined, "", "  "]) {
      assert.deepEqual(reachabilityOf(unset), { kind: "none", address: "" });
    }
  });

  it("tells an HTTPS public address from one without HTTPS", () => {
    assert.deepEqual(reachabilityOf(" https://parison.example "), { kind: "https", address: "https://parison.example" });
    assert.deepEqual(reachabilityOf("HTTPS://parison.example"), { kind: "https", address: "HTTPS://parison.example" });
    assert.deepEqual(reachabilityOf("http://parison.example"), { kind: "http", address: "http://parison.example" });
  });

  it("states only what is set, never judging the host: a localhost or private public address is taken as it is", () => {
    assert.equal(reachabilityOf("https://localhost:8443").kind, "https");
    assert.equal(reachabilityOf("https://192.168.1.20").kind, "https");
  });
});
