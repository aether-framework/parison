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
 * The person's setup in the open project, as the frame reads it.
 *
 * @packageDocumentation
 */

import { useMemo } from "react";

import { getModules, keys } from "@/api/parison";
import { getProfile } from "@/api/profile";
import type { ModuleInfo, Project } from "@/api/types";
import { useResource } from "@/data/resource";
import { deriveSetup, type Setup, type SetupModule } from "@/modules/runtime/setup";
import { profileKey } from "@/routes/project/places/HowIWork";

/**
 * Describes the modules a project enables the way the setup reads them, in the project's order.
 *
 * @param project - the project
 * @param installed - the installed modules
 * @returns the enabled, loaded modules with their activities and queues
 */
export function setupModules(project: Pick<Project, "modules">, installed: readonly ModuleInfo[]): SetupModule[] {
  const modules: SetupModule[] = [];
  for (const id of project.modules) {
    const info = installed.find((candidate) => candidate.id === id && candidate.state === "ACTIVE");
    if (info !== undefined) {
      modules.push({ id, activities: info.activities ?? [], documents: info.documents });
    }
  }
  return modules;
}

/**
 * Returns the person's setup in a project: the areas that open first, the order of work and the language focus.
 *
 * @remarks
 * Derived from the person's profile and the project's modules the same way for every module. While the profile or the
 * module list loads, and when the profile cannot be read, the setup is `null`: everything stays open, as for a person
 * who has not chosen. The profile is the one the "How I work here" page reads and writes, so a change there reaches
 * the frame at once.
 *
 * @param project - the project
 * @returns the setup, or `null` while it is not known
 */
export function usePersonSetup(project: Project): Setup | null {
  const profile = useResource(profileKey(project.id), () => getProfile(project.id));
  const modules = useResource(keys.modules, getModules);
  return useMemo(
    () => (profile.data === undefined || modules.data === undefined ? null : deriveSetup(profile.data, setupModules(project, modules.data))),
    [profile.data, modules.data, project],
  );
}
