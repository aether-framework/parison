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
 * Tests of the edits of a conversation: what they do, what they refuse, and that none of them loses anything.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { DialogContent, NodeJson } from "../script/document.ts";
import { answersOf, scriptOf } from "../script/script.ts";
import { addAnswer, changeAnswer, innerOfAnswer, moveAnswer, removeAnswer } from "./answers.ts";
import { addToCast, removeFromCast, renameInCast, startDialog } from "./cast.ts";
import { joined, MOST_ANSWERS, MOST_NODES } from "./edit.ts";
import type { DialogEdit } from "./edit.ts";
import { addNode, changeExpression, changeNode, changeSpeaker, dissolveNode, moveNode, putBack, removeNode } from "./nodes.ts";
import { placeOf, withInner } from "./place.ts";
import { choicesOf, randomEdit, STRANGE } from "./randomEdit.ts";
import { without } from "./stored.ts";

/**
 * Makes a line.
 *
 * @param id - its id
 * @param place - the place as `node/way`, absent for the top
 * @param speaker - who speaks
 * @returns the node
 */
function line(id: string, place?: string, speaker = "mira"): NodeJson {
  const [node, outcome] = place?.split("/") ?? [];
  return { id, kind: "line", line: { speaker }, ...(node === undefined || outcome === undefined ? {} : { in: { node, outcome } }) };
}

/** A conversation with something in every way. */
const DIALOG: DialogContent = {
  key: "bakery",
  cast: [
    { id: "mira", who: { extra: "Mira" } },
    { id: "you", who: { player: true } },
  ],
  nodes: [
    line("hello"),
    { id: "ask", kind: "choice", choice: { answers: [{ id: "buy", mood: "kind" }, { id: "leave" }], timer: 4 } },
    line("thanks", "ask/buy"),
    { id: "check", kind: "if", when: { all: [] }, in: { node: "ask", outcome: "buy" } },
    line("rich", "check/then"),
    line("poor", "check/otherwise"),
    line("bye", "ask/leave"),
    { id: "shop", ...STRANGE } as NodeJson,
    line("last"),
  ],
};

/**
 * Writes a conversation as its ids in reading order, each with its place.
 *
 * @param dialog - the conversation
 * @returns the text
 */
function read(dialog: DialogContent): string {
  const { rows, loose } = scriptOf(dialog.nodes);
  const of = (all: typeof rows): string => all.flatMap((row) => (row.type === "node" ? [`${".".repeat(row.depth / 2)}${row.node.id}`] : [])).join(" ");
  return loose.length === 0 ? of(rows) : `${of(rows)} | ${of(loose)}`;
}

/**
 * Does an edit that must be possible.
 *
 * @param done - the edit
 * @param dialog - the conversation
 * @returns the new conversation
 */
function apply(done: DialogEdit, dialog: DialogContent = DIALOG): DialogContent {
  assert.equal(done.refused(dialog), null);
  return done.apply(dialog);
}

/**
 * Checks that an edit is refused and changes nothing.
 *
 * @param done - the edit
 * @param reason - the reason
 * @param dialog - the conversation
 */
function refuses(done: DialogEdit, reason: string, dialog: DialogContent = DIALOG): void {
  assert.equal(done.refused(dialog), reason);
  assert.equal(done.apply(dialog), dialog);
}

describe("nodes", () => {
  test("a node is added behind everything that lies in its neighbor", () => {
    assert.equal(read(apply(addNode(line("new"), { after: "ask" }))), "hello ask .thanks .check ..rich ..poor .bye new shop last");
    assert.equal(read(apply(addNode(line("new"), { after: null }))), "new hello ask .thanks .check ..rich ..poor .bye shop last");
    assert.equal(read(apply(addNode(line("new"), { in: { node: "ask", outcome: "leave" } }))), "hello ask .thanks .check ..rich ..poor .bye .new shop last");
    assert.equal(read(apply(addNode(line("new"), { in: { node: "ask", outcome: "buy" }, after: "thanks" }))), "hello ask .thanks .new .check ..rich ..poor .bye shop last");
  });

  test("a node whose place is gone by now comes last and not out of sight", () => {
    for (const place of [
      { node: "removed", outcome: "then" },
      { node: "ask", outcome: "removed" },
      { node: "hello", outcome: "then" },
    ]) {
      const dialog = apply(addNode(line("new"), { in: place }));
      assert.equal(read(dialog), "hello ask .thanks .check ..rich ..poor .bye shop last new");
    }
  });

  test("a way of a node only its module knows takes a node", () => {
    const dialog = apply(addNode(line("new"), { in: { node: "shop", outcome: "won" } }));
    assert.deepEqual(dialog.nodes.find((node) => node.id === "new")?.in, { node: "shop", outcome: "won" });
  });

  test("limits are refusals and lose nothing", () => {
    refuses(addNode(line("hello")), "nothing");
    const full = { ...DIALOG, nodes: Array.from({ length: MOST_NODES }, (_none, at) => line(`n${String(at)}`)) };
    refuses(addNode(line("new")), "too-many-nodes", full);
    let deep: DialogContent = { ...DIALOG, nodes: [] };
    for (let at = 0; at < 8; at += 1) {
      deep = apply(addNode({ id: `if${String(at)}`, kind: "if", when: { all: [] } }, at === 0 ? {} : { in: { node: `if${String(at - 1)}`, outcome: "then" } }), deep);
    }
    const inner = { in: { node: "if7", outcome: "then" } };
    // The server counts the top level as the first level, so a node inside the eighth block lies nine levels deep.
    refuses(addNode(line("new"), inner), "too-deep", deep);
    assert.equal(apply(addNode(line("new"), { in: { node: "if6", outcome: "then" } }), deep).nodes.length, 9);
    const block = apply(addNode({ id: "block", kind: "if", when: { all: [] } }), apply(addNode(line("in-it")), deep));
    refuses(moveNode("block", inner), "too-deep", { ...block, nodes: [...block.nodes, line("held", "block/then")] });
  });

  test("what lies in a way that is gone stays with the node around it", () => {
    const orphans: DialogContent = {
      ...DIALOG,
      nodes: [
        ...DIALOG.nodes.filter((node) => node.id !== "bye"),
        line("y", "ask/no"),
        line("z", "hello/then"),
        line("inner-y", "y/then"),
      ],
    };
    const kept = (dialog: DialogContent): readonly string[] => ["y", "z", "inner-y"].filter((id) => dialog.nodes.some((node) => node.id === id));
    assert.deepEqual([...withInner(orphans.nodes, ["ask"])].sort(), ["ask", "check", "poor", "rich", "thanks"]);
    assert.deepEqual(kept(apply(removeNode("ask"), orphans)), ["y", "z", "inner-y"]);
    assert.deepEqual(kept(apply(removeNode("hello"), orphans)), ["y", "z", "inner-y"]);
    assert.deepEqual(kept(apply(moveNode("ask", { after: "last" }), orphans)), ["y", "z", "inner-y"]);
    assert.deepEqual(orphans.nodes.find((node) => node.id === "y")?.in, { node: "ask", outcome: "no" });
    assert.deepEqual(apply(moveNode("ask", { after: "last" }), orphans).nodes.find((node) => node.id === "y")?.in, { node: "ask", outcome: "no" });
    const dissolved = apply(dissolveNode("check", ["then", "otherwise"]), { ...orphans, nodes: [...orphans.nodes, line("x", "check/gone")] });
    assert.ok(dissolved.nodes.some((node) => node.id === "x"));
    assert.deepEqual(dissolved.nodes.find((node) => node.id === "x")?.in, { node: "check", outcome: "gone" });
  });

  test("a field changes alone, and fields nobody knows stay", () => {
    const dialog = apply(changeNode("shop", "name", "The deal", "name"));
    assert.deepEqual(dialog.nodes.find((node) => node.id === "shop"), { id: "shop", ...STRANGE, name: "The deal" });
    refuses(changeNode("removed", "name", "x"), "gone");
    refuses(changeNode("shop", "name", undefined), "nothing");
  });

  test("another speaker takes no face of the one before along", () => {
    const face = { cast: { document: "d" }, expression: "happy" };
    const happy = apply(changeExpression("hello", "mira", face));
    assert.deepEqual(happy.nodes[0]?.line, { speaker: "mira", expression: face });
    assert.deepEqual(apply(changeSpeaker("hello", "you"), happy).nodes[0]?.line, { speaker: "you" });
    assert.deepEqual(apply(changeSpeaker("hello", undefined), happy).nodes[0]?.line, {});
    refuses(changeExpression("hello", "you", face), "gone", happy);
    refuses(changeSpeaker("ask", "you"), "gone");
  });

  test("a node moves with everything in it", () => {
    assert.equal(read(apply(moveNode("ask", { after: "last" }))), "hello shop last ask .thanks .check ..rich ..poor .bye");
    assert.equal(read(apply(moveNode("check", { after: null }))), "check .rich .poor hello ask .thanks .bye shop last");
    assert.equal(read(apply(moveNode("hello", { in: { node: "check", outcome: "otherwise" }, after: null }))), "ask .thanks .check ..rich ..hello ..poor .bye shop last");
  });

  test("a move that cannot be is refused", () => {
    refuses(moveNode("ask", { in: { node: "check", outcome: "then" } }), "into-itself");
    refuses(moveNode("hello", { in: { node: "ask", outcome: "removed" } }), "gone");
    refuses(moveNode("removed", {}), "gone");
    refuses(moveNode("ask", { after: "hello" }), "nothing");
    refuses(moveNode("ask", { after: "ask" }), "nothing");
  });

  test("two blocks that stand inside each other come back when one of them does", () => {
    const tangled: DialogContent = {
      ...DIALOG,
      nodes: [line("hello"), { id: "a", kind: "if", when: { all: [] }, in: { node: "b", outcome: "then" } }, { id: "b", kind: "if", when: { all: [] }, in: { node: "a", outcome: "then" } }, line("kept", "a/otherwise")],
    };
    assert.match(read(tangled), /^hello \| /u);
    assert.equal(read(apply(moveNode("a", {}, "bringBack"), tangled)), "hello a .b .kept");
    refuses(dissolveNode("a", []), "into-itself", tangled);
  });

  test("removing takes everything in it and nothing else", () => {
    assert.equal(read(apply(removeNode("ask"))), "hello shop last");
    assert.equal(read(apply(removeNode("check"))), "hello ask .thanks .bye shop last");
    refuses(removeNode("removed"), "gone");
  });

  test("bringing a node back also brings back what somebody took out of it meanwhile", () => {
    const gutted = { ...DIALOG, nodes: DIALOG.nodes.filter((node) => !["thanks", "rich"].includes(node.id)) };
    const back = apply(putBack(DIALOG.nodes, "ask"), gutted);
    assert.equal(read(back), read(DIALOG));
    refuses(putBack(DIALOG.nodes, "ask"), "nothing");
    // A block that went too comes back before what lay in it.
    const without = { ...gutted, nodes: gutted.nodes.filter((node) => node.id !== "check" && node.id !== "poor") };
    assert.equal(read(apply(putBack(DIALOG.nodes, "ask"), without)), read(DIALOG));
  });

  test("dissolving keeps what was in it, one way after the other", () => {
    assert.equal(read(apply(dissolveNode("check", ["then", "otherwise"]))), "hello ask .thanks .rich .poor .bye shop last");
    assert.equal(read(apply(dissolveNode("ask", ["leave", "buy"]))), "hello bye thanks check .rich .poor shop last");
  });

  test("a place stored as null is the top", () => {
    const dialog: DialogContent = { ...DIALOG, nodes: DIALOG.nodes.map((node) => (node.in === undefined ? ({ ...node, in: null } as unknown as NodeJson) : node)) };
    assert.deepEqual(apply(moveNode("last", { after: "hello" }), dialog).nodes.map((node) => node.id), ["hello", "last", "ask", "thanks", "check", "rich", "poor", "bye", "shop"]);
  });
});

describe("answers", () => {
  test("an answer is added, moved and changed without touching the others", () => {
    const added = apply(addAnswer("ask", { id: "new" }, "buy"));
    assert.deepEqual(added.nodes[1]?.choice, { answers: [{ id: "buy", mood: "kind" }, { id: "new" }, { id: "leave" }], timer: 4 });
    assert.deepEqual(apply(moveAnswer("ask", "buy", 1)).nodes[1]?.choice, { answers: [{ id: "leave" }, { id: "buy", mood: "kind" }], timer: 4 });
    assert.deepEqual(apply(changeAnswer("ask", "buy", "once", true)).nodes[1]?.choice, { answers: [{ id: "buy", mood: "kind", once: true }, { id: "leave" }], timer: 4 });
    refuses(moveAnswer("ask", "buy", -1), "nothing");
    refuses(changeAnswer("ask", "removed", "once", true), "gone");
    refuses(addAnswer("hello", { id: "new" }), "gone");
  });

  test("answers whose id repeats are read as the server reads them: none of them", () => {
    const twice: NodeJson = { id: "c", kind: "choice", choice: { answers: [{ id: "a" }, { id: "b" }, { id: "a" }] } };
    assert.deepEqual(answersOf(twice).map((answer) => answer.id), ["b"]);
  });

  test("a ninth answer is refused", () => {
    const full: DialogContent = { ...DIALOG, nodes: [{ id: "ask", kind: "choice", choice: { answers: Array.from({ length: MOST_ANSWERS }, (_none, at) => ({ id: `a${String(at)}` })) } }] };
    refuses(addAnswer("ask", { id: "new" }), "too-many-answers", full);
  });

  test("removing an answer takes what is in it", () => {
    const dialog = apply(removeAnswer("ask", "buy"));
    assert.equal(read(dialog), "hello ask .bye shop last");
    assert.deepEqual([...innerOfAnswer(DIALOG.nodes, "ask", "buy")], ["thanks", "check", "rich", "poor"]);
  });

  test("an answer nobody can read keeps its place through every edit", () => {
    const odd: DialogContent = { ...DIALOG, nodes: [{ id: "ask", kind: "choice", choice: { answers: [{ id: "a" }, "torn", { id: "b" }] } }] };
    const answers = (dialog: DialogContent): unknown => (dialog.nodes[0]?.choice as { readonly answers: unknown }).answers;
    assert.deepEqual(answers(apply(addAnswer("ask", { id: "new" }, "a"), odd)), [{ id: "a" }, { id: "new" }, "torn", { id: "b" }]);
    assert.deepEqual(answers(apply(removeAnswer("ask", "a"), odd)), ["torn", { id: "b" }]);
    assert.deepEqual(answers(apply(moveAnswer("ask", "b", -1), odd)), [{ id: "b" }, { id: "a" }, "torn"]);
  });
});

describe("the cast", () => {
  test("somebody is in the cast once", () => {
    const character = { character: { document: "m", type: "character" } };
    const added = apply(addToCast({ id: "new", who: character }));
    refuses(addToCast({ id: "other", who: { character: { document: "m" } } }), "nothing", added);
    refuses(addToCast({ id: "mira", who: { extra: "Somebody else" } }), "nothing");
  });

  test("a member stored without a readable who is refused, not thrown at", () => {
    const odd = { ...DIALOG, cast: [...DIALOG.cast, { id: "c1" } as unknown as DialogContent["cast"][number], { id: "c2", who: null } as unknown as DialogContent["cast"][number]] };
    refuses(renameInCast("c1", "Name"), "gone", odd);
    refuses(renameInCast("c2", "Name"), "gone", odd);
  });

  test("a speaker taken out of the cast leaves the lines as they are", () => {
    const dialog = apply(removeFromCast("mira"));
    assert.equal(dialog.nodes, DIALOG.nodes);
    refuses(removeFromCast("mira"), "gone", dialog);
  });

  test("starting adds who talks and one line for the first of them", () => {
    const empty: DialogContent = { key: "", cast: [], nodes: [] };
    const started = apply(startDialog([{ id: "a", who: { extra: "Mira" } }, { id: "b", who: { player: true } }], "one"), empty);
    assert.deepEqual(started, { key: "", cast: [{ id: "a", who: { extra: "Mira" } }, { id: "b", who: { player: true } }], nodes: [{ id: "one", kind: "line", line: { speaker: "a" } }] });
  });

  test("two who start at once get one cast and no second first line", () => {
    const first = apply(startDialog([{ id: "a", who: { player: true } }], "one"), { key: "", cast: [], nodes: [] });
    const both = apply(startDialog([{ id: "x", who: { player: true } }, { id: "y", who: { extra: "A voice" } }], "two"), first);
    assert.deepEqual(both.cast.map((member) => member.id), ["a", "y"]);
    assert.deepEqual(both.nodes.map((node) => node.id), ["one"]);
  });

  test("edits joined into one are refused as a whole", () => {
    refuses(joined([addToCast({ id: "new", who: { extra: "New" } }), changeSpeaker("removed", "new")]), "gone");
    const given = apply(joined([addToCast({ id: "new", who: { extra: "New" } }), changeSpeaker("hello", "new")]));
    assert.deepEqual(given.nodes[0]?.line, { speaker: "new" });
  });
});

test("no series of edits loses a part, doubles one or touches one it does not mean", () => {
  for (let seed = 1; seed <= 150; seed += 1) {
    const random = choicesOf(seed);
    let dialog = DIALOG;
    for (let step = 0; step < 40; step += 1) {
      const next = randomEdit(dialog, random);
      const before = JSON.stringify(dialog);
      const after = next.apply(dialog);
      const where = `seed ${String(seed)}, edit ${String(step)}, ${next.name}`;
      assert.equal(JSON.stringify(dialog), before, `${where}: the conversation before is left alone`);
      assert.equal(after === dialog, next.refused(dialog) !== null, `${where}: refused exactly when nothing changes`);
      assert.deepEqual(next.apply(dialog), after, `${where}: done again it gives the same`);
      const ids = after.nodes.map((node) => node.id);
      assert.equal(new Set(ids).size, ids.length, `${where}: each id once`);
      const gone = dialog.nodes.filter((node) => !ids.includes(node.id)).map((node) => node.id);
      if (next.name === "dissolve") assert.ok(gone.length <= 1, `${where}: only the block itself goes`);
      else if (!["remove", "removeAnswer"].includes(next.name)) assert.deepEqual(gone, [], `${where}: nothing goes`);
      else assert.deepEqual([...withInner(dialog.nodes, gone)].sort(), gone.sort(), `${where}: what goes takes what is in it along`);
      const { rows, loose } = scriptOf(after.nodes);
      assert.deepEqual(loose, [], `${where}: one person alone never makes a part without a place`);
      assert.deepEqual(rows.flatMap((row) => (row.type === "node" ? [row.node.id] : [])).sort(), ids.toSorted(), `${where}: every part is seen once`);
      for (const node of after.nodes) {
        if (node.kind === "contributed") assert.equal(JSON.stringify(without(node, "id", "in", "name")), JSON.stringify(STRANGE), `${where}: ${node.id} is as its module stored it`);
        for (let at = placeOf(node), depth = 0; at !== undefined; depth += 1) {
          assert.ok(depth < 8, `${where}: no deeper than allowed`);
          const holder = after.nodes.find((each) => each.id === at?.node);
          assert.ok(holder !== undefined);
          if (holder.kind === "choice") assert.ok(answersOf(holder).some((answer) => answer.id === at?.outcome));
          at = placeOf(holder);
        }
      }
      dialog = after;
    }
  }
});
