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
 * Tests what merges as one value in a conversation, and that everything the server refuses is named with its place.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { describe, test } from "node:test";

import type { JsonPath } from "@parison/module-sdk";

import { dialogProblems, DIALOG_DOCUMENT, isOneDialogValue, isPartId, matchDialogArray, parseDialog } from "./document.ts";
import type { DialogContent } from "./document.ts";

/** The place of the node `a`. */
const NODE: JsonPath = ["nodes", { id: "a" }];

/**
 * Asks whether an object both sides changed is one value.
 *
 * @param path - its place
 * @param mine - the person's object
 * @param theirs - the other object
 * @param base - what was there before
 * @returns the answer
 */
function whole(path: JsonPath, mine: object = { a: 1 }, theirs: object = { b: 1 }, base: unknown = {}): boolean {
  return isOneDialogValue(path, { base, mine: mine as Record<string, unknown>, theirs: theirs as Record<string, unknown> });
}

describe("what merges as one value", () => {
  test("where a node lies, who somebody is, a condition, a reference and any nested object", () => {
    for (const name of ["in", "when", "scene", "later"]) assert.equal(whole([...NODE, name]), true, name);
    assert.equal(whole(["cast", { id: "mira" }, "who"]), true);
    for (const name of ["expression", "voice"]) assert.equal(whole([...NODE, "line", name]), true, name);
    assert.equal(whole([...NODE, "choice", "answers", { id: "yes" }, "when"]), true);
    assert.equal(whole([...NODE, "payload", "data", "place"]), true);
    assert.equal(whole(["later"]), true);
  });

  test("the conversation, a node, a line, a choice, an answer, a cast member and the data of a module merge field by field", () => {
    const places: readonly JsonPath[] = [[], NODE, [...NODE, "line"], [...NODE, "choice"], [...NODE, "choice", "answers", { id: "yes" }], ["cast", { id: "mira" }], [...NODE, "payload"], [...NODE, "payload", "data"]];
    for (const path of places) assert.equal(whole(path), false, JSON.stringify(path));
  });

  test("a node that is of two kinds, and data of two types or versions, are never mixed", () => {
    assert.equal(whole(NODE, { kind: "line", line: {} }, { kind: "end" }), true);
    assert.equal(whole(NODE, { kind: "line", line: {} }, { kind: "line", name: "Hello" }), false);
    const payload = { $payload: "acme.songs:song", version: 1, data: {} };
    assert.equal(whole([...NODE, "payload"], payload, { ...payload, $payload: "acme.songs:dance" }), true);
    assert.equal(whole([...NODE, "payload"], payload, { ...payload, version: 2 }), true);
  });

  test("a speaker never gets the face another person chose for somebody else", () => {
    const line = [...NODE, "line"];
    const smile = { cast: { document: "c" }, expression: "smile" };
    const base = { speaker: "mira" };
    assert.equal(whole(line, { speaker: "tom" }, { speaker: "mira", expression: smile }, base), true, "one changes who speaks, the other the face");
    assert.equal(whole(line, { speaker: "tom", expression: smile }, { expression: { expression: "smile", cast: { document: "c" } }, speaker: "tom" }, base), false, "both do the same");
    assert.equal(whole(line, { speaker: "tom" }, { speaker: "mira", voice: { asset: "v" } }, base), false, "only one changes who speaks");
  });

  test("the nodes and the cast are matched by id, and a list with an element without one is left to the default", () => {
    const sides = { base: [], mine: [{ id: "a" }], theirs: [{ id: "b" }] };
    assert.deepEqual(matchDialogArray(["nodes"], sides), { key: "id", together: [["in"]] });
    assert.deepEqual(matchDialogArray(["cast"], sides), { key: "id", together: [["who"]] });
    assert.equal(matchDialogArray([...NODE, "choice", "answers"], sides), undefined);
    assert.equal(matchDialogArray(["nodes"], { ...sides, theirs: [{}] }), undefined);
  });

  test("the document type has all of it", () => {
    assert.equal(DIALOG_DOCUMENT.options?.matchArray, matchDialogArray);
    assert.equal(DIALOG_DOCUMENT.options?.isOneValue, isOneDialogValue);
    assert.equal(DIALOG_DOCUMENT.options?.validate, dialogProblems);
  });
});

describe("what the server would refuse", () => {
  test("ids have 1 to 36 lower-case letters, digits, underscores and hyphens", () => {
    for (const id of ["a", "0", "a_b-c", "0193b0a0-0000-7000-8000-000000000a01", "a".repeat(36)]) assert.equal(isPartId(id), true, id);
    for (const id of ["", "-a", "_a", "A", "a.b", "a b", "ä", "a\n", "a".repeat(37), 1, undefined]) assert.equal(isPartId(id), false, String(id));
  });

  test("is named with its place, in the person's language", () => {
    const dialog = parseDialog({
      cast: [{ id: "Mira", who: { player: true } }, { id: "tom", who: {} }, { id: "tom", who: { extra: "Tom" } }],
      nodes: [{ id: "a", kind: "end", name: 5 }, { id: "a", kind: "end", in: "b" }, { kind: "end" }, null],
    });
    const problems = dialogProblems(dialog, { language: "en" });
    assert.deepEqual(problems.map((problem) => problem.path), [["cast", 0], ["cast", 2], ["nodes", 0, "name"], ["nodes", 1], ["nodes", 1, "in"], ["nodes", 2], ["nodes", 3]]);
    assert.match(problems[0]?.message ?? "", /^Cast member 1 has the id "Mira"\. An id has 1 to 36 /u);
    assert.equal(problems[1]?.message, 'Cast members 2 and 3 both have the id "tom". Each needs an id of its own.');
    assert.equal(problems[6]?.message, "Part 4 of the conversation is damaged.");
    assert.match(dialogProblems(dialog, { language: "de" })[0]?.message ?? "", /^Mitwirkender 1 hat die ID „Mira“/u);
  });

  /** The conversations the server accepts and refuses; its own test reads the same file. */
  const cases = JSON.parse(readFileSync(new URL("../../../../test/resources/dialog-cases.json", import.meta.url), "utf8")) as readonly {
    readonly name: string;
    readonly accepted: boolean;
    readonly dialog: Record<string, unknown>;
  }[];

  for (const each of cases) {
    test(`${each.accepted ? "accepts" : "refuses"}: ${each.name}`, () => {
      // Not through parseDialog, which puts an empty list where a damaged one is.
      const problems = dialogProblems(each.dialog as unknown as DialogContent, { language: "en" });
      assert.equal(problems.length === 0, each.accepted, JSON.stringify(problems));
      for (const problem of problems) assert.doesNotMatch(problem.message, /\{\{|problem\./u);
    });
  }
});
