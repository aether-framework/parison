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
 * The shared specifiers: the packages a module UI imports from the shell at run time instead of bundling them.
 *
 * @remarks
 * This list is Parison's public contract with every module bundle. The shell's import map resolves exactly these
 * specifiers to the shell's own instances, and the build preset keeps exactly these external. The rules:
 *
 * - The list only grows. Adding a specifier is a minor SDK release.
 * - Removing one, or a new major version of a shared package, is a major Parison release.
 * - A package whose object identity matters (contexts, a hooks dispatcher, a class checked with `instanceof`) is
 *   added as soon as a module needs it, because a second copy breaks silently.
 *
 * Deliberately not shared: `radix-ui` (modules reach Radix through `@parison/ui` and its `primitives`), `i18next`,
 * `react-i18next` and the router (their state reaches modules only through the SDK), `lucide-react` (stateless icons,
 * bundled per module), and `react-dom/client` (modules never create roots).
 *
 * @packageDocumentation
 */

/**
 * Every shared specifier, in the order the import map lists them.
 */
export const SHARED_SPECIFIERS = Object.freeze([
  "react",
  "react/jsx-runtime",
  "react/jsx-dev-runtime",
  "react/compiler-runtime",
  "react-dom",
  "@parison/module-sdk",
  "@parison/ui",
] as const);

/** One shared specifier. */
export type SharedSpecifier = (typeof SHARED_SPECIFIERS)[number];

/**
 * The specifiers a module bundle must never import; the build preset fails the build on each of them.
 *
 * @remarks
 * - `@parison/module-sdk/host` and `@parison/ui/shell` are the shell's side of the SDK and the UI kit.
 * - `@parison/module-sdk/testing` and `@parison/module-sdk/vite` are for a module's tests and its build. The import map
 *   does not resolve them, so a bundle would inline them, with a second copy of the SDK's contexts that the shell's
 *   provider never fills.
 *
 * Tests and the Vite configuration import them as usual; only the bundle's own module graph is checked.
 */
export const FORBIDDEN_IN_BUNDLE = Object.freeze([
  "@parison/module-sdk/host",
  "@parison/module-sdk/testing",
  "@parison/module-sdk/vite",
  "@parison/ui/shell",
] as const);

/**
 * The URL path under which the shell's development server serves the shared modules, followed by
 * {@link sharedModuleName} and `.js`.
 */
export const SHARED_DEV_PATH = "/@parison-shared/";

/**
 * The URL path under which a module's development server serves its re-export shims of the shared modules, followed
 * by {@link sharedModuleName} and `.js`.
 */
export const SHIM_DEV_PATH = "/@parison-shim/";

/**
 * Tells whether an import specifier is shared.
 *
 * @remarks
 * Only exact matches count: `react-dom/client` and `@parison/module-sdk/host` are not shared although they start with
 * a shared specifier.
 *
 * @param specifier - the specifier as written in an import
 * @returns `true` if the specifier is one of {@link SHARED_SPECIFIERS}
 */
export function isSharedSpecifier(specifier: string): specifier is SharedSpecifier {
  return (SHARED_SPECIFIERS as readonly string[]).includes(specifier);
}

/**
 * Returns the file name stem of a shared module: the specifier without `@`, with every `/` replaced by `-`.
 *
 * @remarks
 * The names are unique across the list and stable, so the development URLs and the build's chunk names follow from
 * the specifier alone.
 *
 * @example
 * ```ts
 * sharedModuleName("react/jsx-runtime");   // "react-jsx-runtime"
 * sharedModuleName("@parison/module-sdk"); // "parison-module-sdk"
 * ```
 *
 * @param specifier - a shared specifier
 * @returns the name
 */
export function sharedModuleName(specifier: SharedSpecifier): string {
  return specifier.replace(/^@/, "").replaceAll("/", "-");
}
