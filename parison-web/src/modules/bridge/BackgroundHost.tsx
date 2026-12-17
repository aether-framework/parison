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
 * Mounts what modules do in the background through `shell/background@1`, on every page of the shell.
 *
 * @packageDocumentation
 */

import { ContributionOutlet, type BackgroundContribution, type ResolvedContribution } from "@parison/module-sdk";
import { PlaceScope, type PlaceContextValue, type SlotRegistry } from "@parison/module-sdk/host";
import { useCallback, useMemo, useState, useSyncExternalStore, type ReactElement } from "react";

import { getProject, keys } from "@/api/parison";
import type { Project } from "@/api/types";
import { useResource } from "@/data/resource";
import { usePermissionsOf } from "@/modules/bridge/permissions";

/** The shell's background slot in the major this shell offers. */
export const BACKGROUND_SLOT = "shell/background@1";

/** The background work of one project. */
type Work = readonly ResolvedContribution<BackgroundContribution>[];

/** The properties of {@link BackgroundHost}. */
export interface BackgroundHostProps {
  /** The registry of the open project's contributions. */
  readonly registry: SlotRegistry;
}

/**
 * Mounts the background work of every project the person opened since they signed in.
 *
 * @remarks
 * The registry knows only the open project. The work of a project the person left stays mounted as it was last known,
 * so a change still on its way arrives while they are on the start page or in another project.
 *
 * @param props - the registry
 * @returns the work, which shows nothing
 */
export function BackgroundHost({ registry }: BackgroundHostProps): ReactElement {
  const subscribe = useCallback((listener: () => void) => registry.subscribe(listener), [registry]);
  const snapshot = useSyncExternalStore(subscribe, registry.snapshot, registry.snapshot);
  const [projects, setProjects] = useState<ReadonlyMap<string, Work>>(() => new Map());
  const open = snapshot.projectId;
  const work = snapshot.contributions(BACKGROUND_SLOT) as Work;
  // Until every module has loaded, a missing contribution only means that it is not there yet.
  if (open !== null && projects.get(open) !== work && (snapshot.settled || work.length > 0)) {
    setProjects(new Map(projects).set(open, work));
  }
  return (
    <>
      {[...projects].map(([project, contributions]) =>
        contributions.length === 0 ? null : <ProjectBackground key={project} projectId={project} work={contributions} />,
      )}
    </>
  );
}

/** The properties of {@link ProjectBackground}. */
interface ProjectBackgroundProps {
  /** The project. */
  readonly projectId: string;
  /** What its modules do in the background. */
  readonly work: Work;
}

/**
 * Mounts the background work of one project.
 *
 * @param props - the project and the work
 * @returns the work; nothing while the project cannot be read
 */
function ProjectBackground({ projectId, work }: ProjectBackgroundProps): ReactElement | null {
  const project = useResource<Project>(keys.project(projectId), () => getProject(projectId));
  const permissions = usePermissionsOf(projectId);
  const name = project.data?.name;
  const context = useMemo<PlaceContextValue>(() => ({ project: { id: projectId, name: name ?? "" }, permissions }), [projectId, name, permissions]);
  if (name === undefined) {
    return null;
  }
  return (
    <PlaceScope value={context}>
      {work.map((contribution) => (
        <ContributionOutlet key={contribution.key} contribution={contribution} load={contribution.value.load} props={{}} />
      ))}
    </PlaceScope>
  );
}
