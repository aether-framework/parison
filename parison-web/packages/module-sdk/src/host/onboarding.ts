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
 * The shell's rules for composing onboarding from every module's declarations and contributions: which activities are
 * offered and preselected, whether the language is asked or answered, which module steps follow and in which order,
 * which setups run, and which scene plays. The shell's flow and `renderOnboarding` both use these functions, so a
 * module's test sees exactly the order the shell shows.
 *
 * @remarks
 * Every function is pure and names no module: the rules are the same for every module.
 *
 * @packageDocumentation
 */

import type { ProjectLanguages, ProjectRole } from "../contracts/context.ts";
import type { OnboardingContribution, OnboardingKnown, OnboardingPage, OnboardingQuestion, OnboardingSetup } from "../define/onboarding.ts";

/**
 * The shape of a BCP 47 language tag.
 */
const LANGUAGE_TAG = /^[A-Za-z]{2,3}(?:-[A-Za-z0-9]{1,8})*$/;

/**
 * The roles a module's question, page or setup applies to by default.
 */
const ASKED_ROLES: readonly ProjectRole[] = Object.freeze(["EDITOR", "ADMIN", "OWNER"]);

/**
 * One activity of a module as the server declares it.
 */
export interface OnboardingActivityFacts {
  /** The activity id within the module. */
  readonly id: string;
  /**
   * Whether it is done in one language at a time.
   *
   * @defaultValue `false`
   */
  readonly perLanguage?: boolean;
  /**
   * Whether it is done in the project's source language.
   *
   * @defaultValue `false`
   */
  readonly inSourceLanguage?: boolean;
  /**
   * The name of the illustration on its card.
   *
   * @defaultValue none
   */
  readonly illustration?: string;
}

/**
 * One contribution of a module to `shell/onboarding@1`, as its definition lists it.
 */
export interface OnboardingEntry {
  /** The contribution's id within the module. */
  readonly id: string;
  /** What it contributes; a value of a kind the shell does not know is ignored. */
  readonly value: OnboardingContribution;
}

/**
 * What the onboarding rules need to know of one module enabled in the project.
 */
export interface OnboardingModuleFacts {
  /** The module id. */
  readonly id: string;
  /** The module's activities in its declaration order. */
  readonly activities: readonly OnboardingActivityFacts[];
  /**
   * The names of the module's checked illustrations, to tell whether an option names one; `undefined` when not known,
   * which accepts every name.
   *
   * @defaultValue not known
   */
  readonly illustrations?: readonly string[];
  /**
   * The module's contributions to `shell/onboarding@1` in the order its definition lists them; empty for a module
   * whose browser code is not loaded.
   */
  readonly contributions: readonly OnboardingEntry[];
}

/**
 * Where a preselection of activities comes from, in order of precedence.
 *
 * @remarks
 * `profile` is the person's own earlier choice in the project, `suggestion` what the person who added them or their
 * team suggested, `previous` what they chose in the project they worked in last.
 */
export type OnboardingPreselectionSource = "profile" | "suggestion" | "previous";

/**
 * What is known before the activity step.
 */
export interface OnboardingStart {
  /** The modules enabled in the project, in the project's order. */
  readonly modules: readonly OnboardingModuleFacts[];
  /** The person's role. */
  readonly role: ProjectRole;
  /** The person's chosen activities, `null` while they have not chosen. */
  readonly chosen: readonly string[] | null;
  /**
   * The activities onboarding asked about already, each `<module id>:<activity id>`; only the others are offered
   * again when `onlyNew` is set.
   *
   * @defaultValue none
   */
  readonly asked?: readonly string[];
  /**
   * Whether to offer only the activities not asked about yet, as after a module was turned on.
   *
   * @defaultValue `false`
   */
  readonly onlyNew?: boolean;
  /**
   * The activities suggested to the person, by whoever added them or by their team.
   *
   * @defaultValue none
   */
  readonly suggested?: readonly string[] | null;
  /**
   * The activities the person chose in the project they worked in last, already narrowed to this project.
   *
   * @defaultValue none
   */
  readonly previous?: readonly string[] | null;
}

/**
 * The activity step: the cards to offer and what is preselected.
 */
export interface OnboardingActivityStep {
  /** The modules with the activities offered, in project order; modules offering none are left out. */
  readonly modules: readonly { readonly module: string; readonly activities: readonly OnboardingActivityFacts[] }[];
  /** The preselected activities, each `<module id>:<activity id>`, among those offered. */
  readonly preselected: readonly string[];
  /** Where the preselection comes from, or `null` when nothing is preselected. */
  readonly preselectedFrom: OnboardingPreselectionSource | null;
}

/**
 * Composes the activity step.
 *
 * @remarks
 * Every activity of every enabled module is offered in project order, then declaration order; with `onlyNew` only
 * those not asked about yet. Viewers are offered none, they only read. The preselection is the first source that
 * names at least one offered activity: the person's own choice, the suggestion, then the answers of the project
 * worked in last. Activities of modules that are not offered are dropped from it.
 *
 * @example
 * ```ts
 * const step = activityStep({ modules, role: "EDITOR", chosen: null, suggested: ["acme.tilemap:paint-maps"] });
 * step.preselected;     // ["acme.tilemap:paint-maps"]
 * step.preselectedFrom; // "suggestion"
 * ```
 *
 * @param start - what is known before the step
 * @returns the step; one with no modules when there is nothing to ask
 */
export function activityStep(start: OnboardingStart): OnboardingActivityStep {
  const asked = new Set(start.asked ?? []);
  const offered: { readonly module: string; readonly activities: readonly OnboardingActivityFacts[] }[] = [];
  const offeredIds = new Set<string>();
  if (start.role !== "VIEWER" && start.role !== "COMMENTER") {
    for (const module of start.modules) {
      const activities = module.activities.filter((activity) => !(start.onlyNew === true && asked.has(`${module.id}:${activity.id}`)));
      if (activities.length > 0) {
        offered.push(Object.freeze({ module: module.id, activities: Object.freeze([...activities]) }));
        for (const activity of activities) {
          offeredIds.add(`${module.id}:${activity.id}`);
        }
      }
    }
  }
  const sources: readonly [OnboardingPreselectionSource, readonly string[] | null | undefined][] = [
    ["profile", start.chosen],
    ["suggestion", start.suggested],
    ["previous", start.previous],
  ];
  for (const [source, ids] of sources) {
    const kept = unique((ids ?? []).filter((id) => offeredIds.has(id)));
    if (kept.length > 0) {
      return Object.freeze({ modules: Object.freeze(offered), preselected: Object.freeze(kept), preselectedFrom: source });
    }
  }
  return Object.freeze({ modules: Object.freeze(offered), preselected: Object.freeze([]), preselectedFrom: null });
}

/**
 * What the language step decides.
 */
export type OnboardingLanguageDecision =
  /** Nothing to ask: no chosen activity is done in a language, or the person has a focus already. */
  | { readonly kind: "none"; readonly language: string | null }
  /** Answered without asking: by the project's source, the only language, or the suggestion. */
  | { readonly kind: "answered"; readonly language: string; readonly by: "source" | "only" | "suggestion" }
  /** Asked: the person picks one of `options`, `proposed` preselected. */
  | { readonly kind: "ask"; readonly options: readonly string[]; readonly proposed: string | null };

/**
 * What the language step needs to know.
 */
export interface OnboardingLanguageInput {
  /** The modules enabled in the project. */
  readonly modules: readonly OnboardingModuleFacts[];
  /** The chosen activities, each `<module id>:<activity id>`. */
  readonly chosen: readonly string[];
  /** The person's role. */
  readonly role: ProjectRole;
  /** The project's languages. */
  readonly projectLanguages: ProjectLanguages;
  /** The person's language focus, or `null`. */
  readonly current: string | null;
  /**
   * The suggested language, by whoever added the person or their team.
   *
   * @defaultValue none
   */
  readonly suggested?: string | null;
  /**
   * The person's language in the project they worked in last, when this project ships it.
   *
   * @defaultValue none
   */
  readonly previous?: string | null;
  /**
   * The person's interface language, proposed when nothing else is and the project has it.
   *
   * @defaultValue none
   */
  readonly interfaceLanguage?: string | null;
}

/**
 * Decides the language step.
 *
 * @remarks
 * - A person with a focus is not asked again.
 * - A viewer is asked only for a reading language, and only when the project has several; any of them, the source
 *   among them.
 * - A chosen activity done per language is done in a language the game is translated into, never in its source, so
 *   the source is not offered. Without such a language nothing is asked; a single one answers it, and so does a
 *   suggestion that names one of them; otherwise the person picks one.
 * - Activities done in the source language, without one done per language, are answered by the project's source and
 *   never asked, for every module alike.
 * - Otherwise nothing is asked. A decision to ask always has at least two options.
 * - When asked, the suggestion is proposed, else the person's language in their last project, else the interface
 *   language, the first of them that is an option, so the step usually starts with an answer the person confirms.
 *
 * @param input - what is known
 * @returns the decision
 */
export function languageStep(input: OnboardingLanguageInput): OnboardingLanguageDecision {
  if (input.current !== null) {
    return Object.freeze({ kind: "none", language: input.current });
  }
  const languages = input.projectLanguages.languages;
  const source = input.projectLanguages.source;
  if (input.role === "VIEWER" || input.role === "COMMENTER") {
    if (languages.length > 1) {
      return askAmong(languages, input);
    }
    return Object.freeze({ kind: "none", language: null });
  }
  const chosen = new Set(input.chosen);
  let perLanguage = false;
  let inSource = false;
  for (const module of input.modules) {
    for (const activity of module.activities) {
      if (chosen.has(`${module.id}:${activity.id}`)) {
        perLanguage ||= activity.perLanguage === true;
        inSource ||= activity.inSourceLanguage === true;
      }
    }
  }
  if (perLanguage) {
    const targets = source === null ? languages : languages.filter((tag) => tag !== source);
    if (targets.length === 0) {
      return Object.freeze({ kind: "none", language: null });
    }
    const only = targets.length === 1 ? targets[0] : undefined;
    if (only !== undefined) {
      return Object.freeze({ kind: "answered", language: only, by: "only" });
    }
    const suggested = among(input.suggested, targets);
    if (suggested !== null) {
      return Object.freeze({ kind: "answered", language: suggested, by: "suggestion" });
    }
    return askAmong(targets, input);
  }
  if (inSource && source !== null && LANGUAGE_TAG.test(source)) {
    return Object.freeze({ kind: "answered", language: source, by: "source" });
  }
  return Object.freeze({ kind: "none", language: null });
}

/**
 * Asks for one of `options`, proposing the suggestion, the last project's language or the interface language, the
 * first of them that is an option.
 *
 * @param options - the languages to pick from, at least two
 * @param input - what is known
 * @returns the decision
 */
function askAmong(options: readonly string[], input: OnboardingLanguageInput): OnboardingLanguageDecision {
  const proposed = among(input.suggested, options) ?? among(input.previous, options) ?? interfaceMatch(input.interfaceLanguage, options);
  return Object.freeze({ kind: "ask", options: Object.freeze([...options]), proposed });
}

/**
 * Returns a language when it is one of `options`.
 *
 * @param tag - a BCP 47 tag, or nothing
 * @param options - the languages that count
 * @returns the tag, or `null`
 */
function among(tag: string | null | undefined, options: readonly string[]): string | null {
  return tag !== undefined && tag !== null && options.includes(tag) ? tag : null;
}

/**
 * Finds the option that matches the interface language, exactly or by its base language (`de` for `de-AT`).
 *
 * @param ui - the interface language, or nothing
 * @param options - the languages to pick from
 * @returns the matching option, or `null`
 */
function interfaceMatch(ui: string | null | undefined, options: readonly string[]): string | null {
  if (ui === undefined || ui === null) {
    return null;
  }
  const base = ui.split("-")[0] ?? ui;
  return options.find((tag) => tag === ui) ?? options.find((tag) => (tag.split("-")[0] ?? tag) === base) ?? null;
}

/**
 * A module's question as the shell shows it.
 */
export interface PlannedQuestion {
  /** The contribution's key, `<module id>:<contribution id>`. */
  readonly key: string;
  /** The question. */
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  readonly question: OnboardingQuestion<any>;
}

/**
 * One module's step: its questions on one screen, then at most one page of its own.
 */
export interface PlannedModuleStep {
  /** The module id. */
  readonly module: string;
  /** The questions, in declaration order, each preference once. */
  readonly questions: readonly PlannedQuestion[];
  /** The module's page, or `null`. */
  readonly page: { readonly key: string; readonly page: OnboardingPage } | null;
}

/**
 * A contribution the rules left out, with the reason, for the shell's list of refused contributions.
 */
export interface SkippedContribution {
  /** The contribution's key, `<module id>:<contribution id>`. */
  readonly key: string;
  /** Why it was left out, one sentence. */
  readonly reason: string;
}

/**
 * The module steps and setups for a choice of activities.
 */
export interface OnboardingModulePlan {
  /** The module steps in project order; modules with nothing that applies are left out. */
  readonly steps: readonly PlannedModuleStep[];
  /** The setups to run after the person finishes, in project and declaration order. */
  readonly setups: readonly { readonly key: string; readonly setup: OnboardingSetup }[];
  /** The contributions left out because they break a rule. */
  readonly skipped: readonly SkippedContribution[];
}

/**
 * What the module steps need to know.
 */
export interface OnboardingModuleInput {
  /** The modules enabled in the project, in the project's order. */
  readonly modules: readonly OnboardingModuleFacts[];
  /** The chosen activities, each `<module id>:<activity id>`. */
  readonly chosen: readonly string[];
  /** The person's role. */
  readonly role: ProjectRole;
  /**
   * The modules whose questions were shown already; with `onlyNew`, only the others ask.
   *
   * @defaultValue none
   */
  readonly askedModules?: readonly string[];
  /**
   * Whether to ask only modules not asked yet.
   *
   * @defaultValue `false`
   */
  readonly onlyNew?: boolean;
  /**
   * With `onlyNew`, the activities chosen on this pass, which `chosen` holds besides the earlier ones; a setup runs
   * only when its condition holds for these, so a setup that ran when the person finished before does not run again.
   *
   * @defaultValue `chosen`
   */
  readonly newlyChosen?: readonly string[];
}

/**
 * A contribution as it may arrive from a module's bundle, before it is checked: any field may be missing or wrong.
 */
interface LooseContribution {
  /** The kind. */
  readonly kind?: unknown;
  /** The condition. */
  readonly when?: { readonly activities?: readonly unknown[]; readonly roles?: readonly unknown[] };
  /** A question's or page's title key. */
  readonly title?: unknown;
  /** A question's preference. */
  readonly preference?: { readonly namespace?: unknown; readonly key?: unknown };
  /** A question's input. */
  readonly input?: { readonly type?: unknown; readonly options?: unknown; readonly documentTypes?: unknown };
  /** A page's loader. */
  readonly load?: unknown;
  /** A setup's action. */
  readonly run?: unknown;
}

/**
 * Checks one contribution against the rules every module follows, before any of it is shown.
 *
 * @remarks
 * A contribution of a kind the shell does not know is not checked here; {@link moduleSteps} ignores it.
 *
 * @param module - the contributing module
 * @param entry - the contribution
 * @returns the problems, one sentence each; empty when it may be shown
 */
export function checkOnboardingContribution(module: OnboardingModuleFacts, entry: OnboardingEntry): readonly string[] {
  const problems: string[] = [];
  const value = entry.value as unknown as LooseContribution;
  const own = new Set(module.activities.map((activity) => activity.id));
  const when = value.when;
  if (when?.activities === undefined || !Array.isArray(when.activities) || when.activities.length === 0) {
    problems.push("names no activity in when.activities; a contribution applies to at least one of the module's own activities");
  } else {
    for (const activity of when.activities) {
      if (typeof activity !== "string" || !own.has(activity)) {
        problems.push(`names the activity "${String(activity)}", which ${module.id} does not declare; use the id of one of its own activities, without the module id`);
      }
    }
    for (const role of when.roles ?? []) {
      if (!ASKED_ROLES.includes(role as ProjectRole) || role === "VIEWER" || role === "COMMENTER") {
        problems.push(`names the role "${String(role)}"; use EDITOR, ADMIN or OWNER, viewers and commenters are never asked`);
      }
    }
  }
  if (value.kind === "question") {
    if (typeof value.title !== "string" || value.title.length === 0) {
      problems.push("has no title key");
    }
    const preference = value.preference;
    if (preference === undefined || preference.namespace !== module.id) {
      problems.push(`stores its answer in "${String(preference?.namespace ?? "nothing")}", not in a preference of ${module.id}; declare it with definePreferences("${module.id}", ...)`);
    }
    const input = value.input;
    if (input === undefined || !["choice", "documents", "boolean"].includes(String(input.type))) {
      problems.push("has no input of type choice, documents or boolean");
    } else if (input.type === "documents" && (!Array.isArray(input.documentTypes) || input.documentTypes.length === 0)) {
      problems.push("asks for documents of no type; name the module's document types in documentTypes");
    } else if (input.type === "choice" && Array.isArray(input.options)) {
      const known = module.illustrations === undefined ? null : new Set(module.illustrations);
      for (const option of input.options as readonly { readonly illustration?: unknown }[]) {
        if (option.illustration !== undefined && known !== null && !known.has(String(option.illustration))) {
          problems.push(`names the illustration "${String(option.illustration)}", which ${module.id} does not declare; declare it with module.illustration(...) on the server`);
        }
      }
    }
  } else if (value.kind === "page") {
    if (typeof value.load !== "function") {
      problems.push("has no load function");
    }
  } else if (value.kind === "setup") {
    if (typeof value.run !== "function") {
      problems.push("has no run function");
    }
  }
  return Object.freeze(problems);
}

/**
 * Composes the module steps and the setups for a choice of activities.
 *
 * @remarks
 * The rules, the same for every module:
 * - A contribution applies when the person chose at least one of its `when.activities` and has one of its roles
 *   (by default every role but viewer). Viewers get no module steps.
 * - Modules come in project order; each module's contributions in the order its definition lists them. The
 *   contribution `order` plays no part.
 * - A module's questions are grouped on its step, each preference once: a later question for the same preference is
 *   left out.
 * - At most one page per module, the first that applies, after its questions.
 * - With `onlyNew`, modules whose questions were shown already ask nothing, and a setup runs only when its
 *   condition holds for `newlyChosen`: a setup runs once for what a person chose, not again for every new module.
 * - A contribution that breaks a rule ({@link checkOnboardingContribution}) is left out with its reason; one of a
 *   kind the shell does not know is ignored without a reason, so newer modules keep working.
 *
 * @param input - what is known
 * @returns the steps, the setups and what was left out
 */
export function moduleSteps(input: OnboardingModuleInput): OnboardingModulePlan {
  const chosen = new Set(input.chosen);
  const askedModules = new Set(input.askedModules ?? []);
  const fresh = input.newlyChosen === undefined ? chosen : new Set(input.newlyChosen);
  const steps: PlannedModuleStep[] = [];
  const setups: { readonly key: string; readonly setup: OnboardingSetup }[] = [];
  const skipped: SkippedContribution[] = [];
  for (const module of input.modules) {
    const questions: PlannedQuestion[] = [];
    const keys = new Set<string>();
    let page: { readonly key: string; readonly page: OnboardingPage } | null = null;
    for (const entry of module.contributions) {
      const key = `${module.id}:${entry.id}`;
      const kind = (entry.value as { readonly kind?: unknown }).kind;
      if (kind !== "question" && kind !== "page" && kind !== "setup") {
        continue;
      }
      const problems = checkOnboardingContribution(module, entry);
      if (problems.length > 0) {
        skipped.push(Object.freeze({ key, reason: `${key} ${problems.join("; ")}` }));
        continue;
      }
      const value = entry.value;
      if (!applies(value.when.activities.map((id) => `${module.id}:${id}`), value.when.roles, chosen, input.role)) {
        continue;
      }
      if (value.kind === "setup") {
        if (input.onlyNew !== true || applies(value.when.activities.map((id) => `${module.id}:${id}`), value.when.roles, fresh, input.role)) {
          setups.push(Object.freeze({ key, setup: value }));
        }
        continue;
      }
      if (input.onlyNew === true && askedModules.has(module.id)) {
        continue;
      }
      if (value.kind === "question") {
        if (!keys.has(value.preference.key)) {
          keys.add(value.preference.key);
          questions.push(Object.freeze({ key, question: value }));
        }
      } else if (page === null) {
        page = Object.freeze({ key, page: value });
      }
    }
    if (questions.length > 0 || page !== null) {
      steps.push(Object.freeze({ module: module.id, questions: Object.freeze(questions), page }));
    }
  }
  return Object.freeze({ steps: Object.freeze(steps), setups: Object.freeze(setups), skipped: Object.freeze(skipped) });
}

/**
 * Tells whether a condition holds.
 *
 * @param activities - the qualified activities of the condition
 * @param roles - the roles of the condition, or `undefined` for the default
 * @param chosen - the chosen activities
 * @param role - the person's role
 * @returns whether it holds
 */
function applies(activities: readonly string[], roles: readonly ProjectRole[] | undefined, chosen: ReadonlySet<string>, role: ProjectRole): boolean {
  if (!(roles ?? ASKED_ROLES).includes(role) || role === "VIEWER" || role === "COMMENTER") {
    return false;
  }
  return activities.some((activity) => chosen.has(activity));
}

/**
 * The steps of an onboarding in the order the shell shows them, for a progress count.
 */
export type OnboardingStepKind = "activities" | "language" | "module" | "page" | "preview";

/**
 * Lists the steps of an onboarding in their order: the activities, the language when it is asked, each module step
 * (its questions, and its page as a step of its own), and the preview of the setup.
 *
 * @remarks
 * The count changes when the person changes their activities, so the shell recomputes it after the first step.
 *
 * @param activities - the activity step
 * @param language - the language decision
 * @param modules - the module plan
 * @returns the steps, each with the module it belongs to, or `null` for the shell's own
 */
export function onboardingSteps(
  activities: OnboardingActivityStep,
  language: OnboardingLanguageDecision,
  modules: OnboardingModulePlan,
): readonly { readonly kind: OnboardingStepKind; readonly module: string | null }[] {
  const steps: { readonly kind: OnboardingStepKind; readonly module: string | null }[] = [];
  if (activities.modules.length > 0) {
    steps.push(Object.freeze({ kind: "activities", module: null }));
  }
  if (language.kind === "ask") {
    steps.push(Object.freeze({ kind: "language", module: null }));
  }
  for (const step of modules.steps) {
    if (step.questions.length > 0) {
      steps.push(Object.freeze({ kind: "module", module: step.module }));
    }
    if (step.page !== null) {
      steps.push(Object.freeze({ kind: "page", module: step.module }));
    }
  }
  steps.push(Object.freeze({ kind: "preview", module: null }));
  return Object.freeze(steps);
}

/**
 * Builds what a proposal or a setup may read.
 *
 * @param chosen - the chosen activities
 * @param language - the person's language focus, or `null`
 * @param projectLanguages - the project's languages
 * @param role - the person's role, not a viewer
 * @returns the frozen facts
 */
export function onboardingKnown(
  chosen: readonly string[],
  language: string | null,
  projectLanguages: ProjectLanguages,
  role: Exclude<ProjectRole, "VIEWER" | "COMMENTER">,
): OnboardingKnown {
  return Object.freeze({
    activities: Object.freeze([...chosen]),
    language,
    projectLanguages: Object.freeze({ source: projectLanguages.source, languages: Object.freeze([...projectLanguages.languages]) }),
    role,
  });
}

/**
 * Decides which scene plays on a step with several cards, so that only one moves at a time.
 *
 * @remarks
 * The scene on the focused card plays; without a focused card that has a scene, the scene of the card chosen most
 * recently; without either, none. Every other card shows its scene's still frame, and so does every card while the
 * person paused the scenes or asked for less motion.
 *
 * @example
 * ```ts
 * playingScene({ focused: null, chosen: ["a", "b"], withScene: ["a", "b"] }); // "b", chosen last
 * playingScene({ focused: "a", chosen: ["b"], withScene: ["a", "b"] });       // "a", focused
 * ```
 *
 * @param cards - the focused card, the chosen cards in the order they were chosen, and the cards that have a scene
 * @returns the key of the card whose scene plays, or `null`
 */
export function playingScene(cards: {
  readonly focused: string | null;
  readonly chosen: readonly string[];
  readonly withScene: readonly string[];
  readonly paused?: boolean;
  readonly reducedMotion?: boolean;
}): string | null {
  if (cards.paused === true || cards.reducedMotion === true) {
    return null;
  }
  const scenes = new Set(cards.withScene);
  if (cards.focused !== null && scenes.has(cards.focused)) {
    return cards.focused;
  }
  for (let index = cards.chosen.length - 1; index >= 0; index--) {
    const key = cards.chosen[index];
    if (key !== undefined && scenes.has(key)) {
      return key;
    }
  }
  return null;
}

/**
 * Returns the keys of a module's preferences whose documents are pinned for the person: those of its `documents`
 * questions with `pin: true`, for `SetupModule.pinned`.
 *
 * @param module - the module
 * @returns the preference keys, each once, in declaration order
 */
export function pinnedPreferences(module: OnboardingModuleFacts): readonly string[] {
  const keys: string[] = [];
  for (const entry of module.contributions) {
    const value = entry.value as unknown as LooseContribution & { readonly input?: { readonly pin?: unknown } };
    if (value.kind === "question" && value.input?.type === "documents" && value.input.pin === true && value.preference?.namespace === module.id) {
      const key = value.preference.key;
      if (typeof key === "string" && !keys.includes(key)) {
        keys.push(key);
      }
    }
  }
  return Object.freeze(keys);
}

/**
 * Returns the distinct texts of a list in their first order.
 *
 * @param values - the texts
 * @returns each once
 */
function unique(values: readonly string[]): string[] {
  return [...new Set(values)];
}

/**
 * Combines the activities a person keeps with those they chose on a step that offered only some, as after a module
 * was turned on: what the step did not offer stays as it was.
 *
 * @param before - the activities chosen before, or `null`
 * @param offered - the activities the step offered
 * @param chosen - the activities chosen on the step
 * @returns the activities after the step, each once, the kept ones first
 */
export function combinedActivities(before: readonly string[] | null, offered: readonly string[], chosen: readonly string[]): readonly string[] {
  const offeredSet = new Set(offered);
  return Object.freeze(unique([...(before ?? []).filter((id) => !offeredSet.has(id)), ...chosen]));
}
