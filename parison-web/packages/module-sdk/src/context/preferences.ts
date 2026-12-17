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
 * A module's preferences: what a person told the module about how they work, kept per person by the shell.
 *
 * @packageDocumentation
 */

import { useCallback, useContext, useMemo } from "react";

import type { PreferenceControl, PreferenceDefinition, PreferenceRef, PreferenceScope, PreferenceValues } from "../contracts/context.ts";
import { MODULE_ID_PATTERN } from "../contracts/module.ts";
import { useActingModule, useBridgeValue, useHostBridge, ViewScopeContext } from "../host/bridge-helpers.ts";

/**
 * The namespace of the shell's own preferences.
 *
 * @category Context
 */
export const SHELL_NAMESPACE = "shell";

/**
 * The shape of a preference key: a letter, then letters, digits, `_` or `-`, at most 64 characters.
 *
 * @category Context
 */
export const PREFERENCE_KEY_PATTERN = /^[A-Za-z][A-Za-z0-9_-]{0,63}$/;

/**
 * Returns the scope the host bridge keeps a person's preferences of one document under: the project id and the
 * document id, joined by a slash.
 *
 * @example
 * ```ts
 * const scope = documentPreferenceScope(project.id, document.id);
 * const values = bridge.preferences(scope, "acme.tilemap");
 * ```
 *
 * @param projectId - the document's project
 * @param documentId - the document
 * @returns the scope
 * @category Context
 */
export function documentPreferenceScope(projectId: string, documentId: string): string {
  return `${projectId}/${documentId}`;
}

/**
 * Reads a scope of the host bridge's preferences that names one document.
 *
 * @param scope - the scope: a project id, `null` for every project, or one from {@link documentPreferenceScope}
 * @returns the project and the document, or `null` for a scope that names none
 * @category Context
 */
export function readDocumentPreferenceScope(scope: string | null): { readonly projectId: string; readonly documentId: string } | null {
  const slash = scope === null ? -1 : scope.indexOf("/");
  if (scope === null || slash <= 0 || slash === scope.length - 1) {
    return null;
  }
  return { projectId: scope.slice(0, slash), documentId: scope.slice(slash + 1) };
}

/**
 * The shape of a BCP 47 language tag the shell accepts as a language focus.
 */
const LANGUAGE_TAG = /^[A-Za-z]{2,3}(?:-[A-Za-z0-9]{1,8})*$/;

/**
 * What every preference helper takes besides its values.
 *
 * @typeParam T - the value
 * @category Context
 */
export interface PreferenceOptions<T> {
  /** Where the preference applies. */
  readonly scope: PreferenceScope;
  /** The value while the person has not chosen; each helper has its own default default. */
  readonly default?: T;
  /** A key in the module's messages: the name on "How I work here"; without it the page leaves the preference out. */
  readonly label?: string;
  /** A key in the module's messages: one supporting line under the label. */
  readonly description?: string;
  /** How "How I work here" renders it; each helper picks the fitting control, `none` keeps it out. */
  readonly control?: PreferenceControl;
}

/**
 * Builds a definition from the helper's parts.
 *
 * @typeParam T - the value
 * @param parse - reads a stored value
 * @param fallback - the helper's default
 * @param control - the helper's control
 * @param options - the module's options
 * @param choices - the values to offer, for `choice`
 * @returns the frozen definition
 */
function definition<T>(
  parse: (raw: unknown) => T | undefined,
  fallback: T,
  control: PreferenceControl,
  options: PreferenceOptions<T>,
  choices?: readonly { readonly value: string; readonly label: string }[],
): PreferenceDefinition<T> {
  if (options.scope === "document" && (options.label !== undefined || (options.control !== undefined && options.control !== "none"))) {
    throw new Error("A document preference is the view's own and never shows on How I work here; leave out its label and control.");
  }
  return Object.freeze({
    scope: options.scope,
    default: options.default === undefined ? fallback : options.default,
    parse,
    label: options.label,
    description: options.description,
    control: options.control ?? control,
    options: choices === undefined ? undefined : Object.freeze(choices.map((choice) => Object.freeze({ ...choice }))),
  });
}

/**
 * Helpers for the common shapes of preferences; each reads stored data defensively, so a value of another shape reads
 * as the default.
 *
 * @example
 * ```ts
 * // A map editor remembers which maps are the person's and whether the grid shows.
 * export const preferences = definePreferences("acme.tilemap", {
 *   myMaps: preference.documents({ scope: "project", label: "prefs.myMaps" }),
 *   grid: preference.boolean({ scope: "person", default: true, label: "prefs.grid" }),
 *   style: preference.choice(["pixel", "painted"], { scope: "person", label: "prefs.style", labels: { pixel: "prefs.pixel", painted: "prefs.painted" } }),
 * });
 * ```
 *
 * @category Context
 */
export const preference = Object.freeze({
  /**
   * A switch.
   *
   * @param options - where it applies, its default (`false`) and its words
   * @returns the definition
   */
  boolean(options: PreferenceOptions<boolean>): PreferenceDefinition<boolean> {
    return definition((raw) => (typeof raw === "boolean" ? raw : undefined), false, "boolean", options);
  },
  /**
   * One of a few values, or `null` while the person has not chosen.
   *
   * @typeParam T - the values
   * @param values - the values to offer
   * @param options - where it applies, its default (`null`), its words, and `labels`, a key in the module's messages
   *   for each value's words
   * @returns the definition
   */
  choice<T extends string>(
    values: readonly T[],
    options: PreferenceOptions<T | null> & { readonly labels?: Readonly<Partial<Record<T, string>>> },
  ): PreferenceDefinition<T | null> {
    const allowed = new Set<string>(values);
    return definition(
      (raw) => (typeof raw === "string" && allowed.has(raw) ? (raw as T) : undefined),
      null,
      "choice",
      options,
      values.map((value) => ({ value, label: options.labels?.[value] ?? value })),
    );
  },
  /**
   * A list of documents of the project, such as "my maps"; the value is an array of document ids.
   *
   * @param options - where it applies, its default (none), and its words
   * @returns the definition
   */
  documents(options: PreferenceOptions<readonly string[]>): PreferenceDefinition<readonly string[]> {
    return definition(
      (raw) => (Array.isArray(raw) && raw.every((id) => typeof id === "string") ? Object.freeze([...raw] as string[]) : undefined),
      Object.freeze([]),
      "documents",
      options,
    );
  },
  /**
   * One language, as a BCP 47 tag, or `null` while the person has not chosen.
   *
   * @param options - where it applies, its default (`null`), and its words
   * @returns the definition
   */
  language(options: PreferenceOptions<string | null>): PreferenceDefinition<string | null> {
    return definition((raw) => (typeof raw === "string" && LANGUAGE_TAG.test(raw) ? raw : undefined), null, "language", options);
  },
  /**
   * Any JSON value the module reads itself; "How I work here" shows it only with an explicit `control`.
   *
   * @typeParam T - the value
   * @param parse - reads a stored value; `undefined` for one it does not understand
   * @param options - where it applies, its default (required), and its words
   * @returns the definition
   */
  json<T>(parse: (raw: unknown) => T | undefined, options: PreferenceOptions<T> & { readonly default: T }): PreferenceDefinition<T> {
    return definition(parse, options.default, "none", options);
  },
});

/**
 * The refs {@link definePreferences} returns, one per definition, typed by its value.
 *
 * @typeParam D - the definitions by key
 * @category Context
 */
export type PreferenceRefs<D extends Readonly<Record<string, PreferenceDefinition<unknown>>>> = {
  readonly [K in keyof D]: PreferenceRef<D[K] extends PreferenceDefinition<infer T> ? T : never>;
};

/**
 * Declares a module's preferences; the module id is their namespace.
 *
 * @remarks
 * List the result as `preferences` in `defineModule`, so the shell can show the labeled ones on the person's "How I work
 * here" page before any view mounts. Read and change a preference with {@link usePreference}. Keep preferences small:
 * a module's preferences hold at most 16 KiB per scope, and what a team shares belongs in a document, not here.
 *
 * @example
 * ```ts
 * export const preferences = definePreferences("acme.dialogue", {
 *   characters: preference.json((raw) => (Array.isArray(raw) ? raw.filter((id): id is string => typeof id === "string") : undefined), {
 *     scope: "project",
 *     default: [],
 *     label: "prefs.characters",
 *   }),
 * });
 * ```
 *
 * @typeParam D - the definitions by key
 * @param module - the module id
 * @param definitions - the definitions by key; each key a letter followed by letters, digits, `_` or `-`
 * @returns one frozen ref per definition
 * @throws Error if the module id or a key is malformed
 * @category Context
 */
export function definePreferences<D extends Readonly<Record<string, PreferenceDefinition<unknown>>>>(
  module: string,
  definitions: D,
): PreferenceRefs<D> {
  if (module !== SHELL_NAMESPACE && !MODULE_ID_PATTERN.test(module)) {
    throw new Error(`definePreferences needs a module id such as acme.tilemap; "${module}" is none.`);
  }
  const refs: Record<string, PreferenceRef<unknown>> = {};
  for (const [key, value] of Object.entries(definitions)) {
    if (!PREFERENCE_KEY_PATTERN.test(key)) {
      throw new Error(`The preference key "${key}" of ${module} is malformed; use a letter, then letters, digits, _ or -.`);
    }
    refs[key] = Object.freeze({ namespace: module, key, definition: value });
  }
  return Object.freeze(refs) as PreferenceRefs<D>;
}

/**
 * The shell's own preferences: the person's language focus in a project.
 *
 * @remarks
 * Modules read the language focus with `useWorkingLanguage`, which wraps `SHELL_PREFERENCES.language`.
 *
 * @category Context
 */
export const SHELL_PREFERENCES = definePreferences(SHELL_NAMESPACE, {
  language: preference.language({ scope: "project", control: "language" }),
});

/**
 * Reads a preference from stored values.
 *
 * @typeParam T - the value
 * @param values - the namespace's stored values
 * @param ref - the preference
 * @returns the parsed value, or the default when nothing is stored or it does not parse
 * @category Context
 */
export function readPreference<T>(values: PreferenceValues, ref: PreferenceRef<T>): T {
  const raw = values[ref.key];
  if (raw === undefined) {
    return ref.definition.default;
  }
  let parsed: T | undefined;
  try {
    parsed = ref.definition.parse(raw);
  } catch {
    parsed = undefined;
  }
  return parsed === undefined ? ref.definition.default : parsed;
}

/**
 * Returns the scope of the host bridge a preference is kept under.
 *
 * @param ref - the preference
 * @param context - the view's context, or `null` outside a module view
 * @param projectId - the project the caller passed, if any
 * @returns `null` for every project, the project id, or the document's scope
 * @throws Error if a `project` preference has no project, or a `document` preference is read outside a document view
 */
function preferenceScopeOf(
  ref: PreferenceRef<unknown>,
  context: { readonly project: { readonly id: string }; readonly document: { readonly id: string } } | null,
  projectId: string | undefined,
): string | null {
  switch (ref.definition.scope) {
    case "person":
      return null;
    case "document":
      if (context === null) {
        throw new Error(`usePreference reads the document preference ${ref.namespace}.${ref.key} only in the view of a document.`);
      }
      return documentPreferenceScope(context.project.id, context.document.id);
    default: {
      const project = projectId ?? context?.project.id;
      if (project === undefined) {
        throw new Error(`usePreference needs a project for ${ref.namespace}.${ref.key}: call it in a module view, or pass the project's id.`);
      }
      return project;
    }
  }
}

/**
 * Returns the value of a preference and a function that changes it; the component re-renders when it changes, also
 * when another tab or device changed it, which arrives when the window regains focus.
 *
 * @remarks
 * Project preferences are those of the view's project; the shell's own screens outside a view pass the project's id.
 * Document preferences are those of the document the view is mounted for, and work only in a view. A
 * module changes only its own preferences: the setter throws when the calling module is another one than the
 * preference's namespace. The shell writes on the person's behalf, on its "How I work here" page. A change applies at
 * once and reaches the server shortly after; if the server refuses it, for example over the 16 KiB limit, the shell
 * tells the person and the stored value comes back.
 *
 * @example
 * ```ts
 * const [myMaps, setMyMaps] = usePreference(preferences.myMaps);
 * const pinned = maps.filter((map) => myMaps.includes(map.id));
 * const pin = (id: string) => setMyMaps([...myMaps, id]);
 * ```
 *
 * @typeParam T - the value
 * @param ref - the preference, from {@link definePreferences}
 * @param projectId - the project of a `project` preference, needed only outside a module view
 * @returns the value and its stable setter
 * @throws Error if called outside the host's provider, or for a `project` preference outside a module view without
 *   `projectId`
 *
 * @category Context
 */
export function usePreference<T>(ref: PreferenceRef<T>, projectId?: string): readonly [T, (next: T) => void] {
  const bridge = useHostBridge("usePreference");
  const scope = useContext(ViewScopeContext);
  const acting = useActingModule();
  const project = preferenceScopeOf(ref, scope?.context ?? null, projectId);
  const subscribe = useCallback((listener: () => void) => bridge.subscribePreferences(project, listener), [bridge, project]);
  const read = useCallback(() => bridge.preferences(project, ref.namespace), [bridge, project, ref.namespace]);
  const values = useBridgeValue(subscribe, read, Object.is);
  const value = useMemo(() => readPreference(values, ref), [values, ref]);
  const set = useCallback(
    (next: T) => {
      if (acting !== null && acting !== ref.namespace) {
        throw new Error(`The module ${acting} cannot change the preference ${ref.key} of ${ref.namespace}; a module changes only its own preferences.`);
      }
      bridge.setPreference(project, ref.namespace, ref.key, next, acting);
    },
    [acting, bridge, project, ref.key, ref.namespace],
  );
  return useMemo(() => [value, set] as const, [value, set]);
}
