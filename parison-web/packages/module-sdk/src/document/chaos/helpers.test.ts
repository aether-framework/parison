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
 * Tests of the chaos helpers themselves: the seeded generator repeats, the shrinker finds the minimal failing
 * sequence, and the scheduler delays, reorders, fails and drops.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { claimKept } from "./model.ts";
import { Rng } from "./rng.ts";
import { ChaosClock, ChaosScheduler, settle } from "./scheduler.ts";
import { shrink } from "./shrink.ts";

describe("chaos helpers", () => {
  test("the same seed gives the same sequence, another seed another", () => {
    const draw = (seed: number): number[] => {
      const rng = new Rng(seed);
      return [rng.int(1000), rng.int(1000), rng.pick([1, 2, 3, 4]), rng.weighted([[1, 10], [3, 20], [0, 30]])];
    };
    assert.deepEqual(draw(7), draw(7));
    assert.notDeepEqual(draw(7), draw(8));
    const rng = new Rng(1);
    for (let count = 0; count < 1000; count++) {
      const value = rng.next();
      assert.ok(value >= 0 && value < 1);
      assert.notEqual(rng.weighted([[1, "a"], [0, "never"]]), "never");
    }
    assert.deepEqual(new Rng(3).shuffle([1, 2, 3, 4, 5]).sort(), [1, 2, 3, 4, 5]);
  });

  test("shrinking keeps exactly the operations the failure needs", async () => {
    const ops = Array.from({ length: 40 }, (_unused, index) => index);
    const minimal = await shrink(ops, async (candidate) => candidate.includes(3) && candidate.includes(17) && candidate.includes(31));
    assert.deepEqual(minimal, [3, 17, 31]);
    assert.deepEqual(await shrink([1, 2, 3], async () => true), []);
  });

  test("the clock runs timers in order and only when moved", async () => {
    const clock = new ChaosClock(0);
    const ran: string[] = [];
    clock.schedule(() => ran.push("late"), 20);
    clock.schedule(() => ran.push("early"), 10);
    const cancel = clock.schedule(() => ran.push("cancelled"), 15);
    cancel();
    await clock.advance(9);
    assert.deepEqual(ran, []);
    await clock.advance(11);
    assert.deepEqual(ran, ["early", "late"]);
    assert.equal(clock.now(), 20);
    assert.equal(clock.waiting, 0);
  });

  test("the scheduler delivers out of order, fails, and drops with or without the effect", async () => {
    const scheduler = new ChaosScheduler();
    const effects: string[] = [];
    const answers: string[] = [];
    const submit = (name: string): void => {
      void scheduler
        .submit({ kind: "save", owner: name, process: () => (effects.push(name), `ok ${name}`), fail: (fault) => `${fault} ${name}` })
        .then((answer) => answers.push(answer));
    };
    for (const name of ["a", "b", "c", "d", "e"]) {
      submit(name);
    }
    const [a, b, c, d, e] = scheduler.pending().map((delivery) => delivery.id) as [number, number, number, number, number];
    scheduler.deliver(c);
    scheduler.deliver(a);
    scheduler.fail(b, "network");
    scheduler.process(d);
    assert.deepEqual(scheduler.pending({ state: "processed" }).map((delivery) => delivery.owner), ["d"]);
    scheduler.drop(d);
    scheduler.drop(e);
    await settle();
    assert.deepEqual(effects, ["c", "a", "d"]);
    assert.deepEqual(answers, ["ok c", "ok a", "network b"]);
    assert.deepEqual(scheduler.pending(), []);
    assert.equal(scheduler.deliver(e), false);
    submit("f");
    await scheduler.deliverAll();
    assert.deepEqual(answers.at(-1), "ok f");
  });

  test("a place between two elements that someone else turned round counts as kept on either side, never on neither", () => {
    // The person put x right after a and before b (their order a, x, b): the claim is "x before b", made right after a.
    const pair = "x\nb";
    const around = { before: "a", after: undefined };
    // Nobody turned a and b round: only the claim itself counts.
    assert.equal(claimKept(pair, around, ["a", "x", "b"]), true);
    assert.equal(claimKept(pair, around, ["a", "b", "x"]), false);
    // Someone else put b before a. x before b keeps the claim, x after a keeps the other side of the place.
    assert.equal(claimKept(pair, around, ["x", "b", "a"]), true);
    assert.equal(claimKept(pair, around, ["b", "a", "x"]), true);
    // A placement on neither side is still caught.
    assert.equal(claimKept(pair, around, ["b", "x", "a"]), false);
    // The element gone, or no place recorded: the claim alone decides.
    assert.equal(claimKept(pair, around, ["b", "a"]), false);
    assert.equal(claimKept(pair, undefined, ["b", "a", "x"]), false);
    // The mirror image: the person put b after x and right before c (their order x, b, c), and someone put c before
    // x. b before c keeps the other side; b after both c and x keeps neither.
    const mirror = { before: undefined, after: "c" };
    assert.equal(claimKept(pair, mirror, ["b", "c", "x"]), true);
    assert.equal(claimKept(pair, mirror, ["c", "b", "x"]), false);
  });
});
