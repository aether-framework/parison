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
import { describe, it } from "node:test";

import { LEGAL_AGREEMENT_REQUIRED_TYPE } from "@parison/module-sdk/host";

import { createProfileState, PREFERENCE_WRITE_DELAY_MS, type ProfileRequests } from "./profileState.ts";
import { rereadPreferencesWhenBack } from "./reconnect.ts";

/** The number of seeds. */
const SEEDS = 300;

/** The number of steps of one seed. */
const STEPS = 60;

/**
 * A repeatable source of chance.
 *
 * @param seed - the seed
 * @returns a function that gives a whole number below a bound
 */
function chance(seed: number): (below: number) => number {
  let state = seed * 2_654_435_761 + 1;
  return (below) => {
    state = (Math.imul(state ^ (state >>> 15), 2_246_822_519) + 3_266_489_917) | 0;
    return ((state ^ (state >>> 13)) >>> 0) % below;
  };
}

/** One write on its way to the server. */
interface Flying {
  /** The namespace. */
  readonly namespace: string;
  /** What it sets. */
  readonly patch: Readonly<Record<string, unknown>>;
  /** Lets it arrive. */
  readonly arrive: () => void;
  /** Refuses it, as the server does for a missing agreement. */
  readonly refuse: () => void;
  /** Loses it, as a network that is gone does. */
  readonly lose: () => void;
}

/** One read on its way back from the server. */
interface Reading {
  /** What the server read, once it did; it may do so long before its answer arrives, or just then. */
  values: Readonly<Record<string, Record<string, unknown>>> | null;
  /** Answers it, reading now what the server has not read before. */
  readonly answer: () => void;
}

/** What tells the state at the end that the server can be reached again. */
type Back = "focus" | "online" | "live channel";

/**
 * Plays one seed: a person changes one setting again and again, while the writes are refused for an agreement, lost
 * to a missing network or arrive in any order the network allows, and reads are answered late with what the server
 * knew before.
 *
 * @param seed - the seed
 * @param back - what tells the state at the end that the server can be reached again; with anything but the focus it
 *   is told once only, while a write may still be on its way to nowhere
 * @returns a promise that settles when the seed was played
 */
function play(seed: number, back: Back): Promise<void> {
  const next = chance(seed);
  const stored = new Map<string, Record<string, unknown>>();
  const flying: Flying[] = [];
  const reading: Reading[] = [];
  let now = 0;
  const timers: { at: number; run: () => void; live: boolean }[] = [];
  const requests: ProfileRequests = {
    loadPreferences: () => new Promise((resolve) => {
      const read: Reading = {
        values: next(2) === 0 ? Object.fromEntries(stored) : null,
        answer: () => resolve(read.values ?? Object.fromEntries(stored)),
      };
      reading.push(read);
    }),
    patchPreferences: (_project, namespace, patch) => new Promise((resolve, reject) => {
      flying.push({
        namespace,
        patch,
        arrive() {
          const values = { ...stored.get(namespace), ...patch };
          stored.set(namespace, values);
          resolve(values);
        },
        refuse: () => reject(Object.assign(new Error("agree first"), { status: 403, type: LEGAL_AGREEMENT_REQUIRED_TYPE })),
        lose: () => reject(Object.assign(new Error("offline"), { status: 0 })),
      });
    }),
    putResumePoint: () => Promise.resolve(),
    loadLanguages: () => Promise.resolve({ source: null, languages: [] }),
  };
  const state = createProfileState({
    requests,
    clock: {
      now: () => now,
      schedule(run, delay) {
        const timer = { at: now + delay, run, live: true };
        timers.push(timer);
        return () => {
          timer.live = false;
        };
      },
    },
    storage: () => null,
    channel: () => null,
    openDocument: () => undefined,
    preferencesRefused: () => undefined,
  });
  state.setUser("ada");
  state.subscribePreferences(null, () => undefined);
  const page = new EventTarget();
  let status: "online" | "offline" = "online";
  const listeners = new Set<() => void>();
  const channel = {
    status: () => status,
    subscribeStatus(listener: () => void) {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
  };
  const turn = (to: typeof status): void => {
    status = to;
    listeners.forEach((listener) => listener());
  };
  const stop = rereadPreferencesWhenBack(channel, () => state.focus(), page);
  const advance = (ms: number): void => {
    now += ms;
    for (const timer of [...timers].sort((a, b) => a.at - b.at)) {
      if (timer.live && timer.at <= now) {
        timer.live = false;
        timer.run();
      }
    }
  };
  let last = "";
  let count = 0;
  const step = async (): Promise<void> => {
    await new Promise((resolve) => setImmediate(resolve));
  };
  return (async () => {
    for (let at = 0; at < STEPS; at += 1) {
      const action = next(8);
      if (action <= 1) {
        count += 1;
        last = `${seed}-${count}`;
        state.setPreference(null, "ns", "key", last, "mod");
      } else if (action === 2) {
        advance(PREFERENCE_WRITE_DELAY_MS);
      } else if (action === 3 && flying.length > 0) {
        flying.splice(next(flying.length), 1)[0]?.[(["arrive", "refuse", "lose"] as const)[next(3)] as "arrive"]();
      } else if (action === 4) {
        state.focus();
      } else if (action === 5 && reading.length > 0) {
        reading.splice(next(reading.length), 1)[0]?.answer();
      }
      await step();
      if (count > 0) {
        assert.equal(state.preferences(null, "ns")["key"], last, `seed ${seed} step ${at}: an older value is shown`);
      }
      const inNamespace = flying.filter((one) => one.namespace === "ns").length;
      assert.ok(inNamespace <= 1, `seed ${seed} step ${at}: ${inNamespace} writes of one namespace are on their way`);
    }
    const settle = async (): Promise<void> => {
      for (let round = 0; round < 4 * STEPS && flying.length + reading.length > 0; round += 1) {
        flying.shift()?.arrive();
        reading.splice(0).forEach((read) => read.answer());
        await step();
      }
    };
    const early = flying[0];
    if (back === "online") {
      page.dispatchEvent(new Event("online"));
    } else if (back === "live channel") {
      turn("offline");
      turn("online");
    }
    if (back !== "focus") {
      // The write sent before is lost only now; nothing else tells the state to send it again.
      if (early !== undefined) {
        flying.splice(flying.indexOf(early), 1);
        early.lose();
      }
      await step();
      advance(PREFERENCE_WRITE_DELAY_MS);
      await settle();
    }
    // The network works again and the person agreed: whatever waits goes out, until nothing is left.
    for (let round = 0; back === "focus" && round < 20; round += 1) {
      advance(PREFERENCE_WRITE_DELAY_MS);
      state.focus();
      await step();
      while (flying.length > 0) {
        flying.shift()?.arrive();
        await step();
        state.focus();
        await step();
      }
    }
    await settle();
    if (count > 0) {
      assert.equal(stored.get("ns")?.["key"], last, `seed ${seed}: the newest value did not win`);
      assert.equal(state.preferences(null, "ns")["key"], last, `seed ${seed}: the newest value is not shown`);
    }
    stop();
    assert.equal(listeners.size, 0);
    state.dispose();
  })();
}

describe("two writes of one setting", () => {
  for (const back of ["focus", "online", "live channel"] as const) {
    it(`never overtake each other or give way to an older answer, and all go out on the signal: ${back}`, async () => {
      for (let seed = 1; seed <= SEEDS; seed += 1) {
        await play(seed, back);
      }
    });
  }
});
