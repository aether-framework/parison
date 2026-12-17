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
 * Tests of the mark under a person's hand: every move that started ends once, with one drop or one cancel, whatever
 * happens in between, and nothing that was shown is lost or stored by mistake.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { report, seeded, sequenceOf, shrink } from "../../chaos.test-support.ts";
import type { Failure } from "../../chaos.test-support.ts";
import type { StageMark, StageMarkEvent } from "../../stage-api/marks.ts";
import { MarkHold } from "./marksHold.ts";
import type { MarkStop } from "./marksSnap.ts";

/**
 * Makes a stop.
 *
 * @param x - where it is across
 * @param place - the place it settled on
 * @returns the stop
 */
function stop(x: number, place?: string): MarkStop {
  return { to: { at: { x, y: 0 }, cell: { x, y: 0 }, place: place === undefined ? null : { map: { document: "map" }, object: place } }, place: null };
}

/**
 * Makes a mark.
 *
 * @param id - its id
 * @param x - where it is across
 * @returns the mark
 */
function mark(id: string, x = 0): StageMark {
  return { id, at: { x, y: 0 }, label: id, movable: true };
}

/**
 * Makes a hand and the list of what it told.
 *
 * @returns both
 */
function hand(): { readonly hold: MarkHold; readonly told: StageMarkEvent[] } {
  const told: StageMarkEvent[] = [];
  return { hold: new MarkHold((event) => told.push(event)), told };
}

describe("the hand", () => {
  test("a press selects; a press that wandered without moving the mark does nothing", () => {
    const { hold, told } = hand();
    hold.press("a");
    hold.release(true);
    hold.press("a");
    hold.drag(mark("a"), stop(0));
    hold.release(false);
    assert.deepEqual(told, [{ type: "select", id: "a" }]);
  });

  test("a drag tells each new stop once and drops the last", () => {
    const { hold, told } = hand();
    hold.press("a");
    for (const x of [1, 1, 2, 0]) {
      hold.drag(mark("a"), stop(x));
    }
    hold.release(false);
    assert.deepEqual(told.map((event) => [event.type, "to" in event ? event.to.at.x : null]), [["move", 1], ["move", 2], ["move", 0], ["drop", 0]]);
  });

  test("settling on a place at the same point is a new stop", () => {
    const { hold, told } = hand();
    hold.step(mark("a"), stop(1));
    hold.step(mark("a"), stop(1, "door"));
    assert.equal(told.length, 2);
  });

  test("a cancel before the first move tells nothing, and the rest of that drag does nothing", () => {
    const { hold, told } = hand();
    hold.press("a");
    assert.equal(hold.cancel(), false);
    hold.drag(mark("a"), stop(4));
    hold.release(true);
    assert.deepEqual(told, []);
  });

  test("a press on a mark that is gone or fixed moves nothing, and a move ends when its mark becomes fixed", () => {
    const { hold, told } = hand();
    hold.press("a");
    hold.keep(() => undefined);
    hold.drag(mark("a"), stop(1));
    const fixed = { ...mark("a"), movable: false };
    hold.press("a");
    hold.drag(fixed, stop(1));
    hold.cancel();
    assert.equal(hold.step(fixed, stop(1)), false);
    assert.equal(told.length, 0);
    hold.step(mark("a"), stop(1));
    hold.keep(() => fixed);
    assert.deepEqual(told.map((event) => event.type), ["move", "cancel"]);
  });

  test("an embedder that cancels from inside its own callback ends nothing twice", () => {
    const told: string[] = [];
    const hold: MarkHold = new MarkHold((event) => {
      told.push(event.type);
      hold.keep(() => undefined);
    });
    hold.step(mark("a"), stop(1));
    hold.drop();
    assert.deepEqual(told, ["move", "cancel"]);
  });
});

/** A step of the model. */
type Step = "press" | "drag" | "key" | "release" | "escape" | "enter" | "leave" | "gone" | "back" | "other";

/**
 * Runs steps and checks what was told after each.
 *
 * @param steps - the steps
 * @param seed - the seed of where things go
 * @returns the first failure, or `null`
 */
function run(steps: readonly Step[], seed: number): Failure | null {
  const random = seeded(seed);
  const { hold, told } = hand();
  const there = new Set(["a", "b"]);
  let focus = "a";
  let open: { readonly id: string; readonly x: number } | null = null;
  let read = 0;
  for (const [index, step] of [...steps, "leave" as const].entries()) {
    const to = stop(Math.floor(random() * 4));
    switch (step) {
      case "press":
        if (there.has(focus)) {
          hold.press(focus);
        }
        break;
      case "drag":
        hold.drag(mark(focus), to);
        break;
      case "key":
        if (there.has(focus)) {
          hold.step(mark(focus), to);
        }
        break;
      case "release":
        hold.release(random() < 0.5);
        break;
      case "escape":
      case "leave":
        hold.cancel();
        break;
      case "enter":
        hold.drop();
        break;
      case "gone":
        there.delete(focus);
        hold.keep((id) => (there.has(id) ? mark(id) : undefined));
        break;
      case "back":
        there.add("a").add("b");
        break;
      default:
        focus = focus === "a" ? "b" : "a";
    }
    for (; read < told.length; read++) {
      const event = told[read];
      if (event === undefined) {
        break;
      }
      if (event.type === "select" ? open !== null : event.type === "move" ? open !== null && open.id !== event.id : open?.id !== event.id) {
        return { rule: "order", step: index, message: `${event.type} of ${event.id} while ${String(open?.id)} is open` };
      }
      if (event.type === "drop" && event.to.at.x !== open?.x) {
        return { rule: "drop", step: index, message: `dropped at ${String(event.to.at.x)} instead of ${String(open?.x)}` };
      }
      open = event.type === "move" ? { id: event.id, x: event.to.at.x } : null;
    }
    if ((hold.held()?.stop?.to.at.x ?? null) !== (open?.x ?? null)) {
      return { rule: "shown", step: index, message: "what is shown is not what was told" };
    }
    if (open !== null && !there.has(open.id)) {
      return { rule: "gone", step: index, message: `${open.id} is gone and still moves` };
    }
  }
  return open === null ? null : { rule: "end", step: steps.length, message: "a move never ended" };
}

test("any sequence of presses, keys, Escapes and vanishing marks ends each move exactly once", async () => {
  const seeds = process.env["PARISON_SEEDS"] === "all" ? 200 : 20;
  for (let seed = 1; seed <= seeds; seed++) {
    const steps = sequenceOf<Step>(seeded(seed), 60, [["press", 3], ["drag", 6], ["key", 5], ["release", 2], ["escape", 1], ["enter", 1], ["gone", 1], ["back", 2], ["other", 2]]);
    const failure = run(steps, seed);
    if (failure !== null) {
      const shrunk = await shrink(steps, failure, (shorter) => Promise.resolve(run(shorter, seed)));
      assert.fail(report("marks", seed, failure, shrunk));
    }
  }
});
