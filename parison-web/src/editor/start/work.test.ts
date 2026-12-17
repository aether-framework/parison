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
 * Tests of the start page's work, worked out for two module sketches that are not Translation: a map module whose
 * work has no language, and a voice module that records lines per language.
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { ModuleInfo } from "../../api/types.ts";
import { deriveSetup } from "../../modules/runtime/setup.ts";
import type { DocumentChange } from "../../api/types.ts";
import { continueTarget, labelValues, projectStatus, startWork, teamWork, visitChanges, visitTreeChanges, type WorkDocument } from "./work.ts";

/** A map module: problems and missing regions, no languages. */
const TILEMAP = {
  id: "acme.tilemap",
  state: "ACTIVE",
  displayName: "Maps",
  activities: [
    { id: "paint-maps", displayName: { text: "Paint maps", translations: {} }, areas: ["map"], perLanguage: false },
    { id: "place-objects", displayName: { text: "Place objects", translations: {} }, areas: ["map"], perLanguage: false },
  ],
  documents: [
    {
      name: "map",
      queues: [
        { id: "empty-regions", name: { text: "Empty regions", translations: { de: "Leere Regionen" } }, state: "MISSING", activities: ["paint-maps"] },
        { id: "unplaced-spawns", name: { text: "Unplaced spawn points", translations: {} }, state: "PROBLEM", activities: ["place-objects"] },
      ],
    },
  ],
} as unknown as ModuleInfo;

/** A voice module: lines to record per language. */
const VOICE = {
  id: "acme.voice",
  state: "ACTIVE",
  displayName: "Voice",
  activities: [{ id: "record", displayName: { text: "Record lines", translations: {} }, areas: ["script"], perLanguage: true }],
  documents: [
    {
      name: "script",
      queues: [{ id: "to-record", name: { text: "Lines to record", translations: {} }, state: "MISSING", activities: ["record"] }],
    },
  ],
} as unknown as ModuleInfo;

const MODULES = [TILEMAP, VOICE];
const ORDER = ["acme.tilemap", "acme.voice"];

/**
 * Builds a document.
 *
 * @param fields - the fields
 * @returns the document
 */
function doc(fields: Partial<WorkDocument> & Pick<WorkDocument, "id" | "module" | "type">): WorkDocument {
  return { name: fields.id, progress: [], work: [], ...fields };
}

const CAVE = doc({ id: "cave", module: "acme.tilemap", type: "map", work: [{ queue: "empty-regions", count: 3 }, { queue: "unplaced-spawns", count: 1 }] });
const GROVE = doc({ id: "grove", module: "acme.tilemap", type: "map", work: [{ queue: "empty-regions", count: 9 }] });
const HARBOR = doc({
  id: "harbor",
  module: "acme.voice",
  type: "script",
  progress: [
    { kind: "LANGUAGE", id: "ja", done: 4, total: 10 },
    { kind: "LANGUAGE", id: "de", done: 10, total: 10 },
  ],
  work: [{ queue: "to-record", scope: { kind: "LANGUAGE", id: "ja" }, count: 6 }, { queue: "to-record", scope: { kind: "LANGUAGE", id: "fr" }, count: 2 }],
});
const DOCUMENTS = [HARBOR, CAVE, GROVE];

/**
 * The setup of a person who chose some activities.
 *
 * @param activities - the qualified activity ids
 * @returns the setup
 */
function setupOf(activities: string[] | null): ReturnType<typeof deriveSetup> {
  return deriveSetup(
    { activities, preferences: {} },
    MODULES.map((module) => ({ id: module.id ?? "", activities: module.activities, documents: module.documents })),
  );
}

describe("startWork", () => {
  it("sums every queue per module in declaration order, the document with the most first", () => {
    const work = startWork(DOCUMENTS, MODULES, ORDER, null, null, "en");
    assert.deepEqual(work.mine.map((entry) => entry.module), ["acme.tilemap", "acme.voice"]);
    const maps = work.mine[0];
    assert.deepEqual(maps?.totals.map((total) => [total.queue, total.name, total.state, total.count, total.top.id]), [
      ["empty-regions", "Empty regions", "MISSING", 12, "grove"],
      ["unplaced-spawns", "Unplaced spawn points", "PROBLEM", 1, "cave"],
    ]);
    assert.deepEqual(maps?.documents.map((entry) => [entry.document.id, entry.total, entry.intent]), [
      ["grove", 9, { queue: "empty-regions" }],
      ["cave", 4, { queue: "empty-regions" }],
    ]);
    assert.equal(work.mine[1]?.totals[0]?.count, 8);
    assert.equal(work.open, 21);
    assert.deepEqual(work.other, []);
  });

  it("counts only the language focus, and work without a language for everyone", () => {
    const work = startWork(DOCUMENTS, MODULES, ORDER, null, "ja", "de");
    assert.equal(work.mine[0]?.totals[0]?.name, "Leere Regionen");
    assert.equal(work.mine[1]?.totals[0]?.count, 6);
    assert.equal(work.mine[1]?.documents[0]?.facet?.id, "ja");
    const german = startWork(DOCUMENTS, MODULES, ORDER, null, "de", "en");
    assert.deepEqual(german.mine.map((entry) => entry.module), ["acme.tilemap"]);
  });

  it("puts the queues of activities the person did not choose under the other work", () => {
    const work = startWork(DOCUMENTS, MODULES, ORDER, setupOf(["acme.tilemap:place-objects"]), null, "en");
    assert.deepEqual(work.mine.map((entry) => [entry.module, entry.totals.map((total) => total.queue)]), [["acme.tilemap", ["unplaced-spawns"]]]);
    assert.equal(work.mine[0]?.documents[0]?.intent?.["queue"], "unplaced-spawns");
    assert.deepEqual(work.other.map((entry) => [entry.module, entry.totals.map((total) => total.queue)]), [
      ["acme.tilemap", ["empty-regions"]],
      ["acme.voice", ["to-record"]],
    ]);
    assert.equal(work.open, 1);
  });

  it("is empty when nothing is open, and counts the documents that are done", () => {
    const done = doc({ id: "done", module: "acme.voice", type: "script", progress: [{ kind: "LANGUAGE", id: "ja", done: 3, total: 3 }] });
    const work = startWork([done], MODULES, ORDER, null, "ja", "en");
    assert.equal(work.open, 0);
    assert.deepEqual(work.mine, []);
  });

  it("falls back to the progress breakdown when a module reported no work counts, under the type's queue for a state", () => {
    const stale = doc({
      id: "old",
      module: "acme.voice",
      type: "script",
      work: [],
      progress: [{ kind: "LANGUAGE", id: "ja", done: 2, total: 10, breakdown: { DONE: 2, MISSING: 5, PROBLEM: 1, LATER: 2 } }],
    });
    const work = startWork([stale], MODULES, ORDER, null, "ja", "en");
    assert.deepEqual(work.mine[0]?.totals.map((total) => [total.key, total.queue, total.name, total.count]), [
      ["state:PROBLEM", null, null, 1],
      ["state:ATTENTION", null, null, 2],
      ["to-record", "to-record", "Lines to record", 5],
    ]);
    assert.deepEqual(work.mine[0]?.documents[0]?.intent, { queue: "to-record" });
    const plain = doc({ id: "plain", module: "acme.voice", type: "script", progress: [{ kind: "PLAIN", id: "all", done: 1, total: 4, breakdown: { DONE: 1, MISSING: 3 } }] });
    const map = doc({ id: "map", module: "acme.tilemap", type: "map", progress: [{ kind: "PLAIN", id: "all", done: 1, total: 4, breakdown: { DONE: 1, IN_PROGRESS: 3 } }] });
    const both = startWork([plain, map], MODULES, ORDER, null, null, "en");
    assert.equal(both.mine[0]?.totals[0]?.key, "state:IN_PROGRESS");
    assert.equal(both.mine[1]?.totals[0]?.key, "to-record");
  });

  it("counts nothing in documents of a module the project turned off", () => {
    const kept = doc({ id: "kept", module: "acme.voice", type: "script", work: [{ queue: "to-record", count: 9 }] });
    const work = startWork([kept], MODULES, ["acme.tilemap"], null, null, "en");
    assert.equal(work.open, 0);
    assert.deepEqual([...work.mine, ...work.other], []);
  });

  it("ignores counts of queues the type does not declare", () => {
    const odd = doc({ id: "odd", module: "acme.tilemap", type: "map", work: [{ queue: "retired", count: 5 }] });
    assert.equal(startWork([odd], MODULES, ORDER, null, null, "en").open, 0);
  });
});

describe("teamWork", () => {
  it("counts every queue in every language, whatever the person chose", () => {
    const work = teamWork(DOCUMENTS, MODULES, ORDER, setupOf(["acme.tilemap:place-objects"]), "en");
    assert.deepEqual(work.mine.map((entry) => [entry.module, entry.totals.map((total) => [total.queue, total.count])]), [
      ["acme.tilemap", [["empty-regions", 12], ["unplaced-spawns", 1]]],
      ["acme.voice", [["to-record", 8]]],
    ]);
    assert.equal(work.open, 21);
    assert.deepEqual(work.other, []);
  });
});

describe("projectStatus", () => {
  it("sums each document's facets, or takes the focus, the least finished first, and leaves out what reports nothing", () => {
    const done = doc({ id: "dock", module: "acme.voice", type: "script", progress: [{ kind: "LANGUAGE", id: "ja", done: 3, total: 3 }] });
    const status = projectStatus([...DOCUMENTS, done], ORDER, null, "en");
    assert.deepEqual(status.map((entry) => entry.module), ["acme.voice"]);
    assert.deepEqual(status[0]?.documents.map((entry) => [entry.document.id, entry.done, entry.total]), [
      ["harbor", 14, 20],
      ["dock", 3, 3],
    ]);
    assert.equal(status[0]?.complete, 1);
    assert.deepEqual(status[0]?.documents[0]?.segments, [{ state: "DONE", count: 14 }]);
    const japanese = projectStatus(DOCUMENTS, ORDER, "ja", "en");
    assert.deepEqual(japanese[0]?.documents.map((entry) => [entry.document.id, entry.done, entry.total]), [["harbor", 4, 10]]);
    assert.deepEqual(projectStatus(DOCUMENTS, ["acme.tilemap"], null, "en"), []);
  });
});

describe("continueTarget", () => {
  const resume = { module: "acme.voice", document: "harbor", label: { key: "resume.line", values: { line: 3 } }, intent: { queue: "to-record" }, at: "2026-11-27T09:00:00Z" };

  it("takes the resume point while its document exists", () => {
    const target = continueTarget(resume, [], DOCUMENTS);
    assert.equal(target?.document.id, "harbor");
    assert.deepEqual(target?.intent, { queue: "to-record" });
    assert.equal(target?.label?.key, "resume.line");
  });

  it("falls back to the document opened last", () => {
    const target = continueTarget({ ...resume, document: "gone" }, [{ document: { id: "gone" }, touchedAt: "x" }, { document: { id: "cave" }, touchedAt: "2026-11-27T08:00:00Z" }], DOCUMENTS);
    assert.equal(target?.document.id, "cave");
    assert.equal(target?.label, null);
    assert.equal(target?.intent, null);
    assert.equal(continueTarget(null, [], DOCUMENTS), null);
  });
});

describe("visitChanges", () => {
  it("is null on the first visit and drops changes of deleted documents", () => {
    assert.equal(visitChanges({ since: null, entries: [] }, DOCUMENTS), null);
    const entry = { documentId: "cave", user: null, changes: 2, latestAt: "2026-11-27T09:00:00Z" };
    const gone = { ...entry, documentId: "gone" };
    assert.deepEqual(visitChanges({ since: "2026-11-26T10:00:00Z", entries: [entry, gone] }, DOCUMENTS)?.map((change) => change.document.id), ["cave"]);
  });
});

describe("labelValues", () => {
  it("names a language in the reader's language and keeps texts and numbers", () => {
    const stored = { position: 37, list: "x", language: { kind: "language", tag: "de" } } as const;
    assert.deepEqual(labelValues(stored, "en"), { position: 37, list: "x", language: "German" });
    assert.deepEqual(labelValues(stored, "de"), { position: 37, list: "x", language: "Deutsch" });
    assert.deepEqual(labelValues(stored, "ja"), { position: 37, list: "x", language: "ドイツ語" });
  });

  it("falls back to the tag for a tag the browser cannot name", () => {
    assert.equal(labelValues({ language: { kind: "language", tag: "not a tag!" } }, "en")["language"], "not a tag!");
  });
});

describe("visitTreeChanges", () => {
  /**
   * Builds a move.
   *
   * @param id - the change id
   * @param document - the document moved
   * @param user - who moved it
   * @param folder - where it went, `null` for the top
   * @returns the change
   */
  const move = (id: string, document: string, user: string, folder: string | null): DocumentChange => ({
    id,
    kind: "MOVED",
    at: "2026-11-27T09:00:00Z",
    user: { username: user, displayName: user } as DocumentChange["user"],
    project: { id: "p1", name: "Starely" },
    document: { id: document, name: document, deleted: false },
    module: "acme.maps",
    type: "map",
    from: { folder: null, location: "", hidden: false },
    to: { folder, location: folder ?? "", hidden: false },
  });

  it("takes one person's moves to one place in a row together, counting each document once", () => {
    const rows = visitTreeChanges({ since: "2026-11-26T00:00:00Z", entries: [], tree: [move("1", "a", "anna", "ch"), move("2", "b", "anna", "ch"), move("3", "a", "anna", "ch"), move("4", "c", "lina", "ch"), move("5", "d", "lina", null)] });
    assert.deepEqual(rows?.map((row) => `${row.change.id}:${row.count}`), ["1:2", "4:1", "5:1"]);
  });

  it("knows nothing before a visit, and reads a missing list as nothing", () => {
    assert.equal(visitTreeChanges({ since: null, entries: [] }), null);
    assert.equal(visitTreeChanges(undefined), null);
    assert.deepEqual(visitTreeChanges({ since: "2026-11-26T00:00:00Z", entries: [] }), []);
  });
});
