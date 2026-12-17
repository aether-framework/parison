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

import {
  changesByDocument,
  changesPath,
  totalChanges,
  VISIT_HEARTBEAT_MS,
  visitPath,
  type DocumentChanges,
  type ProjectChanges,
} from "./visits.ts";
import { compareSystem } from "./system.ts";
import type { SystemInfo } from "./types.ts";

const mara = { username: "mara", displayName: "Mara", colorIndex: 1 };

function entry(documentId: string, changes: number, latestAt: string): DocumentChanges {
  return { documentId, user: mara, changes, latestAt };
}

describe("visit addresses", () => {
  it("names the visit and the changes of a project", () => {
    assert.equal(visitPath("p1"), "/api/v1/projects/p1/visit");
    assert.equal(changesPath("p1"), "/api/v1/projects/p1/changes");
  });

  it("encodes the time and the project id", () => {
    assert.equal(changesPath("p 1", "2026-11-24T14:02:00Z"),
      "/api/v1/projects/p%201/changes?since=2026-11-24T14%3A02%3A00Z");
    assert.equal(visitPath("a/b"), "/api/v1/projects/a%2Fb/visit");
  });

  it("beats within the 30 minutes after which a visit ends", () => {
    assert.ok(VISIT_HEARTBEAT_MS < 30 * 60 * 1000);
  });
});

describe("changes by document", () => {
  const changes: ProjectChanges = {
    since: "2026-11-24T14:02:00Z",
    entries: [
      entry("d1", 3, "2026-11-25T10:00:00Z"),
      entry("d2", 1, "2026-11-25T09:00:00Z"),
      { documentId: "d1", user: null, changes: 2, latestAt: "2026-11-25T08:00:00Z" },
    ],
  };

  it("groups the entries and keeps the server's order inside a group", () => {
    const grouped = changesByDocument(changes);

    assert.deepEqual([...grouped.keys()], ["d1", "d2"]);
    assert.deepEqual(grouped.get("d1")?.map((item) => item.changes), [3, 2]);
    assert.equal(grouped.get("d3"), undefined);
  });

  it("has no groups without entries", () => {
    assert.equal(changesByDocument({ since: null, entries: [] }).size, 0);
  });

  it("sums the changed properties", () => {
    assert.equal(totalChanges(changes.entries), 6);
    assert.equal(totalChanges([]), 0);
  });
});

describe("telling an update from a restart", () => {
  const baseline: SystemInfo = { name: "Parison", version: "0.1.0", bootId: "a", modulesHash: "m1", history: { retentionDays: 365, maxEntriesPerPath: 200 } };

  it("sees the same run as no change", () => {
    assert.equal(compareSystem(baseline, { ...baseline }), "none");
  });

  it("sees a restart with the same version and modules as a restart, not an update", () => {
    assert.equal(compareSystem(baseline, { ...baseline, bootId: "b" }), "restarted");
  });

  it("sees a new version as an update", () => {
    assert.equal(compareSystem(baseline, { ...baseline, bootId: "b", version: "0.2.0" }), "updated");
  });

  it("sees a changed module set as an update, with or without a restart", () => {
    assert.equal(compareSystem(baseline, { ...baseline, modulesHash: "m2" }), "updated");
    assert.equal(compareSystem(baseline, { ...baseline, bootId: "b", modulesHash: "m2" }), "updated");
  });
});
