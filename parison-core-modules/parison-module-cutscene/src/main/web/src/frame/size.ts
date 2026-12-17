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
 * How much room the editor has, measured on the editor itself and not on the window: the project's tree takes some.
 *
 * @packageDocumentation
 */

import { useLayoutEffect, useState } from "react";
import type { RefObject } from "react";

/**
 * How the places stand.
 *
 * @remarks
 * - `wide`: the list beside the picture, the details in a column of their own, the strip below.
 * - `laptop`: the same without the column; the details open below the marked row.
 * - `narrow`: the picture above the list, the details from below, the strip behind a button.
 */
export type FrameSize = "wide" | "laptop" | "narrow";

/**
 * Returns how the places stand at a width.
 *
 * @param width - the width of the editor in pixels
 * @returns the size
 */
export function sizeOf(width: number): FrameSize {
  return width >= 1_240 ? "wide" : width >= 768 ? "laptop" : "narrow";
}

/**
 * Follows the room of an element.
 *
 * @param element - the editor's outermost element
 * @returns the size; `wide` where nothing can be measured
 */
export function useFrameSize(element: RefObject<HTMLElement | null>): FrameSize {
  const [size, setSize] = useState<FrameSize>("wide");
  useLayoutEffect(() => {
    const { current } = element;
    if (current === null) return undefined;
    const measure = (): void => {
      const { width } = current.getBoundingClientRect();
      if (width > 0) setSize(sizeOf(width));
    };
    measure();
    if (typeof ResizeObserver === "undefined") return undefined;
    const observer = new ResizeObserver(measure);
    observer.observe(current);
    return () => observer.disconnect();
  }, [element]);
  return size;
}
