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

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { DialogContent, NodeJson } from "../script/document.ts";
import { copyParts, freshParts, pasteParts } from "./paste.ts";
import { isNode, placeOf } from "./place.ts";
import { choicesOf, randomEdit } from "./randomEdit.ts";

/** The seeds of the random test: a few in an ordinary run, all of them in the long run. */
const SEEDS = seedRange(1, 2_000, 60);

/** A conversation with a choice whose answers hold an if, a jump back into the choice and a jump out of it. */
const DIALOG: DialogContent = {
  key: "bakery",
  cast: [],
  nodes: [
    { id: "hello", kind: "line", line: {} },
    { id: "ask", kind: "choice", choice: { answers: [{ id: "buy" }, { id: "leave" }] } },
    { id: "thanks", kind: "line", line: {}, in: { node: "ask", outcome: "buy" } },
    { id: "check", kind: "if", when: { all: [] }, in: { node: "ask", outcome: "buy" } },
    { id: "again", kind: "jump", target: "ask", in: { node: "check", outcome: "then" } },
    { id: "out", kind: "jump", target: "hello", in: { node: "check", outcome: "otherwise" } },
    { id: "bye", kind: "line", line: {}, in: { node: "ask", outcome: "leave" } },
    { id: "last", kind: "line", line: {} },
  ],
};

/**
 * Hands out ids that are the same in every run.
 *
 * @param prefix - what each id starts with
 * @returns the ids
 */
function counting(prefix: string): () => string {
  let made = 0;
  return () => `${prefix}${String((made += 1))}`;
}

/**
 * Checks what must hold of any conversation after a paste: every id once, every part inside a part that is there.
 *
 * @param dialog - the conversation
 */
function sound(dialog: DialogContent): void {
  const ids = dialog.nodes.filter(isNode).map((node) => node.id);
  assert.equal(new Set(ids).size, ids.length, "an id is used twice");
  for (const node of dialog.nodes.filter(isNode)) {
    const place = placeOf(node);
    if (place !== undefined) assert.ok(ids.includes(place.node), `${node.id} lies in ${place.node}, which is not there`);
  }
}

describe("copy and paste", () => {
  test("a choice is copied with what lies in it, and pasted twice with ids of its own each time", () => {
    const copied = copyParts(DIALOG.nodes, "ask");
    assert.deepEqual(copied.nodes.map((node) => node.id), ["ask", "thanks", "check", "again", "out", "bye"]);
    const ids = counting("p");
    const once = pasteParts(freshParts(copied, ids), { after: "last" }).apply(DIALOG);
    const twice = pasteParts(freshParts(copied, ids), { after: "last" }).apply(once);
    sound(twice);
    assert.equal(twice.nodes.length, DIALOG.nodes.length + 2 * copied.nodes.length);
    assert.deepEqual(twice.nodes.slice(0, DIALOG.nodes.length), DIALOG.nodes, "what was there stays as it was");
  });

  test("inside the copy, places, answers and jumps point at the copies; a jump out of it still goes where it went", () => {
    const fresh = freshParts(copyParts(DIALOG.nodes, "ask"), counting("p"));
    const pasted = pasteParts(fresh).apply(DIALOG);
    const byId = new Map(pasted.nodes.map((node) => [node.id, node]));
    const choice = fresh.nodes[0] as NodeJson;
    assert.equal(choice.in, undefined);
    const [buy, leave] = (choice.choice as { answers: { id: string }[] }).answers.map((answer) => answer.id);
    assert.ok(buy !== "buy" && leave !== "leave");
    const copyOf = (old: string): NodeJson => byId.get(fresh.nodes[copyParts(DIALOG.nodes, "ask").nodes.findIndex((node) => node.id === old)]?.id ?? "") as NodeJson;
    assert.deepEqual(copyOf("thanks").in, { node: choice.id, outcome: buy });
    assert.deepEqual(copyOf("bye").in, { node: choice.id, outcome: leave });
    assert.deepEqual(copyOf("again").in, { node: copyOf("check").id, outcome: "then" });
    assert.equal(copyOf("again").target, choice.id);
    assert.equal(copyOf("out").target, "hello");
  });

  test("the texts of the copied lines and answers are named for their copies", () => {
    const fresh = freshParts(copyParts(DIALOG.nodes, "ask"), counting("p"));
    const choice = fresh.nodes[0] as NodeJson;
    const [buy] = (choice.choice as { answers: { id: string }[] }).answers.map((answer) => answer.id);
    assert.equal(fresh.slots.get("n.ask.a.buy"), `n.${choice.id}.a.${String(buy)}`);
    assert.equal(fresh.slots.get("n.thanks"), `n.${String(fresh.nodes[1]?.id)}`);
    assert.equal(fresh.slots.size, 4, "two answers and two lines");
  });

  test("a copy of a part that is gone pastes nothing, and a paste into a place that is gone comes last", () => {
    assert.deepEqual(copyParts(DIALOG.nodes, "nobody").nodes, []);
    assert.equal(pasteParts(freshParts({ nodes: [] }, counting("p"))).refused(DIALOG), "nothing");
    const fresh = freshParts(copyParts(DIALOG.nodes, "thanks"), counting("p"));
    const pasted = pasteParts(fresh, { in: { node: "gone", outcome: "then" } }).apply(DIALOG);
    assert.equal(pasted.nodes.at(-1)?.id, fresh.nodes[0]?.id);
    assert.equal(pasted.nodes.at(-1)?.in ?? undefined, undefined);
  });

  test(`after random edits, any part pasted twice anywhere leaves a sound conversation and changes nothing else, ${seedsTitle(SEEDS, 2_000)}`, () => {
    for (const seed of SEEDS) {
      const random = choicesOf(seed);
      let dialog = DIALOG;
      for (let step = 0; step < 12; step += 1) {
        const change = randomEdit(dialog, random);
        if (change.refused(dialog) === null) dialog = change.apply(dialog);
      }
      const nodes = dialog.nodes.filter(isNode);
      if (nodes.length === 0) continue;
      const copied = copyParts(dialog.nodes, random.pick(nodes).id);
      let pasted = dialog;
      for (let time = 0; time < 2; time += 1) {
        const target = random.pick(nodes);
        const change = pasteParts(freshParts(copied, random.id), random.chance(0.5) ? { after: target.id } : { in: placeOf(target) });
        if (change.refused(pasted) === null) pasted = change.apply(pasted);
      }
      sound(pasted);
      const after = new Set(pasted.nodes.map((node) => JSON.stringify(node)));
      assert.ok(dialog.nodes.every((node) => after.has(JSON.stringify(node))), `seed ${String(seed)}: a part changed`);
    }
  });
});
