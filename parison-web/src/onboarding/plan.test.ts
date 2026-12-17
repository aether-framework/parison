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
 * Tests of who the shell asks on entering a project, what it reads of each module, and how answers combine, against
 * fake modules that are not Translation: a map editor and a dialogue editor.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { definePreferences, preference, type ModuleUiDefinition } from "@parison/module-sdk";

import type { ProjectProfile } from "../api/profile.ts";
import type { ModuleInfo } from "../api/types.ts";
import { activityIds, combinedActivities, createdEntryOf, enabledInfos, moduleFacts, onboardingNeed, setupModulesOf } from "./plan.ts";

/**
 * Builds a module as the server lists it.
 *
 * @param id - the module id
 * @param activities - its activity ids
 * @returns the module
 */
function module(id: string, activities: readonly string[]): ModuleInfo {
  return {
    file: `${id}.jar`,
    state: "ACTIVE",
    id,
    version: "1.0.0",
    displayName: id,
    problems: [],
    icon: null,
    documents: [{ name: "map", formats: ["json"] } as unknown as ModuleInfo["documents"][number]],
    warnings: [],
    activities: activities.map((activity) => ({ id: activity, displayName: { text: activity, translations: {} }, areas: ["map"], perLanguage: false })),
    ui: null,
    sha256: null,
    installedAt: null,
    illustrations: [{ name: "tilemap", url: `/api/v1/modules/${id}/illustrations/tilemap`, scene: false }],
  };
}

/**
 * Builds a profile.
 *
 * @param change - what differs from a profile that has seen nothing
 * @returns the profile
 */
function profile(change: { activities?: readonly string[] | null; completedAt?: string | null; asked?: readonly string[] } = {}): ProjectProfile {
  return {
    activities: change.activities ?? null,
    preferences: {},
    resume: null,
    onboarding: { completedAt: change.completedAt ?? null, asked: change.asked ?? [], askedModules: [] },
    suggestion: null,
    updatedAt: null,
  };
}

/** The map editor. */
const MAPS = module("acme.tilemap", ["paint-maps", "place-objects"]);

/** The dialogue editor. */
const DIALOGUE = module("acme.dialogue", ["write-dialogue"]);

describe("onboardingNeed", () => {
  const base = { role: "EDITOR" as const, modules: [MAPS], languages: [], focus: null };

  it("asks everything of a person who has seen nothing and chosen nothing", () => {
    assert.equal(onboardingNeed({ ...base, profile: profile() }), "full");
  });

  it("does not ask a person who chose on How I work here before ever seeing the flow", () => {
    assert.equal(onboardingNeed({ ...base, profile: profile({ activities: ["acme.tilemap:paint-maps"] }) }), "none");
  });

  it("asks only what is new after a module was turned on, also after Later", () => {
    const seen = profile({ completedAt: "2026-11-28T10:00:00Z", asked: activityIds([MAPS]) });
    assert.equal(onboardingNeed({ ...base, profile: seen }), "none");
    assert.equal(onboardingNeed({ ...base, modules: [MAPS, DIALOGUE], profile: seen }), "new");
  });

  it("asks nothing in a project whose modules declare no activities", () => {
    assert.equal(onboardingNeed({ ...base, modules: [module("acme.empty", [])], profile: profile() }), "none");
  });

  it("asks a viewer only for a reading language, and only when the project has several", () => {
    const viewer = { ...base, role: "VIEWER" as const, profile: profile() };
    assert.equal(onboardingNeed({ ...viewer, languages: ["en"] }), "none");
    assert.equal(onboardingNeed({ ...viewer, languages: ["en", "ja"] }), "viewer");
    assert.equal(onboardingNeed({ ...viewer, languages: ["en", "ja"], focus: "ja" }), "none");
  });
});

describe("module facts", () => {
  const preferences = definePreferences("acme.tilemap", { myMaps: preference.documents({ scope: "project", label: "prefs.myMaps" }) });
  const definition = {
    id: "acme.tilemap",
    contributions: [
      {
        slot: "shell/onboarding@1",
        id: "my-maps",
        value: { kind: "question", when: { activities: ["paint-maps"] }, title: "t", preference: preferences.myMaps, input: { type: "documents", documentTypes: ["map"], pin: true } },
      },
      { slot: "shell/places@1", id: "elsewhere", value: {} },
    ],
  } as unknown as ModuleUiDefinition;

  it("reads activities and illustrations from the server and only onboarding contributions from the bundle", () => {
    const [facts] = moduleFacts([MAPS], new Map([["acme.tilemap", definition]]));
    assert.deepEqual(facts?.activities.map((activity) => activity.id), ["paint-maps", "place-objects"]);
    assert.deepEqual(facts?.illustrations, ["tilemap"]);
    assert.deepEqual(facts?.contributions.map((entry) => entry.id), ["my-maps"]);
  });

  it("gives a module without a loaded bundle no contributions", () => {
    const [facts] = moduleFacts([MAPS], new Map([["acme.tilemap", null]]));
    assert.deepEqual(facts?.contributions, []);
  });

  it("feeds the pinned preferences into the setup", () => {
    const facts = moduleFacts([MAPS], new Map([["acme.tilemap", definition]]));
    assert.deepEqual(setupModulesOf([MAPS], facts)[0]?.pinned, ["myMaps"]);
  });

  it("keeps only active modules of the project, in its order", () => {
    const failed: ModuleInfo = { ...DIALOGUE, id: "acme.broken", state: "FAILED" };
    assert.deepEqual(enabledInfos(["acme.dialogue", "acme.broken", "acme.tilemap"], [MAPS, DIALOGUE, failed]).map((info) => info.id), ["acme.dialogue", "acme.tilemap"]);
  });
});

describe("combinedActivities", () => {
  it("keeps what was chosen before and adds what was chosen among the new", () => {
    assert.deepEqual(combinedActivities(["acme.tilemap:paint-maps"], ["acme.dialogue:write-dialogue"], ["acme.dialogue:write-dialogue"]), [
      "acme.tilemap:paint-maps",
      "acme.dialogue:write-dialogue",
    ]);
    assert.deepEqual(combinedActivities(null, ["acme.dialogue:write-dialogue"], []), []);
  });
});

describe("the address after creating a project", () => {
  it("reads how many steps creating took, and nothing from an address that does not say it", () => {
    assert.deepEqual(createdEntryOf(new URLSearchParams("created=3")), { stepsBefore: 3 });
    assert.deepEqual(createdEntryOf(new URLSearchParams("created=0&again")), { stepsBefore: 0 });
    assert.deepEqual(createdEntryOf(new URLSearchParams("created=40")), { stepsBefore: 9 });
    assert.equal(createdEntryOf(new URLSearchParams("")), null);
    assert.equal(createdEntryOf(new URLSearchParams("created")), null);
    assert.equal(createdEntryOf(new URLSearchParams("created=-1")), null);
    assert.equal(createdEntryOf(new URLSearchParams("created=two")), null);
  });
});
