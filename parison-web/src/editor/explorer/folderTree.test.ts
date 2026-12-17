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
 * Tests of the folder tree worked out without React: order, the "My work" lens and what it leaves out, name rules,
 * where a move may go, the lens a person starts with, and telling repeated names apart.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { LEGAL_AGREEMENT_REQUIRED_TYPE } from "@parison/module-sdk/host";

import type { Folder } from "../../api/folders.ts";
import type { ProjectFile } from "../../api/files.ts";
import type { DocumentSummary, ModuleInfo } from "../../api/types.ts";
import { deriveSetup } from "../../modules/runtime/setup.ts";
import {
  ancestorsOf,
  buildFolderTree,
  changeProblem,
  FOLDER_PROBLEMS,
  chooseLens,
  collapsedForFolders,
  disambiguation,
  fileSize,
  folderChain,
  isMyWork,
  locationOf,
  moveProblem,
  nameKey,
  nameProblem,
  nameTakenIn,
  narrowsWork,
  repeatedNames,
  selectionMove,
  workPlaces,
} from "./folderTree.ts";

/**
 * Builds a folder.
 *
 * @param id - the id
 * @param name - the name
 * @param parent - the folder it sits in
 * @param fields - what else differs
 * @returns the folder
 */
function folder(id: string, name: string, parent: string | null = null, fields: Partial<Folder> = {}): Folder {
  return { id, parent, name, version: 1, viewRestricted: false, changeRestricted: false, canChange: true, ...fields };
}

/**
 * Builds a document summary.
 *
 * @param fields - the fields that differ from a plain table at the top
 * @returns the summary
 */
function doc(fields: Partial<DocumentSummary> & Pick<DocumentSummary, "id" | "name">): DocumentSummary {
  return { module: "acme.texts", type: "table", dataVersion: 1, updatedAt: "2026-11-29T10:00:00Z", updatedBy: null, version: 1, progress: [], work: [], folder: null, ...fields };
}

/**
 * Builds a file.
 *
 * @param id - the id
 * @param name - the name with its extension
 * @param folderId - the folder it sits in
 * @returns the file
 */
function projectFile(id: string, name: string, folderId: string | null = null): ProjectFile {
  return { id, name, folder: folderId, size: 18311, revision: 1, revisions: 1, mediaType: "application/octet-stream", width: null, height: null, frames: null, durationMs: null, updatedAt: "2026-11-29T10:00:00Z", version: 0, canChange: true, usedBy: [] };
}

/** Two module sketches: texts, which a translator works on, and maps, which they do not. */
const MODULES = [
  { id: "acme.texts", state: "ACTIVE", documents: [{ name: "table" }], activities: [{ id: "translate", areas: ["table"], perLanguage: true }] },
  { id: "acme.maps", state: "ACTIVE", documents: [{ name: "map" }], activities: [{ id: "paint", areas: ["map"], perLanguage: false }] },
] as unknown as ModuleInfo[];

const FOLDERS = [folder("son", "Sonnenbach"), folder("ch", "Chapters"), folder("ch1", "01 Awakening", "ch"), folder("ch10", "10 Finale", "ch"), folder("ch2", "02 Coast", "ch")];

const DOCUMENTS = [
  doc({ id: "dia", name: "Dialogue", folder: "son" }),
  doc({ id: "sign", name: "Signposts", folder: "son" }),
  doc({ id: "map", name: "Sonnenbach map", folder: "son", module: "acme.maps", type: "map" }),
  doc({ id: "hub", name: "Hub", folder: "ch1", module: "acme.maps", type: "map" }),
  doc({ id: "ui", name: "UI texts" }),
];

const translator = deriveSetup({ activities: ["acme.texts:translate"], preferences: {} }, MODULES.map((module) => ({ id: module.id ?? "", activities: module.activities ?? [], documents: module.documents })));

describe("buildFolderTree", () => {
  it("puts folders first, then documents, each in natural order", () => {
    const nodes = buildFolderTree({ folders: FOLDERS, documents: DOCUMENTS, language: "en" });
    assert.deepEqual(
      nodes.map((node) => `${node.level}:${node.label}`),
      ["1:Chapters", "2:01 Awakening", "3:Hub", "2:02 Coast", "2:10 Finale", "1:Sonnenbach", "2:Dialogue", "2:Signposts", "2:Sonnenbach map", "1:UI texts"],
    );
    assert.equal(nodes.find((node) => node.label === "02 Coast")?.branch, false);
  });

  it("shows only the person's documents and the folders leading to them, and counts what it leaves out", () => {
    const nodes = buildFolderTree({ folders: FOLDERS, documents: DOCUMENTS, language: "en", shows: (document) => isMyWork(document, translator) });
    assert.deepEqual(
      nodes.map((node) => (node.kind === "others" ? `${node.key}=${node.others}` : node.label)),
      ["Sonnenbach", "Dialogue", "Signposts", "o:son=1", "UI texts", "o:=1"],
    );
  });

  it("keeps a folder the person just created though nothing of theirs is in it", () => {
    const nodes = buildFolderTree({ folders: FOLDERS, documents: DOCUMENTS, language: "en", shows: (document) => isMyWork(document, translator), keep: new Set(["ch2"]) });
    assert.ok(nodes.some((node) => node.label === "02 Coast"));
    assert.ok(nodes.some((node) => node.label === "Chapters"));
  });

  it("sorts files among the documents, and leaves them out of My work with a count of their own", () => {
    const files = [projectFile("logo", "Art.png", "son"), projectFile("notes", "notes.txt", "ch2")];
    const everything = buildFolderTree({ folders: FOLDERS, documents: DOCUMENTS, files, language: "en" });
    assert.deepEqual(
      everything.filter((node) => node.parent === "f:son").map((node) => `${node.kind}:${node.label}`),
      ["file:Art.png", "document:Dialogue", "document:Signposts", "document:Sonnenbach map"],
    );
    assert.equal(everything.find((node) => node.label === "02 Coast")?.branch, true);
    const mine = buildFolderTree({ folders: FOLDERS, documents: DOCUMENTS, files, language: "en", shows: (document) => isMyWork(document, translator) });
    assert.equal(mine.some((node) => node.kind === "file"), false);
    assert.deepEqual(
      mine.filter((node) => node.kind === "others").map((node) => `${node.key}=${node.others}+${node.otherFiles ?? 0}`),
      ["o:son=1+1", "o:=1+1"],
    );
  });

  it("shows in My work the files the person's documents use, and counts the others", () => {
    const portrait = { ...projectFile("portrait", "portrait.png", "son"), usedBy: ["dia"] };
    const tiles = { ...projectFile("tiles", "tiles.png", "ch1"), usedBy: ["hub"] };
    const mine = buildFolderTree({ folders: FOLDERS, documents: DOCUMENTS, files: [portrait, tiles], language: "en", shows: (document) => isMyWork(document, translator) });
    assert.deepEqual(
      mine.filter((node) => node.kind === "file").map((node) => node.label),
      ["portrait.png"],
    );
    assert.equal(mine.find((node) => node.label === "portrait.png")?.parent, "f:son");
    assert.deepEqual(
      mine.filter((node) => node.kind === "others").map((node) => `${node.key}=${node.others}+${node.otherFiles ?? 0}`),
      ["o:son=1+0", "o:=1+1"],
    );
  });

  it("lists a folder whose parent the person does not see at the top", () => {
    const nodes = buildFolderTree({ folders: [folder("x", "Orphan", "hidden")], documents: [], language: "en" });
    assert.equal(nodes[0]?.parent, undefined);
  });
});

describe("collapsedForFolders and ancestorsOf", () => {
  it("starts the folders without the person's work closed", () => {
    const nodes = buildFolderTree({ folders: FOLDERS, documents: DOCUMENTS, language: "en" });
    assert.deepEqual([...collapsedForFolders(nodes, translator)].sort(), ["f:ch", "f:ch1"]);
    assert.equal(collapsedForFolders(nodes, null).size, 0);
    assert.deepEqual(ancestorsOf("d:hub", nodes), ["f:ch1", "f:ch"]);
  });
});

describe("names", () => {
  it("refuses what the server refuses and nothing else", () => {
    assert.equal(nameProblem("  "), "empty");
    assert.equal(nameProblem("Harbor/Dock"), "separator");
    assert.equal(nameProblem("a\\b"), "separator");
    assert.equal(nameProblem("line\nbreak"), "control");
    assert.equal(nameProblem(".."), "dots");
    assert.equal(nameProblem("x".repeat(101)), "long");
    assert.equal(nameProblem("Fragen?"), null);
    assert.equal(nameProblem("港の会話"), null);
  });

  it("compares names ignoring case, after composing them", () => {
    assert.equal(nameKey("Harbor"), nameKey("HARBOR"));
    assert.equal(nameKey("Straße"), nameKey("STRASSE"));
    assert.equal(nameKey("Café"), nameKey("Café"));
    assert.ok(nameTakenIn("dialogue", "son", FOLDERS, DOCUMENTS));
    assert.ok(nameTakenIn("chapters", null, FOLDERS, DOCUMENTS));
    assert.ok(!nameTakenIn("Dialogue", "son", FOLDERS, DOCUMENTS, "dia"));
    assert.ok(!nameTakenIn("Dialogue", null, FOLDERS, DOCUMENTS));
  });

  it("says where a folder is", () => {
    assert.equal(locationOf("ch1", FOLDERS), "Chapters › 01 Awakening");
    assert.equal(locationOf(null, FOLDERS), "");
    assert.deepEqual(folderChain("ch1", FOLDERS).map((entry) => entry.id), ["ch", "ch1"]);
  });

  it("tells repeated names apart by where they are", () => {
    const documents = [doc({ id: "a", name: "Harbor", location: "Chapters" }), doc({ id: "b", name: "harbor", location: "" }), doc({ id: "c", name: "Market", location: "Chapters" })];
    const repeated = repeatedNames(documents);
    assert.equal(disambiguation(documents[0] as DocumentSummary, repeated), "Chapters");
    assert.equal(disambiguation(documents[1] as DocumentSummary, repeated), "");
    assert.equal(disambiguation(documents[2] as DocumentSummary, repeated), null);
  });
});

describe("moveProblem", () => {
  const harbor: Folder = folder("ch", "Chapters");
  it("refuses a folder into itself or below it, a taken name, a locked folder, and a move to where it is", () => {
    assert.equal(moveProblem({ kind: "folder", folder: harbor }, "ch1", FOLDERS, DOCUMENTS, true), "cycle");
    assert.equal(moveProblem({ kind: "folder", folder: harbor }, "ch", FOLDERS, DOCUMENTS, true), "cycle");
    assert.equal(moveProblem({ kind: "folder", folder: harbor }, null, FOLDERS, DOCUMENTS, true), "same");
    assert.equal(moveProblem({ kind: "document", document: doc({ id: "x", name: "dialogue" }) }, "son", FOLDERS, DOCUMENTS, true), "taken");
    assert.equal(moveProblem({ kind: "document", document: doc({ id: "x", name: "New" }) }, "son", [folder("son", "Sonnenbach", null, { canChange: false })], [], true), "locked");
    assert.equal(moveProblem({ kind: "document", document: doc({ id: "dia", name: "Dialogue", folder: "son" }) }, null, FOLDERS, DOCUMENTS, false), "locked");
    assert.equal(moveProblem({ kind: "document", document: doc({ id: "dia", name: "Dialogue", folder: "son" }) }, "ch2", FOLDERS, DOCUMENTS, true), null);
  });
});

describe("the lens", () => {
  it("starts on My work only where it narrows something, and keeps a chosen lens", () => {
    assert.equal(narrowsWork(translator, ["acme.texts", "acme.maps"], MODULES), true);
    assert.equal(narrowsWork(translator, ["acme.texts"], MODULES), false);
    assert.equal(narrowsWork(null, ["acme.texts", "acme.maps"], MODULES), false);
    assert.equal(chooseLens(undefined, true), "mine");
    assert.equal(chooseLens(undefined, false), "everything");
    assert.equal(chooseLens("type", true), "type");
    assert.equal(chooseLens("mine", false), "everything");
    assert.equal(chooseLens(42, false), "everything");
  });
});

describe("workPlaces", () => {
  it("names the folders that hold the person's documents, and whether some sit at the top", () => {
    const located = DOCUMENTS.map((document) => ({ ...document, location: document.folder === "son" ? "Sonnenbach" : document.folder === "ch1" ? "Chapters › 01 Awakening" : "" }));
    assert.deepEqual(workPlaces(located, translator, "en"), { places: ["Sonnenbach"], top: true });
    assert.deepEqual(workPlaces(located, null, "en"), { places: ["Chapters › 01 Awakening", "Sonnenbach"], top: true });
  });
});

describe("files", () => {
  it("move like documents and share their folder's names", () => {
    const file = projectFile("logo", "Dialogue", null);
    assert.equal(moveProblem({ kind: "file", file }, "son", FOLDERS, DOCUMENTS, true), "taken");
    assert.equal(moveProblem({ kind: "file", file }, "ch2", FOLDERS, DOCUMENTS, true), null);
    assert.equal(moveProblem({ kind: "file", file }, null, FOLDERS, DOCUMENTS, true), "same");
    assert.equal(nameTakenIn("art.PNG", "son", FOLDERS, [...DOCUMENTS, projectFile("art", "Art.png", "son")]), true);
  });

  it("say their size the way people read it", () => {
    assert.equal(fileSize(512, "en"), "512 bytes");
    assert.equal(fileSize(512, "ja"), "512 バイト");
    assert.equal(fileSize(512, "de"), "512 Byte");
    assert.equal(fileSize(18311, "en"), "18.3 kB");
    assert.equal(fileSize(18311, "de"), "18,3 kB");
    assert.equal(fileSize(2_500_000, "en"), "2.5 MB");
  });
});

describe("changeProblem", () => {
  it("names a sound over the limit", () => {
    assert.equal(changeProblem({ status: 422, type: "urn:parison:problem:sound-too-long", body: null }), "sound-too-long");
  });

  it("says why a document cannot go although everybody agreed", () => {
    const type = "urn:parison:problem:document-in-use";
    assert.equal(changeProblem({ status: 409, type, body: { documents: [], reason: "texts-in-trash" } }), "texts-in-trash");
    assert.equal(changeProblem({ status: 409, type, body: { documents: [], reason: "cannot-take-over" } }), "cannot-take-over");
    assert.equal(changeProblem({ status: 409, type, body: { documents: [] } }), null);
    assert.equal(changeProblem({ status: 409, type, body: null }), null);
  });

  it("reads the problem types the tree words for people", () => {
    assert.equal(changeProblem({ status: 409, type: "urn:parison:problem:move-cycle" }), "move-cycle");
    assert.equal(changeProblem({ status: 422, type: "urn:parison:problem:path-limit" }), "path-limit");
    assert.equal(changeProblem({ status: 404, type: null }), "gone");
    assert.equal(changeProblem({ status: 500, type: null }), null);
    assert.equal(changeProblem("nope"), null);
  });

  it("does not call a change forbidden while the person only has to agree to the legal documents", () => {
    assert.equal(changeProblem({ status: 403, type: null }), "not-allowed");
    assert.equal(FOLDER_PROBLEMS.legalAgreement, LEGAL_AGREEMENT_REQUIRED_TYPE);
    assert.equal(changeProblem({ status: 403, type: LEGAL_AGREEMENT_REQUIRED_TYPE }), null);
  });
});

describe("selectionMove", () => {
  const folders = [...FOLDERS, folder("locked", "Locked", null, { canChange: false })];
  const dialogue = { kind: "document", document: DOCUMENTS[0] as DocumentSummary } as const;
  const ui = { kind: "document", document: DOCUMENTS[4] as DocumentSummary } as const;
  const chapters = { kind: "folder", folder: FOLDERS[1] as Folder } as const;

  it("moves what is not there yet and leaves out what is", () => {
    const result = selectionMove([dialogue, ui], "son", folders, DOCUMENTS, true);
    assert.deepEqual(result.moving, [ui]);
    assert.deepEqual(result.problems, []);
  });

  it("names every entry that cannot go there, with why", () => {
    const result = selectionMove([chapters, ui], "ch1", folders, DOCUMENTS, true);
    assert.deepEqual(result.problems.map((entry) => entry.problem), ["cycle"]);
    const locked = selectionMove([dialogue, ui], "locked", folders, DOCUMENTS, true);
    assert.deepEqual(locked.problems.map((entry) => entry.problem), ["locked", "locked"]);
    const taken = selectionMove([{ kind: "document", document: doc({ id: "x", name: "signposts" }) }], "son", folders, DOCUMENTS, true);
    assert.deepEqual(taken.problems.map((entry) => entry.problem), ["taken"]);
  });

  it("refuses two entries that would meet under one name", () => {
    const one = { kind: "document", document: doc({ id: "a", name: "Harbor", folder: "ch1" }) } as const;
    const two = { kind: "file", file: projectFile("b", "HARBOR", "ch2") } as const;
    const result = selectionMove([one, two], null, folders, [...DOCUMENTS, one.document, two.file], true);
    assert.deepEqual(result.problems.map((entry) => [entry.subject, entry.problem]), [[one, "twin"], [two, "twin"]]);
  });
});
