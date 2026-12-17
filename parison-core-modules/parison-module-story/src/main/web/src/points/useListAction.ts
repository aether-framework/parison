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
 * Runs an action that changes the list of moments, and keeps that list current.
 *
 * @packageDocumentation
 */

import { useAction, useHostClock, useProjectWork } from "@parison/module-sdk";
import type { ActionRef } from "@parison/module-sdk";
import { useCallback, useEffect } from "react";

/** How often an open list looks for what others changed, in milliseconds. */
export const LOOK_MS = 15_000;

/**
 * Runs an action that adds, moves, names or deletes moments. The list is read again after it, also after one that
 * failed: its answer may have got lost on the way back.
 *
 * @typeParam I - the input
 * @typeParam O - the output
 * @param action - the action
 * @returns runs it; rejects as the action does
 */
export function useListAction<I, O>(action: ActionRef<I, O>): (input: I) => Promise<O> {
  const { run } = useAction(action);
  const { refresh } = useProjectWork();
  return useCallback((input: I) => run(input).finally(refresh), [run, refresh]);
}

/**
 * Reads the list again from time to time while somebody looks at it. No message tells this page that a colleague
 * wrote a moment down, moved one or deleted one.
 */
export function useCurrentList(): void {
  const clock = useHostClock();
  const { refresh } = useProjectWork();
  useEffect(() => {
    let stop = (): void => undefined;
    /** Waits, looks if the page is on the screen, and waits again. */
    const wait = (): void => {
      stop = clock.schedule(() => {
        if (document.visibilityState !== "hidden") refresh();
        wait();
      }, LOOK_MS);
    };
    wait();
    return () => stop();
  }, [clock, refresh]);
}
