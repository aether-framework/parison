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
 * Tests of `renderOnboarding` with a fake map editor and a fake dialogue editor: pages, proposals, loaded options,
 * the language of source-language work, and contained setups.
 *
 * @packageDocumentation
 */

import { cleanup } from "@testing-library/react";
import { createElement, type ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { Contribution } from "../contracts/slots.ts";
import {
  defineModule,
  definePreferences,
  preference,
  usePreference,
  type OnboardingContribution,
  type OnboardingKnown,
  type OnboardingPageProps,
  type OnboardingSetupContext,
} from "../index.ts";
import { renderOnboarding, type OnboardingTestModule } from "./renderOnboarding.ts";

/**
 * Builds a contribution to the onboarding slot as `contribute` would; inside the SDK's own sources the slot's type is
 * not merged into `SlotTypes`, which only modules see.
 *
 * @param id - the contribution id
 * @param value - the contribution
 * @returns the contribution
 */
function onboarding(id: string, value: OnboardingContribution): Contribution {
  return Object.freeze({ slot: "shell/onboarding@1", id, value });
}

afterEach(() => {
  cleanup();
});

/** The map editor's preferences. */
const MAP_PREFS = definePreferences("acme.tilemap", {
  palette: preference.choice(["forest", "desert"], { scope: "project", label: "prefs.palette" }),
});

/** The dialogue editor's preferences. */
const DIALOGUE_PREFS = definePreferences("acme.dialogue", {
  style: preference.choice(["branching", "linear"], { scope: "project", label: "prefs.style" }),
  voices: preference.choice(["a", "b"], { scope: "project", label: "prefs.voices" }),
});

/**
 * The map editor's onboarding page: one button per palette.
 *
 * @param props - what the shell passes
 * @returns the page
 */
function PalettePage(props: OnboardingPageProps): ReactElement {
  const [, setPalette] = usePreference(MAP_PREFS.palette, props.projectId);
  return createElement(
    "button",
    {
      type: "button",
      onClick: () => {
        setPalette("desert");
        props.done();
      },
    },
    `Desert for ${props.activities.join(", ")}`,
  );
}

/** A map editor with a page of its own and a setup that fails. */
const TILEMAP: OnboardingTestModule = {
  definition: defineModule({
    id: "acme.tilemap",
    views: [],
    preferences: MAP_PREFS,
    contributions: [
      onboarding("palette", {
        kind: "page",
        when: { activities: ["paint-maps"] },
        title: "onboarding.palette",
        load: () => Promise.resolve(PalettePage),
      }),
      onboarding("broken", {
        kind: "setup",
        when: { activities: ["paint-maps"] },
        run: () => Promise.reject(new Error("The map store is gone")),
      }),
      onboarding("greedy", {
        kind: "setup",
        when: { activities: ["paint-maps"] },
        run: ({ setPreference }: OnboardingSetupContext) => setPreference(DIALOGUE_PREFS.style, "linear"),
      }),
    ],
  }),
  activities: [{ id: "paint-maps", areas: ["map"] }],
  documents: [{ name: "map" }],
};

/** A dialogue editor whose writing is done in the source language, with a proposal and loaded options. */
const DIALOGUE: OnboardingTestModule = {
  definition: defineModule({
    id: "acme.dialogue",
    views: [],
    preferences: DIALOGUE_PREFS,
    contributions: [
      onboarding("style", {
        kind: "question",
        when: { activities: ["write-dialogue"] },
        title: "onboarding.style",
        preference: DIALOGUE_PREFS.style,
        input: {
          type: "choice",
          options: [
            { value: "branching", label: "onboarding.branching", illustration: "branching" },
            { value: "linear", label: "onboarding.linear" },
          ],
        },
        propose: (known: OnboardingKnown) => (known.language === "en" ? "branching" : undefined),
      }),
      onboarding("voices", {
        kind: "question",
        when: { activities: ["write-dialogue"] },
        title: "onboarding.voices",
        preference: DIALOGUE_PREFS.voices,
        input: { type: "choice", options: () => Promise.resolve([{ value: "a" as const, label: "onboarding.voiceA" }]) },
      }),
      onboarding("broken-options", {
        kind: "question",
        when: { activities: ["write-dialogue"] },
        title: "onboarding.broken",
        preference: DIALOGUE_PREFS.voices,
        input: { type: "choice", options: () => Promise.reject(new Error("no voices")) },
      }),
    ],
  }),
  activities: [{ id: "write-dialogue", inSourceLanguage: true, areas: ["conversation"] }],
  illustrations: ["branching"],
  documents: [{ name: "conversation" }],
};

describe("renderOnboarding", () => {
  test("answers source-language work with the source, proposes from it, and loads options", async () => {
    const run = await renderOnboarding({ modules: [TILEMAP, DIALOGUE], projectLanguages: { source: "en", languages: ["en", "de"] } });

    run.choose(["acme.dialogue:write-dialogue"]);
    expect(run.language).toEqual({ kind: "answered", language: "en", by: "source" });
    const questions = await run.questions();
    expect(questions.map((question) => [question.key, question.answer])).toEqual([
      ["acme.dialogue:style", "branching"],
      ["acme.dialogue:voices", null],
    ]);
    expect(questions[1]?.options).toEqual([{ value: "a", label: "onboarding.voiceA" }]);
    run.answer("acme.dialogue:voices", "a");

    const result = await run.finish();

    expect(result.language).toBe("en");
    expect(run.host.preferences("project", "acme.dialogue")).toEqual({ style: "branching", voices: "a" });
    expect(result.setup.openAreas).toEqual([{ module: "acme.dialogue", type: "conversation" }]);
    expect(result.setups).toEqual([]);
  });

  test("renders a module's page in its containment, and keeps a failing or foreign setup to itself", async () => {
    const run = await renderOnboarding({ modules: [TILEMAP, DIALOGUE] });
    run.choose(["acme.tilemap:paint-maps"]);
    expect(run.steps.map((step) => step.kind)).toEqual(["activities", "page", "preview"]);

    const { view, done } = await run.page("acme.tilemap");
    await (await import("@testing-library/user-event")).userEvent.click(await view.findByRole("button", { name: "Desert for paint-maps" }));
    await done;
    const result = await run.finish();

    expect(run.host.preferences("project", "acme.tilemap")).toEqual({ palette: "desert" });
    expect(run.host.preferenceWrites[0]).toMatchObject({ key: "palette", module: "acme.tilemap" });
    expect(result.setups).toEqual([
      { key: "acme.tilemap:broken", outcome: "failed", error: "The map store is gone" },
      {
        key: "acme.tilemap:greedy",
        outcome: "failed",
        error: "The setup acme.tilemap:greedy cannot change the preference style of acme.dialogue; a setup changes only its own module's preferences.",
      },
    ]);
    expect(run.host.preferences("project", "acme.dialogue")).toEqual({});
  });

  test("asks per-language work only among the translations, and nothing when the project names none", async () => {
    const signs: OnboardingTestModule = {
      definition: defineModule({ id: "acme.signs", views: [] }),
      activities: [{ id: "letter-signs", perLanguage: true }],
    };

    const bare = await renderOnboarding({ modules: [signs] });
    bare.choose(["acme.signs:letter-signs"]);
    expect(bare.language).toEqual({ kind: "none", language: null });
    expect(bare.steps.map((step) => step.kind)).toEqual(["activities", "preview"]);

    const sourceOnly = await renderOnboarding({ modules: [signs], projectLanguages: { source: "en", languages: ["en"] } });
    sourceOnly.choose(["acme.signs:letter-signs"]);
    expect(sourceOnly.language).toEqual({ kind: "none", language: null });

    const one = await renderOnboarding({ modules: [signs], projectLanguages: { source: "en", languages: ["en", "de"] } });
    one.choose(["acme.signs:letter-signs"]);
    expect(one.language).toEqual({ kind: "answered", language: "de", by: "only" });

    const several = await renderOnboarding({ modules: [signs], language: "ja", projectLanguages: { source: "en", languages: ["en", "de", "ja"] } });
    several.choose(["acme.signs:letter-signs"]);
    expect(several.language).toEqual({ kind: "ask", options: ["de", "ja"], proposed: "ja" });
    expect(() => several.chooseLanguage("en")).toThrow(/is not asked/);
    expect((await several.finish()).language).toBe("ja");
  });

  test("keeps the earlier activities when a module was turned on later, and does not run their setups again", async () => {
    const runs: string[] = [];
    const cast: OnboardingTestModule = {
      definition: defineModule({
        id: "acme.npc",
        views: [],
        contributions: [
          onboarding("missing-first", { kind: "setup", when: { activities: ["keep-cast"] }, run: () => Promise.resolve(void runs.push("acme.npc")) }),
        ],
      }),
      activities: [{ id: "keep-cast", areas: ["cast"] }],
      documents: [{ name: "cast" }],
    };
    const maps: OnboardingTestModule = {
      definition: defineModule({
        id: "acme.maps",
        views: [],
        contributions: [onboarding("first-map", { kind: "setup", when: { activities: ["paint-maps"] }, run: () => Promise.resolve(void runs.push("acme.maps")) })],
      }),
      activities: [{ id: "paint-maps", areas: ["map"] }],
      documents: [{ name: "map" }],
    };

    const run = await renderOnboarding({
      modules: [cast, maps],
      profile: { activities: ["acme.npc:keep-cast"], asked: ["acme.npc:keep-cast"], askedModules: ["acme.npc"] },
      onlyNew: true,
    });
    expect(run.activityStep.modules.map((group) => group.module)).toEqual(["acme.maps"]);
    run.choose(["acme.maps:paint-maps"]);
    const result = await run.finish();

    expect(result.activities).toEqual(["acme.npc:keep-cast", "acme.maps:paint-maps"]);
    expect(result.setup.openAreas).toEqual([
      { module: "acme.npc", type: "cast" },
      { module: "acme.maps", type: "map" },
    ]);
    expect(result.setups.map((setup) => setup.key)).toEqual(["acme.maps:first-map"]);
    expect(runs).toEqual(["acme.maps"]);
  });

  test("refuses activities that are not offered and questions that are not shown", async () => {
    const run = await renderOnboarding({ modules: [DIALOGUE] });

    expect(() => run.choose(["acme.tilemap:paint-maps"])).toThrow(/is not offered/);
    expect(() => run.answer("acme.dialogue:style", "linear")).toThrow(/no question acme.dialogue:style is shown/);
    await expect(run.page("acme.dialogue")).rejects.toThrow(/has no page/);
    expect(() => run.chooseLanguage("de")).toThrow(/is not asked/);
  });
});
