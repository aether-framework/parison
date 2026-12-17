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
 * Seeded tests of two people who edit one conversation with the edits of the editor: no part is lost or there twice,
 * everyone comes to rest with the same conversation, and what one undoes is theirs alone.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { createProjectChaos, seedRange, seedsTitle } from "@parison/module-sdk/testing";
import type { ProjectChaosOptions } from "@parison/module-sdk/testing";

import { DIALOG_DOCUMENT } from "../script/document.ts";
import type { DialogContent, NodeJson } from "../script/document.ts";
import { answersOf, scriptOf } from "../script/script.ts";
import { addAnswer, changeAnswer, removeAnswer } from "./answers.ts";
import { addToCast, removeFromCast } from "./cast.ts";
import type { DialogEdit } from "./edit.ts";
import { addNode, changeNode, changeSpeaker, dissolveNode, moveNode, removeNode } from "./nodes.ts";
import { randomEdit, STRANGE } from "./randomEdit.ts";

/**
 * Makes a line.
 *
 * @param id - its id
 * @param node - the node it lies in, absent for the top
 * @param outcome - the way through that node
 * @returns the line
 */
function line(id: string, node?: string, outcome = ""): NodeJson {
  return { id, kind: "line", line: { speaker: "mira" }, ...(node === undefined ? {} : { in: { node, outcome } }) };
}

/** The edits that may take parts away: they say so to the person. */
const TAKES: ReadonlySet<string> = new Set(["remove", "removeAnswer", "dissolve"]);

/**
 * Applies an edit to what one person has. What lies there without a place is often the work of the other one, so no
 * edit may tidy it away unasked.
 *
 * @param edit - the edit
 * @param content - the conversation
 * @returns the conversation after it
 */
function applied(edit: DialogEdit, content: DialogContent): DialogContent {
  const after = edit.apply(content);
  if (!TAKES.has(edit.name)) {
    const there = new Set(after.nodes.map((node) => node.id));
    const lost = content.nodes.filter((node) => !there.has(node.id)).map((node) => node.id);
    assert.deepEqual(lost, [], `"${edit.name}" took parts away`);
  }
  return after;
}

/** The conversation of the runs. */
const OPTIONS: ProjectChaosOptions<DialogContent> = {
  documentType: DIALOG_DOCUMENT,
  initial: {
    key: "bakery",
    cast: [
      { id: "mira", who: { extra: "Mira" } },
      { id: "you", who: { player: true } },
    ],
    nodes: [
      line("hello"),
      { id: "ask", kind: "choice", choice: { answers: [{ id: "yes" }, { id: "no" }] } },
      line("thanks", "ask", "yes"),
      { id: "check", kind: "if", when: { all: [] } },
      line("quiet", "check", "otherwise"),
      { id: "again", kind: "jump", target: "hello" },
      { id: "shop", ...STRANGE } as NodeJson,
    ],
  },
  edit: (content, random) => applied(randomEdit(content, random), content),
  parts: (content) => content.nodes.flatMap((node) => [node.id, ...answersOf(node).map((answer) => `${node.id}/${answer.id}`)]),
  slots: (content) => content.nodes.flatMap((node) => (node.kind === "line" ? [`n.${node.id}`] : answersOf(node).map((answer) => `n.${node.id}.a.${answer.id}`))),
  people: 2,
};

/**
 * Lists the nodes a person sees.
 *
 * @param content - the conversation
 * @returns the ids of those with a place and of those without one
 */
function seen(content: DialogContent): { readonly placed: readonly string[]; readonly loose: readonly string[] } {
  const { rows, loose } = scriptOf(content.nodes);
  const of = (all: typeof rows): readonly string[] => all.flatMap((row) => (row.type === "node" ? [row.node.id] : []));
  return { placed: of(rows), loose: of(loose) };
}

describe("two people in one conversation", () => {
  const chaos = createProjectChaos(OPTIONS);
  const seeds = seedRange(1, 200, 60);

  test(`lose no part and see the same one ${seedsTitle(seeds, 200)}`, async () => {
    await chaos.check(seeds);
  });

  /**
   * Lets two people who both started from the same conversation do one edit each, while neither sees the other, in both
   * orders of arrival.
   *
   * @param first - the edit of one
   * @param second - the edit of the other
   * @param look - checks the conversation everyone sees in the end
   */
  async function meet(first: DialogEdit, second: DialogEdit, look: (content: DialogContent) => void): Promise<void> {
    for (const [one, other] of [
      [first, second],
      [second, first],
    ] as const) {
      let end: DialogContent | undefined;
      const result = await chaos.replay([
        { t: "rest" },
        { t: "change", who: 0, change: one.apply },
        { t: "change", who: 1, change: other.apply },
        { t: "rest" },
        {
          t: "change",
          who: 0,
          change: (content) => {
            end = content;
            return content;
          },
        },
      ]);
      assert.equal(result.failure, null, JSON.stringify(result.failure));
      assert.ok(end !== undefined);
      const { placed, loose } = seen(end);
      assert.deepEqual([...placed, ...loose].sort(), end.nodes.map((node) => node.id).sort(), "every part is seen once");
      look(end);
    }
  }

  test("a choice one deletes while the other writes in it leaves what was written, without a place", async () => {
    await meet(removeNode("ask"), addNode(line("new"), { in: { node: "ask", outcome: "yes" }, after: "thanks" }), (content) => {
      assert.deepEqual(seen(content).loose, ["new"]);
      assert.ok(!content.nodes.some((node) => node.id === "ask" || node.id === "thanks"));
      const back = moveNode("new", {}, "bringBack").apply(content);
      assert.deepEqual(seen(back).loose, []);
    });
  });

  test("an answer one deletes while the other writes in it leaves what was written, without a place", async () => {
    await meet(removeAnswer("ask", "no"), addNode(line("new"), { in: { node: "ask", outcome: "no" } }), (content) => {
      assert.deepEqual(seen(content).loose, ["new"]);
    });
  });

  test("what was written into a deleted answer survives the later deletion or move of the choice", async () => {
    await meet(removeAnswer("ask", "no"), addNode(line("new"), { in: { node: "ask", outcome: "no" } }), (content) => {
      assert.ok(removeNode("ask").apply(content).nodes.some((node) => node.id === "new"));
      assert.ok(moveNode("ask", { after: "hello" }).apply(content).nodes.some((node) => node.id === "new"));
      assert.ok(dissolveNode("ask", ["yes"]).apply(content).nodes.some((node) => node.id === "new"));
    });
  });

  test("what was written into a line that is gone is not taken along either", async () => {
    await meet(removeNode("hello"), addNode(line("new", "hello", "then")), (content) => {
      assert.ok(content.nodes.some((node) => node.id === "new"));
    });
  });

  test("two who add the same character at once leave one member", async () => {
    const who = { character: { document: "0190aaaa-bbbb-7ccc-8ddd-eeeeeeeeeeee", type: "character" } };
    await meet(addToCast({ id: "first", who }), addToCast({ id: "second", who }), (content) => {
      assert.equal(content.cast.filter((member) => JSON.stringify(member.who) === JSON.stringify(who)).length, 1);
    });
  });

  test("a block one dissolves while the other writes in it leaves what was written", async () => {
    await meet(dissolveNode("check", ["then", "otherwise"]), addNode(line("new"), { in: { node: "check", outcome: "then" } }), (content) => {
      assert.deepEqual(seen(content).loose, ["new"]);
      assert.ok(seen(content).placed.includes("quiet"));
    });
  });

  test("one inserts a choice while the other appends: both are there", async () => {
    const choice: NodeJson = { id: "new", kind: "choice", choice: { answers: [{ id: "a" }, { id: "b" }] } };
    await meet(addNode(choice, { after: "hello" }), addNode(line("end")), (content) => {
      const { placed, loose } = seen(content);
      assert.deepEqual(loose, []);
      assert.equal(placed[1], "new");
      assert.equal(placed.at(-1), "end");
    });
  });

  test("two who put two blocks into each other lose neither, and either can be brought back", async () => {
    await meet(moveNode("ask", { in: { node: "check", outcome: "then" } }), moveNode("check", { in: { node: "ask", outcome: "no" } }), (content) => {
      assert.deepEqual(new Set(content.nodes.map((node) => node.id)), new Set(OPTIONS.initial.nodes.map((node) => node.id)));
      const loose = seen(content).loose;
      assert.ok(loose.includes("ask") && loose.includes("check"));
      assert.deepEqual(seen(moveNode("ask", {}, "bringBack").apply(content)).loose, []);
    });
  });

  test("one takes a speaker out of the cast while the other gives them a line: the line stays", async () => {
    await meet(removeFromCast("you"), changeSpeaker("hello", "you"), (content) => {
      assert.deepEqual(content.nodes[0]?.line, { speaker: "you" });
      assert.deepEqual(content.cast.map((member) => member.id), ["mira"]);
    });
  });

  test("the target of a jump goes while the other names the jump: the jump stays", async () => {
    await meet(removeNode("hello"), changeNode("again", "name", "Once more", "name"), (content) => {
      assert.deepEqual(content.nodes.find((node) => node.id === "again"), { id: "again", kind: "jump", target: "hello", name: "Once more" });
    });
  });

  test("one adds an answer while the other changes one: both stand", async () => {
    await meet(addAnswer("ask", { id: "maybe" }, "yes"), changeAnswer("ask", "no", "once", true), (content) => {
      assert.deepEqual(content.nodes.find((node) => node.id === "ask")?.choice, { answers: [{ id: "yes" }, { id: "maybe" }, { id: "no", once: true }] });
    });
  });

  test("edits around a part of another module leave it byte for byte", async () => {
    await meet(moveNode("shop", { after: "hello" }), addNode(line("won"), { in: { node: "shop", outcome: "won" } }), (content) => {
      assert.equal(JSON.stringify(content.nodes.find((node) => node.id === "shop")), JSON.stringify({ id: "shop", ...STRANGE }));
      assert.deepEqual(seen(content).loose, []);
    });
  });
});
