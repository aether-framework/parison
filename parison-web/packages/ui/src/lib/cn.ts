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
 * Joining class names.
 *
 * @packageDocumentation
 */

import { clsx, type ClassValue } from "clsx";
import { extendTailwindMerge } from "tailwind-merge";

/**
 * The steps of Parison's type scale, as the `text-*` utilities of the kit's theme name them.
 */
const TYPE_SCALE = ["caption", "ui", "heading", "reading", "title", "feature", "count", "display"];

/**
 * `tailwind-merge` taught the type scale: `text-caption` … `text-count` are font sizes, so they replace one another
 * and never a text color, which `tailwind-merge` would otherwise take them for.
 */
const twMerge = extendTailwindMerge({ extend: { classGroups: { "font-size": [{ text: TYPE_SCALE }] } } });

/**
 * Joins class names and resolves conflicting Tailwind utilities, the last one winning.
 *
 * @remarks
 * Accepts everything `clsx` accepts: strings, arrays and objects whose truthy keys are included. Conflicts such as
 * `px-2` followed by `px-4` keep only `px-4`, so a component's default classes can be overridden by a caller's
 * `className`. The type scale's sizes (`text-caption` … `text-count`) count as font sizes: they replace each other and
 * leave a text color such as `text-muted-foreground` alone.
 *
 * @example
 * ```ts
 * cn("px-2 text-sm", isActive && "font-medium", "px-4"); // "text-sm font-medium px-4"
 * ```
 *
 * @param inputs - the class names, arrays or condition objects to join
 * @returns the joined class string without conflicting utilities
 */
export function cn(...inputs: ClassValue[]): string {
  return twMerge(clsx(inputs));
}
