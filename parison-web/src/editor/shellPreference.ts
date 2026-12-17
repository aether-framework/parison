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
 * The shell's own preferences of a person in a project, as the explorer keeps them: the lens and the pinned
 * documents. They are stored on the server, so they follow the person to another device.
 *
 * @packageDocumentation
 */

import { useCallback, useSyncExternalStore } from "react";

import { moduleRuntime } from "@/modules/runtime/runtime";
import { SHELL_NAMESPACE } from "@/modules/bridge/profileState";

/** The shell preference that holds the explorer's lens in a project. */
export const LENS_KEY = "explorerLens";

/** The shell preference that holds the pinned document ids in a project, in the order they were pinned. */
export const PINS_KEY = "pins";

/** Nothing stored. */
const NOTHING: Readonly<Record<string, unknown>> = Object.freeze({});

/**
 * Returns one of the shell's preferences of the person in a project and a function that changes it; the component
 * re-renders when it changes, also from another tab or device.
 *
 * @remarks
 * The value is read through the module runtime's bridge, which caches the person's preferences, writes changes a
 * moment later and rereads them when the window regains focus. A bridge that does not keep preferences (a test's)
 * reads as nothing stored and ignores changes.
 *
 * @example
 * ```ts
 * const [lens, setLens] = useShellPreference(project.id, LENS_KEY);
 * setLens("type");
 * ```
 *
 * @param projectId - the project
 * @param key - the preference key in the shell's namespace
 * @returns the stored value, `undefined` when nothing is stored, and the function that stores a new one (`undefined`
 *   removes it)
 */
export function useShellPreference(projectId: string, key: string): [unknown, (value: unknown) => void] {
  const bridge = moduleRuntime().bridge as Partial<ReturnType<typeof moduleRuntime>["bridge"]>;
  const subscribe = useCallback(
    (listener: () => void) => bridge.subscribePreferences?.(projectId, listener) ?? (() => undefined),
    [bridge, projectId],
  );
  const read = useCallback(() => bridge.preferences?.(projectId, SHELL_NAMESPACE) ?? NOTHING, [bridge, projectId]);
  const values = useSyncExternalStore(subscribe, read, read);
  const set = useCallback(
    (value: unknown) => bridge.setPreference?.(projectId, SHELL_NAMESPACE, key, value, null),
    [bridge, projectId, key],
  );
  return [values[key], set];
}

/**
 * Reads a list of document ids from a stored preference, dropping anything that is not one.
 *
 * @param value - the stored value
 * @returns the ids, each once, in their stored order
 */
export function idList(value: unknown): string[] {
  if (!Array.isArray(value)) {
    return [];
  }
  return [...new Set(value.filter((id): id is string => typeof id === "string" && id !== ""))];
}
