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
 * The shell's data layer: a cache of server resources that components read with {@link useResource}.
 *
 * @remarks
 * Every resource is identified by a key, by convention its API path. The first component that reads a key loads it;
 * every other component reading the same key shares the entry. After a change, {@link invalidate} marks every key
 * below a prefix as stale: components still showing it keep the old data on screen while the fresh data loads, and
 * keys nobody shows are loaded again the next time someone reads them. Live updates from the server will later feed
 * the same cache through {@link setResource}.
 *
 * @packageDocumentation
 */

import { createContext, createElement, useContext, useEffect, useMemo, useRef, useSyncExternalStore, type ReactElement, type ReactNode } from "react";

/**
 * The state of a cached resource as a component sees it.
 */
export type ResourceState<T> =
  | {
      /** Nothing is loaded yet. */
      status: "loading";
      /** No data yet. */
      data: undefined;
      /** No error. */
      error: undefined;
    }
  | {
      /** The data is there; it may be refreshing in the background. */
      status: "ready";
      /** The data. */
      data: T;
      /** No error. */
      error: undefined;
    }
  | {
      /** Loading failed. */
      status: "error";
      /** The last data that loaded, if any. */
      data: T | undefined;
      /** Why loading failed. */
      error: unknown;
    };

/**
 * A cache entry.
 */
interface Entry {
  /** What components see. */
  state: ResourceState<unknown>;
  /** Whether the entry has to be loaded again. */
  stale: boolean;
  /** Whether a load is running. */
  loading: boolean;
}

/** The state of a key that has not loaded yet. */
const LOADING: ResourceState<never> = { status: "loading", data: undefined, error: undefined };

/** The cache, by key. */
const entries = new Map<string, Entry>();

/** The components that show a key, by key. */
const listeners = new Map<string, Set<() => void>>();

/**
 * Tells the components that show a key to render again.
 *
 * @param key - the key that changed
 */
function notify(key: string): void {
  listeners.get(key)?.forEach((listener) => listener());
}

/**
 * Loads a key and stores the result, unless a load of it is already running.
 *
 * @param key - the key
 * @param load - fetches the resource
 */
function start(key: string, load: () => Promise<unknown>): void {
  const previous = entries.get(key);
  if (previous?.loading === true) {
    return;
  }
  entries.set(key, { state: previous?.state ?? LOADING, stale: false, loading: true });
  load().then(
    (data) => {
      // An invalidation that arrived while loading keeps the entry stale, so it loads once more.
      const stale = entries.get(key)?.stale ?? false;
      entries.set(key, { state: { status: "ready", data, error: undefined }, stale, loading: false });
      notify(key);
    },
    (error: unknown) => {
      const current = entries.get(key);
      const state: ResourceState<unknown> = { status: "error", data: current?.state.data, error };
      entries.set(key, { state, stale: false, loading: false });
      notify(key);
    },
  );
}

/**
 * The resources of a sandbox, by key, or `null` outside one.
 */
const SandboxContext = createContext<ReadonlyMap<string, ResourceState<unknown>> | null>(null);

/** Every key a sandbox does not hold stays loading. */
const NOTHING: ReadonlyMap<string, ResourceState<unknown>> = new Map();

/**
 * Seals the components below from the server: inside, {@link useResource} reads only the data given here and never
 * loads anything, so a live demo can render a real screen of Parison against demo data.
 *
 * @remarks
 * A key the sandbox holds is ready with its data; any other key stays loading for good. Nothing a component below
 * reads or invalidates touches the page's own cache, and no request is made.
 *
 * @example
 * ```tsx
 * <ResourceSandbox data={{ [securityKeys.me]: demoSecurity }}>
 *   <AccountSecurity />
 * </ResourceSandbox>
 * ```
 *
 * @param props - the data by key, and the components
 * @returns the sandbox
 */
export function ResourceSandbox({ data, children }: { readonly data: Readonly<Record<string, unknown>>; readonly children?: ReactNode }): ReactElement {
  const states = useMemo(() => {
    const made = new Map<string, ResourceState<unknown>>();
    for (const [key, value] of Object.entries(data)) {
      made.set(key, { status: "ready", data: value, error: undefined });
    }
    return made.size === 0 ? NOTHING : made;
  }, [data]);
  return createElement(SandboxContext.Provider, { value: states }, children);
}

/**
 * Reads a server resource, loading it if needed, and renders again whenever it changes.
 *
 * @example
 * ```tsx
 * const projects = useResource(keys.projects, getProjects);
 * if (projects.status === "loading") return <Spinner />;
 * ```
 *
 * @param key - the key of the resource, or `null` to read nothing yet
 * @param load - fetches the resource; only the function passed at the time of loading is used
 * @returns the state of the resource
 */
export function useResource<T>(key: string | null, load: () => Promise<T>): ResourceState<T> {
  const sandbox = useContext(SandboxContext);
  const shared = useSharedResource(sandbox === null ? key : null, load);
  if (sandbox !== null) {
    return (key === null ? LOADING : (sandbox.get(key) ?? LOADING)) as ResourceState<T>;
  }
  return shared;
}

/**
 * Reads a resource of the page's own cache, the part of {@link useResource} outside a sandbox.
 *
 * @param key - the key of the resource, or `null` to read nothing
 * @param load - fetches the resource
 * @returns the state of the resource
 */
function useSharedResource<T>(key: string | null, load: () => Promise<T>): ResourceState<T> {
  const loadRef = useRef(load);
  useEffect(() => {
    loadRef.current = load;
  });

  const state = useSyncExternalStore(
    (listener) => {
      if (key === null) {
        return () => undefined;
      }
      const set = listeners.get(key) ?? new Set();
      set.add(listener);
      listeners.set(key, set);
      return () => {
        set.delete(listener);
      };
    },
    () => (key === null ? LOADING : (entries.get(key)?.state ?? LOADING)),
  );

  useEffect(() => {
    if (key === null) {
      return;
    }
    const entry = entries.get(key);
    if (entry === undefined || entry.stale) {
      start(key, () => loadRef.current());
    }
  }, [key, state]);

  return state as ResourceState<T>;
}

/**
 * Returns what is cached under a key, for code outside React that follows a resource with {@link watchResource}.
 *
 * @param key - the key
 * @returns the state; `loading` while nothing is cached
 */
export function peekResource<T>(key: string): ResourceState<T> {
  return (entries.get(key)?.state ?? LOADING) as ResourceState<T>;
}

/**
 * Follows a resource outside React: loads it if it is not cached, loads it again whenever it is marked stale, and
 * calls the listener after every change, as a component reading it with {@link useResource} would see it.
 *
 * @param key - the key
 * @param load - loads the data
 * @param listener - called after each change of the cached state
 * @returns a function that stops following
 */
export function watchResource(key: string, load: () => Promise<unknown>, listener: () => void): () => void {
  const set = listeners.get(key) ?? new Set();
  const entry = (): void => {
    const current = entries.get(key);
    if (current !== undefined && current.stale && !current.loading) {
      start(key, load);
    }
    listener();
  };
  set.add(entry);
  listeners.set(key, set);
  const current = entries.get(key);
  if (current === undefined || (current.stale && !current.loading)) {
    start(key, load);
  }
  return () => {
    set.delete(entry);
  };
}

/**
 * Marks every cached key that starts with a prefix as stale, so it loads again.
 *
 * @param prefix - the key or key prefix, for example `/api/v1/projects`
 */
export function invalidate(prefix: string): void {
  for (const [key, entry] of entries) {
    if (key.startsWith(prefix)) {
      // A new state object makes the reading components render again, and their effect starts the load.
      entries.set(key, { ...entry, state: { ...entry.state }, stale: true });
      notify(key);
    }
  }
}

/**
 * Stores data for a key directly, for example the answer of a change or a live update.
 *
 * @param key - the key
 * @param data - the new data
 */
export function setResource<T>(key: string, data: T): void {
  entries.set(key, { state: { status: "ready", data, error: undefined }, stale: false, loading: false });
  notify(key);
}

/** What else forgets the person when the cache empties. */
const clearListeners = new Set<() => void>();

/**
 * Empties the cache, for example when the user logs out or another person signs in, and tells everything registered
 * with {@link whenResourcesClear}.
 */
export function clearResources(): void {
  entries.clear();
  for (const listener of clearListeners) {
    listener();
  }
}

/**
 * Registers what else forgets the person whenever the cache empties, such as state kept for the page's life.
 *
 * @param listener - called after the cache emptied
 * @returns a function that unregisters it
 */
export function whenResourcesClear(listener: () => void): () => void {
  clearListeners.add(listener);
  return () => {
    clearListeners.delete(listener);
  };
}
