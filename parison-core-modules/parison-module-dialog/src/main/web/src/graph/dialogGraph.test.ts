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
 * Tests of the graph of a conversation: it is a pure function of what is stored, it has every part of the outline
 * once, and the list says every node and every edge of the picture once.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { describeGraph, layoutFlow } from "@parison/module-sdk";
import type { GraphModel } from "@parison/module-sdk";
import { patience, seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { isNode } from "../edit/place.ts";
import { choicesOf, randomEdit } from "../edit/randomEdit.ts";
import { outlineOf } from "../outline/rows.ts";
import { waysThrough } from "../outline/ways.ts";
import type { DialogContent, NodeJson } from "../script/document.ts";
import { dialogGraph, END, LOOSE } from "./dialogGraph.ts";
import type { DialogGraphOptions } from "./dialogGraph.ts";

/** Nothing another module adds is known. */
const OFF = waysThrough(() => undefined);

/** Names everything by its id, so that the expectations read plainly. */
const OPTIONS: DialogGraphOptions = {
  ways: OFF,
  part: (node) => node.id,
  way: (_node, outcome) => outcome,
  detail: () => undefined,
  notes: new Map(),
  words: {
    next: { label: "What follows", forward: "then", backward: "after" },
    branch: { label: "A way through", forward: "leads to", backward: "comes from" },
    jump: { label: "A jump", forward: "jumps to", backward: "jumped to from" },
    end: "The end",
    loose: "Without a place",
    gone: "Jumps to a line that is gone",
    unreached: "Nothing leads here",
    astray: "What it stood in is gone",
  },
};

/**
 * Makes a line.
 *
 * @param id - its id
 * @param place - the place as `node/way`, absent for the top
 * @returns the node
 */
function line(id: string, place?: string): NodeJson {
  const [node, outcome] = place?.split("/") ?? [];
  return { id, kind: "line", line: {}, ...(node === undefined || outcome === undefined ? {} : { in: { node, outcome } }) };
}

/**
 * Makes a conversation.
 *
 * @param nodes - its parts
 * @returns the conversation
 */
function dialog(nodes: readonly NodeJson[]): DialogContent {
  return { key: "bakery", cast: [], nodes };
}

/**
 * Lists the edges as `from -kind-> to (label)`.
 *
 * @param model - the graph
 * @returns the edges in words
 */
function edges(model: GraphModel): readonly string[] {
  return model.edges.map((edge) => `${edge.from} -${edge.kind}-> ${edge.to}${edge.label === undefined ? "" : ` (${edge.label})`}`);
}

/**
 * Makes a conversation by random edits, with jumps, ends and calls among them, and some damage.
 *
 * @param seed - the seed
 * @param steps - how many edits
 * @returns the conversation
 */
function randomDialog(seed: number, steps: number): DialogContent {
  const random = choicesOf(seed);
  let made = dialog([line("hello"), { id: "ask", kind: "choice", choice: { answers: [{ id: "buy" }, { id: "leave" }] } }, line("thanks", "ask/buy")]);
  for (let step = 0; step < steps; step += 1) {
    made = randomEdit(made, random).apply(made);
    if (random.chance(0.1) && made.nodes.length > 0) {
      const target = random.chance(0.8) ? random.pick(made.nodes).id : "gone";
      made = { ...made, nodes: [...made.nodes, { id: random.id(), kind: "jump", target }] };
    }
    if (random.chance(0.05)) made = { ...made, nodes: [...made.nodes, { id: random.id(), kind: random.chance(0.5) ? "end" : "call", scene: { document: "x" } }] };
  }
  // Damage: a part whose holder is gone, an id twice, something that is no part.
  const nodes = [...made.nodes, ...(seed % 3 === 0 ? [line(`${String(seed)}astray`, "nobody/way")] : []), ...(seed % 5 === 0 ? structuredClone(made.nodes.slice(0, 1)) : []), ...(seed % 7 === 0 ? [null as unknown as NodeJson] : [])];
  return { ...made, nodes };
}

describe("the graph of a conversation", () => {
  test("follows each line by the next, each way by what stands in it, and what is over by what comes after", () => {
    const model = dialogGraph(
      dialog([
        line("hello"),
        { id: "ask", kind: "choice", choice: { answers: [{ id: "buy" }, { id: "leave" }, { id: "wait" }] } },
        line("thanks", "ask/buy"),
        { id: "check", kind: "if", when: { all: [] }, in: { node: "ask", outcome: "buy" } },
        line("rich", "check/then"),
        { id: "bye", kind: "end", in: { node: "ask", outcome: "leave" } },
        line("last"),
        { id: "again", kind: "jump", target: "hello" },
      ]),
      OPTIONS,
    );
    assert.deepEqual(edges(model), [
      "hello -next-> ask",
      "ask -branch-> thanks (buy)",
      "ask -branch-> bye (leave)",
      "ask -branch-> last (wait)",
      "thanks -next-> check",
      "check -branch-> rich (then)",
      "check -branch-> last (otherwise)",
      "rich -next-> last",
      "last -next-> again",
      "again -jump-> hello",
    ]);
    assert.deepEqual(model.nodes.map((node) => node.id), ["hello", "ask", "thanks", "check", "rich", "bye", "last", "again"]);
    assert.deepEqual(model.groups.map((group) => [group.id, group.parent]), [["ask", undefined], ["check", "ask"]]);
    assert.deepEqual(model.nodes.map((node) => node.group ?? ""), ["", "", "ask", "ask", "check", "ask", "", ""]);
  });

  test("leads what falls off the last line to the end, and says where a jump to a gone line leads", () => {
    const model = dialogGraph(dialog([line("hello"), { id: "ask", kind: "choice", choice: { answers: [{ id: "buy" }] } }, { id: "lost", kind: "jump", target: "gone", in: { node: "ask", outcome: "buy" } }]), OPTIONS);
    assert.deepEqual(edges(model), ["hello -next-> ask", "ask -branch-> lost (buy)"]);
    assert.equal(model.nodes.find((node) => node.id === "lost")?.note, "Jumps to a line that is gone");
    const open = dialogGraph(dialog([line("hello"), { id: "ask", kind: "choice", choice: { answers: [{ id: "buy" }] } }]), OPTIONS);
    assert.deepEqual(edges(open), ["hello -next-> ask", `ask -branch-> ${END} (buy)`]);
    assert.equal(open.nodes.at(-1)?.label, "The end");
  });

  test("puts what lost its place under its own group, calmly, and draws nobody as reached who is not", () => {
    const model = dialogGraph(dialog([line("hello"), { id: "bye", kind: "end" }, line("never"), line("astray", "nobody/way"), line("with", "astray/x")]), OPTIONS);
    const byId = new Map(model.nodes.map((node) => [node.id, node] as const));
    assert.equal(byId.get("astray")?.group, LOOSE);
    assert.equal(byId.get("astray")?.quiet, true);
    assert.equal(byId.get("never")?.quiet, true);
    assert.equal(byId.get("hello")?.quiet, undefined);
    assert.deepEqual([byId.get("never")?.note, byId.get("astray")?.note, byId.get("hello")?.note], ["Nothing leads here", "What it stood in is gone", undefined]);
    assert.equal(model.groups.find((group) => group.id === LOOSE)?.label, "Without a place");
  });

  test("carries the problems of a part as its note", () => {
    const model = dialogGraph(dialog([line("hello")]), { ...OPTIONS, notes: new Map([["hello", "Nobody speaks this line"]]) });
    assert.equal(model.nodes[0]?.note, "Nobody speaks this line");
  });

  test(`is the same for the same conversation, changes nothing, and has every part of the outline once, ${seedsTitle(seedRange(1, 400, 40), 400)}`, () => {
    for (const seed of seedRange(1, 400, 40)) {
      const made = randomDialog(seed, 30);
      const frozen = structuredClone(made);
      const model = dialogGraph(made, OPTIONS);
      assert.deepEqual(made, frozen, `seed ${String(seed)}: the conversation was changed`);
      assert.deepEqual(dialogGraph(structuredClone(made), OPTIONS), model, `seed ${String(seed)}: not the same twice`);
      const outline = outlineOf(made.nodes, { folded: new Set(), ways: OFF });
      const parts = [...outline.rows, ...outline.loose].flatMap((row) => (row.is === "part" && isNode(row.node) && row.key === row.node.id ? [row.node.id] : []));
      assert.deepEqual(model.nodes.map((node) => node.id).filter((id) => id !== END), parts, `seed ${String(seed)}: graph and outline differ`);
      const ids = new Set(model.nodes.map((node) => node.id));
      assert.equal(ids.size, model.nodes.length, `seed ${String(seed)}: a node twice`);
      assert.equal(new Set(model.edges.map((edge) => edge.id)).size, model.edges.length, `seed ${String(seed)}: an edge twice`);
      for (const edge of model.edges) assert.ok(ids.has(edge.from) && ids.has(edge.to), `seed ${String(seed)}: ${edge.id} leads nowhere`);
      const groups = new Set(model.groups.map((group) => group.id));
      for (const node of model.nodes) assert.ok(node.group === undefined || groups.has(node.group), `seed ${String(seed)}: ${node.id} in no group`);
    }
  });

  test(`the list says every node and every edge of the picture once, ${seedsTitle(seedRange(1, 400, 40), 400)}`, () => {
    for (const seed of seedRange(1, 400, 40)) {
      const model = dialogGraph(randomDialog(seed, 30), OPTIONS);
      const said = describeGraph(model, undefined, layoutFlow(model));
      assert.deepEqual(said.map((each) => each.node.id), model.nodes.map((node) => node.id), `seed ${String(seed)}: nodes`);
      const leads = said.flatMap((each) => each.leads.map((link) => link.edge.id)).sort();
      const comes = said.flatMap((each) => each.comes.map((link) => link.edge.id)).sort();
      const all = model.edges.map((edge) => edge.id).sort();
      assert.deepEqual(leads, all, `seed ${String(seed)}: what each node leads to`);
      assert.deepEqual(comes, all, `seed ${String(seed)}: what leads to each node`);
    }
  });

  test("a conversation of 500 parts is derived and laid out in less than 200 ms", () => {
    const nodes: NodeJson[] = [];
    for (let index = 0; nodes.length < 500; index += 1) {
      nodes.push({ id: `c${String(index)}`, kind: "choice", choice: { answers: [{ id: "a" }, { id: "b" }] } });
      nodes.push(line(`a${String(index)}`, `c${String(index)}/a`), line(`b${String(index)}`, `c${String(index)}/b`));
      if (index % 10 === 9) nodes.push({ id: `j${String(index)}`, kind: "jump", target: `c${String(index - 5)}` });
    }
    const made = dialog(nodes);
    let fastest = Number.POSITIVE_INFINITY;
    for (let run = 0; run < 3; run += 1) {
      const started = performance.now();
      layoutFlow(dialogGraph(made, OPTIONS));
      fastest = Math.min(fastest, performance.now() - started);
    }
    assert.ok(fastest < patience(200), `${String(fastest)} ms`);
  });
});
