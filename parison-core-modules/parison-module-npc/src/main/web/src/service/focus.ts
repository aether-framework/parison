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
 * Moves focus to an element that the next render brings, such as the row of an entry just added.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useRef } from "react";

/**
 * Returns a function that asks for an element to take focus as soon as it is rendered.
 *
 * @remarks
 * A list adds its entry through a document change, so the entry's element exists only after the change renders. The
 * request waits for that render: after every render of the calling component it looks for the element by its id and
 * focuses it once. A request for an element that never comes is replaced by the next request.
 *
 * @example
 * ```tsx
 * const focusLater = useFocusLater();
 * const add = (): void => {
 *   focusLater(`${base}-role-${key}`);
 *   handle.change((current) => addRole(current, name));
 * };
 * ```
 *
 * @returns the function, which takes the element's id
 */
export function useFocusLater(): (elementId: string) => void {
  const pending = useRef<string | null>(null);
  useEffect(() => {
    const id = pending.current;
    if (id === null) return;
    const element = document.getElementById(id);
    if (element === null) return;
    pending.current = null;
    element.focus();
  });
  return useCallback((elementId: string) => {
    pending.current = elementId;
  }, []);
}
