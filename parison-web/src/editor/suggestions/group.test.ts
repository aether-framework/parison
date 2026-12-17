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
 * Tests of how the inbox orders suggestions: by agent, by run, painted chunks as one change.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { AgentReference } from "@parison/module-sdk";
import { cellsSuggestionFixture, pathSuggestionFixture, staleFixture } from "@parison/module-sdk/testing";

import { groupInbox } from "./group.ts";

/** A second agent. */
const LEKTOR: AgentReference = { connectionId: "c-lektor", name: "Lektor-Bot", ownParticipant: true, personId: "u-jonas", personName: "Jonas" };

describe("groupInbox", () => {
  it("groups by agent and run, the latest first, open changes before stale ones, and leaves decided ones out", () => {
    const groups = groupInbox([
      pathSuggestionFixture("/a", "x", "y", { id: "s1", callId: "run-1", created: "2026-12-09T10:00:00Z", reason: "Typos" }),
      staleFixture(pathSuggestionFixture("/b", "x", "y", { id: "s2", callId: "run-1", created: "2026-12-09T10:00:01Z", reason: "Typos" })),
      pathSuggestionFixture("/c", "x", "y", { id: "s3", callId: "run-1", created: "2026-12-09T10:00:02Z", reason: "Typos" }),
      pathSuggestionFixture("/d", "x", "y", { id: "s4", callId: "run-2", created: "2026-12-09T11:00:00Z", agent: LEKTOR, documentId: "d2" }),
      pathSuggestionFixture("/e", "x", "y", { id: "s5", callId: "run-3", created: "2026-12-09T10:30:00Z" }),
      pathSuggestionFixture("/f", "x", "y", { id: "s6", callId: "run-3", status: "ACCEPTED" }),
    ]);
    assert.deepEqual(groups.map((group) => group.agent.name), ["Lektor-Bot", "Claude"]);
    const claude = groups[1];
    assert.deepEqual(claude?.runs.map((run) => run.callId), ["run-3", "run-1"]);
    assert.deepEqual(claude?.runs[1]?.items.map((item) => item.key), ["s1", "s3", "s2"]);
    assert.equal(claude?.runs[1]?.reason, "Typos");
    assert.equal(claude?.runs[1]?.open, 2);
    assert.equal(claude?.runs[1]?.stale, 1);
    assert.equal(claude?.open, 3);
    assert.equal(claude?.stale, 1);
    assert.deepEqual(claude?.runs[0]?.items.map((item) => item.key), ["s5"]);
  });

  it("shows the painted chunks of one layer in one run as one change, apart for stale chunks, and filters a document", () => {
    const chunk = (id: string, x: number, overrides = {}) =>
      cellsSuggestionFixture({ chunkX: x, chunkY: 0 }, [{ x: 0, y: 0, base: 0, value: 7 }], { id, callId: "paint", ...overrides });
    const groups = groupInbox([
      chunk("c1", 0),
      chunk("c2", 1),
      staleFixture(chunk("c3", 2)),
      chunk("c4", 3, { documentId: "other" }),
      pathSuggestionFixture("/a", "x", "y", { id: "s1", callId: "paint", reason: "Different" }),
    ], "00000000-0000-4000-8000-00000000d001");
    const items = groups[0]?.runs[0]?.items ?? [];
    assert.deepEqual(items.map((item) => item.suggestions.map((each) => each.id)), [["c1", "c2"], ["s1"], ["c3"]]);
    assert.deepEqual(items.map((item) => item.status), ["OPEN", "OPEN", "STALE"]);
    assert.equal(groups[0]?.runs[0]?.reason, null, "different reasons are not said for the run");
    assert.deepEqual(groups[0]?.runs[0]?.documentIds, ["00000000-0000-4000-8000-00000000d001"]);
  });

  it("returns nothing for nothing", () => {
    assert.deepEqual(groupInbox([]), []);
  });
});
