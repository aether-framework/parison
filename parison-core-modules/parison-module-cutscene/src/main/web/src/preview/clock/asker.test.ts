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
 * Holds the asking of the server to the newest scene: answers that come late never win, a failure keeps the last
 * timeline, and the same question is not asked twice.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { mock, test } from "node:test";

import { Here } from "../../here/here.ts";
import type { Timeline } from "../../timeline/timeline.ts";
import { ASK_AFTER, TimelineAsker, whyFailed } from "./asker.ts";
import type { ReplayInput } from "./asker.ts";
import { PreviewClock } from "./previewClock.ts";

const EXAMPLE = JSON.parse(readFileSync(new URL("../../../../../test/resources/replay/timeline.json", import.meta.url), "utf8")) as Timeline;

/** A question the test answers by hand. */
interface Asked {
  readonly input: ReplayInput;
  readonly answer: (timeline: Timeline) => void;
  readonly fail: (error: unknown) => void;
}

/**
 * Makes an asker whose questions the test answers.
 *
 * @returns the asker, its clock and the questions so far
 */
function rig(): { readonly asker: TimelineAsker; readonly clock: PreviewClock; readonly asked: Asked[] } {
  const asked: Asked[] = [];
  const clock = new PreviewClock(new Here());
  const asker = new TimelineAsker(clock, (input) => new Promise<Timeline>((answer, fail) => asked.push({ input, answer, fail })), () => 5000);
  return { asker, clock, asked };
}

/**
 * Makes a question about a scene.
 *
 * @param key - the scene's key, to tell questions apart
 * @returns the question
 */
function about(key: string): ReplayInput {
  return { content: { key, steps: [] }, answers: {}, places: {}, texts: {} };
}

test("asks once the person stops typing, and only about the newest scene", async () => {
  mock.timers.enable({ apis: ["setTimeout"] });
  try {
    const { asker, clock, asked } = rig();
    asker.ask(about("a"));
    mock.timers.tick(ASK_AFTER - 1);
    asker.ask(about("b"));
    mock.timers.tick(ASK_AFTER - 1);
    assert.equal(asked.length, 0);
    assert.equal(clock.state().status, "working", "the person sees that it is worked out");
    mock.timers.tick(1);
    assert.deepEqual(asked.map((each) => (each.input.content as { key: string }).key), ["b"]);
    asked[0]?.answer(EXAMPLE);
    await Promise.resolve();
    assert.deepEqual([clock.state().timeline, clock.state().asOf, clock.state().status], [EXAMPLE, 5000, "ready"]);
  } finally {
    mock.timers.reset();
  }
});

test("an answer that comes late never wins over a newer one, nor does its failure", async () => {
  mock.timers.enable({ apis: ["setTimeout"] });
  try {
    const { asker, clock, asked } = rig();
    asker.ask(about("old"));
    mock.timers.tick(ASK_AFTER);
    asker.ask(about("new"));
    mock.timers.tick(ASK_AFTER);
    const newer: Timeline = { ...EXAMPLE, of: "new" };
    asked[1]?.answer(newer);
    await Promise.resolve();
    asked[0]?.answer({ ...EXAMPLE, of: "old" });
    asked[0]?.fail(new Error("late"));
    await Promise.resolve();
    await Promise.resolve();
    assert.equal(clock.state().timeline?.of, "new");
    assert.equal(clock.state().status, "ready");
  } finally {
    mock.timers.reset();
  }
});

test("the same question is not asked again, another answer is asked at once", async () => {
  mock.timers.enable({ apis: ["setTimeout"] });
  try {
    const { asker, clock, asked } = rig();
    asker.ask(about("a"));
    mock.timers.tick(ASK_AFTER);
    asker.ask(about("a"));
    mock.timers.tick(ASK_AFTER);
    assert.equal(asked.length, 1);
    asked[0]?.answer(EXAMPLE);
    await Promise.resolve();
    asker.ask(about("b"));
    asker.ask(about("a"));
    assert.equal(clock.state().status, "ready", "typing back to what was worked out needs no new answer");
    asker.ask({ ...about("a"), answers: { ask: "go" } }, true);
    assert.equal(asked.length, 2, "a picked answer waits for no typing");
  } finally {
    mock.timers.reset();
  }
});

test("a failure keeps the last timeline: offline when no answer came, the server's words when it refused", async () => {
  mock.timers.enable({ apis: ["setTimeout"] });
  try {
    const { asker, clock, asked } = rig();
    asker.ask(about("a"));
    mock.timers.tick(ASK_AFTER);
    asked[0]?.answer(EXAMPLE);
    await Promise.resolve();
    asker.ask(about("b"));
    mock.timers.tick(ASK_AFTER);
    asked[1]?.fail(Object.assign(new Error("More than 2,000 steps"), { status: 422 }));
    await Promise.resolve();
    await Promise.resolve();
    assert.deepEqual([clock.state().timeline, clock.state().status, clock.state().refusal], [EXAMPLE, "refused", "More than 2,000 steps"]);
    asker.ask(about("c"));
    mock.timers.tick(ASK_AFTER);
    asked[2]?.fail(new TypeError("Failed to fetch"));
    await Promise.resolve();
    await Promise.resolve();
    assert.deepEqual([clock.state().timeline, clock.state().status], [EXAMPLE, "offline"]);
  } finally {
    mock.timers.reset();
  }
});

test("what failed is told apart by the answer's status", () => {
  assert.equal(whyFailed(Object.assign(new Error("x"), { status: 400 })), "refused");
  assert.equal(whyFailed(Object.assign(new Error("x"), { status: 503 })), "offline");
  assert.equal(whyFailed(Object.assign(new Error("x"), { status: 0 })), "offline");
  assert.equal(whyFailed("nothing"), "offline");
});

test("after it is let go, nothing is asked and nothing comes in", async () => {
  mock.timers.enable({ apis: ["setTimeout"] });
  try {
    const { asker, clock, asked } = rig();
    asker.ask(about("a"));
    mock.timers.tick(ASK_AFTER);
    asker.close();
    asked[0]?.answer(EXAMPLE);
    await Promise.resolve();
    asker.ask(about("b"));
    mock.timers.tick(ASK_AFTER);
    assert.equal(asked.length, 1);
    assert.equal(clock.state().timeline, null);
  } finally {
    mock.timers.reset();
  }
});
