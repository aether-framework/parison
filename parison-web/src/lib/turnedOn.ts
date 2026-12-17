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
 * What turning a module on did in a project, kept by the shell until the person dismisses it.
 *
 * @remarks
 * Turning on the first module of a new project opens the project's onboarding, which unmounts the Modules page that
 * asked. The result must not go with it: the documents the module created and the modules it brought along are told
 * on the onboarding's pages and again, with links, when the person comes back to the Modules page. The shell keeps the
 * result here, per project and module, for as long as the tab lives.
 *
 * @packageDocumentation
 */

import { useCallback, useSyncExternalStore } from "react";

import type { ModulesEnabled } from "../api/types.ts";

/** A kept result and whether it was already shown once. */
export interface TurnedOn {
  /** What the server answered when the module was turned on. */
  readonly result: ModulesEnabled;
  /** Whether a surface already showed it; the first one takes the focus, a later one does not take it again. */
  readonly seen: boolean;
}

/** The kept results by project id, in the order the modules were turned on. */
const kept = new Map<string, readonly TurnedOn[]>();

/** The components to tell about a change. */
const listeners = new Set<() => void>();

/** No result. */
const NONE: readonly TurnedOn[] = Object.freeze([]);

/** Tells every listener that the kept results changed. */
function changed(): void {
  for (const listener of listeners) {
    listener();
  }
}

/**
 * Keeps what turning a module on did, replacing an earlier result of the same module in the project.
 *
 * @param projectId - the project
 * @param result - what the server answered
 */
export function keepTurnedOn(projectId: string, result: ModulesEnabled): void {
  const others = (kept.get(projectId) ?? NONE).filter((each) => each.result.module !== result.module);
  kept.set(projectId, Object.freeze([...others, Object.freeze({ result, seen: false })]));
  changed();
}

/**
 * Marks a kept result as shown, so the next surface that shows it does not take the focus again.
 *
 * @param projectId - the project
 * @param module - the module's id
 */
export function markTurnedOnSeen(projectId: string, module: string): void {
  const list = kept.get(projectId);
  if (list === undefined || !list.some((each) => each.result.module === module && !each.seen)) {
    return;
  }
  kept.set(projectId, Object.freeze(list.map((each) => (each.result.module === module ? Object.freeze({ ...each, seen: true }) : each))));
  changed();
}

/**
 * Forgets a kept result: the person dismissed it, or turns the module on or off again.
 *
 * @param projectId - the project
 * @param module - the module's id
 */
export function dismissTurnedOn(projectId: string, module: string): void {
  const list = kept.get(projectId);
  if (list === undefined || !list.some((each) => each.result.module === module)) {
    return;
  }
  const rest = list.filter((each) => each.result.module !== module);
  if (rest.length === 0) {
    kept.delete(projectId);
  } else {
    kept.set(projectId, Object.freeze(rest));
  }
  changed();
}

/**
 * Forgets every kept result; tests start from nothing with it.
 */
export function forgetAllTurnedOn(): void {
  kept.clear();
  changed();
}

/**
 * Returns what turning modules on did in a project and re-renders when it changes.
 *
 * @example
 * ```tsx
 * const turnedOn = useTurnedOn(projectId);
 * const mine = turnedOn.find((each) => each.result.module === module.id);
 * ```
 *
 * @param projectId - the project
 * @returns the kept results, in the order the modules were turned on
 */
export function useTurnedOn(projectId: string): readonly TurnedOn[] {
  const subscribe = useCallback((listener: () => void): (() => void) => {
    listeners.add(listener);
    return () => {
      listeners.delete(listener);
    };
  }, []);
  const read = useCallback((): readonly TurnedOn[] => kept.get(projectId) ?? NONE, [projectId]);
  return useSyncExternalStore(subscribe, read, read);
}
