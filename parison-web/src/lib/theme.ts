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
 * The color theme of the shell: light or dark, following the operating system unless the user chose one.
 *
 * @packageDocumentation
 */

/** The browser storage key of a chosen theme. */
const STORAGE_KEY = "parison.theme";

/** The media query that tells whether the operating system asks for the dark theme. */
const DARK_QUERY = "(prefers-color-scheme: dark)";

/** Who hears of a change of the theme: a new choice, or the operating system switching while it is followed. */
const listeners = new Set<() => void>();

/**
 * A theme choice: a fixed theme, or whatever the operating system asks for.
 */
export type ThemeChoice = "light" | "dark" | "system";

/**
 * Reads the theme the user chose.
 *
 * @returns the choice, `system` if none was made or storage is blocked
 */
export function themeChoice(): ThemeChoice {
  try {
    const stored = window.localStorage.getItem(STORAGE_KEY);
    return stored === "light" || stored === "dark" ? stored : "system";
  } catch {
    return "system";
  }
}

/** The choice in force when storage refuses to keep one, so a switch still lasts until the page is reloaded. */
let unstoredChoice: ThemeChoice | null = null;

/**
 * The choice in force: the one kept in this browser, or the one made since the page loaded if storage refuses.
 *
 * @returns the choice
 */
function currentChoice(): ThemeChoice {
  return unstoredChoice ?? themeChoice();
}

/**
 * Puts the theme of the current choice on the page and tells every listener.
 */
function update(): void {
  const choice = currentChoice();
  const dark = choice === "dark" || (choice === "system" && window.matchMedia(DARK_QUERY).matches);
  document.documentElement.classList.toggle("dark", dark);
  document.documentElement.style.colorScheme = dark ? "dark" : "light";
  listeners.forEach((listener) => listener());
}

/**
 * Applies the chosen theme to the page and keeps following the operating system while the choice is `system`.
 *
 * @remarks
 * The theme is the `dark` class on the root element, which the color tokens in `index.css` respond to. Called once
 * at start-up. The page paints before this module runs, so the inline code in `index.html` puts the same theme on it
 * first; change the rules in both places.
 */
export function applyTheme(): void {
  update();
  window.matchMedia(DARK_QUERY).addEventListener("change", update);
}

/**
 * Tells whether the shell is shown dark right now.
 *
 * @returns `true` in the dark theme
 */
export function isDark(): boolean {
  return document.documentElement.classList.contains("dark");
}

/**
 * Reads the choice in force, for components that show it.
 *
 * @returns the choice; `system` while the theme follows the operating system
 */
export function activeThemeChoice(): ThemeChoice {
  return currentChoice();
}

/**
 * Makes a theme choice, applies it, and remembers it in this browser.
 *
 * @remarks
 * `system` forgets the fixed choice, so the theme follows the operating system again. The choice is kept per
 * browser, as a convenience; a browser that refuses storage keeps it until the page is reloaded.
 *
 * @param choice - the choice
 */
export function setThemeChoice(choice: ThemeChoice): void {
  try {
    if (choice === "system") {
      window.localStorage.removeItem(STORAGE_KEY);
    } else {
      window.localStorage.setItem(STORAGE_KEY, choice);
    }
    unstoredChoice = null;
  } catch {
    unstoredChoice = choice;
  }
  update();
}

/**
 * Listens for changes of the theme: a new choice, or the operating system switching while the theme follows it.
 *
 * @param listener - called after each change
 * @returns a function that stops listening
 */
export function subscribeTheme(listener: () => void): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}
