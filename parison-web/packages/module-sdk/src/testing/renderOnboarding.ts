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
 * Running a module's part of onboarding in a test, with the shell's real rules, against the fake host.
 *
 * @packageDocumentation
 */

import type { RenderResult } from "@testing-library/react";
import { createElement, type ReactElement } from "react";

import type { PreferenceRef, ProjectLanguages, ProjectRole, UiLanguage } from "../contracts/context.ts";
import type { ModuleUiDefinition } from "../contracts/module.ts";
import type { ResolvedContribution } from "../contracts/slots.ts";
import type { FakeDocumentSeed, FakeHost } from "../contracts/testing.ts";
import {
  activityStep,
  combinedActivities,
  languageStep,
  moduleSteps,
  onboardingKnown,
  onboardingSteps,
  pinnedPreferences,
  type OnboardingActivityFacts,
  type OnboardingActivityStep,
  type OnboardingLanguageDecision,
  type OnboardingModuleFacts,
  type OnboardingModulePlan,
  type OnboardingStepKind,
  type SkippedContribution,
} from "../host/onboarding.ts";
import { HostProvider } from "../host/provider.ts";
import { deriveSetup, type Setup, type SetupModule } from "../host/setup.ts";
import { SlotsProvider } from "../host/slots.ts";
import type { OnboardingContribution, OnboardingKnown, OnboardingOption, OnboardingPageProps, OnboardingQuestion } from "../define/onboarding.ts";
import { readPreference } from "../context/preferences.ts";
import { ContributionOutlet } from "../contributions/slots.ts";
import { createFakeHost, FAKE_PROJECT_ID, fakeHostBridge, fakeHostSlots } from "./fakeHost.ts";

/**
 * The slot onboarding contributions go to.
 */
const SLOT = "shell/onboarding@1";

/**
 * How long a setup or an option loader may take, as in the shell.
 */
const DATA_TIMEOUT_MS = 5000;

/**
 * One activity of a module as its server declaration says, for a test.
 */
export interface OnboardingTestActivity extends OnboardingActivityFacts {
  /**
   * The document types the activity opens first.
   *
   * @defaultValue every document type of `documents`
   */
  readonly areas?: readonly string[];
}

/**
 * A module taking part in an onboarding test: its browser definition and what its server declaration says.
 */
export interface OnboardingTestModule {
  /** The module's UI definition, with its `shell/onboarding@1` contributions. */
  readonly definition: ModuleUiDefinition;
  /** The activities its server declaration names, in declaration order. */
  readonly activities: readonly OnboardingTestActivity[];
  /**
   * The names of the illustrations its server declaration names, so options are checked against them.
   *
   * @defaultValue not checked
   */
  readonly illustrations?: readonly string[];
  /**
   * The module's document types with their work queues, for the resulting setup.
   *
   * @defaultValue none
   */
  readonly documents?: SetupModule["documents"];
}

/**
 * The options of {@link renderOnboarding}.
 */
export interface RenderOnboardingOptions {
  /** The modules enabled in the project, in the project's order. */
  readonly modules: readonly OnboardingTestModule[];
  /**
   * The person's role.
   *
   * @defaultValue `"EDITOR"`
   */
  readonly role?: ProjectRole;
  /**
   * The project's languages.
   *
   * @defaultValue none
   */
  readonly projectLanguages?: ProjectLanguages;
  /**
   * The documents in the project, of any module, for `documents` questions and the module's own reads.
   *
   * @defaultValue none
   */
  readonly documents?: readonly FakeDocumentSeed[];
  /**
   * What the person's profile holds already.
   *
   * @defaultValue nothing chosen, nothing asked, no preferences
   */
  readonly profile?: {
    /** The chosen activities, or `null` for none chosen. */
    readonly activities?: readonly string[] | null;
    /** The activities onboarding asked about already. */
    readonly asked?: readonly string[];
    /** The modules whose questions onboarding showed already. */
    readonly askedModules?: readonly string[];
    /** The person's project preferences by namespace. */
    readonly preferences?: Readonly<Record<string, Readonly<Record<string, unknown>>>>;
  };
  /**
   * What was suggested to the person, by whoever added them or by their team.
   *
   * @defaultValue nothing
   */
  readonly suggestion?: { readonly activities?: readonly string[]; readonly language?: string | null };
  /**
   * The answers of the project the person worked in last, narrowed to this project, as the server proposes them.
   *
   * @defaultValue none
   */
  readonly previous?: { readonly activities?: readonly string[]; readonly language?: string | null };
  /**
   * Whether only what is new is asked, as on the next entry after a module was turned on.
   *
   * @defaultValue `false`
   */
  readonly onlyNew?: boolean;
  /**
   * The interface language.
   *
   * @defaultValue `"en"`
   */
  readonly language?: UiLanguage;
  /**
   * Whether the person asked for less motion; passed to pages.
   *
   * @defaultValue `false`
   */
  readonly reducedMotion?: boolean;
  /**
   * The fake host to run against.
   *
   * @defaultValue a new one
   */
  readonly host?: FakeHost;
}

/**
 * A question as the shell shows it in a test.
 *
 * @typeParam T - the value of the question's preference
 */
export interface ShownQuestion<T = unknown> {
  /** The contribution's key, `<module id>:<contribution id>`. */
  readonly key: string;
  /** The module id. */
  readonly module: string;
  /** The question. */
  readonly question: OnboardingQuestion<T>;
  /** The options of a choice, loaded; empty for other inputs. */
  readonly options: readonly OnboardingOption<unknown>[];
  /** The documents a `documents` question offers, by id; empty for other inputs. */
  readonly documents: readonly string[];
  /** The proposed answer, or `undefined` when the question proposes none. */
  readonly proposed: T | undefined;
  /** The answer shown now: the one given, else the proposal, else the stored value or default. */
  readonly answer: T;
}

/**
 * What one setup action did.
 */
export interface SetupOutcome {
  /** The contribution's key. */
  readonly key: string;
  /** `done`, `failed` when it threw or rejected, `timed-out` after 5 seconds. */
  readonly outcome: "done" | "failed" | "timed-out";
  /** The error's message for a failed setup. */
  readonly error?: string;
}

/**
 * What a finished onboarding leaves behind.
 */
export interface OnboardingResult {
  /** Every activity the person has after the flow, written to the profile; with `onlyNew`, the earlier ones besides those chosen now. */
  readonly activities: readonly string[];
  /** The activities onboarding asked about, written to the profile. */
  readonly asked: readonly string[];
  /** The modules whose questions onboarding showed, written to the profile. */
  readonly askedModules: readonly string[];
  /** The person's language focus after the flow, or `null`. */
  readonly language: string | null;
  /** How each setup ended, in the order they ran. */
  readonly setups: readonly SetupOutcome[];
  /** The person's setup in the project after the flow, derived as the shell derives it. */
  readonly setup: Setup;
}

/**
 * An onboarding running in a test.
 */
export interface OnboardingRun {
  /** The fake host the run uses; its `preferenceWrites` list every answer and setup write. */
  readonly host: FakeHost;
  /** The activity step as the shell composes it. */
  readonly activityStep: OnboardingActivityStep;
  /** The activities chosen now: the preselection until {@link OnboardingRun.choose} is called. */
  readonly chosen: readonly string[];
  /** The steps in their order for the current choice. */
  readonly steps: readonly { readonly kind: OnboardingStepKind; readonly module: string | null }[];
  /** The language decision for the current choice. */
  readonly language: OnboardingLanguageDecision;
  /** The module steps and setups for the current choice. */
  readonly plan: OnboardingModulePlan;
  /** The contributions the shell left out, with their reasons. */
  readonly skipped: readonly SkippedContribution[];
  /**
   * Chooses the activities, as the person would on the first step.
   *
   * @param activities - each `<module id>:<activity id>`
   */
  choose(activities: readonly string[]): void;
  /**
   * Picks the language, as the person would when it is asked.
   *
   * @param language - a BCP 47 tag of the project
   * @throws Error if the language is not asked or is not one of the options
   */
  chooseLanguage(language: string): void;
  /**
   * Returns the questions shown for the current choice, with their options loaded and their proposals made.
   *
   * @returns the questions in the order the shell shows them
   */
  questions(): Promise<readonly ShownQuestion[]>;
  /**
   * Answers a question, as the person would.
   *
   * @param key - the question's key, `<module id>:<contribution id>`
   * @param value - the answer
   * @throws Error if no shown question has the key
   */
  answer(key: string, value: unknown): void;
  /**
   * Renders a module's page with Testing Library, as the shell would, inside the host and the module's containment.
   *
   * @param module - the module id
   * @returns the rendered page and a promise that settles when the page calls `done`
   * @throws Error if the module has no page for the current choice
   */
  page(module: string): Promise<{ readonly view: RenderResult; readonly done: Promise<void> }>;
  /**
   * Finishes the onboarding as the person's "Start" does: stores the answers and the language, runs the setups and
   * derives the setup.
   *
   * @returns what the onboarding left behind
   */
  finish(): Promise<OnboardingResult>;
}

/**
 * Runs a module's part of onboarding in a test with the shell's real rules, against the fake host, without a server.
 *
 * @remarks
 * The rules are those the shell's flow uses, from the same functions: the activity step and its preselection, the
 * language step, the module steps in project order with each preference once and one page per module, the setups,
 * and the setup derived at the end. A contribution that breaks a rule is left out and listed in `skipped` with its
 * reason, as the shell lists it on the Modules page.
 *
 * `page` needs a DOM test runner and the optional Testing Library peer dependencies, like `renderView`; the rest runs
 * anywhere.
 *
 * @example
 * ```ts
 * const run = await renderOnboarding({
 *   modules: [{ definition: npc, activities: [{ id: "keep-cast" }], documents: [{ name: "cast" }] }],
 *   documents: [{ id: CAST_ID, module: "acme.npc", type: "cast", name: "Sonnenbach", content: { characters: [] } }],
 * });
 * run.choose(["acme.npc:keep-cast"]);
 * const [casts] = await run.questions();
 * run.answer(casts.key, [CAST_ID]);
 * const result = await run.finish();
 * expect(result.setup.pins).toEqual([CAST_ID]); // the person lands with their cast pinned
 * ```
 *
 * @param options - the modules, the person and the project
 * @returns the running onboarding
 */
export async function renderOnboarding(options: RenderOnboardingOptions): Promise<OnboardingRun> {
  const role = options.role ?? "EDITOR";
  const projectLanguages = options.projectLanguages ?? { source: null, languages: [] };
  const host = options.host ?? createFakeHost({ role, language: options.language, projectLanguages });
  if (options.host !== undefined) {
    host.setRole(role);
    host.setProjectLanguages(projectLanguages);
  }
  for (const module of options.modules) {
    host.addModule(module.definition);
  }
  for (const seed of options.documents ?? []) {
    host.server.add(seed);
  }
  for (const [namespace, values] of Object.entries(options.profile?.preferences ?? {})) {
    host.setPreferences("project", namespace, values);
  }
  const bridge = fakeHostBridge(host);
  const facts: readonly OnboardingModuleFacts[] = options.modules.map((module) => ({
    id: module.definition.id,
    activities: module.activities,
    illustrations: module.illustrations,
    contributions: (module.definition.contributions ?? [])
      .filter((contribution) => contribution.slot === SLOT)
      .map((contribution) => ({ id: contribution.id, value: contribution.value as OnboardingContribution })),
  }));
  const step = activityStep({
    modules: facts,
    role,
    chosen: options.profile?.activities ?? null,
    asked: options.profile?.asked,
    onlyNew: options.onlyNew,
    suggested: options.suggestion?.activities,
    previous: options.previous?.activities,
  });
  const offered = new Set(step.modules.flatMap((module) => module.activities.map((activity) => `${module.module}:${activity.id}`)));
  let chosen: readonly string[] = step.preselected;
  let pickedLanguage: string | null = null;
  const answers = new Map<string, unknown>();
  const shown = new Map<string, ShownQuestion>();

  /**
   * Returns the person's language focus as stored.
   *
   * @returns the tag, or `null`
   */
  function storedLanguage(): string | null {
    const language = bridge.preferences(FAKE_PROJECT_ID, "shell")["language"];
    return typeof language === "string" ? language : null;
  }

  /**
   * Returns every activity the person has after this pass: with `onlyNew`, the earlier ones the step did not offer
   * and those chosen now, as the shell keeps them.
   *
   * @returns the activities
   */
  function all(): readonly string[] {
    return options.onlyNew === true ? combinedActivities(options.profile?.activities ?? null, [...offered], chosen) : chosen;
  }

  /**
   * Decides the language for the current choice.
   *
   * @returns the decision
   */
  function decideLanguage(): OnboardingLanguageDecision {
    return languageStep({
      modules: facts,
      chosen: all(),
      role,
      projectLanguages,
      current: storedLanguage(),
      suggested: options.suggestion?.language,
      previous: options.previous?.language,
      interfaceLanguage: options.language ?? "en",
    });
  }

  /**
   * Plans the module steps for the current choice.
   *
   * @returns the plan
   */
  function plan(): OnboardingModulePlan {
    return moduleSteps({ modules: facts, chosen: all(), role, askedModules: options.profile?.askedModules, onlyNew: options.onlyNew, newlyChosen: chosen });
  }

  /**
   * Returns the language the person ends with.
   *
   * @returns the tag, or `null`
   */
  function finalLanguage(): string | null {
    const decision = decideLanguage();
    if (decision.kind === "ask") {
      return pickedLanguage ?? decision.proposed;
    }
    return decision.language;
  }

  /**
   * Builds what proposals and setups may read.
   *
   * @returns the facts
   */
  function known(): OnboardingKnown {
    return onboardingKnown(all(), finalLanguage(), projectLanguages, role === "VIEWER" || role === "COMMENTER" ? "EDITOR" : role);
  }

  const run: OnboardingRun = {
    host,
    activityStep: step,
    get chosen() {
      return chosen;
    },
    get steps() {
      return onboardingSteps(step, decideLanguage(), plan());
    },
    get language() {
      return decideLanguage();
    },
    get plan() {
      return plan();
    },
    get skipped() {
      return plan().skipped;
    },
    choose(activities: readonly string[]): void {
      for (const activity of activities) {
        if (!offered.has(activity)) {
          throw new Error(`renderOnboarding: ${activity} is not offered on the activity step; offered are ${[...offered].join(", ") || "none"}.`);
        }
      }
      chosen = Object.freeze([...new Set(activities)]);
      shown.clear();
    },
    chooseLanguage(language: string): void {
      const decision = decideLanguage();
      if (decision.kind !== "ask" || !decision.options.includes(language)) {
        throw new Error(`renderOnboarding: the language ${language} is not asked; the decision is ${JSON.stringify(decision)}.`);
      }
      pickedLanguage = language;
    },
    async questions(): Promise<readonly ShownQuestion[]> {
      const result: ShownQuestion[] = [];
      for (const moduleStep of plan().steps) {
        for (const { key, question } of moduleStep.questions) {
          const optionsShown = question.input.type === "choice" ? await loadOptions(question.input.options) : [];
          if (optionsShown === null) {
            continue;
          }
          const documents =
            question.input.type === "documents"
              ? host.server
                  .list()
                  .filter((document) => document.module === moduleStep.module && (question.input as { readonly documentTypes: readonly string[] }).documentTypes.includes(document.type))
                  .map((document) => document.id)
              : [];
          let proposed: unknown;
          try {
            proposed = question.propose?.(known());
          } catch {
            proposed = undefined;
          }
          const stored = readPreference(bridge.preferences(question.preference.definition.scope === "person" ? null : FAKE_PROJECT_ID, question.preference.namespace), question.preference);
          const answer = answers.has(key) ? answers.get(key) : proposed !== undefined ? proposed : stored;
          const entry: ShownQuestion = Object.freeze({ key, module: moduleStep.module, question, options: optionsShown, documents, proposed, answer });
          shown.set(key, entry);
          result.push(entry);
        }
      }
      return Object.freeze(result);
    },
    answer(key: string, value: unknown): void {
      if (!shown.has(key)) {
        throw new Error(`renderOnboarding: no question ${key} is shown; call questions() first, and check the activities chosen.`);
      }
      answers.set(key, value);
    },
    async page(module: string) {
      const moduleStep = plan().steps.find((candidate) => candidate.module === module);
      if (moduleStep?.page === null || moduleStep === undefined) {
        throw new Error(`renderOnboarding: ${module} has no page for the activities chosen.`);
      }
      const testingLibrary = await import("@testing-library/react");
      const registry = fakeHostSlots(host);
      const contribution = registry
        .snapshot()
        .contributions(SLOT)
        .find((candidate) => candidate.key === moduleStep.page?.key) as ResolvedContribution<unknown> | undefined;
      if (contribution === undefined) {
        throw new Error(`renderOnboarding: the page ${moduleStep.page.key} was refused by the slot registry.`);
      }
      let finish: () => void = () => undefined;
      const done = new Promise<void>((resolve) => {
        finish = resolve;
      });
      const props: OnboardingPageProps = Object.freeze({
        projectId: FAKE_PROJECT_ID,
        activities: Object.freeze(all().filter((id) => id.startsWith(`${module}:`)).map((id) => id.slice(module.length + 1))),
        reducedMotion: options.reducedMotion === true,
        done: () => finish(),
      });
      const tree: ReactElement = createElement(
        HostProvider,
        { bridge },
        createElement(SlotsProvider, { registry }, createElement(ContributionOutlet<OnboardingPageProps>, { contribution, load: moduleStep.page.page.load, props })),
      );
      const view = testingLibrary.render(tree);
      await host.clock.advance(0);
      return Object.freeze({ view, done });
    },
    async finish(): Promise<OnboardingResult> {
      const language = finalLanguage();
      if (language !== null && storedLanguage() === null) {
        bridge.setPreference(FAKE_PROJECT_ID, "shell", "language", language, null);
      }
      const planned = plan();
      if (shown.size === 0) {
        await run.questions();
      }
      for (const entry of shown.values()) {
        const ref = entry.question.preference as PreferenceRef<unknown>;
        const parsed = ref.definition.parse(answers.has(entry.key) ? answers.get(entry.key) : entry.answer);
        if (parsed !== undefined) {
          bridge.setPreference(ref.definition.scope === "person" ? null : FAKE_PROJECT_ID, ref.namespace, ref.key, parsed, null);
        }
      }
      host.setPersonActivities(all());
      const knownNow = known();
      const setups: SetupOutcome[] = [];
      for (const { key, setup } of planned.setups) {
        const module = key.slice(0, key.indexOf(":"));
        const ended = await withTimeout(
          setup.run({
            known: knownNow,
            setPreference: <T>(ref: PreferenceRef<T>, value: T): Promise<void> => {
              if (ref.namespace !== module) {
                return Promise.reject(new Error(`The setup ${key} cannot change the preference ${ref.key} of ${ref.namespace}; a setup changes only its own module's preferences.`));
              }
              bridge.setPreference(ref.definition.scope === "person" ? null : FAKE_PROJECT_ID, ref.namespace, ref.key, value, module);
              return Promise.resolve();
            },
          }),
        );
        setups.push(Object.freeze({ key, outcome: ended.outcome, ...(ended.error === undefined ? {} : { error: ended.error }) }));
      }
      const asked = [...new Set([...(options.profile?.asked ?? []), ...offered])];
      const askedModules = [...new Set([...(options.profile?.askedModules ?? []), ...planned.steps.map((moduleStep) => moduleStep.module)])];
      const preferences: Record<string, Readonly<Record<string, unknown>>> = {};
      for (const module of [...facts.map((fact) => fact.id), "shell"]) {
        preferences[module] = bridge.preferences(FAKE_PROJECT_ID, module);
      }
      const setupModules: SetupModule[] = options.modules.map((module, index) => ({
        id: module.definition.id,
        activities: module.activities.map((activity) => ({
          id: activity.id,
          areas: activity.areas ?? (module.documents ?? []).map((document) => document.name),
          perLanguage: activity.perLanguage === true,
          inSourceLanguage: activity.inSourceLanguage === true,
        })),
        documents: module.documents ?? [],
        pinned: pinnedPreferences(facts[index] as OnboardingModuleFacts),
      }));
      return Object.freeze({
        activities: all(),
        asked: Object.freeze(asked),
        askedModules: Object.freeze(askedModules),
        language: storedLanguage(),
        setups: Object.freeze(setups),
        setup: deriveSetup({ activities: all(), preferences }, setupModules),
      });
    },
  };
  return run;
}

/**
 * Loads a question's options with the shell's timeout.
 *
 * @param source - the options or their loader
 * @returns the options, or `null` when the loader failed or took too long
 */
async function loadOptions(source: readonly OnboardingOption<unknown>[] | (() => Promise<readonly OnboardingOption<unknown>[]>)): Promise<readonly OnboardingOption<unknown>[] | null> {
  if (typeof source !== "function") {
    return source;
  }
  const outcome = await withTimeout(source());
  return outcome.outcome === "done" ? (outcome.value ?? null) : null;
}

/**
 * Waits for a promise with the shell's data timeout.
 *
 * @typeParam T - the promise's value
 * @param promise - the promise
 * @returns how it ended, with its value when it was done
 */
async function withTimeout<T>(promise: Promise<T>): Promise<{ readonly outcome: "done" | "failed" | "timed-out"; readonly value?: T; readonly error?: string }> {
  let timer: ReturnType<typeof setTimeout> | undefined;
  const timeout = new Promise<{ readonly outcome: "timed-out" }>((resolve) => {
    timer = setTimeout(() => resolve({ outcome: "timed-out" }), DATA_TIMEOUT_MS);
  });
  try {
    return await Promise.race([promise.then((value) => ({ outcome: "done" as const, value })), timeout]);
  } catch (error) {
    return { outcome: "failed", error: error instanceof Error ? error.message : String(error) };
  } finally {
    clearTimeout(timer);
  }
}
