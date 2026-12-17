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
 * The hooks that tell a view where it runs: the project and document, the user, the language and the theme.
 *
 * @packageDocumentation
 */

import { useCallback, useMemo } from "react";

import type { CurrentUser, EditorContext, ThemeState, UiLanguage } from "../contracts/context.ts";
import { useBridgeLanguage, useBridgeValue, useHostBridge, useViewScope } from "../host/bridge-helpers.ts";

/**
 * Returns the project and document the view is mounted for.
 *
 * @returns the context; a new object when a name changes
 * @throws Error if called outside a module view
 * @category Context
 */
export function useEditorContext(): EditorContext {
  return useViewScope("useEditorContext").scope.context;
}

/**
 * Returns the signed-in user.
 *
 * @remarks
 * The user is fixed for the lifetime of the host: when another user signs in, the shell mounts its views anew under a
 * new host, so the value never changes while a view is mounted.
 *
 * @returns the user
 * @throws Error if called outside the host's provider
 * @category Context
 */
export function useCurrentUser(): CurrentUser {
  const bridge = useHostBridge("useCurrentUser");
  return useMemo(() => bridge.currentUser(), [bridge]);
}

/**
 * Returns the interface language; the component re-renders when it changes.
 *
 * @example
 * ```ts
 * const language = useLanguage();
 * const name = new Intl.DisplayNames([language], { type: "language" }).of("pt-BR");
 * ```
 *
 * @returns the language
 * @throws Error if called outside the host's provider
 * @category Context
 */
export function useLanguage(): UiLanguage {
  return useBridgeLanguage(useHostBridge("useLanguage"));
}

/**
 * Returns the look the user asked for; the component re-renders when it changes.
 *
 * @returns the theme
 * @throws Error if called outside the host's provider
 * @category Context
 */
export function useTheme(): ThemeState {
  const bridge = useHostBridge("useTheme");
  const subscribe = useCallback((listener: () => void) => bridge.subscribeTheme(listener), [bridge]);
  const read = useCallback(() => bridge.theme(), [bridge]);
  return useBridgeValue(subscribe, read, sameTheme);
}

/**
 * Tells whether two themes are the same, field by field.
 *
 * @param left - one theme
 * @param right - the other theme
 * @returns `true` when every field is equal
 */
function sameTheme(left: ThemeState, right: ThemeState): boolean {
  return (
    left.scheme === right.scheme &&
    left.reducedMotion === right.reducedMotion &&
    left.reducedTransparency === right.reducedTransparency
  );
}
