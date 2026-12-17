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
 * The SDK's internal wiring between the host's provider, the view scope and the hooks: the React contexts, the bridge
 * that code outside React reaches, subscribed bridge values and the per-view state.
 *
 * @remarks
 * Internal to the SDK. Neither the barrels nor a module import this file; the SDK's own hooks, `HostProvider`,
 * `ViewScope` and `useDocument` do.
 *
 * @packageDocumentation
 */

import { createContext, useCallback, useContext, useMemo, useSyncExternalStore } from "react";

import { NO_HOST_CODE, type EditorContext } from "../contracts/context.ts";
import type { DocumentStore, HostBridge, SlotRegistry } from "../contracts/host.ts";

/**
 * What a view scope tells the hooks below it: whose view is mounted, for which document, and its store.
 */
export interface ViewScopeValue {
  /** The id of the module whose view is mounted. */
  readonly moduleId: string;
  /** The id of the mounted view. */
  readonly viewId: string;
  /** The project and document the view is for. */
  readonly context: EditorContext;
  /** The store of the document. */
  readonly store: DocumentStore;
  /** The view's own state, kept per document and view beyond the view's unmounting. */
  readonly viewState: ViewStateBag;
}

/**
 * The bridge of the nearest `HostProvider`, or `null` outside one.
 */
export const HostContext = createContext<HostBridge | null>(null);
HostContext.displayName = "ParisonHost";

/**
 * The nearest `ViewScope`, or `null` outside a module view.
 */
export const ViewScopeContext = createContext<ViewScopeValue | null>(null);
ViewScopeContext.displayName = "ParisonViewScope";

/**
 * The slot registry the slot hooks read, or `null` outside `SlotsProvider`, where every slot is empty and no module
 * is present.
 */
export const SlotsContext = createContext<SlotRegistry | null>(null);
SlotsContext.displayName = "ParisonSlots";

/**
 * What a `ContributionOutlet` tells the hooks below it: whose contribution is rendered there.
 */
export interface ContributionScopeValue {
  /** The id of the contributing module, which the hooks below act as. */
  readonly moduleId: string;
  /** The contribution's key. */
  readonly key: string;
  /** The slot id. */
  readonly slot: string;
}

/**
 * The contribution being rendered, or `null` outside a `ContributionOutlet`.
 */
export const ContributionScopeContext = createContext<ContributionScopeValue | null>(null);
ContributionScopeContext.displayName = "ParisonContributionScope";

/**
 * Returns the module the calling code acts as: the contributing module inside a `ContributionOutlet`, else the module
 * of the view it is rendered in.
 *
 * @remarks
 * Hooks that work on a module's own data or namespace use it, so that a component one module contributes into
 * another module's view never acts as the host.
 *
 * @returns the module id, or `null` outside both
 */
export function useActingModule(): string | null {
  const contribution = useContext(ContributionScopeContext);
  const view = useContext(ViewScopeContext);
  return contribution?.moduleId ?? view?.moduleId ?? null;
}

/**
 * Returns the bridge of the nearest `HostProvider`.
 *
 * @param hook - the name of the calling hook, for the error message
 * @returns the bridge
 * @throws Error if no `HostProvider` is above the calling component; its `code` is {@link NO_HOST_CODE}, so a
 *   component that also works without a host can tell this case from every other error
 */
export function useHostBridge(hook: string): HostBridge {
  const bridge = useContext(HostContext);
  if (bridge === null) {
    throw Object.assign(
      new Error(
        `${hook} needs the Parison host: call it in a component rendered below HostProvider, or in a test with renderView from @parison/module-sdk/testing.`,
      ),
      { code: NO_HOST_CODE },
    );
  }
  return bridge;
}

/**
 * The `code` of the error that a hook throws when no `HostProvider` is above it; defined by the contracts.
 */
export { NO_HOST_CODE };

/**
 * Returns the nearest view scope and the host's bridge.
 *
 * @param hook - the name of the calling hook, for the error message
 * @returns the scope and the bridge
 * @throws Error if the calling component is not rendered inside a module view
 */
export function useViewScope(hook: string): { readonly scope: ViewScopeValue; readonly bridge: HostBridge } {
  const bridge = useHostBridge(hook);
  const scope = useContext(ViewScopeContext);
  if (scope === null) {
    throw new Error(
      `${hook} only works inside a module view: call it in the view component or a component rendered below it, or in a test with renderView from @parison/module-sdk/testing.`,
    );
  }
  return { scope, bridge };
}

/**
 * The bridges of the mounted host providers, innermost last.
 *
 * @remarks
 * A stack rather than one slot, so that a provider unmounting does not detach a provider that is still mounted, as
 * happens when tests render several hosts one after another.
 */
const attachedBridges: HostBridge[] = [];

/**
 * Makes a bridge the one that code outside React reaches, until the returned function detaches it.
 *
 * @param bridge - the bridge
 * @returns a function that detaches the bridge; calling it again does nothing
 */
export function attachBridge(bridge: HostBridge): () => void {
  attachedBridges.push(bridge);
  let attached = true;
  return () => {
    if (!attached) {
      return;
    }
    attached = false;
    const index = attachedBridges.lastIndexOf(bridge);
    if (index >= 0) {
      attachedBridges.splice(index, 1);
    }
  };
}

/**
 * Returns the bridge that code outside React reaches: that of the most recently mounted host provider.
 *
 * @remarks
 * The SDK is one instance shared by the shell and every module through the import map, so the shell's provider is the
 * one found; a module's `translate` in its document type's `validate` reaches the host's catalogs through it.
 *
 * @returns the bridge, or `null` when no host provider is mounted
 */
export function activeBridge(): HostBridge | null {
  return attachedBridges.at(-1) ?? null;
}

/**
 * Subscribes to a value of the bridge and returns it, re-rendering when it changes.
 *
 * @remarks
 * `useSyncExternalStore` needs the same snapshot as long as nothing changed. A bridge may return a new object on every
 * read, so the last value is kept while `equals` says the new read is the same.
 *
 * Pass `subscribe` and `read` with a stable identity (`useCallback`), and `equals` as a function declared once: a new
 * `subscribe` subscribes again, and a new `read` or `equals` drops the cached value.
 *
 * @typeParam V - the value
 * @param subscribe - subscribes a listener to the bridge, returns the unsubscribe function
 * @param read - reads the current value from the bridge
 * @param equals - tells whether two reads give the same value
 * @returns the current value
 */
export function useBridgeValue<V>(
  subscribe: (listener: () => void) => () => void,
  read: () => V,
  equals: (left: V, right: V) => boolean,
): V {
  const getSnapshot = useMemo(() => cachedReader(read, equals), [read, equals]);
  return useSyncExternalStore(subscribe, getSnapshot, getSnapshot);
}

/**
 * Returns the interface language of a bridge and re-renders when it changes.
 *
 * @remarks
 * Accepts `null` so that a hook can call it unconditionally before it finds out that there is no host.
 *
 * @param bridge - the bridge, or `null`
 * @returns the language, or `en` without a bridge
 */
export function useBridgeLanguage(bridge: HostBridge | null): string {
  const subscribe = useCallback(
    (listener: () => void) => (bridge === null ? () => undefined : bridge.subscribeLanguage(listener)),
    [bridge],
  );
  const read = useCallback(() => (bridge === null ? "en" : bridge.language()), [bridge]);
  return useBridgeValue(subscribe, read, Object.is);
}

/**
 * Wraps a reader so that it returns the previous value while a new read equals it.
 *
 * @typeParam V - the value
 * @param read - reads the current value
 * @param equals - tells whether two reads give the same value
 * @returns the caching reader
 */
function cachedReader<V>(read: () => V, equals: (left: V, right: V) => boolean): () => V {
  let cached: { readonly value: V } | null = null;
  return () => {
    const value = read();
    if (cached === null || !equals(cached.value, value)) {
      cached = { value };
    }
    return cached.value;
  };
}

/**
 * The state of one view of one document, by key, as `useViewState` keeps it.
 *
 * @remarks
 * Every component of the view that uses the same key shares the value and re-renders when it changes. The bag lives
 * until the document is closed, so a view that is unmounted and mounted again for the open document finds its state.
 */
export interface ViewStateBag {
  /**
   * Tells whether a key has a value.
   *
   * @param key - the key
   * @returns `true` once the key was set
   */
  has(key: string): boolean;
  /**
   * Returns the value of a key.
   *
   * @param key - the key
   * @returns the value, or `undefined` when the key was never set
   */
  get(key: string): unknown;
  /**
   * Sets the value of a key and tells the key's listeners; setting the same value (`Object.is`) does nothing.
   *
   * @param key - the key
   * @param value - the value
   */
  set(key: string, value: unknown): void;
  /**
   * Listens for changes of a key.
   *
   * @param key - the key
   * @param listener - called after the key changed
   * @returns a function that stops listening
   */
  subscribe(key: string, listener: () => void): () => void;
}

/**
 * The view state bags of every bridge, by document and view.
 *
 * @remarks
 * Keyed by the bridge, so that two hosts, as in two tests, never share state, and a bridge that is dropped takes its
 * state with it.
 */
const viewStates = new WeakMap<HostBridge, Map<string, ViewStateBag>>();

/**
 * Returns the view state bag of one view of one document, creating it on first use.
 *
 * @param bridge - the host's bridge
 * @param projectId - the project of the document
 * @param documentId - the document
 * @param moduleId - the module whose view it is
 * @param viewId - the view
 * @returns the bag; the same one for the same arguments
 */
export function viewStateBag(bridge: HostBridge, projectId: string, documentId: string, moduleId: string, viewId: string): ViewStateBag {
  let bags = viewStates.get(bridge);
  if (bags === undefined) {
    bags = new Map();
    viewStates.set(bridge, bags);
  }
  const scopeKey = JSON.stringify([projectId, documentId, moduleId, viewId]);
  let bag = bags.get(scopeKey);
  if (bag === undefined) {
    bag = createViewStateBag();
    bags.set(scopeKey, bag);
  }
  return bag;
}

/**
 * Frees the view state bags of a document's views, after the document was closed.
 *
 * @param bridge - the host's bridge
 * @param projectId - the project of the document
 * @param documentId - the document
 */
export function releaseViewStates(bridge: HostBridge, projectId: string, documentId: string): void {
  const bags = viewStates.get(bridge);
  if (bags === undefined) {
    return;
  }
  const prefix = JSON.stringify([projectId, documentId]).slice(0, -1) + ",";
  for (const key of [...bags.keys()]) {
    if (key.startsWith(prefix)) {
      bags.delete(key);
    }
  }
}

/**
 * Creates an empty view state bag.
 *
 * @returns the bag
 */
function createViewStateBag(): ViewStateBag {
  const values = new Map<string, unknown>();
  const listeners = new Map<string, Set<() => void>>();
  return {
    has: (key) => values.has(key),
    get: (key) => values.get(key),
    set: (key, value) => {
      if (values.has(key) && Object.is(values.get(key), value)) {
        return;
      }
      values.set(key, value);
      for (const listener of [...(listeners.get(key) ?? [])]) {
        listener();
      }
    },
    subscribe: (key, listener) => {
      let forKey = listeners.get(key);
      if (forKey === undefined) {
        forKey = new Set();
        listeners.set(key, forKey);
      }
      const subscribed = forKey;
      const entry = (): void => listener();
      subscribed.add(entry);
      return () => {
        subscribed.delete(entry);
      };
    },
  };
}
