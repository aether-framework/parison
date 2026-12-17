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
import { beatsOf, fitting, startOf } from "./transcript.ts";
import type { Played } from "./wire.ts";

const NODES: readonly NodeJson[] = [
  { id: "a", kind: "line", line: { speaker: "mira" } },
  { id: "q", kind: "choice", choice: { answers: [{ id: "yes" }] } },
  { id: "n", kind: "line", line: {} },
  { id: "c", kind: "call" },
];

/**
 * Makes an answer of the server.
 *
 * @param more - what differs
 * @returns the answer
 */
function played(more: Partial<Played>): Played {
  return { used: 0, steps: [], stop: { why: "over", options: [] }, notes: [], taken: [], sure: true, now: {}, before: {}, changed: [], start: {}, ...more };
}

describe("the play-through", () => {
  test("shows lines with their speakers and the answers given, and passes over what has no words", () => {
    const beats = beatsOf(played({ steps: [{ node: "a" }, { node: "q", outcome: "yes" }, { node: "c", outcome: "*continue" }, { node: "n" }] }), NODES);
    assert.deepEqual(beats, [
      { is: "line", node: "a", slot: "n.a", speaker: "mira" },
      { is: "answer", node: "q", slot: "n.q.a.yes" },
      { is: "line", node: "n", slot: "n.n" },
    ]);
  });

  test("puts every note before the step it belongs to, and the last ones at the end", () => {
    const first = { step: 0, node: "a", why: "unsure" };
    const last = { step: 1, node: "q", why: "no-answer" };
    assert.deepEqual(beatsOf(played({ steps: [{ node: "a" }], notes: [first, last] }), NODES), [
      { is: "note", note: first },
      { is: "line", node: "a", slot: "n.a", speaker: "mira" },
      { is: "note", note: last },
    ]);
  });

  test("passes over a node the conversation no longer has", () => {
    assert.deepEqual(beatsOf(played({ steps: [{ node: "gone" }, { node: "a" }] }), NODES), [{ is: "line", node: "a", slot: "n.a", speaker: "mira" }]);
  });

  test("keeps only the picks that still fit", () => {
    const picks = [{ node: "q", outcome: "yes" }, { node: "r", outcome: "no" }];
    assert.equal(fitting(picks, played({ used: 2 })), picks);
    assert.deepEqual(fitting(picks, played({ used: 1 })), [picks[0]]);
    assert.deepEqual(fitting(picks, played({ used: 0 })), []);
  });

  test("plays from the part of the row the person stands on, and from nowhere on a row that is no part", () => {
    assert.equal(startOf("q", NODES), "q");
    assert.equal(startOf("q/yes", NODES), "q");
    assert.equal(startOf("q/yes+", NODES), null);
    assert.equal(startOf("+", NODES), null);
    assert.equal(startOf("gone", NODES), null);
    assert.equal(startOf("gone/yes", NODES), null);
    assert.equal(startOf(null, NODES), null);
  });
});
