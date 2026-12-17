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
 * Tests of what finishing onboarding stores and in which order, against a map editor's fake contributions.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { definePreferences, preference, type OnboardingSetup } from "@parison/module-sdk";

import type { ProjectProfile } from "../api/profile.ts";
import { finishOnboarding, pinsAfter, type FinishInput, type FinishRequests } from "./finish.ts";

/** The map editor's preferences. */
const MAPS = definePreferences("acme.tilemap", {
  myMaps: preference.documents({ scope: "project", label: "prefs.myMaps" }),
  grid: preference.boolean({ scope: "person", label: "prefs.grid" }),
});

/** The dialogue editor's preferences, which a map editor's setup must not touch. */
const DIALOGUE = definePreferences("acme.dialogue", { compact: preference.boolean({ scope: "project" }) });

/** A profile that has seen nothing. */
const PROFILE: ProjectProfile = {
  activities: null,
  preferences: {},
  resume: null,
  onboarding: { completedAt: null, asked: ["acme.old:thing"], askedModules: [] },
  suggestion: null,
  updatedAt: null,
};

/**
 * Records every request.
 *
 * @returns the requests and what they were called with
 */
function recorder(): { readonly requests: FinishRequests; readonly calls: string[] } {
  const calls: string[] = [];
  return {
    calls,
    requests: {
      patchPreferences: (projectId, namespace, patch, module) => {
        calls.push(`patch ${projectId ?? "person"} ${namespace} ${JSON.stringify(patch)} as ${module}`);
        return Promise.resolve(patch);
      },
      updateProfile: (projectId, change) => {
        calls.push(`profile ${projectId} ${JSON.stringify(change)}`);
        return Promise.resolve({ ...PROFILE, activities: change.activities ?? null });
      },
    },
  };
}

/**
 * Builds the input of a finish.
 *
 * @param change - what differs
 * @returns the input
 */
function input(change: Partial<FinishInput> = {}): FinishInput {
  return {
    projectId: "p1",
    profile: PROFILE,
    activities: ["acme.tilemap:paint-maps"],
    offered: ["acme.tilemap:paint-maps", "acme.tilemap:place-objects"],
    askedModules: ["acme.tilemap"],
    language: null,
    answers: [],
    setups: [],
    known: { activities: ["acme.tilemap:paint-maps"], language: null, projectLanguages: { source: null, languages: [] }, role: "EDITOR" },
    later: [],
    ...change,
  };
}

describe("finishOnboarding", () => {
  it("stores the answers by namespace and scope, then the language, and the profile last", async () => {
    const { requests, calls } = recorder();
    await finishOnboarding(
      input({
        language: "ja",
        answers: [
          { ref: MAPS.myMaps, value: ["m1"] },
          { ref: MAPS.grid, value: true },
        ],
      }),
      requests,
    );
    assert.deepEqual(calls, [
      'patch p1 acme.tilemap {"myMaps":["m1"]} as acme.tilemap',
      'patch person acme.tilemap {"grid":true} as acme.tilemap',
      'patch p1 shell {"language":"ja","onboardingLater":null} as shell',
      'profile p1 {"activities":["acme.tilemap:paint-maps"],"onboarding":{"completed":true,"asked":["acme.old:thing","acme.tilemap:paint-maps","acme.tilemap:place-objects"],"askedModules":["acme.tilemap"]}}',
    ]);
  });

  it("adds the documents the answers pin to the shell's pins, each once", async () => {
    const { requests, calls } = recorder();
    const profile = { ...PROFILE, preferences: { ...PROFILE.preferences, shell: { pins: ["m0", "m1"] } } };
    await finishOnboarding(input({ profile, pins: ["m1", "m2"] }), requests);
    assert.ok(calls.includes('patch p1 shell {"onboardingLater":null,"pins":["m0","m1","m2"]} as shell'), calls.join("\n"));
  });

  it("leaves out an answer its preference does not accept", async () => {
    const { requests, calls } = recorder();
    await finishOnboarding(input({ answers: [{ ref: MAPS.grid, value: "not a yes or no" }] }), requests);
    assert.ok(!calls.some((call) => call.includes("grid")));
  });

  it("never stores an answer or a setup's change of a document preference, which belongs to a view", async () => {
    const { requests, calls } = recorder();
    const zoom = definePreferences("acme.tilemap", { zoom: preference.json<number>((raw) => (typeof raw === "number" ? raw : undefined), { scope: "document", default: 1 }) }).zoom;
    const setup: OnboardingSetup = { kind: "setup", when: { activities: ["paint-maps"] }, run: ({ setPreference }) => setPreference(zoom, 3) };
    const errors: unknown[] = [];
    const original = console.error;
    console.error = (...args: unknown[]) => errors.push(args);
    try {
      const { setups } = await finishOnboarding(input({ answers: [{ ref: zoom, value: 2 }], setups: [{ key: "acme.tilemap:zoom", setup }] }), requests);
      assert.deepEqual(setups, [{ key: "acme.tilemap:zoom", outcome: "failed" }]);
    } finally {
      console.error = original;
    }
    assert.ok(!calls.some((call) => call.includes("zoom")), calls.join("\n"));
    assert.equal(errors.length, 1);
  });

  it("remembers what was left for later and keeps the activities unchosen when they were", async () => {
    const { requests, calls } = recorder();
    await finishOnboarding(input({ activities: null, later: ["activities"], askedModules: [] }), requests);
    assert.ok(calls.includes('patch p1 shell {"onboardingLater":["activities"]} as shell'));
    assert.ok(calls.at(-1)?.startsWith('profile p1 {"onboarding":'));
  });

  it("runs each setup alone: one that writes another module's preference fails, the next one still runs", async () => {
    const { requests, calls } = recorder();
    const intruder: OnboardingSetup = { kind: "setup", when: { activities: ["paint-maps"] }, run: ({ setPreference }) => setPreference(DIALOGUE.compact, true) };
    const own: OnboardingSetup = { kind: "setup", when: { activities: ["paint-maps"] }, run: ({ setPreference }) => setPreference(MAPS.grid, false) };
    const errors: unknown[] = [];
    const original = console.error;
    console.error = (...args: unknown[]) => errors.push(args);
    try {
      const { setups } = await finishOnboarding(
        input({
          setups: [
            { key: "acme.tilemap:intruder", setup: intruder },
            { key: "acme.tilemap:own", setup: own },
          ],
        }),
        requests,
      );
      assert.deepEqual(setups, [
        { key: "acme.tilemap:intruder", outcome: "failed" },
        { key: "acme.tilemap:own", outcome: "done" },
      ]);
    } finally {
      console.error = original;
    }
    assert.ok(!calls.some((call) => call.includes("acme.dialogue")));
    assert.ok(calls.includes('patch person acme.tilemap {"grid":false} as acme.tilemap'));
    assert.equal(errors.length, 1);
  });

  it("lets a setup that took too long write nothing afterwards", async (context) => {
    context.mock.timers.enable({ apis: ["setTimeout"] });
    const { requests, calls } = recorder();
    let resume: () => void = () => undefined;
    const waited = new Promise<void>((resolve) => {
      resume = resolve;
    });
    let late: Promise<void> | null = null;
    const slow: OnboardingSetup = {
      kind: "setup",
      when: { activities: ["paint-maps"] },
      run: async ({ setPreference }) => {
        await waited;
        late = setPreference(MAPS.grid, true);
        await late;
      },
    };
    const original = console.error;
    console.error = () => undefined;
    try {
      const finished = finishOnboarding(input({ setups: [{ key: "acme.tilemap:slow", setup: slow }] }), requests);
      for (let i = 0; i < 5 && !calls.some((call) => call.startsWith("profile")); i++) {
        await Promise.resolve();
        context.mock.timers.tick(5000);
      }
      const { setups } = await finished;
      assert.deepEqual(setups, [{ key: "acme.tilemap:slow", outcome: "timed-out" }]);
      resume();
      for (let i = 0; i < 5 && late === null; i++) {
        await Promise.resolve();
      }
      assert.ok(late !== null);
      await assert.rejects(late as Promise<void>, /has ended, after five seconds at most/);
    } finally {
      console.error = original;
    }
    assert.ok(!calls.some((call) => call.includes('"grid"')));
  });

  it("does not mark the flow done when an answer cannot be stored", async () => {
    const { requests, calls } = recorder();
    const failing: FinishRequests = { ...requests, patchPreferences: () => Promise.reject(new Error("offline")) };
    await assert.rejects(finishOnboarding(input({ answers: [{ ref: MAPS.myMaps, value: ["m1"] }] }), failing), /offline/);
    assert.ok(!calls.some((call) => call.startsWith("profile")));
  });
});

describe("pinsAfter", () => {
  it("keeps what the person pinned before, adds the answers' documents once, and ignores what is no id", () => {
    assert.deepEqual(pinsAfter({ preferences: { shell: { pins: ["cave", 7, "harbor"] } } }, ["harbor", "grove"]), ["cave", "harbor", "grove"]);
    assert.deepEqual(pinsAfter({ preferences: {} }, ["grove"]), ["grove"]);
    assert.deepEqual(pinsAfter({ preferences: { shell: { pins: "cave" } } }, []), []);
  });
});
