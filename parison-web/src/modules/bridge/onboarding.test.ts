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
 * Contract tests of the onboarding rules the shell composes its flow with, against two fake modules that are not
 * Translation: a map editor and a dialogue editor.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { definePreferences, preference, type OnboardingContribution } from "@parison/module-sdk";
import {
  activityStep,
  languageStep,
  moduleSteps,
  onboardingSteps,
  playingScene,
  type OnboardingModuleFacts,
} from "@parison/module-sdk/host";

/** The map editor's preferences. */
const TILEMAP_PREFS = definePreferences("acme.tilemap", {
  myMaps: preference.documents({ scope: "project", label: "prefs.myMaps" }),
  grid: preference.boolean({ scope: "person", label: "prefs.grid" }),
});

/** The dialogue editor's preferences. */
const DIALOGUE_PREFS = definePreferences("acme.dialogue", {
  style: preference.choice(["branching", "linear"], { scope: "project", label: "prefs.style" }),
});

/**
 * Builds an entry of a module's onboarding contributions.
 *
 * @param id - the contribution id
 * @param value - the contribution
 * @returns the entry
 */
function entry(id: string, value: OnboardingContribution): { readonly id: string; readonly value: OnboardingContribution } {
  return { id, value };
}

/** A map editor: painting, placing objects and lettering signs per language; a question, a page, a setup. */
const TILEMAP: OnboardingModuleFacts = {
  id: "acme.tilemap",
  activities: [{ id: "paint-maps", illustration: "paint-maps" }, { id: "place-objects" }, { id: "letter-signs", perLanguage: true }],
  illustrations: ["paint-maps", "tilemap"],
  contributions: [
    entry("my-maps", {
      kind: "question",
      when: { activities: ["paint-maps", "place-objects"] },
      title: "onboarding.myMaps",
      preference: TILEMAP_PREFS.myMaps,
      input: { type: "documents", documentTypes: ["map"], pin: true },
    }),
    entry("my-maps-again", {
      kind: "question",
      when: { activities: ["place-objects"] },
      title: "onboarding.myMapsAgain",
      preference: TILEMAP_PREFS.myMaps,
      input: { type: "documents", documentTypes: ["map"] },
    }),
    entry("grid", {
      kind: "question",
      when: { activities: ["paint-maps"], roles: ["OWNER"] },
      title: "onboarding.grid",
      preference: TILEMAP_PREFS.grid,
      input: { type: "boolean" },
    }),
    entry("palette", { kind: "page", when: { activities: ["paint-maps"] }, title: "onboarding.palette", load: () => Promise.reject(new Error("unused")) }),
    entry("second-page", { kind: "page", when: { activities: ["paint-maps"] }, title: "onboarding.second", load: () => Promise.reject(new Error("unused")) }),
    entry("pin-maps", { kind: "setup", when: { activities: ["paint-maps"] }, run: () => Promise.resolve() }),
  ],
};

/** A dialogue editor whose writing is done in the source language; it asks the writing style. */
const DIALOGUE: OnboardingModuleFacts = {
  id: "acme.dialogue",
  activities: [{ id: "write-dialogue", inSourceLanguage: true }, { id: "voice-lines", perLanguage: true }],
  illustrations: ["branching", "linear"],
  contributions: [
    entry("style", {
      kind: "question",
      when: { activities: ["write-dialogue"] },
      title: "onboarding.style",
      preference: DIALOGUE_PREFS.style,
      input: {
        type: "choice",
        options: [
          { value: "branching", label: "onboarding.branching", illustration: "branching" },
          { value: "linear", label: "onboarding.linear", illustration: "linear" },
        ],
      },
    }),
    entry("from-the-future", { kind: "survey", when: { activities: ["write-dialogue"] } } as unknown as OnboardingContribution),
    entry("foreign-preference", {
      kind: "question",
      when: { activities: ["write-dialogue"] },
      title: "onboarding.grid",
      preference: TILEMAP_PREFS.grid,
      input: { type: "boolean" },
    }),
    entry("unknown-activity", { kind: "setup", when: { activities: ["paint-maps"] }, run: () => Promise.resolve() }),
    entry("unknown-picture", {
      kind: "question",
      when: { activities: ["write-dialogue"] },
      title: "onboarding.style",
      preference: DIALOGUE_PREFS.style,
      input: { type: "choice", options: [{ value: "linear", label: "onboarding.linear", illustration: "nowhere" }] },
    }),
  ],
};

/** Both modules in the project's order. */
const MODULES = [TILEMAP, DIALOGUE];

/** A project in English, German and Japanese. */
const LANGUAGES = { source: "en", languages: ["en", "de", "ja"] };

describe("the activity step", () => {
  it("offers every activity in project, then declaration order, and none to a viewer", () => {
    const step = activityStep({ modules: MODULES, role: "EDITOR", chosen: null });

    assert.deepEqual(
      step.modules.map((module) => [module.module, module.activities.map((activity) => activity.id)]),
      [
        ["acme.tilemap", ["paint-maps", "place-objects", "letter-signs"]],
        ["acme.dialogue", ["write-dialogue", "voice-lines"]],
      ],
    );
    assert.deepEqual(step.preselected, []);
    assert.equal(step.preselectedFrom, null);
    assert.deepEqual(activityStep({ modules: MODULES, role: "VIEWER", chosen: null }).modules, []);
  });

  it("preselects the person's own choice, then the suggestion, then the last project, each narrowed to what is offered", () => {
    const own = activityStep({ modules: MODULES, role: "EDITOR", chosen: ["acme.dialogue:write-dialogue"], suggested: ["acme.tilemap:paint-maps"] });
    assert.deepEqual([own.preselected, own.preselectedFrom], [["acme.dialogue:write-dialogue"], "profile"]);

    const suggested = activityStep({
      modules: MODULES,
      role: "EDITOR",
      chosen: ["acme.gone:paint"],
      suggested: ["acme.tilemap:paint-maps", "acme.tilemap:paint-maps"],
      previous: ["acme.dialogue:voice-lines"],
    });
    assert.deepEqual([suggested.preselected, suggested.preselectedFrom], [["acme.tilemap:paint-maps"], "suggestion"]);

    const previous = activityStep({ modules: MODULES, role: "EDITOR", chosen: null, previous: ["acme.dialogue:voice-lines"] });
    assert.deepEqual([previous.preselected, previous.preselectedFrom], [["acme.dialogue:voice-lines"], "previous"]);
  });

  it("offers only activities not asked about yet when a module was turned on later", () => {
    const step = activityStep({
      modules: MODULES,
      role: "EDITOR",
      chosen: ["acme.tilemap:paint-maps"],
      asked: ["acme.tilemap:paint-maps", "acme.tilemap:place-objects", "acme.tilemap:letter-signs"],
      onlyNew: true,
    });

    assert.deepEqual(step.modules.map((module) => module.module), ["acme.dialogue"]);
    assert.equal(step.preselectedFrom, null);
  });
});

describe("the language step", () => {
  it("answers source-language work with the project's source, for every module alike", () => {
    assert.deepEqual(
      languageStep({ modules: MODULES, chosen: ["acme.dialogue:write-dialogue"], role: "EDITOR", projectLanguages: LANGUAGES, current: null }),
      { kind: "answered", language: "en", by: "source" },
    );
    assert.deepEqual(
      languageStep({ modules: MODULES, chosen: ["acme.dialogue:write-dialogue"], role: "EDITOR", projectLanguages: { source: null, languages: ["de"] }, current: null }),
      { kind: "none", language: null },
    );
  });

  it("asks for per-language work, unless one language or the suggestion answers it, proposing the last project's", () => {
    const chosen = ["acme.dialogue:write-dialogue", "acme.tilemap:letter-signs"];
    const three = { source: "en", languages: ["en", "de", "ja", "fr"] };
    assert.deepEqual(languageStep({ modules: MODULES, chosen, role: "EDITOR", projectLanguages: three, current: null, previous: "ja" }), {
      kind: "ask",
      options: ["de", "ja", "fr"],
      proposed: "ja",
    });
    assert.deepEqual(languageStep({ modules: MODULES, chosen, role: "EDITOR", projectLanguages: three, current: null, suggested: "de" }), {
      kind: "answered",
      language: "de",
      by: "suggestion",
    });
    assert.deepEqual(
      languageStep({ modules: MODULES, chosen, role: "EDITOR", projectLanguages: { source: "en", languages: ["en", "de"] }, current: null }),
      { kind: "answered", language: "de", by: "only" },
    );
    assert.deepEqual(languageStep({ modules: MODULES, chosen, role: "EDITOR", projectLanguages: LANGUAGES, current: "ja" }), { kind: "none", language: "ja" });
  });

  it("never offers the source to per-language work, and asks nothing when no other language is left", () => {
    const chosen = ["acme.tilemap:letter-signs"];
    assert.deepEqual(
      languageStep({ modules: MODULES, chosen, role: "EDITOR", projectLanguages: { source: "en", languages: ["en"] }, current: null }),
      { kind: "none", language: null },
    );
    assert.deepEqual(languageStep({ modules: MODULES, chosen, role: "EDITOR", projectLanguages: { source: null, languages: [] }, current: null }), {
      kind: "none",
      language: null,
    });
    // A suggestion of the source is no answer for work done in a translation.
    assert.deepEqual(languageStep({ modules: MODULES, chosen, role: "EDITOR", projectLanguages: LANGUAGES, current: null, suggested: "en" }), {
      kind: "ask",
      options: ["de", "ja"],
      proposed: null,
    });
    // A project without a source offers every language it names.
    assert.deepEqual(languageStep({ modules: MODULES, chosen, role: "EDITOR", projectLanguages: { source: null, languages: ["de", "ja"] }, current: null }), {
      kind: "ask",
      options: ["de", "ja"],
      proposed: null,
    });
  });

  it("proposes the interface language when nothing else is proposed, by its base language too", () => {
    const chosen = ["acme.tilemap:letter-signs"];
    const ask = (interfaceLanguage: string, previous?: string) =>
      languageStep({ modules: MODULES, chosen, role: "EDITOR", projectLanguages: { source: "en", languages: ["en", "de-AT", "ja"] }, current: null, previous, interfaceLanguage });
    assert.deepEqual(ask("ja"), { kind: "ask", options: ["de-AT", "ja"], proposed: "ja" });
    assert.deepEqual(ask("de"), { kind: "ask", options: ["de-AT", "ja"], proposed: "de-AT" });
    assert.deepEqual(ask("en"), { kind: "ask", options: ["de-AT", "ja"], proposed: null });
    assert.deepEqual(ask("ja", "de-AT"), { kind: "ask", options: ["de-AT", "ja"], proposed: "de-AT" });
  });

  it("asks a viewer only for a reading language, and only when the project has several", () => {
    assert.deepEqual(languageStep({ modules: MODULES, chosen: [], role: "VIEWER", projectLanguages: LANGUAGES, current: null, interfaceLanguage: "en" }), {
      kind: "ask",
      options: ["en", "de", "ja"],
      proposed: "en",
    });
    assert.equal(
      languageStep({ modules: MODULES, chosen: [], role: "VIEWER", projectLanguages: { source: "en", languages: ["en"] }, current: null }).kind,
      "none",
    );
    assert.equal(languageStep({ modules: MODULES, chosen: [], role: "VIEWER", projectLanguages: { source: null, languages: [] }, current: null }).kind, "none");
  });
});

describe("the module steps", () => {
  it("groups each module's questions, each preference once, adds one page, and leaves out what breaks a rule", () => {
    const plan = moduleSteps({ modules: MODULES, chosen: ["acme.tilemap:paint-maps", "acme.tilemap:place-objects", "acme.dialogue:write-dialogue"], role: "EDITOR" });

    assert.deepEqual(
      plan.steps.map((step) => [step.module, step.questions.map((question) => question.key), step.page?.key ?? null]),
      [
        ["acme.tilemap", ["acme.tilemap:my-maps"], "acme.tilemap:palette"],
        ["acme.dialogue", ["acme.dialogue:style"], null],
      ],
    );
    assert.deepEqual(
      plan.setups.map((setup) => setup.key),
      ["acme.tilemap:pin-maps"],
    );
    assert.deepEqual(
      plan.skipped.map((skipped) => skipped.key),
      ["acme.dialogue:foreign-preference", "acme.dialogue:unknown-activity", "acme.dialogue:unknown-picture"],
    );
    assert.match(plan.skipped[0]?.reason ?? "", /stores its answer in "acme.tilemap", not in a preference of acme.dialogue/);
    assert.match(plan.skipped[1]?.reason ?? "", /names the activity "paint-maps", which acme.dialogue does not declare/);
    assert.match(plan.skipped[2]?.reason ?? "", /names the illustration "nowhere"/);
  });

  it("asks a role only what its condition names, and a viewer nothing", () => {
    const owner = moduleSteps({ modules: [TILEMAP], chosen: ["acme.tilemap:paint-maps"], role: "OWNER" });
    assert.deepEqual(owner.steps[0]?.questions.map((question) => question.key), ["acme.tilemap:my-maps", "acme.tilemap:grid"]);
    assert.deepEqual(moduleSteps({ modules: MODULES, chosen: ["acme.tilemap:paint-maps"], role: "VIEWER" }).steps, []);
    assert.deepEqual(moduleSteps({ modules: MODULES, chosen: ["acme.tilemap:letter-signs"], role: "EDITOR" }).steps, []);
  });

  it("asks only modules not asked yet when told so, and runs a setup only for what was chosen on this pass", () => {
    const chosen = ["acme.tilemap:paint-maps", "acme.dialogue:write-dialogue"];
    const later = moduleSteps({ modules: MODULES, chosen, role: "EDITOR", askedModules: ["acme.tilemap"], onlyNew: true, newlyChosen: ["acme.dialogue:write-dialogue"] });

    assert.deepEqual(later.steps.map((step) => step.module), ["acme.dialogue"]);
    // The map setup ran when the person first chose to paint maps; a new module does not run it again.
    assert.deepEqual(later.setups.map((setup) => setup.key), []);

    const newActivity = moduleSteps({ modules: MODULES, chosen, role: "EDITOR", askedModules: ["acme.tilemap"], onlyNew: true, newlyChosen: ["acme.tilemap:paint-maps"] });
    assert.deepEqual(newActivity.steps.map((step) => step.module), ["acme.dialogue"]);
    assert.deepEqual(newActivity.setups.map((setup) => setup.key), ["acme.tilemap:pin-maps"]);
  });

  it("follows the project's module order, not the modules' contribution order", () => {
    const plan = moduleSteps({ modules: [DIALOGUE, TILEMAP], chosen: ["acme.tilemap:paint-maps", "acme.dialogue:write-dialogue"], role: "EDITOR" });

    assert.deepEqual(plan.steps.map((step) => step.module), ["acme.dialogue", "acme.tilemap"]);
  });
});

describe("the steps and the scenes", () => {
  it("counts the activity, language, module and page steps and the preview", () => {
    const chosen = ["acme.tilemap:paint-maps", "acme.tilemap:letter-signs"];
    const steps = onboardingSteps(
      activityStep({ modules: MODULES, role: "EDITOR", chosen: null }),
      languageStep({ modules: MODULES, chosen, role: "EDITOR", projectLanguages: LANGUAGES, current: null }),
      moduleSteps({ modules: MODULES, chosen, role: "EDITOR" }),
    );

    assert.deepEqual(
      steps.map((step) => `${step.kind}${step.module === null ? "" : ` ${step.module}`}`),
      ["activities", "language", "module acme.tilemap", "page acme.tilemap", "preview"],
    );
  });

  it("plays one scene at a time: the focused card's, else the one chosen last", () => {
    const withScene = ["a", "b", "c"];
    assert.equal(playingScene({ focused: null, chosen: ["a", "b"], withScene }), "b");
    assert.equal(playingScene({ focused: "c", chosen: ["a", "b"], withScene }), "c");
    assert.equal(playingScene({ focused: "x", chosen: ["a", "x"], withScene }), "a");
    assert.equal(playingScene({ focused: null, chosen: [], withScene }), null);
    assert.equal(playingScene({ focused: "a", chosen: ["a"], withScene, paused: true }), null);
    assert.equal(playingScene({ focused: "a", chosen: ["a"], withScene, reducedMotion: true }), null);
  });
});
