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
 * State of a view that survives switching documents: filters, scroll position, the selected cell.
 *
 * @packageDocumentation
 */

import { useCallback, useState, useSyncExternalStore } from "react";

import type { ViewStateSetter } from "../contracts/feedback.ts";
import { useViewScope } from "../host/bridge-helpers.ts";

/**
 * Keeps a piece of view state across unmounts, per document and view, like `useState` that remembers.
 *
 * @remarks
 * A view is unmounted when another document comes to the front. State kept here is back when the document returns;
 * it lives in memory until the document is closed and is not saved anywhere. Use it for what the user would expect to find
 * as they left it, never for document content, which belongs in the document.
 *
 * The first render with a key uses `initial`; later renders ignore it. A function as the state itself must be wrapped,
 * because a function passed to the setter is called as an updater.
 *
 * `S` is inferred from `initial`. Give it explicitly when `initial` does not show the whole type: `null` would make
 * the state `null` forever, and `[]` an array of nothing.
 *
 * @example
 * ```ts
 * const [filter, setFilter] = useViewState("filter", "");
 * const [hidden, setHidden] = useViewState<readonly string[]>("hiddenLocales", []);
 * const [selected, setSelected] = useViewState<string | null>("selectedEntry", null);
 * ```
 *
 * @typeParam S - the state
 * @param key - the name of the state, unique within the view
 * @param initial - the state when the key has none yet
 * @returns the state and its setter; the setter is stable
 * @throws Error if called outside a module view
 * @category Context
 */
export function useViewState<S>(key: string, initial: S): [S, ViewStateSetter<S>] {
  const bag = useViewScope("useViewState").scope.viewState;
  // Kept from the first render, so that a literal `initial` gives the same snapshot on every render.
  const [firstInitial] = useState<S>(() => initial);
  const subscribe = useCallback((listener: () => void) => bag.subscribe(key, listener), [bag, key]);
  const read = useCallback(() => (bag.has(key) ? (bag.get(key) as S) : firstInitial), [bag, key, firstInitial]);
  const value = useSyncExternalStore(subscribe, read, read);
  const setValue = useCallback<ViewStateSetter<S>>(
    (next) => {
      const current = bag.has(key) ? (bag.get(key) as S) : firstInitial;
      bag.set(key, typeof next === "function" ? (next as (current: S) => S)(current) : next);
    },
    [bag, key, firstInitial],
  );
  return [value, setValue];
}
