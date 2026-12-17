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
 * Loading contributed code once, and the small pieces every slot host of the map shares: a marker that tells its host
 * a contribution failed while rendering.
 *
 * @packageDocumentation
 */

import { useEffect } from "react";
import type { ReactNode } from "react";

/** The loads under way or done, by the contribution's value, so each contribution's code is loaded once. */
const loads = new WeakMap<object, Promise<unknown>>();

/**
 * Loads a contribution's code once; a failed load is tried again on the next call.
 *
 * @typeParam T - what the load gives
 * @param owner - the contribution's value, which keys the load
 * @param load - the contribution's load function
 * @returns the loaded code
 */
export function loadOnce<T>(owner: object, load: () => Promise<T>): Promise<T> {
  let known = loads.get(owner) as Promise<T> | undefined;
  if (known === undefined) {
    try {
      known = Promise.resolve(load());
    } catch (error) {
      known = Promise.reject(error instanceof Error ? error : new Error(String(error)));
    }
    known.catch(() => loads.delete(owner));
    loads.set(owner, known);
  }
  return known;
}

/**
 * Tells its host once that the contribution it stands in for failed, and shows what it is given meanwhile.
 *
 * @param props - the callback, and what to show
 * @returns the children
 */
export function Failed({ onFail, children = null }: { readonly onFail: () => void; readonly children?: ReactNode }): ReactNode {
  useEffect(() => onFail(), [onFail]);
  return children;
}
