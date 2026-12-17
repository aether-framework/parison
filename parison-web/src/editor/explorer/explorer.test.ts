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
 * Tests of what the explorer shows, with a map module sketch and a text module sketch, neither of them Translation:
 * human names in the tree, markers from work counts by `ProgressState` precedence, the language focus, the setup's
 * open areas, and the stored collapse.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { DocumentSummary, ModuleInfo } from "../../api/types.ts";
import { rememberModuleNames } from "../../lib/moduleNames.ts";
import { projectStatus } from "../start/work.ts";
import { deriveSetup } from "../../modules/runtime/setup.ts";
import {
  areaMarker,
  buildTree,
  collapsedFor,
  documentMarker,
  donePercent,
  orderedFacets,
  parseCollapse,
  progressMarker,
  reportedLanguages,
  reportsLanguages,
  setupSignature,
} from "./explorer.ts";

/**
 * Builds a localized text.
 *
 * @param value - the text
 * @param translations - its translations by language tag
 * @returns the localized text
 */
function text(value: string, translations: Record<string, string> = {}): { text: string; translations: Record<string, string> } {
  return { text: value, translations };
}

/** The map module sketch: two document types, so its area has type folders. */
const TILEMAP: ModuleInfo = {
  file: "tilemap.jar",
  state: "ACTIVE",
  id: "acme.tilemap",
  version: "1.0.0",
  displayName: "Maps",
  displayNames: { de: "Karten", ja: "マップ" },
  problems: [],
  icon: "map",
  documents: [
    {
      name: "map",
      dataVersion: 1,
      formats: [],
      displayName: text("Map", { de: "Karte" }),
      queues: [
        { id: "unplaced-spawns", name: text("Unplaced spawn points"), state: "PROBLEM", activities: ["place-objects"] },
        { id: "empty-regions", name: text("Empty regions", { de: "Leere Bereiche" }), state: "MISSING", activities: ["paint-maps"] },
        { id: "tileset-changed", name: text("Tileset changed"), state: "ATTENTION", activities: ["paint-maps"] },
      ],
    },
    { name: "tileset", dataVersion: 1, formats: [], displayName: text("Tileset") },
  ],
  warnings: [],
  activities: [
    { id: "paint-maps", displayName: text("Paint maps"), areas: ["map", "tileset"], perLanguage: false },
    { id: "place-objects", displayName: text("Place objects"), areas: ["map"], perLanguage: false },
  ],
  ui: null,
  sha256: null,
  installedAt: null,
} as ModuleInfo;

/** The text module sketch: one type, queues per language. */
const LINES: ModuleInfo = {
  ...TILEMAP,
  file: "lines.jar",
  id: "acme.lines",
  displayName: "Voice lines",
  displayNames: {},
  icon: "music",
  documents: [
    {
      name: "script",
      dataVersion: 1,
      formats: [],
      queues: [
        { id: "to-record", name: text("Lines to record"), state: "MISSING", activities: ["record"] },
        { id: "retakes", name: text("Retakes"), state: "ATTENTION", activities: ["record"] },
        { id: "unwritten", name: text("Unwritten lines"), state: "MISSING", activities: ["write"] },
      ],
    },
  ],
  activities: [
    { id: "record", displayName: text("Record"), areas: ["script"], perLanguage: true },
    { id: "write", displayName: text("Write"), areas: ["script"], perLanguage: false },
  ],
} as ModuleInfo;

/**
 * Builds a document summary.
 *
 * @param fields - the fields that differ from a plain script
 * @returns the summary
 */
function doc(fields: Partial<DocumentSummary> & Pick<DocumentSummary, "id">): DocumentSummary {
  return {
    name: "Script",
    module: "acme.lines",
    type: "script",
    dataVersion: 1,
    updatedAt: "2026-11-27T10:00:00Z",
    updatedBy: null,
    version: 1,
    progress: [],
    work: [],
    ...fields,
  };
}

const context = { focus: null, setup: null, modules: [TILEMAP, LINES], language: "en", enabled: ["acme.tilemap", "acme.lines"] } as const;

describe("buildTree", () => {
  it("names areas and type folders in the interface language and never shows a type suffix", () => {
    const nodes = buildTree(
      ["acme.tilemap", "acme.lines"],
      [doc({ id: "1", name: "Cave", module: "acme.tilemap", type: "map" }), doc({ id: "2", name: "Intro" })],
      [TILEMAP, LINES],
      "de",
    );
    assert.deepEqual(
      nodes.map((node) => [node.key, node.label, node.level]),
      [
        ["m:acme.tilemap", "Karten", 1],
        ["t:acme.tilemap:map", "Karte", 2],
        ["d:1", "Cave", 3],
        ["t:acme.tilemap:tileset", "Tileset", 2],
        ["m:acme.lines", "Voice lines", 1],
        ["d:2", "Intro", 2],
      ],
    );
    assert.equal(nodes.find((node) => node.key === "t:acme.tilemap:tileset")?.branch, false);
  });

  it("sorts documents by name with numbers in their order", () => {
    const nodes = buildTree(["acme.lines"], [doc({ id: "a", name: "Chapter 10" }), doc({ id: "b", name: "Chapter 2" })], [LINES], "en");
    assert.deepEqual(nodes.filter((node) => node.kind === "document").map((node) => node.label), ["Chapter 2", "Chapter 10"]);
  });

  it("keeps an area for a module the server never loaded, named by the only name there is", () => {
    const nodes = buildTree([], [doc({ id: "x", name: "Old", module: "acme.gone", type: "thing" })], [LINES], "en");
    assert.equal(nodes[0]?.label, "acme.gone");
  });

  it("names the area of a module that is no longer installed by the name the server remembers, never its id", () => {
    rememberModuleNames([{ id: "acme.gone", displayName: "Characters", displayNames: { de: "Figuren", ja: "キャラクター" } }]);
    try {
      const documents = [doc({ id: "x", name: "Cast", module: "acme.gone", type: "cast" })];
      assert.equal(buildTree(["acme.gone"], documents, [LINES], "en")[0]?.label, "Characters");
      assert.equal(buildTree(["acme.gone"], documents, [LINES], "de-AT")[0]?.label, "Figuren");
      assert.equal(buildTree([], documents, undefined, "ja")[0]?.label, "キャラクター");
    } finally {
      rememberModuleNames([]);
    }
  });
});

describe("documentMarker", () => {
  it("shows the most urgent state by ProgressState precedence, named by its queue", () => {
    const document = doc({
      id: "1",
      module: "acme.tilemap",
      type: "map",
      work: [
        { queue: "empty-regions", count: 9 },
        { queue: "tileset-changed", count: 4 },
        { queue: "unplaced-spawns", count: 1 },
      ],
    });
    assert.deepEqual(documentMarker(document, context), { kind: "open", state: "PROBLEM", count: 1, label: "Unplaced spawn points" });
  });

  it("uses the generic word when several queues share the state", () => {
    const document = doc({ id: "1", work: [{ queue: "to-record", count: 3 }, { queue: "unwritten", count: 2 }] });
    assert.deepEqual(documentMarker(document, context), { kind: "open", state: "MISSING", count: 5, label: null });
  });

  it("counts only the focus language, and work without a language always", () => {
    const document = doc({
      id: "1",
      work: [
        { queue: "to-record", scope: { kind: "LANGUAGE", id: "ja" }, count: 7 },
        { queue: "to-record", scope: { kind: "LANGUAGE", id: "de" }, count: 5 },
        { queue: "unwritten", count: 1 },
      ],
    });
    assert.equal((documentMarker(document, { ...context, focus: "ja" }) as { count: number }).count, 8);
    assert.equal((documentMarker(document, context) as { count: number }).count, 13);
  });

  it("counts only the queues of the chosen activities once the person chose", () => {
    const setup = deriveSetup({ activities: ["acme.tilemap:paint-maps"], preferences: {} }, [
      { id: "acme.tilemap", activities: TILEMAP.activities, documents: TILEMAP.documents },
    ]);
    const document = doc({ id: "1", module: "acme.tilemap", type: "map", work: [{ queue: "unplaced-spawns", count: 1 }, { queue: "empty-regions", count: 3 }] });
    assert.deepEqual(documentMarker(document, { ...context, setup }), { kind: "open", state: "MISSING", count: 3, label: "Empty regions" });
  });

  it("leaves out a queue exclusive to an activity the person did not choose, also before they chose", () => {
    const documents = TILEMAP.documents.map((type) =>
      type.name === "map"
        ? { ...type, queues: [...(type.queues ?? []), { id: "unnamed", name: text("Regions to name"), state: "PROBLEM" as const, activities: ["place-objects"], exclusive: true }] }
        : type,
    );
    const modules = [{ ...TILEMAP, documents }];
    const setupOf = (activities: string[] | null) =>
      deriveSetup({ activities, preferences: {} }, [{ id: "acme.tilemap", activities: TILEMAP.activities, documents }]);
    const document = doc({ id: "1", module: "acme.tilemap", type: "map", work: [{ queue: "unnamed", count: 2 }, { queue: "empty-regions", count: 3 }] });
    const only = doc({ id: "2", module: "acme.tilemap", type: "map", work: [{ queue: "unnamed", count: 2 }], progress: [{ kind: "PLAIN", id: "regions", done: 4, total: 4 }] });

    assert.deepEqual(documentMarker(document, { ...context, modules, setup: setupOf(null) }), { kind: "open", state: "MISSING", count: 3, label: "Empty regions" });
    assert.deepEqual(documentMarker(only, { ...context, modules, setup: setupOf(["acme.tilemap:paint-maps"]) }), { kind: "done" });
    assert.deepEqual(documentMarker(document, { ...context, modules, setup: setupOf(["acme.tilemap:place-objects"]) }), {
      kind: "open",
      state: "PROBLEM",
      count: 2,
      label: "Regions to name",
    });
  });

  it("drops counts of queues the type does not declare, and zero counts", () => {
    const document = doc({ id: "1", work: [{ queue: "invented", count: 40 }, { queue: "retakes", count: 0 }] });
    assert.equal(documentMarker(document, context), null);
  });

  it("falls back to the progress breakdown when a document has no work counts", () => {
    const document = doc({ id: "1", progress: [{ kind: "LANGUAGE", id: "ja", done: 3, total: 10, breakdown: { DONE: 3, MISSING: 6, PROBLEM: 1 } }] });
    assert.deepEqual(documentMarker(document, context), { kind: "open", state: "PROBLEM", count: 1, label: null });
  });

  it("falls back to the progress when every count names a queue the type no longer declares", () => {
    const document = doc({
      id: "1",
      progress: [{ kind: "LANGUAGE", id: "ja", done: 9, total: 40, breakdown: { DONE: 9, MISSING: 31 } }],
      work: [{ queue: "missing", scope: { kind: "LANGUAGE", id: "ja" }, count: 31 }],
    });
    assert.deepEqual(documentMarker(document, context), { kind: "open", state: "MISSING", count: 31, label: null });
  });

  it("counts what is not done as missing when a facet has no breakdown", () => {
    const document = doc({ id: "1", progress: [{ kind: "LANGUAGE", id: "ja", done: 140, total: 212 }, { kind: "LANGUAGE", id: "de", done: 0, total: 212 }] });
    assert.deepEqual(documentMarker(document, { ...context, focus: "ja" }), { kind: "open", state: "MISSING", count: 72, label: null });
  });

  it("shows the done check when nothing is open and every facet in focus is complete", () => {
    const document = doc({
      id: "1",
      progress: [
        { kind: "LANGUAGE", id: "ja", done: 10, total: 10 },
        { kind: "LANGUAGE", id: "de", done: 2, total: 10 },
      ],
      work: [{ queue: "to-record", scope: { kind: "LANGUAGE", id: "de" }, count: 8 }],
    });
    assert.deepEqual(documentMarker(document, { ...context, focus: "ja" }), { kind: "done" });
  });

  it("shows nothing for a document of a module the project turned off, however much is open", () => {
    const document = doc({ id: "1", module: "acme.tilemap", type: "map", work: [{ queue: "unplaced-spawns", count: 4 }] });
    assert.equal(documentMarker(document, { ...context, enabled: ["acme.lines"] }), null);
    const done = doc({ id: "2", progress: [{ kind: "LANGUAGE", id: "ja", done: 10, total: 10 }] });
    assert.equal(documentMarker(done, { ...context, enabled: [] }), null);
  });

  it("shows nothing without work and without progress", () => {
    assert.equal(documentMarker(doc({ id: "1" }), context), null);
  });

  it("reads a state from a newer server like ATTENTION", () => {
    const odd = { ...LINES, documents: [{ name: "script", dataVersion: 1, formats: [], queues: [{ id: "q", name: text("Q"), state: "BLOCKED", activities: [] }] }] } as unknown as ModuleInfo;
    const document = doc({ id: "1", work: [{ queue: "q", count: 2 }] });
    assert.equal((documentMarker(document, { ...context, modules: [odd] }) as { state: string }).state, "ATTENTION");
  });
});

describe("areaMarker", () => {
  it("sums the most urgent state of the documents", () => {
    assert.deepEqual(
      areaMarker([
        { kind: "open", state: "MISSING", count: 4, label: "A" },
        { kind: "open", state: "ATTENTION", count: 2, label: "B" },
        { kind: "open", state: "ATTENTION", count: 3, label: "B" },
        null,
      ]),
      { kind: "open", state: "ATTENTION", count: 5, label: "B" },
    );
  });

  it("is done only when every document is done", () => {
    assert.deepEqual(areaMarker([{ kind: "done" }, { kind: "done" }]), { kind: "done" });
    assert.equal(areaMarker([{ kind: "done" }, null]), null);
    assert.equal(areaMarker([]), null);
  });

  it("sums a reader's shares over the documents that report progress", () => {
    assert.deepEqual(
      areaMarker([{ kind: "progress", done: 3, total: 10 }, null, { kind: "progress", done: 10, total: 10 }]),
      { kind: "progress", done: 13, total: 20 },
    );
  });
});

describe("progressMarker", () => {
  const work = [{ queue: "to-record", scope: { kind: "LANGUAGE" as const, id: "ja" }, count: 7 }];
  const progress = [
    { kind: "LANGUAGE" as const, id: "ja", done: 3, total: 10, breakdown: { DONE: 3, MISSING: 7 } },
    { kind: "LANGUAGE" as const, id: "de", done: 10, total: 10 },
  ];

  it("gives a reader the share done in their language, never the open work", () => {
    const document = doc({ id: "1", module: "acme.tilemap", type: "map", work, progress });
    assert.deepEqual(progressMarker(document, "ja", ["acme.tilemap"]), { kind: "progress", done: 3, total: 10 });
    assert.deepEqual(progressMarker(document, "DE", ["acme.tilemap"]), { kind: "progress", done: 10, total: 10 });
  });

  it("sums every facet without a focus, or when the document lacks the focused language", () => {
    const document = doc({ id: "1", progress });
    assert.deepEqual(progressMarker(document, null, ["acme.lines"]), { kind: "progress", done: 13, total: 20 });
    assert.deepEqual(progressMarker(document, "fr", ["acme.lines"]), { kind: "progress", done: 13, total: 20 });
  });

  it("has no marker without progress, or for a module the project turned off", () => {
    assert.equal(progressMarker(doc({ id: "1", work }), null, ["acme.lines"]), null);
    assert.equal(progressMarker(doc({ id: "1", progress }), null, []), null);
  });

  it("agrees with the start page's status overview", () => {
    const documents = [doc({ id: "1", progress }), doc({ id: "2", progress: [{ kind: "PLAIN", id: "Cave", done: 1, total: 4 }] })];
    const status = projectStatus(documents, ["acme.lines"], "ja", "en")[0]?.documents ?? [];
    for (const entry of status) {
      assert.deepEqual(progressMarker(entry.document as DocumentSummary, "ja", ["acme.lines"]), { kind: "progress", done: entry.done, total: entry.total });
    }
    assert.equal(status.length, 2);
  });
});

describe("donePercent", () => {
  it("never rounds to complete while something is left, nor to nothing once something is done", () => {
    assert.equal(donePercent(211, 212, "en"), "99%");
    assert.equal(donePercent(1, 1000, "en"), "1%");
    assert.equal(donePercent(0, 10, "en"), "0%");
    assert.equal(donePercent(10, 10, "en"), "100%");
    assert.equal(donePercent(1, 3, "de"), "33\u00a0%");
  });
});

describe("languages", () => {
  it("tells when documents report languages, and lists them once", () => {
    const documents = [
      doc({ id: "1", progress: [{ kind: "PLAIN", id: "Cave", done: 0, total: 1 }] }),
      doc({ id: "2", work: [{ queue: "to-record", scope: { kind: "LANGUAGE", id: "ja" }, count: 1 }] }),
      doc({ id: "3", progress: [{ kind: "LANGUAGE", id: "JA", done: 0, total: 1 }, { kind: "LANGUAGE", id: "de", done: 0, total: 1 }] }),
    ];
    assert.equal(reportsLanguages(documents.slice(0, 1)), false);
    assert.equal(reportsLanguages(documents), true);
    assert.deepEqual(reportedLanguages(documents), ["ja", "de"]);
  });

  it("lists the focus language's facet first", () => {
    const facets = [
      { kind: "LANGUAGE" as const, id: "de", done: 0, total: 1 },
      { kind: "LANGUAGE" as const, id: "ja", done: 0, total: 1 },
    ];
    assert.deepEqual(orderedFacets(facets, "ja").map((facet) => facet.id), ["ja", "de"]);
    assert.deepEqual(orderedFacets(facets, null).map((facet) => facet.id), ["de", "ja"]);
  });
});

describe("open areas from the setup", () => {
  const nodes = buildTree(
    ["acme.tilemap", "acme.lines"],
    [doc({ id: "1", name: "Cave", module: "acme.tilemap", type: "map" }), doc({ id: "2", name: "Intro" }), doc({ id: "3", name: "Grass", module: "acme.tilemap", type: "tileset" })],
    [TILEMAP, LINES],
    "en",
  );
  const modules = [
    { id: "acme.tilemap", activities: TILEMAP.activities, documents: TILEMAP.documents },
    { id: "acme.lines", activities: LINES.activities, documents: LINES.documents },
  ];

  it("opens everything without a choice", () => {
    const setup = deriveSetup({ activities: null, preferences: {} }, modules);
    assert.deepEqual([...collapsedFor(nodes, setup)], []);
    assert.deepEqual([...collapsedFor(nodes, null)], []);
    assert.equal(setupSignature(setup), "all");
  });

  it("opens only the areas of the chosen activities", () => {
    const setup = deriveSetup({ activities: ["acme.tilemap:place-objects"], preferences: {} }, modules);
    assert.deepEqual([...collapsedFor(nodes, setup)].sort(), ["m:acme.lines", "t:acme.tilemap:tileset"]);
    assert.equal(setupSignature(setup), "acme.tilemap:map");
  });
});

describe("parseCollapse", () => {
  it("reads both stored forms and ignores the unreadable", () => {
    assert.deepEqual(parseCollapse('["m:a"]'), { setup: "all", collapsed: ["m:a"] });
    assert.deepEqual(parseCollapse('{"setup":"x","collapsed":["m:b",3]}'), { setup: "x", collapsed: ["m:b"] });
    assert.equal(parseCollapse("{"), null);
    assert.equal(parseCollapse(null), null);
    assert.equal(parseCollapse('{"setup":1}'), null);
  });
});
