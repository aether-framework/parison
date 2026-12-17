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
 * The colors that tell things apart: people and the series of charts, and the identity of content areas (modules).
 *
 * @remarks
 * State colors (missing, in progress, outdated, problem, done) are not here: they are theme variables
 * (`--state-*` in the shell's tokens), because they change with the theme and are used from stylesheets.
 *
 * @packageDocumentation
 */

/**
 * The four colors series and people are drawn in, in a fixed order.
 *
 * @remarks
 * Checked for separation under the common color vision deficiencies against both surfaces. The amber is below 3:1
 * against the light surface, so it is never the only carrier of a meaning: every colored mark has a name or a
 * table next to it. A fifth series and beyond get {@link OTHER_COLOR} rather than a generated hue.
 */
export const SERIES_COLORS: readonly string[] = ["#2a6fdb", "#d98a22", "#e0479e", "#7b61d9"];

/**
 * The four colors of people, for avatars and "changed by" marks: the same steps as {@link SERIES_COLORS}, so a person
 * has the same color in a chart and next to their name.
 *
 * @remarks
 * A fifth person and beyond are {@link OTHER_COLOR}. A person's color always stands next to their name or initials.
 */
export const PEOPLE_COLORS: readonly string[] = SERIES_COLORS;

/** The color of every series and person beyond the fourth. */
export const OTHER_COLOR = "#8b93a7";

/**
 * The identity colors of content areas, by theme, in the order of module ids.
 *
 * @remarks
 * The values of the shell's `--identity-1` … `--identity-4` variables, for code that needs a literal (a canvas, an
 * exported image); a page uses {@link identityColor}, which follows the theme. An identity color appears only as the
 * module's icon tile, never as a dot, edge, bar or text color, so it cannot be read as a state. Checked as a set
 * for separation under color vision deficiencies and for 3:1 in both themes against the card, the solid glass and
 * the tile itself, the identity at 16 % over that glass.
 */
export const IDENTITY_COLORS: { readonly light: readonly string[]; readonly dark: readonly string[] } = {
  light: ["#4a4da9", "#ad5cde", "#8f4914", "#009180"],
  dark: ["#5167b6", "#ca64e9", "#ae6734", "#22b19d"],
};

/**
 * Parison's own identity color, by theme: the blues of its mark.
 *
 * @remarks
 * The value of the shell's `--identity-shell` variable. It colors Parison's own pictures on the page of news and in
 * the changelog, where they stand beside the mark, as a module's pictures take the module's identity. It is never one
 * of a module's colors and never a dot, edge, bar, text or state color; checked for 3:1 against the card, the solid
 * glass and its own tile in both themes.
 */
export const SHELL_IDENTITY_COLORS: { readonly light: string; readonly dark: string } = { light: "#2f74e6", dark: "#5c96f0" };

/** Parison's own identity color as a CSS value that follows the theme. */
export const SHELL_IDENTITY = "var(--identity-shell)";

/** The identity of a fifth module and beyond: the neutral ink of metadata, which follows the theme. */
export const OTHER_IDENTITY = "var(--muted-foreground)";

/**
 * The identity color of the module at a position in the sorted module ids, as a CSS value that follows the theme.
 *
 * @example
 * ```ts
 * identityColor(0); // "var(--identity-1)", indigo
 * identityColor(4); // "var(--muted-foreground)", the fifth module and beyond
 * ```
 *
 * @param index - the module's position, from 0
 * @returns the CSS color value
 */
export function identityColor(index: number): string {
  return Number.isInteger(index) && index >= 0 && index < IDENTITY_COLORS.light.length ? `var(--identity-${index + 1})` : OTHER_IDENTITY;
}

/**
 * Assigns colors by the sorted order of keys (module ids, project ids, login names), so a thing keeps the same
 * color on every screen as long as the set of things does not change.
 *
 * @param keys - every key that may appear
 * @returns a lookup from key to color
 */
export function colorsFor(keys: Iterable<string>): (key: string) => string {
  const order = [...new Set(keys)].sort();
  return (key) => {
    const index = order.indexOf(key);
    return index >= 0 && index < SERIES_COLORS.length ? (SERIES_COLORS[index] ?? OTHER_COLOR) : OTHER_COLOR;
  };
}

/**
 * Assigns module identity colors by the sorted order of module ids, as CSS values that follow the theme.
 *
 * @example
 * ```ts
 * const identityOf = identitiesFor(["acme.tilemap", "acme.dialogue"]);
 * identityOf("acme.dialogue"); // "var(--identity-1)"
 * identityOf("unknown"); // "var(--muted-foreground)"
 * ```
 *
 * @param moduleIds - every module id that may appear
 * @returns a lookup from module id to its identity color
 */
export function identitiesFor(moduleIds: Iterable<string>): (moduleId: string) => string {
  const order = [...new Set(moduleIds)].sort();
  return (moduleId) => {
    const index = order.indexOf(moduleId);
    return index < 0 ? OTHER_IDENTITY : identityColor(index);
  };
}
