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
 * Keeping the focus where the person works when a control goes away: after a remove button removed its own row, or
 * after a row moved, the focus goes to the control that takes its place instead of falling to the page, where the
 * editor's keys, undo among them, would no longer reach.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useRef } from "react";

/**
 * Returns a function that asks for the focus to go, after the next render, to the first of some elements that exists.
 *
 * @returns the function; it takes element ids in order of preference
 */
export function useFocusAfterRender(): (...ids: readonly string[]) => void {
  const wanted = useRef<readonly string[] | null>(null);
  useEffect(() => {
    const ids = wanted.current;
    if (ids === null) {
      return;
    }
    wanted.current = null;
    for (const id of ids) {
      const element = globalThis.document.getElementById(id);
      if (element !== null && !(element as HTMLButtonElement).disabled) {
        element.focus();
        if (element instanceof HTMLInputElement && element.type === "text") {
          // A text field the focus is sent to is there to be typed in: what it holds is replaced by the typing.
          element.select();
        }
        return;
      }
    }
  });
  return useCallback((...ids: readonly string[]) => {
    wanted.current = ids;
  }, []);
}
