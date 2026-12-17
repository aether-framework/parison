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
 * Tailwind for module stylesheets: utilities only.
 *
 * @remarks
 * The shell already carries Tailwind's preflight and Parison's theme variables. A module that compiled them again
 * would reset the shell's styles, so a module compiles only the utilities its own sources use, against the theme as
 * a reference. The preset lets the author write the usual `@import "tailwindcss";` and compiles it that way, scanning
 * the directory of the module's entry, by default `src/`, wherever the stylesheet lies.
 *
 * @packageDocumentation
 */

/** The plain Tailwind import, alone on its statement, with either quote. */
const PLAIN_IMPORT = /@import\s+(["'])tailwindcss\1\s*;/g;

/**
 * The statements that replace the plain Tailwind import in a module stylesheet.
 *
 * @remarks
 * The layer order matches the shell's, so the module's utilities join the shell's `utilities` layer and keep
 * Tailwind's variant ordering. `theme(reference)` makes theme values usable without emitting a single variable,
 * `source(none)` with one `@source` scans exactly the module's source directory, and preflight is never imported.
 *
 * @param withKit - whether to add the `@parison/ui` preset, which maps Parison's theme variables to Tailwind's theme
 * @param source - the directory Tailwind scans for class names, relative to the stylesheet, with `/` separators
 * @returns the CSS text
 */
export function utilitiesOnlyImport(withKit: boolean, source = "./"): string {
  return [
    "@layer theme, base, components, utilities;",
    "@import \"tailwindcss/theme.css\" layer(theme) theme(reference);",
    "@import \"tailwindcss/utilities.css\" layer(utilities) source(none);",
    ...(withKit ? ["@import \"@parison/ui/preset.css\";"] : []),
    `@source ${JSON.stringify(source)};`,
  ].join("\n");
}

/**
 * Rewrites every plain `@import "tailwindcss";` of a stylesheet into the utilities-only form.
 *
 * @example
 * ```ts
 * rewriteTailwindImport('@import "tailwindcss";\n.tilemap-cell { padding: 0; }', true);
 * // the five statements of utilitiesOnlyImport(true), then the rule
 * ```
 *
 * @param css - the stylesheet source
 * @param withKit - whether to add the `@parison/ui` preset
 * @param source - the directory Tailwind scans for class names, relative to the stylesheet, with `/` separators
 * @returns the rewritten source, or `undefined` if the stylesheet has no plain Tailwind import
 */
export function rewriteTailwindImport(css: string, withKit: boolean, source = "./"): string | undefined {
  if (!new RegExp(PLAIN_IMPORT.source).test(css)) {
    return undefined;
  }
  return css.replace(PLAIN_IMPORT, () => utilitiesOnlyImport(withKit, source));
}
