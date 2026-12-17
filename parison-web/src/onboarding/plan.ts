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
 * What the shell's onboarding of a project needs to decide before and around the flow: whether a person is asked at
 * all, what the modules declare, and what the person's answers add up to. The order of the steps and their content
 * come from the onboarding rules of the module SDK; nothing here orders anything.
 *
 * @packageDocumentation
 */

import { definePreferences, preference, SHELL_NAMESPACE, type ModuleUiDefinition, type OnboardingContribution } from "@parison/module-sdk";
import { pinnedPreferences, type OnboardingModuleFacts, type SetupModule } from "@parison/module-sdk/host";

// The rule lives with the other onboarding rules, so that `renderOnboarding` combines the same way.
export { combinedActivities } from "@parison/module-sdk/host";

import type { ProjectProfile } from "../api/profile.ts";
import { readsOnly, type ModuleInfo, type Role } from "../api/types.ts";

/** The slot modules add to onboarding through. */
export const ONBOARDING_SLOT = "shell/onboarding@1";

/**
 * Reads a list of texts, as the shell stores what was left for later.
 *
 * @param raw - the stored value
 * @returns the texts, or `undefined` when the value is not a list
 */
function textList(raw: unknown): readonly string[] | undefined {
  return Array.isArray(raw) ? raw.filter((item): item is string => typeof item === "string") : undefined;
}

/**
 * The shell's own onboarding preference: what the person left for later, so the start page can ask again quietly.
 *
 * @remarks
 * Each entry is `activities`, `language`, or the id of a module whose questions were left; empty when nothing waits.
 */
export const ONBOARDING_PREFERENCES = definePreferences(SHELL_NAMESPACE, {
  onboardingLater: preference.json(textList, { scope: "project", default: [] }),
});

/**
 * Whether, and how, a person is asked on entering a project.
 *
 * @remarks
 * - `full`: the whole flow, for a person who works in the project and has not been through it or chosen anything.
 * - `new`: only what is new since they went through it: the activities of modules turned on since.
 * - `viewer`: a viewer's reading language, when the project has several and they have none.
 * - `none`: nothing to ask.
 */
export type OnboardingNeed = "full" | "new" | "viewer" | "none";

/**
 * What decides whether a person is asked.
 */
export interface NeedInput {
  /** The person's role in the project. */
  readonly role: Role;
  /** The person's profile in the project. */
  readonly profile: ProjectProfile;
  /** The modules enabled in the project, as the server lists them, in the project's order. */
  readonly modules: readonly ModuleInfo[];
  /** The project's languages. */
  readonly languages: readonly string[];
  /** The person's language focus, or `null`. */
  readonly focus: string | null;
}

/**
 * Decides whether a person entering a project is asked anything.
 *
 * @remarks
 * A person who chose their activities on "How I work here" before ever seeing the flow is not asked again. A person
 * who went through it, or said "Later", is asked again only when a module brings activities they were never offered.
 *
 * @param input - the person, their profile and the project
 * @returns the need
 */
export function onboardingNeed(input: NeedInput): OnboardingNeed {
  const done = input.profile.onboarding.completedAt !== null;
  if (readsOnly(input.role)) {
    return !done && input.languages.length > 1 && input.focus === null ? "viewer" : "none";
  }
  const offered = activityIds(input.modules);
  if (offered.length === 0) {
    return "none";
  }
  if (!done) {
    return input.profile.activities === null ? "full" : "none";
  }
  const asked = new Set(input.profile.onboarding.asked);
  return offered.some((id) => !asked.has(id)) ? "new" : "none";
}

/** The query parameter of a project's onboarding that says the person just created the project. */
export const CREATED_PARAM = "created";

/** The most steps creating a project can take before its onboarding, so a mangled address cannot stretch the count. */
const MOST_STEPS_BEFORE = 9;

/**
 * What the address of a project's onboarding says when the person just created the project.
 */
export interface CreatedEntry {
  /** How many steps creating the project took, so the onboarding's count goes on after them. */
  readonly stepsBefore: number;
}

/**
 * Reads from the address of a project's onboarding whether the person just created the project.
 *
 * @param search - the query of the address
 * @returns the steps creating it took, or `null` when the address does not say the person just created it
 */
export function createdEntryOf(search: URLSearchParams): CreatedEntry | null {
  const raw = search.get(CREATED_PARAM);
  if (raw === null || !/^\d{1,2}$/.test(raw)) {
    return null;
  }
  return { stepsBefore: Math.min(Number(raw), MOST_STEPS_BEFORE) };
}

/**
 * Lists every activity the modules declare.
 *
 * @param modules - the modules, as the server lists them
 * @returns each `<module id>:<activity id>`, in module and declaration order
 */
export function activityIds(modules: readonly ModuleInfo[]): readonly string[] {
  return modules.flatMap((module) => (module.id === null ? [] : (module.activities ?? []).map((activity) => `${module.id ?? ""}:${activity.id}`)));
}

/**
 * Returns the modules a project uses that the server runs, in the project's order.
 *
 * @param projectModules - the project's module ids
 * @param installed - the modules the server lists
 * @returns the active modules
 */
export function enabledInfos(projectModules: readonly string[], installed: readonly ModuleInfo[]): readonly ModuleInfo[] {
  const found: ModuleInfo[] = [];
  for (const id of projectModules) {
    const info = installed.find((candidate) => candidate.id === id && candidate.state === "ACTIVE");
    if (info !== undefined && !found.includes(info)) {
      found.push(info);
    }
  }
  return found;
}

/**
 * Builds what the onboarding rules know of each module: its activities and illustrations from the server, its
 * contributions from its browser definition.
 *
 * @param modules - the active modules in the project's order
 * @param definitions - the loaded browser definitions by module id; a module without one contributes nothing
 * @returns the facts, in the same order
 */
export function moduleFacts(modules: readonly ModuleInfo[], definitions: ReadonlyMap<string, ModuleUiDefinition | null>): readonly OnboardingModuleFacts[] {
  return modules.map((module) => {
    const id = module.id ?? "";
    const definition = definitions.get(id) ?? null;
    return {
      id,
      activities: (module.activities ?? []).map((activity) => ({
        id: activity.id,
        perLanguage: activity.perLanguage,
        inSourceLanguage: activity.inSourceLanguage === true,
        ...(activity.illustration === undefined ? {} : { illustration: activity.illustration }),
      })),
      illustrations: (module.illustrations ?? []).map((illustration) => illustration.name),
      contributions: (definition?.contributions ?? [])
        .filter((contribution) => contribution.slot === ONBOARDING_SLOT)
        .map((contribution) => ({ id: contribution.id, value: contribution.value as OnboardingContribution }))
        // A document preference is how a person looks at one document, set in its view; onboarding never asks it.
        .filter(({ value }) => value.kind !== "question" || value.preference.definition.scope !== "document"),
    };
  });
}

/**
 * Builds what the setup is derived from, with each module's pinned preferences as its questions declare them.
 *
 * @param modules - the active modules in the project's order
 * @param facts - the facts of the same modules
 * @returns the setup modules
 */
export function setupModulesOf(modules: readonly ModuleInfo[], facts: readonly OnboardingModuleFacts[]): readonly SetupModule[] {
  return modules.map((module) => {
    const fact = facts.find((candidate) => candidate.id === module.id);
    return {
      id: module.id ?? "",
      activities: module.activities ?? [],
      documents: module.documents,
      pinned: fact === undefined ? [] : pinnedPreferences(fact),
    };
  });
}

/**
 * Adds texts to a list, each once.
 *
 * @param list - the list
 * @param more - the texts to add
 * @returns the list with them
 */
export function union(list: readonly string[], more: readonly string[]): readonly string[] {
  return [...new Set([...list, ...more])];
}
