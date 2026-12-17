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
 * Tests of the rules behind what changed, with a fake map module that is not Translation: untranslated texts are
 * marked, kinds are grouped in their order with what concerns others apart, and "Show me" leads only where a place
 * exists for the person.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { DocumentSummary, Release, ReleaseEntry } from "../api/types.ts";
import { changelogPath, changelogProjectOf, groupByKind, KIND_ORDER, storyOf, newSinceVisit, sentenceGap, showMePath, shownText, versionsWithNothingForYou, whatsNewPath, type TargetContext } from "./news.ts";

/**
 * Builds an entry.
 *
 * @param id - the id
 * @param changes - what differs from a plain new entry that concerns the person
 * @returns the entry
 */
function entry(id: string, changes: Partial<ReleaseEntry> = {}): ReleaseEntry {
  return {
    id,
    kind: "NEW",
    highlight: false,
    tier: changes.highlight === true ? "HIGHLIGHT" : "ENTRY",
    wide: false,
    text: { text: id, translations: {} },
    audience: { activities: [], documentTypes: [], administrators: false, everyone: false },
    documentation: [],
    ...changes,
  };
}

/**
 * Builds a document of the fake map module.
 *
 * @param id - the id
 * @param type - the document type
 * @param updatedAt - when it was changed last
 * @returns the document
 */
function document(id: string, type: string, updatedAt: string): DocumentSummary {
  return { id, module: "acme.tilemap", type, name: id, dataVersion: 1, updatedAt, updatedBy: null, version: 1, progress: [], work: [] };
}

/** A person in project `p1` with one module place and two maps. */
const CONTEXT: TargetContext = {
  projectId: "p1",
  administrator: false,
  modulePlaces: new Set(["acme.tilemap/palettes"]),
  documents: [document("old", "map", "2026-11-01T10:00:00Z"), document("new", "map", "2026-11-20T10:00:00Z"), document("t", "tileset", "2026-11-25T10:00:00Z")],
};

describe("shown texts", () => {
  it("marks a text without a translation for the page's language as English, and nothing on an English page", () => {
    const text = { text: "Paint several tiles at once", translations: { de: "Mehrere Kacheln auf einmal malen" } };
    assert.deepEqual(shownText(text, "de"), { text: "Mehrere Kacheln auf einmal malen", lang: undefined });
    assert.deepEqual(shownText(text, "de-AT"), { text: "Mehrere Kacheln auf einmal malen", lang: undefined });
    assert.deepEqual(shownText(text, "ja"), { text: "Paint several tiles at once", lang: "en" });
    assert.deepEqual(shownText(text, "en"), { text: "Paint several tiles at once", lang: undefined });
    assert.deepEqual(shownText(text, "en-GB"), { text: "Paint several tiles at once", lang: undefined });
  });

  it("counts a translation that happens to equal the English text as translated", () => {
    assert.equal(shownText({ text: "Parison", translations: { ja: "Parison" } }, "ja").lang, undefined);
  });
});

describe("sentences side by side", () => {
  it("puts a space between sentences, but none in Japanese or Chinese", () => {
    assert.equal(sentenceGap("en"), " ");
    assert.equal(sentenceGap("de-AT"), " ");
    assert.equal(sentenceGap("ja"), "");
    assert.equal(sentenceGap("zh-Hant"), "");
  });
});

describe("kinds of change", () => {
  it("lists what needs action and security first", () => {
    assert.deepEqual(KIND_ORDER.slice(0, 2), ["ACTION_NEEDED", "SECURITY"]);
    assert.equal(new Set(KIND_ORDER).size, 6);
  });

  it("keeps nothing apart when told not to split, as a changelog read without a project", () => {
    const groups = groupByKind({ highlights: [], entries: [entry("yaml", { kind: "ACTION_NEEDED", concernsYou: false })] }, false);
    assert.deepEqual(groups.yours.map((group) => group.kind), ["ACTION_NEEDED"]);
    assert.deepEqual(groups.also, []);
  });

  it("groups highlights and entries by kind in that order and keeps what concerns others apart", () => {
    const groups = groupByKind({
      highlights: [entry("bulk", { highlight: true, kind: "NEW", concernsYou: true })],
      entries: [
        entry("faster", { kind: "IMPROVED" }),
        entry("yaml", { kind: "ACTION_NEEDED", concernsYou: false }),
        entry("crash", { kind: "FIXED", concernsYou: true }),
        entry("tls", { kind: "SECURITY", concernsYou: false }),
        entry("names", { kind: "NEW", concernsYou: true }),
        entry("grid", { kind: "CHANGED", concernsYou: false }),
      ],
    });
    // What needs action and security are not the work of a person who neither runs the server nor manages the project.
    assert.deepEqual(groups.yours.map((group) => [group.kind, group.entries.map((item) => item.id)]), [
      ["NEW", ["bulk", "names"]],
      ["IMPROVED", ["faster"]],
      ["FIXED", ["crash"]],
    ]);
    assert.deepEqual(groups.also.map((group) => [group.kind, group.entries.map((item) => item.id)]), [
      ["ACTION_NEEDED", ["yaml"]],
      ["SECURITY", ["tls"]],
      ["CHANGED", ["grid"]],
    ]);
  });

  it("never folds what needs action or security away from whoever runs the server or manages the project", () => {
    const release = {
      highlights: [],
      entries: [
        entry("yaml", { kind: "ACTION_NEEDED", concernsYou: false }),
        entry("tls", { kind: "SECURITY", concernsYou: false }),
        entry("oidc", { kind: "NEW", concernsYou: false, audience: { activities: [], documentTypes: [], administrators: true, everyone: false } }),
        entry("grid", { kind: "CHANGED", concernsYou: false }),
      ],
    };
    const owner = groupByKind(release, true, { administrator: false, manages: true });
    assert.deepEqual(owner.yours.map((group) => group.kind), ["ACTION_NEEDED", "SECURITY"]);
    assert.deepEqual(owner.also.map((group) => group.kind), ["NEW", "CHANGED"]);
    // An administrator's own entries are theirs, though the server counts them as nobody's work in the project.
    const administrator = groupByKind(release, true, { administrator: true, manages: false });
    assert.deepEqual(administrator.yours.map((group) => [group.kind, group.entries.map((item) => item.id)]), [
      ["ACTION_NEEDED", ["yaml"]],
      ["SECURITY", ["tls"]],
      ["NEW", ["oidc"]],
    ]);
  });
});

describe("a release told as a story", () => {
  const areas = [
    { id: "painting", name: { text: "Painting", translations: {} } },
    { id: "objects", name: { text: "Objects", translations: {} } },
  ];
  const titled = (id: string, changes: Partial<ReleaseEntry> = {}): ReleaseEntry => entry(id, { title: { text: id, translations: {} }, ...changes });

  it("puts what needs action first, then highlights before features, then the grid by area and the lists by kind", () => {
    const story = storyOf({
      highlights: [entry("hero", { highlight: true, tier: "HIGHLIGHT" })],
      entries: [
        entry("feature", { tier: "FEATURE" }),
        entry("fix-1", { kind: "FIXED", area: "painting" }),
        titled("random", { area: "painting" }),
        entry("step", { kind: "ACTION_NEEDED", tier: "FEATURE" }),
        titled("snap", { area: "objects", kind: "IMPROVED" }),
        titled("loose"),
        entry("fix-2", { kind: "FIXED" }),
        entry("renamed", { kind: "CHANGED" }),
      ],
    }, areas, false);

    assert.deepEqual(story.urgent.map((item) => item.id), ["step"]);
    assert.deepEqual(story.sections.map((item) => item.id), ["hero", "feature"]);
    assert.deepEqual(story.grid.map((group) => [group.key, group.entries.map((item) => item.id)]), [
      ["area:painting", ["random"]],
      ["area:objects", ["snap"]],
      ["area:", ["loose"]],
    ]);
    assert.deepEqual(story.lists.map((group) => [group.kind, group.entries.map((item) => item.id)]), [
      ["CHANGED", ["renamed"]],
      ["FIXED", ["fix-1", "fix-2"]],
    ]);
    assert.deepEqual(story.also, []);
  });

  it("groups the grid by kind when no titled change names an area the owner declares", () => {
    const story = storyOf({ highlights: [], entries: [titled("a", { kind: "IMPROVED" }), titled("b", { area: "gone" }), titled("c")] }, areas, false);

    assert.deepEqual(story.grid.map((group) => [group.kind, group.entries.map((item) => item.id)]), [["NEW", ["b", "c"]], ["IMPROVED", ["a"]]]);
  });

  it("keeps what does not concern the reader in a project apart, sections included", () => {
    const story = storyOf({
      highlights: [entry("theirs", { highlight: true, tier: "HIGHLIGHT", concernsYou: false })],
      entries: [entry("mine", { tier: "FEATURE" }), entry("admin-step", { kind: "ACTION_NEEDED", concernsYou: false })],
    }, areas, true, { administrator: false, manages: false });

    assert.deepEqual(story.sections.map((item) => item.id), ["mine"]);
    assert.deepEqual(story.urgent, []);
    assert.deepEqual(story.also.map((group) => [group.kind, group.entries.map((item) => item.id)]), [["ACTION_NEEDED", ["admin-step"]], ["NEW", ["theirs"]]]);
  });
});

describe("where Show me leads", () => {
  it("leads to Parison's places of the project, the account and, for administrators only, the server", () => {
    assert.equal(showMePath("shell", { kind: "parisonPlace", name: "project-start" }, CONTEXT), "/projects/p1");
    assert.equal(showMePath("shell", { kind: "parisonPlace", name: "project-members" }, CONTEXT), "/projects/p1/members");
    assert.equal(showMePath("shell", { kind: "parisonPlace", name: "how-i-work" }, CONTEXT), "/projects/p1/how-i-work");
    assert.equal(showMePath("shell", { kind: "parisonPlace", name: "account" }, CONTEXT), "/account");
    assert.equal(showMePath("shell", { kind: "parisonPlace", name: "server-sign-in" }, CONTEXT), null);
    assert.equal(showMePath("shell", { kind: "parisonPlace", name: "server-sign-in" }, { ...CONTEXT, administrator: true }), "/server/sign-in");
    assert.equal(showMePath("shell", { kind: "parisonPlace", name: "project-export" }, { ...CONTEXT, projectId: null }), null);
  });

  it("leads a module's entry to Parison's places exactly as Parison's own, with the same role checks", () => {
    assert.equal(showMePath("acme.npc", { kind: "parisonPlace", name: "project-languages" }, CONTEXT), "/projects/p1/languages");
    assert.equal(showMePath("acme.npc", { kind: "parisonPlace", name: "account" }, { ...CONTEXT, projectId: null }), "/account");
    assert.equal(showMePath("acme.npc", { kind: "parisonPlace", name: "project-languages" }, { ...CONTEXT, projectId: null }), null);
    assert.equal(showMePath("acme.npc", { kind: "parisonPlace", name: "server-modules" }, CONTEXT), null);
    assert.equal(showMePath("acme.npc", { kind: "parisonPlace", name: "server-modules" }, { ...CONTEXT, administrator: true }), "/server/modules");
    // A module's own place of the same name is its page, not Parison's.
    assert.equal(showMePath("acme.tilemap", { kind: "place", name: "account" }, CONTEXT), null);
  });

  it("leads nowhere for a place Parison does not have, or a name inherited by every object", () => {
    for (const name of ["project-nowhere", "toString", "__proto__", "constructor"]) {
      assert.equal(showMePath("shell", { kind: "parisonPlace", name }, { ...CONTEXT, administrator: true }), null, name);
      assert.equal(showMePath("acme.tilemap", { kind: "parisonPlace", name }, { ...CONTEXT, administrator: true }), null, name);
    }
    // Parison has no places of a module and no document types.
    assert.equal(showMePath("shell", { kind: "place", name: "account" }, CONTEXT), null);
    assert.equal(showMePath("shell", { kind: "documentType", name: "map" }, CONTEXT), null);
    assert.equal(showMePath("shell", undefined, CONTEXT), null);
  });

  it("leads to a module's place only when its interface declares it for the person", () => {
    assert.equal(showMePath("acme.tilemap", { kind: "place", name: "palettes" }, CONTEXT), "/projects/p1/places/acme.tilemap/palettes");
    assert.equal(showMePath("acme.tilemap", { kind: "place", name: "brushes" }, CONTEXT), null);
    assert.equal(showMePath("acme.other", { kind: "place", name: "palettes" }, CONTEXT), null);
  });

  it("leads to the document of a type changed last, and nowhere without one or outside a project", () => {
    assert.equal(showMePath("acme.tilemap", { kind: "documentType", name: "map" }, CONTEXT), "/projects/p1/documents/new");
    assert.equal(showMePath("acme.tilemap", { kind: "documentType", name: "quest" }, CONTEXT), null);
    assert.equal(showMePath("acme.tilemap", { kind: "documentType", name: "map" }, { ...CONTEXT, documents: undefined }), null);
    assert.equal(showMePath("acme.tilemap", { kind: "place", name: "palettes" }, { ...CONTEXT, projectId: null }), null);
  });
});

describe("the changelog read for a project", () => {
  it("names the versions in which nothing concerns the person, counting what the reader must act on as theirs", () => {
    const release = (version: string, entries: ReleaseEntry[]): Release => ({ version, date: null, patch: false, highlights: [], entries });
    const releases = [
      release("0.4.0", [entry("a", { concernsYou: false })]),
      release("0.3.0", [entry("b", { concernsYou: true })]),
      release("0.2.0", [entry("c", { kind: "SECURITY", concernsYou: false })]),
    ];
    assert.deepEqual(versionsWithNothingForYou(releases, { administrator: false, manages: false }), ["0.4.0", "0.2.0"]);
    assert.deepEqual(versionsWithNothingForYou(releases, { administrator: false, manages: true }), ["0.4.0"]);
  });

  it("marks a version new only when it came after what the person had heard", () => {
    assert.equal(newSinceVisit("0.4.0", "0.3.0"), true);
    assert.equal(newSinceVisit("0.10.0", "0.9.2"), true);
    assert.equal(newSinceVisit("0.3.0", "0.3.0"), false);
    assert.equal(newSinceVisit("0.2.0", "0.3.0"), false);
    assert.equal(newSinceVisit("0.4.0", undefined), false);
    assert.equal(newSinceVisit("next", "0.3.0"), false);
  });
});

describe("addresses", () => {
  it("builds the page of a project and the changelog with an owner and a project", () => {
    assert.equal(whatsNewPath("p1"), "/projects/p1/whats-new");
    assert.equal(changelogPath(), "/whats-new");
    assert.equal(changelogPath("p1"), "/whats-new?project=p1");
    assert.equal(changelogPath("p1", "acme.tilemap"), "/whats-new/acme.tilemap?project=p1");
    assert.equal(changelogPath(undefined, "shell"), "/whats-new/shell");
  });

  it("reads the project back from a changelog's address, and from no other page", () => {
    assert.equal(changelogProjectOf("/whats-new", "?project=p1"), "p1");
    assert.equal(changelogProjectOf("/whats-new/acme.tilemap", "project=p1"), "p1");
    assert.equal(changelogProjectOf("/whats-new", ""), undefined);
    assert.equal(changelogProjectOf("/whats-new", "?project="), undefined);
    assert.equal(changelogProjectOf("/account", "?project=p1"), undefined);
    assert.equal(changelogProjectOf("/whats-newer", "?project=p1"), undefined);
  });
});
