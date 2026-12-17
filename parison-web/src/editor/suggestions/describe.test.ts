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
 * Tests of the words that say what a suggestion changes.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { Suggestion } from "@parison/module-sdk";
import { cellsSuggestionFixture, documentSuggestionFixture, objectSuggestionFixture, pathSuggestionFixture } from "@parison/module-sdk/testing";

import { describeChange, pathWords, valueWords, type DescribeContext } from "./describe.ts";
import type { InboxItem } from "./group.ts";

/** Words that show the key and the values, so the tests read what was chosen. */
const CONTEXT: DescribeContext = {
  t: (key, values) => (values === undefined || Object.keys(values).length === 0 ? key : `${key} ${JSON.stringify(values)}`),
  documentName: (documentId) => (documentId === "00000000-0000-4000-8000-00000000d001" ? "Dialogue" : null),
  documentFolder: (documentId) => (documentId === "00000000-0000-4000-8000-00000000d001" ? "f1" : undefined),
  folderName: (folderId) => (folderId === "f1" ? "Act 1" : folderId === "f2" ? "Act 2" : null),
  describePlace: () => null,
  describeEffect: () => null,
};

/**
 * Makes an item of suggestions.
 *
 * @param suggestions - the suggestions
 * @returns the item
 */
function item(...suggestions: Suggestion[]): InboxItem {
  return { key: suggestions[0]?.id ?? "", suggestions, status: "OPEN", documentId: suggestions[0]?.documentId ?? null };
}

describe("describeChange", () => {
  it("says a text change with the place by its path, or in the type's words where the document is open", () => {
    const change = describeChange(item(pathSuggestionFixture("/entries/{019a4f6e-8b2c}/texts/de", "Hallo", "Servus")), CONTEXT);
    assert.equal(change.action, "change");
    assert.equal(change.sentence, 'suggestions.change.change {"place":"entries › texts › de"}');
    assert.deepEqual(change.shown, { kind: "text", before: "Hallo", after: "Servus" });
    const named = describeChange(item(pathSuggestionFixture("/title", "a", "b")), { ...CONTEXT, describePlace: () => "Title · Deutsch" });
    assert.equal(named.sentence, 'suggestions.change.change {"place":"Title · Deutsch"}');
  });

  it("shows what a value does in the type's words where the type says so, and the values where it does not", () => {
    const seen: unknown[] = [];
    const words: DescribeContext = {
      ...CONTEXT,
      describeEffect: (documentId, path, before, after) => {
        seen.push({ documentId, path, before, after });
        return path[0] === "schedule" ? "adds the plan “Market day”" : null;
      },
    };
    const said = describeChange(item(pathSuggestionFixture("/schedule", { plans: [] }, { plans: [{ name: "Market day" }] })), words);
    assert.deepEqual(said.shown, { kind: "effect", text: "adds the plan “Market day”" });
    assert.deepEqual(seen[0], { documentId: "00000000-0000-4000-8000-00000000d001", path: ["schedule"], before: { plans: [] }, after: { plans: [{ name: "Market day" }] } });
    const other = describeChange(item(pathSuggestionFixture("/other", 1, 2)), words);
    assert.equal(other.shown?.kind, "values");
  });

  it("says an added and a removed value, and other values in words", () => {
    assert.equal(describeChange(item(pathSuggestionFixture("/a", undefined, "x")), CONTEXT).action, "add");
    const removed = describeChange(item(pathSuggestionFixture("/a", "x", undefined)), CONTEXT);
    assert.equal(removed.action, "remove");
    assert.deepEqual(removed.shown, { kind: "text", before: "x", after: null });
    const number = describeChange(item(pathSuggestionFixture("/size", 3, 4)), CONTEXT);
    assert.deepEqual(number.shown, { kind: "values", rows: [{ label: null, before: "3", after: "4" }] });
    assert.equal(describeChange(item(pathSuggestionFixture("", "a", "b")), CONTEXT).sentence, 'suggestions.change.change {"place":"suggestions.change.wholeDocument"}');
  });

  it("says object changes by name and layer, each field before and after, and hides a layer's id", () => {
    const update = describeChange(item(objectSuggestionFixture({ id: "o1", layer: "Spawns" }, "objects.update", { changes: { hp: 12 } }, { hp: 10, name: "Wolf" })), CONTEXT);
    assert.equal(update.sentence, 'suggestions.change.objectChangeNamed {"layer":"Spawns","name":"Wolf"}');
    assert.deepEqual(update.shown, { kind: "values", rows: [{ label: "hp", before: "10", after: "12" }] });
    const create = describeChange(item(objectSuggestionFixture({ id: "o2", layer: "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e9f" }, "objects.create", { object: { name: "Bush" } }, null)), CONTEXT);
    assert.equal(create.sentence, 'suggestions.change.objectAddNamed {"layer":"suggestions.change.aLayer","name":"Bush"}');
    const move = describeChange(item(objectSuggestionFixture({ id: "o3", layer: "L" }, "objects.move", { x: 5, y: 6 }, { x: 1, y: 2 })), CONTEXT);
    assert.equal(move.action, "move");
    assert.deepEqual(move.shown?.kind === "values" ? move.shown.rows[0] : null, { label: null, before: 'suggestions.value.point {"x":1,"y":2}', after: 'suggestions.value.point {"x":5,"y":6}' });
    assert.equal(describeChange(item(objectSuggestionFixture({ id: "o4", layer: "L" }, "objects.delete", {}, { name: "Old" })), CONTEXT).action, "delete");
  });

  it("counts the tiles painted over the chunks of an area, and calls clearing tiles erasing", () => {
    const first = cellsSuggestionFixture({ chunkX: 1, chunkY: 0, layer: "Decoration" }, [{ x: 0, y: 0, base: 0, value: 7 }, { x: 1, y: 0, base: 7, value: 7 }], { id: "c1" });
    const second = cellsSuggestionFixture({ chunkX: 2, chunkY: 0, layer: "Decoration" }, [{ x: 0, y: 0, base: 0, value: 9 }], { id: "c2" });
    const paint = describeChange(item(first, second), CONTEXT);
    assert.equal(paint.sentence, 'suggestions.change.paint {"count":2,"layer":"Decoration"}');
    assert.equal(paint.place, 'suggestions.change.cellsInRow {"y":0,"fromX":32,"toX":64}', "the cells changed, not the cell that kept its tile");
    const erase = describeChange(item(cellsSuggestionFixture({ chunkX: 0, chunkY: 0 }, [{ x: 0, y: 0, base: 4, value: 0 }])), CONTEXT);
    assert.equal(erase.action, "erase");
  });

  it("names the real columns and rows of painted tiles, never the origin of a 32 by 32 chunk", () => {
    const row = describeChange(item(cellsSuggestionFixture({ chunkX: 0, chunkY: 0, layer: "Decoration" }, [0, 1, 2, 3, 4, 5].map((x) => ({ x, y: 5, base: 0, value: 9 })))), CONTEXT);
    assert.equal(row.place, 'suggestions.change.cellsInRow {"y":5,"fromX":0,"toX":5}');
    const area = describeChange(item(cellsSuggestionFixture({ chunkX: 0, chunkY: 0 }, [{ x: 3, y: 5, base: 0, value: 9 }, { x: 15, y: 7, base: 1, value: 9 }])), CONTEXT);
    assert.equal(area.place, 'suggestions.change.cellsInArea {"fromX":3,"toX":15,"fromY":5,"toY":7}');
    const column = describeChange(item(cellsSuggestionFixture({ chunkX: 1, chunkY: 1 }, [{ x: 2, y: 0, base: 0, value: 9 }, { x: 2, y: 4, base: 0, value: 9 }])), CONTEXT);
    assert.equal(column.place, 'suggestions.change.cellsInColumn {"x":34,"fromY":32,"toY":36}');
    const one = describeChange(item(cellsSuggestionFixture({ chunkX: -1, chunkY: 0 }, [{ x: 31, y: 2, base: 0, value: 9 }])), CONTEXT);
    assert.equal(one.place, 'suggestions.change.cellAt {"x":-1,"y":2}');
  });

  it("shows a translation's text before and after, not the fields of its value", () => {
    const change = describeChange(item(pathSuggestionFixture("/entries/{019a4f6e-8b2c}/texts/de", { text: "Willkomen", basis: "Welcome" }, { text: "Willkommen", basis: "Welcome" })), CONTEXT);
    assert.deepEqual(change.shown, { kind: "text", before: "Willkomen", after: "Willkommen" });
    const added = describeChange(item(pathSuggestionFixture("/entries/{019a4f6e-8b2c}/texts/ja", undefined, { text: "剣", basis: "Sword" })), CONTEXT);
    assert.deepEqual(added.shown, { kind: "text", before: null, after: "剣" });
    const other = describeChange(item(pathSuggestionFixture("/size", { w: 1 }, { w: 2 })), CONTEXT);
    assert.equal(other.shown?.kind, "values");
  });

  it("names a moved object by the name Parison knew when it was proposed", () => {
    const base = objectSuggestionFixture({ id: "o3", layer: "Objects" }, "objects.move", { x: 5, y: 6 }, { x: 1, y: 2 });
    const move = describeChange(item({ ...base, target: { ...base.target, name: "House B" } }), CONTEXT);
    assert.equal(move.sentence, 'suggestions.change.objectMoveNamed {"layer":"Objects","name":"House B"}');
    const unnamed = describeChange(item({ ...base, target: { ...base.target, name: "  " } }), CONTEXT);
    assert.equal(unnamed.sentence, 'suggestions.change.objectMove {"layer":"Objects"}');
  });

  it("says what happens to a document by its name and folders", () => {
    const rename = describeChange(item(documentSuggestionFixture("Dialogue (final)", 3)), CONTEXT);
    assert.equal(rename.sentence, 'suggestions.change.documentRename {"document":"Dialogue"}');
    assert.deepEqual(rename.shown, { kind: "text", before: "Dialogue", after: "Dialogue (final)" });
    const move = describeChange(item({ ...documentSuggestionFixture("x", 3), target: { action: "move" }, proposed: { folder: "f2" } }), CONTEXT);
    assert.deepEqual(move.shown, { kind: "values", rows: [{ label: null, before: "Act 1", after: "Act 2" }] });
    const create = describeChange(item({ ...documentSuggestionFixture("x", 3), documentId: null, target: { action: "create" }, base: null, proposed: { type: "acme:t", folder: null, name: "Quests", content: {} } }), CONTEXT);
    assert.equal(create.sentence, 'suggestions.change.documentCreate {"name":"Quests"}');
    assert.equal(create.place, 'suggestions.change.inFolder {"folder":"suggestions.change.top"}');
    const deletion = describeChange(item({ ...documentSuggestionFixture("x", 3), documentId: "gone", target: { action: "delete" }, proposed: {} }), CONTEXT);
    assert.equal(deletion.sentence, 'suggestions.change.documentDelete {"document":"suggestions.change.aDocument"}');
  });
});

describe("valueWords and pathWords", () => {
  it("say values briefly and cut long texts", () => {
    assert.equal(valueWords(undefined, CONTEXT), "suggestions.value.nothing");
    assert.equal(valueWords("", CONTEXT), "suggestions.value.nothing");
    assert.equal(valueWords(true, CONTEXT), "suggestions.value.on");
    assert.equal(valueWords([1, 2], CONTEXT), 'suggestions.value.items {"count":2}');
    assert.equal(valueWords({ a: 1 }, CONTEXT), 'suggestions.value.fields {"count":1}');
    assert.equal(valueWords("x".repeat(200), CONTEXT).length, 123);
  });

  it("name a path by its readable segments, positions counted from one", () => {
    assert.equal(pathWords([]), null);
    assert.equal(pathWords(["layers", 0, "name"]), "layers › 1 › name");
    assert.equal(pathWords([{ id: "e1" }]), null);
  });
});
