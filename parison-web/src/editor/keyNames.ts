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
 * The names of the modifier keys as the person's keyboard prints them, for the hints in menus and the shortcut sheet.
 *
 * @packageDocumentation
 */

/**
 * Tells whether the platform is Apple's, whose keyboards print ⌘ and ⌥.
 *
 * @returns `true` on a Mac, an iPhone or an iPad
 */
export function applePlatform(): boolean {
  return typeof navigator !== "undefined" && /Mac|iPhone|iPad/u.test(navigator.platform);
}

/**
 * The name of the platform's main modifier key.
 *
 * @example
 * ```ts
 * modifierName(t("folders.keyControl")); // "Strg" on a German Windows keyboard, "⌘" on a Mac
 * ```
 *
 * @param control - the Control key's name as the keyboards of the person's language print it, such as `Strg` in German
 * @returns `⌘` on Apple platforms, else the Control key's name
 */
export function modifierName(control: string): string {
  return applePlatform() ? "⌘" : control;
}

/**
 * The name of the Alt key.
 *
 * @returns `⌥` on Apple platforms, else `Alt`, which German and Japanese keyboards print too
 */
export function altName(): string {
  return applePlatform() ? "⌥" : "Alt";
}
