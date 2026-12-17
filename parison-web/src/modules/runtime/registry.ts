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
 * The shell's contribution registry: when a project opens, the entries of every module enabled in it are loaded in
 * parallel, and the SDK's slot registry resolves their slots and contributions as they arrive.
 *
 * @packageDocumentation
 */

import {
  createSlotRegistry,
  SHELL_SLOTS,
  type ContributionFailure,
  type RegistryModule,
  type SlotRegistry,
} from "@parison/module-sdk/host";

import type { ModuleInfo } from "../../api/types.ts";
import type { LoadedModule, ModuleSource } from "./loader.ts";
import { sourceOf, type DevSource } from "./sources.ts";

/**
 * A module enabled in the open project, with where its UI comes from.
 */
export interface EnabledModule {
  /** The module as the server lists it. */
  readonly info: ModuleInfo;
  /** Where its UI comes from, or `null` for a module without a UI the shell can load. */
  readonly source: ModuleSource | null;
}

/**
 * What the contribution registry needs from the shell.
 */
export interface ContributionDependencies {
  /**
   * Loads a module's entry; the shell's module loader, which loads each entry once.
   *
   * @param source - where the UI comes from
   * @returns a promise of the loaded module
   */
  readonly load: (source: ModuleSource) => Promise<LoadedModule>;
  /**
   * The clock, in milliseconds since the epoch.
   *
   * @returns the current instant
   */
  readonly now?: () => number;
  /**
   * Called for every failure reported against a contribution.
   *
   * @param failure - the failure
   */
  readonly onFailure?: (failure: ContributionFailure) => void;
}

/**
 * The contributions of the open project.
 */
export interface ProjectContributions {
  /** The slot registry the SDK's slot hooks read. */
  readonly slots: SlotRegistry;
  /**
   * Opens a project, or brings the open one up to date: starts loading the entry of every enabled module whose entry
   * is not loaded yet, and leaves out every module no longer listed at once.
   *
   * @remarks
   * Calling it again with the same project and the same modules changes nothing, so it may run on every render. A
   * module whose entry loaded before keeps its contributions without a gap.
   *
   * @param projectId - the project
   * @param modules - the modules enabled in it
   */
  open(projectId: string, modules: readonly EnabledModule[]): void;
  /**
   * Closes the open project: no module is present any more.
   */
  close(): void;
  /**
   * Subscribes to contributions being switched off after repeated failures.
   *
   * @param listener - called with the failure that switched one off
   * @returns a function that ends the subscription
   */
  subscribeSwitchedOff(listener: (failure: ContributionFailure) => void): () => void;
  /**
   * Returns the UI definition of a module of the open project whose entry has loaded, such as for rendering one of
   * its live demos with its strings.
   *
   * @param moduleId - the module
   * @returns the definition, or `null` while it is not loaded or the module is not enabled
   */
  definition(moduleId: string): LoadedModule["definition"] | null;
}

/**
 * Creates the contribution registry of the shell.
 *
 * @remarks
 * Module ids appear only as data here: the registry treats every module the server lists the same way. A module that
 * the server lists without an id, or that is not active, is left out; a module without a loadable UI is present
 * without slots; one whose entry fails is not present, so its contributions are absent and the registry reports the
 * failure in its snapshot.
 *
 * @param dependencies - the loader, the clock and the failure callback
 * @returns the registry, with no project open
 */
export function createProjectContributions(dependencies: ContributionDependencies): ProjectContributions {
  const switchedOffListeners = new Set<(failure: ContributionFailure) => void>();
  const slots = createSlotRegistry({
    shellSlots: SHELL_SLOTS,
    ...(dependencies.now === undefined ? {} : { now: dependencies.now }),
    ...(dependencies.onFailure === undefined ? {} : { onFailure: dependencies.onFailure }),
    onSwitchedOff(failure) {
      for (const listener of [...switchedOffListeners]) {
        listener(failure);
      }
    },
  });
  const loaded = new Map<string, LoadedModule["definition"]>();
  let projectId: string | null = null;
  let signature: string | null = null;
  let states = new Map<string, RegistryModule>();
  let entries = new Map<string, string>();

  const push = (): void => {
    slots.update(projectId, [...states.values()]);
  };

  const settle = (id: string, entry: string, next: RegistryModule): void => {
    const current = states.get(id);
    if (current === undefined || current.state !== "loading" || entries.get(id) !== entry) {
      return;
    }
    states = new Map(states).set(id, next);
    push();
  };

  return {
    slots,
    open(nextProject, modules) {
      const nextSignature = JSON.stringify([
        nextProject,
        modules.map((module) => [module.info.id, module.info.version, module.info.displayName, module.source?.entry ?? null]),
      ]);
      if (nextSignature === signature) {
        return;
      }
      signature = nextSignature;
      projectId = nextProject;
      const nextStates = new Map<string, RegistryModule>();
      const nextEntries = new Map<string, string>();
      const toLoad: { readonly id: string; readonly source: ModuleSource; readonly base: Omit<RegistryModule, "state"> }[] = [];
      for (const module of modules) {
        const id = module.info.id;
        if (id === null || module.info.state !== "ACTIVE" || nextStates.has(id)) {
          continue;
        }
        const base = { id, version: module.info.version ?? "", displayName: module.info.displayName ?? id };
        const source = module.source;
        if (source === null) {
          nextStates.set(id, { ...base, state: "none" });
          continue;
        }
        const key = loadKey(source);
        nextEntries.set(id, key);
        const known = loaded.get(key);
        const previous = states.get(id);
        if (known !== undefined) {
          nextStates.set(id, { ...base, state: "loaded", definition: known });
        } else if (previous?.state === "loading" && entries.get(id) === key) {
          nextStates.set(id, { ...base, state: "loading" });
        } else {
          nextStates.set(id, { ...base, state: "loading" });
          toLoad.push({ id, source, base });
        }
      }
      states = nextStates;
      entries = nextEntries;
      push();
      for (const { id, source, base } of toLoad) {
        const key = loadKey(source);
        dependencies.load(source).then(
          (module) => {
            loaded.set(key, module.definition);
            settle(id, key, { ...base, state: "loaded", definition: module.definition });
          },
          (error: unknown) => settle(id, key, { ...base, state: "failed", error }),
        );
      }
    },
    close() {
      signature = null;
      projectId = null;
      states = new Map();
      entries = new Map();
      push();
    },
    definition(moduleId) {
      return states.get(moduleId)?.definition ?? null;
    },
    subscribeSwitchedOff(listener) {
      const entry = (failure: ContributionFailure): void => listener(failure);
      switchedOffListeners.add(entry);
      return () => {
        switchedOffListeners.delete(entry);
      };
    },
  };
}

/**
 * Lists the modules enabled in a project, in the order the project enabled them, with where each UI comes from.
 *
 * @remarks
 * A module the project names but the server does not list is not installed and left out; a development override
 * replaces a module's jar UI as it does for its views.
 *
 * @param project - the ids of the modules the project enabled
 * @param installed - the modules the server lists
 * @param development - the development overrides by module id
 * @returns the enabled, installed modules
 */
export function enabledModules(
  project: { readonly modules: readonly string[] },
  installed: readonly ModuleInfo[],
  development: ReadonlyMap<string, DevSource>,
): readonly EnabledModule[] {
  const modules: EnabledModule[] = [];
  for (const id of project.modules) {
    const info = installed.find((candidate) => candidate.id === id);
    if (info !== undefined) {
      modules.push({ info, source: sourceOf(info, development.get(id)) });
    }
  }
  return modules;
}

/**
 * Returns the key under which a module's loaded entry is remembered.
 *
 * @param source - where the UI comes from
 * @returns the module id and the entry URL
 */
function loadKey(source: ModuleSource): string {
  return `${source.id}\n${source.entry}`;
}
