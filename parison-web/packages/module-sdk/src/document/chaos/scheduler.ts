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
 * A clock and a delivery scheduler under a test's control: timers run only when the test moves the clock, and every
 * request and notification waits until the test delivers, delays, reorders, fails or drops it.
 *
 * @remarks
 * Test-only; nothing in the SDK's production code imports it. Nothing here uses the real clock: {@link settle} waits
 * for one macrotask so that chained promises run, which takes no measurable time.
 *
 * @packageDocumentation
 */

import type { HostClock } from "../../contracts/host.ts";

/**
 * Lets every pending promise settle: waits for one macrotask, after which every chained microtask has run.
 *
 * @returns a promise that settles on the next macrotask
 */
export function settle(): Promise<void> {
  // Node's setImmediate runs after the pending promise chains without the 1 ms of a timer; browsers have only timers.
  const immediate = (globalThis as { readonly setImmediate?: (callback: () => void) => unknown }).setImmediate;
  return new Promise((resolve) => {
    if (typeof immediate === "function") {
      immediate(() => resolve());
    } else {
      setTimeout(resolve, 0);
    }
  });
}

/**
 * One timer of the {@link ChaosClock}.
 */
interface Timer {
  /** When the timer falls due. */
  readonly due: number;
  /** The scheduling order, which breaks ties. */
  readonly sequence: number;
  /** What to run. */
  readonly callback: () => void;
}

/**
 * A clock that only moves when the test says so, shared by every client of one chaos run.
 *
 * @example
 * ```ts
 * const clock = new ChaosClock();
 * clock.schedule(() => console.log("due"), 800);
 * await clock.advance(800);
 * ```
 */
export class ChaosClock implements HostClock {
  /** The current instant. */
  private current: number;
  /** The waiting timers. */
  private timers: Timer[] = [];
  /** The next scheduling number. */
  private sequence = 0;

  /**
   * Starts the clock.
   *
   * @param start - the first instant, in milliseconds since the epoch
   */
  constructor(start = 1_767_225_600_000) {
    this.current = start;
  }

  /**
   * Returns the current instant.
   *
   * @returns milliseconds since the epoch
   */
  now(): number {
    return this.current;
  }

  /**
   * Schedules a callback.
   *
   * @param callback - what to run
   * @param delayMs - the delay
   * @returns a function that cancels the timer
   */
  schedule(callback: () => void, delayMs: number): () => void {
    const timer: Timer = { due: this.current + Math.max(0, delayMs), sequence: this.sequence++, callback };
    this.timers.push(timer);
    return () => {
      this.timers = this.timers.filter((candidate) => candidate !== timer);
    };
  }

  /**
   * Tells how many timers wait.
   *
   * @returns the number of timers not yet run or cancelled
   */
  get waiting(): number {
    return this.timers.length;
  }

  /**
   * Moves the clock and runs the timers that fall due, in order, letting promises settle after each.
   *
   * @param ms - how far to move
   * @returns a promise that settles when every due timer ran
   * @throws Error if more than 100,000 timers ran, which means a timer reschedules itself without a delay
   */
  async advance(ms: number): Promise<void> {
    const target = this.current + Math.max(0, ms);
    await settle();
    for (let count = 0; ; count++) {
      const next = this.timers.reduce<Timer | null>(
        (first, timer) => (first === null || timer.due < first.due || (timer.due === first.due && timer.sequence < first.sequence) ? timer : first),
        null,
      );
      if (next === null || next.due > target) {
        break;
      }
      if (count >= 100_000) {
        throw new Error("ChaosClock.advance stopped after 100000 timers: a timer reschedules itself forever.");
      }
      this.timers = this.timers.filter((candidate) => candidate !== next);
      this.current = Math.max(this.current, next.due);
      next.callback();
      await settle();
    }
    this.current = target;
    await settle();
  }
}

/**
 * Where a held delivery stands: `waiting` before its effect ran, `processed` after the effect ran with the answer
 * still held.
 */
export type DeliveryState = "waiting" | "processed";

/**
 * A request or notification the {@link ChaosScheduler} holds.
 */
export interface Delivery {
  /** The delivery's number, in the order of submission. */
  readonly id: number;
  /** What it is, such as `save`, `read` or `notify`. */
  readonly kind: string;
  /** Who waits for it, such as a client's name. */
  readonly owner: string;
  /** Where it stands. */
  readonly state: DeliveryState;
}

/**
 * What a test submits to the {@link ChaosScheduler}.
 *
 * @typeParam T - the answer
 */
export interface DeliverySpec<T> {
  /** What it is, such as `save`, `read` or `notify`. */
  readonly kind: string;
  /** Who waits for it. */
  readonly owner: string;
  /**
   * Runs the effect (the server stores a save, a listener is called) and returns the answer.
   *
   * @returns the answer
   */
  process(): T;
  /**
   * Builds the answer of a delivery the test fails, such as a network problem; without it, a failed delivery's
   * promise rejects with an error that carries the fault.
   *
   * @param fault - what the test failed it with
   * @returns the answer
   */
  fail?(fault: string): T;
}

/**
 * A held delivery with what resolves it.
 */
interface Held {
  /** The delivery's number. */
  readonly id: number;
  /** What it is. */
  readonly kind: string;
  /** Who waits for it. */
  readonly owner: string;
  /** Where it stands. */
  state: DeliveryState;
  /** Runs the effect and remembers the answer. */
  readonly process: () => void;
  /** Answers with the remembered answer. */
  readonly answer: () => void;
  /** Answers with a failure. */
  readonly fail: (fault: string) => void;
}

/**
 * Holds every request and notification until the test decides what happens to it.
 *
 * @remarks
 * A delivery has two halves, as a request over a network has: its effect ({@link ChaosScheduler.process}) and its
 * answer. {@link ChaosScheduler.deliver} does both. Processing without delivering is a response on its way (deliver
 * it later, in any order with others, for a delayed or reordered response; {@link ChaosScheduler.drop} it for a
 * response that is lost after the server stored the save). Dropping a delivery that still waits is a request that
 * never arrived. A dropped delivery's promise never settles, which is what a timeout needs. With
 * {@link ChaosScheduler.auto} set, deliveries are processed and answered as they are submitted.
 *
 * @example
 * ```ts
 * const scheduler = new ChaosScheduler();
 * const answer = scheduler.submit({ kind: "save", owner: "ada", process: () => server.save(content) });
 * scheduler.process(scheduler.pending()[0].id); // the server stored it
 * scheduler.drop(scheduler.pending()[0].id);    // ... and the response is lost
 * ```
 */
export class ChaosScheduler {
  /** Whether deliveries are processed and answered at once. */
  auto = false;
  /** The deliveries not yet done, in the order of submission. */
  private held: Held[] = [];
  /** The next delivery number. */
  private sequence = 0;

  /**
   * Holds a delivery.
   *
   * @typeParam T - the answer
   * @param spec - what it is, whose it is and what it does
   * @returns a promise of the answer; it settles when the test delivers or fails the delivery and never when the
   *   test drops it
   */
  submit<T>(spec: DeliverySpec<T>): Promise<T> {
    return new Promise<T>((resolve, reject) => {
      let result: { readonly value: T } | { readonly error: unknown } | null = null;
      const held: Held = {
        id: this.sequence++,
        kind: spec.kind,
        owner: spec.owner,
        state: "waiting",
        process: () => {
          try {
            result = { value: spec.process() };
          } catch (error: unknown) {
            result = { error };
          }
        },
        answer: () => {
          const outcome = result as { readonly value: T } | { readonly error: unknown } | null;
          if (outcome !== null && "value" in outcome) {
            resolve(outcome.value);
          } else {
            reject(outcome === null ? new Error("answered before processed") : outcome.error);
          }
        },
        fail: (fault) => {
          if (spec.fail === undefined) {
            reject(new Error(fault));
          } else {
            resolve(spec.fail(fault));
          }
        },
      };
      this.held.push(held);
      if (this.auto) {
        this.deliver(held.id);
      }
    });
  }

  /**
   * Lists the deliveries not yet done.
   *
   * @param filter - narrows by kind, owner or state
   * @returns the deliveries, in the order of submission
   */
  pending(filter: { readonly kind?: string; readonly owner?: string; readonly state?: DeliveryState } = {}): readonly Delivery[] {
    return this.held
      .filter((held) => (filter.kind === undefined || held.kind === filter.kind)
        && (filter.owner === undefined || held.owner === filter.owner)
        && (filter.state === undefined || held.state === filter.state))
      .map((held) => ({ id: held.id, kind: held.kind, owner: held.owner, state: held.state }));
  }

  /**
   * Runs a waiting delivery's effect and keeps its answer held.
   *
   * @param id - the delivery
   * @returns `false` when there is no such waiting delivery
   */
  process(id: number): boolean {
    const held = this.held.find((candidate) => candidate.id === id);
    if (held === undefined || held.state !== "waiting") {
      return false;
    }
    held.process();
    held.state = "processed";
    return true;
  }

  /**
   * Runs a delivery's effect, unless it ran already, and answers it.
   *
   * @param id - the delivery
   * @returns `false` when there is no such delivery
   */
  deliver(id: number): boolean {
    const held = this.take(id);
    if (held === null) {
      return false;
    }
    if (held.state === "waiting") {
      held.process();
    }
    held.answer();
    return true;
  }

  /**
   * Answers a delivery with a failure; its effect does not run, unless {@link ChaosScheduler.process} ran it before.
   *
   * @param id - the delivery
   * @param fault - what failed, handed to the delivery's `fail`
   * @returns `false` when there is no such delivery
   */
  fail(id: number, fault: string): boolean {
    const held = this.take(id);
    if (held === null) {
      return false;
    }
    held.fail(fault);
    return true;
  }

  /**
   * Drops a delivery: it is never answered, and its effect does not run unless it ran before.
   *
   * @param id - the delivery
   * @returns `false` when there is no such delivery
   */
  drop(id: number): boolean {
    return this.take(id) !== null;
  }

  /**
   * Delivers everything held, in the order of submission, deliveries submitted meanwhile included.
   *
   * @param filter - narrows by kind or owner
   * @returns a promise that settles when nothing matching is held
   * @throws Error if more than 10,000 deliveries were made, which means two parties answer each other forever
   */
  async deliverAll(filter: { readonly kind?: string; readonly owner?: string } = {}): Promise<void> {
    for (let count = 0; ; count++) {
      await settle();
      const next = this.pending(filter)[0];
      if (next === undefined) {
        return;
      }
      if (count >= 10_000) {
        throw new Error("ChaosScheduler.deliverAll stopped after 10000 deliveries.");
      }
      this.deliver(next.id);
    }
  }

  /**
   * Removes a delivery from the held ones.
   *
   * @param id - the delivery
   * @returns the delivery, or `null` when there is none
   */
  private take(id: number): Held | null {
    const held = this.held.find((candidate) => candidate.id === id) ?? null;
    if (held !== null) {
      this.held = this.held.filter((candidate) => candidate !== held);
    }
    return held;
  }
}
