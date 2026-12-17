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
 * Provided components: a component a module offers for other modules to embed, such as a map stage or a location
 * field, built on a slot that only its owner fills.
 *
 * @packageDocumentation
 */

import { type ComponentType, createElement, Fragment, type ReactElement, type ReactNode, useMemo, useState } from "react";

import type { Contribution, SlotDefinition, SlotId, SlotTypes } from "../contracts/slots.ts";
import { useActingModule } from "../host/bridge-helpers.ts";
import { contribute, ContributionOutlet, defineSlot, useSlot } from "./slots.ts";

/**
 * What a provided component's slot holds: the loader of the component.
 *
 * @remarks
 * Declare the slot's type with it in the owner's types-only package, so embedders know the component's properties.
 *
 * @example
 * ```ts
 * declare module "@parison/module-sdk" {
 *   interface SlotTypes {
 *     "core.map/stage@1": ProvidedComponent<MapStageProps>;
 *   }
 * }
 * ```
 *
 * @typeParam P - the component's properties
 * @category Contributions
 */
export interface ProvidedComponent<P extends object> {
  /**
   * Loads the component; called once, when an embedder first renders it.
   *
   * @returns the component
   */
  readonly load: () => Promise<ComponentType<P>>;
}

/**
 * The properties of the component a provided-component slot holds, or `never` for a slot that holds something else.
 *
 * @typeParam K - the slot id
 * @category Contributions
 */
export type ProvidedProps<K extends SlotId> = SlotTypes[K] extends ProvidedComponent<infer P> ? P : never;

/**
 * The id under which the owner fills its provided component's slot.
 *
 * @category Contributions
 */
export const PROVIDED_CONTRIBUTION_ID = "provided";

/**
 * Declares a provided component: a slot only the declaring module fills, with exactly one component that other
 * modules embed; list the result in the module's `slots`.
 *
 * @remarks
 * The slot is `internal` with `cardinality: "one"`, so another module's contribution is refused with a reason. Fill it
 * with {@link provideComponent} in the same module's `contributions`.
 *
 * @example
 * ```ts
 * export const STAGE = defineProvidedComponent("core.map/stage@1");
 * defineModule({ id: "core.map", slots: [STAGE], contributions: [provideComponent("core.map/stage@1", loadStage)], … });
 * ```
 *
 * @typeParam K - the slot id
 * @param id - the slot id, `<owner>/<name>@<major>`
 * @returns the slot definition
 * @throws Error if `id` is not a slot id
 * @category Contributions
 */
export function defineProvidedComponent<K extends SlotId>(id: K): SlotDefinition<K> {
  return defineSlot(id, { cardinality: "one", internal: true });
}

/**
 * Fills the owner's provided-component slot with its component; list the result in the module's `contributions`.
 *
 * @example
 * ```ts
 * provideComponent("core.map/stage@1", async () => (await import("./embed/MapStageEmbed.tsx")).MapStageEmbed);
 * ```
 *
 * @typeParam K - the slot id
 * @param slot - the slot id, declared with {@link defineProvidedComponent}
 * @param load - loads the component; keep it behind a dynamic import so its code loads only when embedded
 * @returns the contribution
 * @throws Error if `slot` is not a slot id
 * @category Contributions
 */
export function provideComponent<K extends SlotId>(slot: K, load: () => Promise<ComponentType<ProvidedProps<K>>>): Contribution<K> {
  const value: ProvidedComponent<ProvidedProps<K>> = { load };
  return contribute(slot, PROVIDED_CONTRIBUTION_ID, value as unknown as SlotTypes[K]);
}

/**
 * The properties of {@link ProvidedOutlet}.
 *
 * @typeParam K - the slot id
 * @category Contributions
 */
export interface ProvidedOutletProps<K extends SlotId> {
  /** The provided component's slot id, major included. */
  readonly slot: K;
  /** The properties for the owner's component. */
  readonly props: ProvidedProps<K>;
  /**
   * Shown while the owner's module is not present in the project: not installed, not loaded, or turned off.
   *
   * @defaultValue nothing
   */
  readonly absent?: ReactNode;
  /**
   * Shown while the component loads.
   *
   * @defaultValue nothing
   */
  readonly loading?: ReactNode;
  /**
   * Shown when the component cannot be loaded or throws.
   *
   * @defaultValue nothing
   */
  readonly fallback?: ReactNode;
}

/** A function among the properties of a provided component. */
type Callback = (...args: never[]) => unknown;

/**
 * Tells whether a value is a promise or another thenable.
 *
 * @param value - the value
 * @returns `true` for a thenable
 */
function isThenable(value: unknown): value is PromiseLike<unknown> {
  return (typeof value === "object" || typeof value === "function") && value !== null && typeof (value as { then?: unknown }).then === "function";
}

/**
 * Tells whether a property is a callback to guard: a function that is neither a class nor, by React's naming, a
 * component, whose errors belong to React's boundaries.
 *
 * @param value - the property
 * @returns `true` for a callback
 */
function isCallback(value: unknown): value is Callback {
  if (typeof value !== "function") {
    return false;
  }
  if (/^class[\s{]/.test(Function.prototype.toString.call(value))) {
    return false;
  }
  const name = (value as { displayName?: unknown }).displayName ?? value.name;
  return !(typeof name === "string" && /^[A-Z]/.test(name));
}

/**
 * Renders another module's provided component with the given properties, or `absent` while that module is not
 * present.
 *
 * @remarks
 * The provided component runs in its owner's scope, as any contribution does: it reads the owner's documents with the
 * owner's hooks, uses the owner's strings and styles, and fails inside its own boundary, showing `fallback`. The
 * embedder only passes properties; it never touches the owner's documents.
 *
 * **Callbacks stay the embedder's.** Every function among the properties, such as `onPick` or a `drawLive` painter,
 * is wrapped so that an error it throws, or a promise it returns that rejects, is reported against the embedding
 * module and the call returns `undefined` (or a promise of it), instead of tripping the owner's boundary and switching
 * its component off. The wrapper keeps its identity as long as the function passed does, so memoized callbacks stay
 * memoized. Not wrapped: classes, functions named like components (a capital first letter, such as a `Marker`
 * passed to render), whose errors belong to React's boundaries, a suspension thrown for React, and functions nested
 * inside objects or arrays. A failure goes to the console under the embedding module's id, once per function, so a
 * drawing called on every frame that keeps failing is told once.
 *
 * To know whether the owner is present before rendering, use `useModule` with the owner's id.
 *
 * @example
 * ```tsx
 * <ProvidedOutlet
 *   slot="core.map/stage@1"
 *   props={{ map: scene.map, interactive: "pan", label: t("sceneStage"), onPick: setSpot }}
 *   absent={<p>{t("needsMapModule")}</p>}
 *   fallback={t("mapUnavailable")}
 * />
 * ```
 *
 * @typeParam K - the slot id
 * @param props - the slot, the properties for the owner's component, and what to show when it is absent, loading or
 *   failed
 * @returns the outlet
 * @category Contributions
 */
export function ProvidedOutlet<K extends SlotId>({ slot, props, absent = null, loading = null, fallback = null }: ProvidedOutletProps<K>): ReactElement {
  const contributions = useSlot(slot);
  const caller = useActingModule() ?? "the embedding module";
  const owner = slot.split("/")[0];
  const provided = contributions.find((contribution) => contribution.id === PROVIDED_CONTRIBUTION_ID && contribution.module.id === owner) ?? null;
  const [wrappers] = useState(() => new WeakMap<Callback, Callback>());
  const passed = useMemo(() => {
    /**
     * Wraps a callback so that what it throws is reported against the embedder.
     *
     * @param callback - the embedder's function
     * @returns the wrapper, the same for the same function
     */
    const wrap = (callback: Callback): Callback => {
      const known = wrappers.get(callback);
      if (known !== undefined) {
        return known;
      }
      // Told once per function: a drawing called on every frame that keeps failing would bury everything else.
      let told = false;
      const report = (error: unknown): undefined => {
        if (!told) {
          told = true;
          console.error(`[module ${caller}] a callback it passed to ${slot} failed`, error);
        }
        return undefined;
      };
      const wrapped = (...args: never[]): unknown => {
        let result: unknown;
        try {
          result = callback(...args);
        } catch (error) {
          // A suspension is React's, not a failure: it goes on to the owner's Suspense.
          if (isThenable(error)) {
            throw error;
          }
          return report(error);
        }
        // An async callback that rejects is the embedder's failure as well.
        return isThenable(result) ? Promise.resolve(result).catch(report) : result;
      };
      wrappers.set(callback, wrapped);
      return wrapped;
    };
    return Object.fromEntries(
      Object.entries(props as Record<string, unknown>).map(([key, entry]) => [key, isCallback(entry) ? wrap(entry) : entry]),
    ) as ProvidedProps<K>;
  }, [props, caller, slot, wrappers]);
  if (provided === null) {
    return createElement(Fragment, null, absent);
  }
  const value = provided.value as unknown as ProvidedComponent<ProvidedProps<K>>;
  return createElement(ContributionOutlet<ProvidedProps<K>>, { contribution: provided as never, load: value.load, props: passed, fallback, loading });
}
