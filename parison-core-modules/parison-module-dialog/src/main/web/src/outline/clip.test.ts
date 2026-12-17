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
import { describe, test } from "node:test";

import type { NodeJson } from "../script/document.ts";
import { freshParts } from "../edit/paste.ts";
import type { NodeKindJson } from "../api.ts";
import { clipOf, pastedTexts, readClip, strandedIn } from "./clip.ts";

const NODES: readonly NodeJson[] = [
  { id: "ask", kind: "choice", choice: { answers: [{ id: "buy" }] } },
  { id: "thanks", kind: "line", line: {}, in: { node: "ask", outcome: "buy" } },
  { id: "typed", kind: "line", line: {}, in: { node: "ask", outcome: "buy" } },
  { id: "other", kind: "line", line: {} },
];

/** Stored texts: one with a row, one typed and not stored yet, and the answer's. */
const TEXTS: Readonly<Record<string, { text: string; row: { table: string; entry: string } | null }>> = {
  "n.thanks": { text: "Thank you", row: { table: "t1", entry: "e1" } },
  "n.typed": { text: "Typed just now", row: null },
  "n.ask.a.buy": { text: "Buy bread", row: { table: "t1", entry: "e2" } },
  "n.other": { text: "Not copied", row: { table: "t1", entry: "e3" } },
};

describe("the clipboard of parts", () => {
  test("a copy carries the texts of the copied lines and answers, also one typed and not stored yet, and no other", () => {
    const clip = clipOf(NODES, "ask", "p1", (slot) => TEXTS[slot] ?? null);
    assert.ok(clip !== null);
    assert.deepEqual(Object.keys(clip.texts).sort(), ["n.ask.a.buy", "n.thanks", "n.typed"]);
    assert.equal(clip.texts["n.typed"]?.text, "Typed just now");
    assert.equal(clipOf(NODES, "gone", "p1", () => null), null);
  });

  test("what is read back is what was written; anything else is no clip", () => {
    const clip = clipOf(NODES, "ask", "p1", (slot) => TEXTS[slot] ?? null);
    assert.deepEqual(readClip(JSON.stringify(clip)), clip);
    for (const strange of ["", "hello", "[]", "{}", JSON.stringify({ ...clip, format: "other" }), JSON.stringify({ ...clip, nodes: [{ kind: "line" }] }), JSON.stringify({ ...clip, texts: { a: 3 } })]) {
      assert.equal(readClip(strange), null, strange);
    }
  });

  test("pasted texts go to the copies; inside the project with the rows they came from, elsewhere without", () => {
    const clip = clipOf(NODES, "ask", "p1", (slot) => TEXTS[slot] ?? null);
    assert.ok(clip !== null);
    let made = 0;
    const fresh = freshParts(clip, () => `x${String((made += 1))}`);
    const here = pastedTexts(clip, fresh, "p1");
    assert.deepEqual(
      here.map(({ slot, text, copyOf }) => [slot, text, copyOf]),
      [
        ["n.x1.a.x2", "Buy bread", { table: "t1", entry: "e2" }],
        ["n.x3", "Thank you", { table: "t1", entry: "e1" }],
        ["n.x4", "Typed just now", null],
      ],
    );
    assert.deepEqual(here[0]?.place, ["nodes", { id: "x1" }, "choice", "answers", { id: "x2" }]);
    assert.ok(pastedTexts(clip, fresh, "p2").every((each) => each.copyOf === null));
  });

  test("a part is copied only when every text in it can come along, so a copy never leaves words behind", () => {
    const kind = (texts: boolean | undefined): NodeKindJson => ({ type: "acme:give", title: { en: "Give" }, sentence: { en: "Give" }, version: 1, container: false, schema: {}, ...(texts === undefined ? {} : { texts }) });
    const added = (type: string): NodeJson => ({ id: "gift", kind: "contributed", payload: { $payload: type, version: 1, data: {} }, in: { node: "ask", outcome: "buy" } });
    const kinds: Record<string, NodeKindJson> = { "acme:plain": kind(false), "acme:says": kind(true), "acme:old": kind(undefined) };
    const kindOf = (node: NodeJson): NodeKindJson | undefined => kinds[(node.payload as { $payload: string }).$payload];
    assert.equal(strandedIn([...NODES], kindOf), undefined);
    assert.equal(strandedIn([...NODES, added("acme:plain")], kindOf), undefined);
    for (const type of ["acme:says", "acme:old", "acme:gone"]) assert.equal(strandedIn([...NODES, added(type)], kindOf)?.id, "gift", type);
    const later: NodeJson = { id: "dance", kind: "dance", in: { node: "ask", outcome: "buy" } };
    assert.equal(strandedIn([...NODES, later], kindOf)?.id, "dance");
    for (const kind of ["line", "choice", "if", "change", "jump", "call", "end"]) assert.equal(strandedIn([{ id: "k", kind }], kindOf), undefined, kind);
  });
});
