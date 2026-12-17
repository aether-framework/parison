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
 * Reading in the browser what modules contribute on the server to an extension point another module describes, such
 * as the object kinds other modules add to maps.
 *
 * @packageDocumentation
 */

import { useCallback, useContext, useSyncExternalStore } from "react";

import type { DescribedContribution, DescribedContributions } from "../contracts/extensions.ts";
import type { HostBridge } from "../contracts/host.ts";
import { parseSlotId } from "../contracts/slots.ts";
import { SlotsContext, useHostBridge, ViewScopeContext } from "../host/bridge-helpers.ts";
import { usePlaceProjectId } from "../define/places.ts";

/** The state while the server has not answered. */
const LOADING: DescribedContributions = Object.freeze({ status: "loading" });

/** The state of a host without described points, and of a point nobody contributes to. */
const NO_ITEMS: DescribedContributions = Object.freeze({ status: "ready", items: Object.freeze([]) });

/** The state of a point no installed, active module declares. */
const UNKNOWN_POINT: DescribedContributions = Object.freeze({ status: "unknown-point" });

/** The state of a read that failed. */
const FAILED: DescribedContributions = Object.freeze({ status: "failed" });

/** The enabled modules of a page without a slot registry. */
const NO_MODULES: readonly string[] = Object.freeze([]);

/** One point's contributions in one project, for one set of enabled modules, shared by every component of the page. */
interface Entry {
  /** The project and the point, the part of the key that stays when the project's modules change. */
  readonly point: string;
  /** The state. */
  state: DescribedContributions;
  /** Whether the read was started. */
  started: boolean;
  /** The components that show it. */
  readonly listeners: Set<() => void>;
}

/** The entries by bridge and key. */
const caches = new WeakMap<HostBridge, Map<string, Entry>>();

/**
 * Returns the entries of a bridge.
 *
 * @param bridge - the bridge
 * @returns the entries by key
 */
function cacheOf(bridge: HostBridge): Map<string, Entry> {
  let cache = caches.get(bridge);
  if (cache === undefined) {
    cache = new Map();
    caches.set(bridge, cache);
  }
  return cache;
}

/**
 * Returns the entry of a key, making it and dropping the unused entries of the same project and point for other
 * module sets.
 *
 * @param cache - the bridge's entries
 * @param key - the key
 * @param point - the project and the point
 * @returns the entry
 */
function entryOf(cache: Map<string, Entry>, key: string, point: string): Entry {
  const known = cache.get(key);
  if (known !== undefined) {
    return known;
  }
  for (const [other, entry] of cache) {
    if (entry.point === point && entry.listeners.size === 0) {
      cache.delete(other);
    }
  }
  const entry: Entry = { point, state: LOADING, started: false, listeners: new Set() };
  cache.set(key, entry);
  return entry;
}

/**
 * Starts the read of an entry.
 *
 * @param bridge - the bridge, which has `readExtensions`
 * @param cache - the bridge's entries
 * @param key - the entry's key
 * @param entry - the entry
 * @param projectId - the project
 * @param pointId - the point
 */
function start(bridge: HostBridge, cache: Map<string, Entry>, key: string, entry: Entry, projectId: string, pointId: string): void {
  entry.started = true;
  const settle = (state: DescribedContributions): void => {
    entry.state = state;
    if (state === FAILED && entry.listeners.size === 0 && cache.get(key) === entry) {
      cache.delete(key);
    }
    for (const listener of [...entry.listeners]) {
      listener();
    }
  };
  let read: Promise<readonly DescribedContribution[] | null>;
  try {
    read = bridge.readExtensions?.(projectId, pointId) ?? Promise.resolve([]);
  } catch {
    settle(FAILED);
    return;
  }
  read.then(
    (items) => {
      if (items === null) {
        settle(UNKNOWN_POINT);
        return;
      }
      settle(Object.freeze({
        status: "ready",
        items: Object.freeze(items.map((item) => Object.freeze({ contributor: item.contributor, data: item.data }))),
      }));
    },
    () => settle(FAILED),
  );
}

/**
 * Returns the project the calling component works in: the surrounding view's, else the surrounding place's, else the
 * project the shell has open, which every contribution renders in.
 *
 * @param hook - the calling hook, for the error message
 * @returns the project id
 * @throws Error if no project is known
 */
export function useScopeProject(hook: string): string {
  const view = useContext(ViewScopeContext);
  const place = usePlaceProjectId();
  const registry = useContext(SlotsContext);
  const subscribe = useCallback(
    (listener: () => void) => (registry === null ? () => undefined : registry.subscribe(listener)),
    [registry],
  );
  const readProject = useCallback(() => (registry === null ? null : registry.snapshot().projectId), [registry]);
  const registryProject = useSyncExternalStore(subscribe, readProject, readProject);
  const projectId = view?.context.project.id ?? place ?? registryProject;
  if (projectId === null) {
    throw new Error(`${hook} works only in a project: call it in a module view, a place, a contribution or a component rendered below one.`);
  }
  return projectId;
}

/**
 * Returns what the modules enabled in the project contribute on the server to an extension point another module
 * describes for the browser; the component re-renders when the answer comes and when the project's modules change.
 *
 * @remarks
 * Some extension points live on the server: a module contributes to them in its Java code, and the owning module
 * decides what the browser learns about each contribution, such as the name, icon and fields of an object kind a
 * module adds to maps. The owner documents that description with the point; `T` is its type, asserted, not checked.
 *
 * The answer is read once per project and point and shared by every component of the page; it is read again when a
 * module is turned on or off in the project or changes its version. A failed read is read again when a component
 * mounts after every component that showed the failure unmounted. A host that cannot read described points answers
 * `ready` with no items, as does a point whose owning module is not enabled in the project.
 *
 * The project is the surrounding view's, else the surrounding place's, else the project the shell has open.
 *
 * @example
 * ```tsx
 * interface ObjectKindView { readonly id: string; readonly name: string }
 * const kinds = useDescribedContributions<ObjectKindView>("core.map/object-kinds@1");
 * if (kinds.status !== "ready") return null;
 * return <ul>{kinds.items.map((item) => <li key={item.contributor}>{item.data.name}</li>)}</ul>;
 * ```
 *
 * @typeParam T - the description's type, as the owning module documents it
 * @param pointId - the point, `<owner>/<name>@<major>`, such as `core.map/object-kinds@1`
 * @returns the contributions
 * @throws Error if `pointId` is not such an id, or the component works in no project
 * @category Contributions
 */
export function useDescribedContributions<T = unknown>(pointId: string): DescribedContributions<T> {
  if (parseSlotId(pointId) === null) {
    throw new Error(`useDescribedContributions: ${JSON.stringify(pointId) ?? String(pointId)} is not a point id such as core.map/object-kinds@1`);
  }
  const bridge = useHostBridge("useDescribedContributions");
  const projectId = useScopeProject("useDescribedContributions");
  const registry = useContext(SlotsContext);
  const subscribeModules = useCallback(
    (listener: () => void) => (registry === null ? () => undefined : registry.subscribe(listener)),
    [registry],
  );
  const readModules = useCallback(() => (registry === null ? NO_MODULES : registry.snapshot().enabledModules), [registry]);
  const modules = useSyncExternalStore(subscribeModules, readModules, readModules);
  const supported = typeof bridge.readExtensions === "function";
  const point = `${projectId}\u0000${pointId}`;
  const key = `${point}\u0000${modules.join(" ")}`;
  const subscribe = useCallback(
    (listener: () => void) => {
      if (!supported) {
        return () => undefined;
      }
      const cache = cacheOf(bridge);
      const entry = entryOf(cache, key, point);
      const own = (): void => listener();
      entry.listeners.add(own);
      if (!entry.started) {
        start(bridge, cache, key, entry, projectId, pointId);
      }
      return () => {
        entry.listeners.delete(own);
        if (entry.listeners.size === 0 && entry.state === FAILED && cache.get(key) === entry) {
          cache.delete(key);
        }
      };
    },
    [bridge, supported, key, point, projectId, pointId],
  );
  const read = useCallback(
    (): DescribedContributions => (supported ? (caches.get(bridge)?.get(key)?.state ?? LOADING) : NO_ITEMS),
    [bridge, supported, key],
  );
  return useSyncExternalStore(subscribe, read, read) as DescribedContributions<T>;
}
