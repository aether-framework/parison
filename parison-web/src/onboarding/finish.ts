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
 * Storing what a person said in onboarding and running the modules' setups, in the order that leaves the project set
 * up when the person lands: answers first, then setups, then the profile that says the flow is done.
 *
 * @packageDocumentation
 */

import { SHELL_NAMESPACE, type OnboardingKnown, type OnboardingSetup, type PreferenceRef } from "@parison/module-sdk";

import type { ProjectProfile } from "../api/profile.ts";

/** How long a setup may take, as every contribution's data provider. */
export const SETUP_TIMEOUT_MS = 5000;

/**
 * The requests finishing makes, so a test can stand in for the server.
 */
export interface FinishRequests {
  /**
   * Merges keys into one namespace of the person's preferences.
   *
   * @param projectId - the project, or `null` for every project
   * @param namespace - the namespace
   * @param patch - the keys to set, `null` for those to remove
   * @param module - who writes: the namespace, or `shell`
   * @returns the namespace after the change
   */
  readonly patchPreferences: (projectId: string | null, namespace: string, patch: Readonly<Record<string, unknown>>, module: string) => Promise<unknown>;
  /**
   * Changes the person's profile.
   *
   * @param projectId - the project
   * @param change - the activities and the onboarding state
   * @returns the profile after it
   */
  readonly updateProfile: (
    projectId: string,
    change: { readonly activities?: readonly string[]; readonly onboarding: { readonly completed: boolean; readonly asked: readonly string[]; readonly askedModules: readonly string[] } },
  ) => Promise<ProjectProfile>;
}

/**
 * One answer to a module's question.
 */
export interface FinishAnswer {
  /** The preference it is stored in. */
  readonly ref: PreferenceRef<unknown>;
  /** The answer, parsed by the preference before it is stored. */
  readonly value: unknown;
}

/**
 * Everything the person said and what follows from it.
 */
export interface FinishInput {
  /** The project. */
  readonly projectId: string;
  /** The person's profile as it was before. */
  readonly profile: ProjectProfile;
  /** The activities after the flow; `null` to leave them unchosen. */
  readonly activities: readonly string[] | null;
  /** Every activity the flow offered. */
  readonly offered: readonly string[];
  /** The modules whose questions the flow showed. */
  readonly askedModules: readonly string[];
  /** The language focus to store, or `null` to leave it. */
  readonly language: string | null;
  /** The answers to the questions shown. */
  readonly answers: readonly FinishAnswer[];
  /** The setups to run, with their keys. */
  readonly setups: readonly { readonly key: string; readonly setup: OnboardingSetup }[];
  /** What the setups may read, or `null` to run none. */
  readonly known: OnboardingKnown | null;
  /** What the person left for later. */
  readonly later: readonly string[];
  /**
   * The documents the answers pin, which the explorer lists above the tree; added to those the person pinned before.
   *
   * @defaultValue none
   */
  readonly pins?: readonly string[];
}

/**
 * How one setup ended.
 */
export interface SetupEnd {
  /** The setup's key. */
  readonly key: string;
  /** `done`, `failed` when it threw, `timed-out` after five seconds. */
  readonly outcome: "done" | "failed" | "timed-out";
}

/**
 * Returns the shell's pins once the flow is done: those the person pinned before, then the documents the answers pin,
 * each once.
 *
 * @example
 * ```ts
 * pinsAfter(profile, ["harbor"]); // ["cave", "harbor"] when the person had pinned "cave" in the explorer
 * ```
 *
 * @param profile - the person's profile before the flow
 * @param pins - the documents the answers pin
 * @returns the document ids in the order the explorer lists them
 */
export function pinsAfter(profile: Pick<ProjectProfile, "preferences">, pins: readonly string[]): readonly string[] {
  const before = profile.preferences[SHELL_NAMESPACE]?.["pins"];
  const kept = Array.isArray(before) ? before.filter((id): id is string => typeof id === "string") : [];
  return [...new Set([...kept, ...pins])];
}

/**
 * Stores the answers, runs the setups and marks the flow done.
 *
 * @remarks
 * Answers are parsed by their preference and stored in their module's namespace, one request per namespace and scope.
 * The language becomes the shell's language focus, and the documents the answers pin join the shell's pins. Each setup
 * has five seconds and fails alone; a setup may change only its own module's preferences. Last, the profile takes the activities and the flow's state, so a person whose answers
 * could not all be stored is not marked as set up.
 *
 * @param input - what the person said
 * @param requests - the requests to make
 * @returns the profile after the flow, and how each setup ended
 * @throws ApiError when an answer or the profile cannot be stored
 */
export async function finishOnboarding(input: FinishInput, requests: FinishRequests): Promise<{ readonly profile: ProjectProfile; readonly setups: readonly SetupEnd[] }> {
  const patches = new Map<string, { readonly projectId: string | null; readonly namespace: string; readonly patch: Record<string, unknown> }>();
  const patchOf = (projectId: string | null, namespace: string): Record<string, unknown> => {
    const key = `${projectId ?? ""}\n${namespace}`;
    let entry = patches.get(key);
    if (entry === undefined) {
      entry = { projectId, namespace, patch: {} };
      patches.set(key, entry);
    }
    return entry.patch;
  };
  for (const answer of input.answers) {
    let parsed: unknown;
    try {
      parsed = answer.ref.definition.parse(answer.value);
    } catch {
      parsed = undefined;
    }
    // A document preference is how a person looks at one document; onboarding never asks it.
    if (parsed !== undefined && answer.ref.definition.scope !== "document") {
      patchOf(answer.ref.definition.scope === "person" ? null : input.projectId, answer.ref.namespace)[answer.ref.key] = parsed;
    }
  }
  const shell = patchOf(input.projectId, SHELL_NAMESPACE);
  if (input.language !== null) {
    shell["language"] = input.language;
  }
  shell["onboardingLater"] = input.later.length === 0 ? null : [...input.later];
  if (input.pins !== undefined && input.pins.length > 0) {
    shell["pins"] = pinsAfter(input.profile, input.pins);
  }
  for (const { projectId, namespace, patch } of patches.values()) {
    if (Object.keys(patch).length > 0) {
      await requests.patchPreferences(projectId, namespace, patch, namespace);
    }
  }
  const setups: SetupEnd[] = [];
  if (input.known !== null) {
    for (const { key, setup } of input.setups) {
      const module = key.slice(0, key.indexOf(":"));
      // Once its time is up, a setup writes nothing more: the person has landed and the profile says what is set.
      let ended = false;
      const outcome = await withTimeout(
        Promise.resolve().then(() =>
          setup.run({
            known: input.known as OnboardingKnown,
            setPreference: async <T>(ref: PreferenceRef<T>, value: T): Promise<void> => {
              if (ended) {
                throw new Error(`The setup ${key} has ended, after five seconds at most, and can no longer change preferences.`);
              }
              if (ref.definition.scope === "document") {
                throw new Error(`The setup ${key} cannot change the document preference ${ref.key}; a document preference belongs to a view of the document.`);
              }
              if (ref.namespace !== module) {
                throw new Error(`The setup ${key} cannot change the preference ${ref.key} of ${ref.namespace}; a setup changes only its own module's preferences.`);
              }
              await requests.patchPreferences(ref.definition.scope === "person" ? null : input.projectId, ref.namespace, { [ref.key]: value }, module);
            },
          }),
        ),
      );
      ended = true;
      if (outcome !== "done") {
        console.error(`[module ${module}] The onboarding setup ${key} ${outcome === "failed" ? "failed" : "took longer than five seconds"}.`);
      }
      setups.push({ key, outcome });
    }
  }
  const asked = [...new Set([...input.profile.onboarding.asked, ...input.offered])];
  const askedModules = [...new Set([...input.profile.onboarding.askedModules, ...input.askedModules])];
  const profile = await requests.updateProfile(input.projectId, {
    ...(input.activities === null ? {} : { activities: input.activities }),
    onboarding: { completed: true, asked, askedModules },
  });
  return { profile, setups };
}

/**
 * Waits for a promise for at most {@link SETUP_TIMEOUT_MS}.
 *
 * @param promise - the promise
 * @returns how it ended
 */
async function withTimeout(promise: Promise<unknown>): Promise<SetupEnd["outcome"]> {
  let timer: ReturnType<typeof setTimeout> | undefined;
  const timeout = new Promise<"timed-out">((resolve) => {
    timer = setTimeout(() => resolve("timed-out"), SETUP_TIMEOUT_MS);
  });
  try {
    return await Promise.race([promise.then(() => "done" as const), timeout]);
  } catch {
    return "failed";
  } finally {
    clearTimeout(timer);
  }
}
