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
 * The gate in front of a project's frame: whether a person entering the project is first asked who they are there.
 *
 * @packageDocumentation
 */

import { getModules, getProject, keys } from "../api/parison.ts";
import { getLanguages, getProfile, profileKeys } from "../api/profile.ts";
import { peekResource, setResource, useResource } from "../data/resource.ts";
import { readsOnly } from "../api/types.ts";
import { enabledInfos, onboardingNeed } from "./plan.ts";

/**
 * The cache key that remembers, until the person signs out, that the gate lets them into a project unasked.
 *
 * @param projectId - the project
 * @returns the key
 */
function enteredKey(projectId: string): string {
  return `onboarding:entered:${projectId}`;
}

/**
 * Lets a person into a project without asking them again until they sign out, after their onboarding could not be
 * stored: onboarding never stands between a person and their project, and the start page asks again later.
 *
 * @param projectId - the project
 */
export function enterWithoutAsking(projectId: string): void {
  setResource(enteredKey(projectId), true);
}

/**
 * Tells whether the gate lets a person into a project unasked, see {@link enterWithoutAsking}.
 *
 * @param projectId - the project
 * @returns whether it does
 */
export function enteredWithoutAsking(projectId: string): boolean {
  return peekResource<boolean>(enteredKey(projectId)).data === true;
}

/**
 * What the gate decides: wait while it cannot tell, ask the person first, or let them into the frame.
 */
export type OnboardingGate = "wait" | "ask" | "enter";

/**
 * Decides whether a person entering a project goes through its onboarding first.
 *
 * @remarks
 * The gate reads only what the server says: the project, the modules it uses, the person's profile, and for a viewer
 * the project's languages. It waits only the first time, while none of it is known; once it was read, later visits in
 * the same session decide at once. When something cannot be read, the person enters the frame: onboarding never
 * stands between a person and their project.
 *
 * @param projectId - the project in the address, or `undefined` outside a project
 * @param active - whether a person is signed in and the address is one the gate guards
 * @returns the decision
 */
export function useOnboardingGate(projectId: string | undefined, active: boolean): OnboardingGate {
  const id = active ? projectId : undefined;
  const project = useResource(id === undefined ? null : keys.project(id), () => getProject(id ?? ""));
  const installed = useResource(id === undefined ? null : keys.modules, getModules);
  const profile = useResource(id === undefined ? null : profileKeys.profile(id), () => getProfile(id ?? ""));
  const viewer = project.data !== undefined && readsOnly(project.data.role);
  const languages = useResource(id === undefined || !viewer ? null : profileKeys.languages(id), () => getLanguages(id ?? ""));
  if (id === undefined || enteredWithoutAsking(id)) {
    return "enter";
  }
  if (project.status === "error" || installed.status === "error" || profile.status === "error" || languages.status === "error") {
    return "enter";
  }
  if (project.data === undefined || installed.data === undefined || profile.data === undefined || (viewer && languages.data === undefined)) {
    return "wait";
  }
  if (project.data.id !== id) {
    return "wait";
  }
  const focus = profile.data.preferences["shell"]?.["language"];
  const need = onboardingNeed({
    role: project.data.role,
    profile: profile.data,
    modules: enabledInfos(project.data.modules, installed.data),
    languages: languages.data?.languages.languages ?? [],
    focus: typeof focus === "string" && focus.length > 0 ? focus : null,
  });
  return need === "none" ? "enter" : "ask";
}
