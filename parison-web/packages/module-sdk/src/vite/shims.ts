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
 * The shims a module's development server serves in place of the shared packages, and the identity probe.
 *
 * @remarks
 * In development the module's code runs inside the shell's page, but is served by the module's own Vite server. That
 * server must never hand out its own React: every shared import is rewritten to an absolute URL on the module's
 * server, whose answer is a one-line re-export of the bare specifier. The browser resolves that bare specifier with
 * the shell's import map, so the module gets the shell's instance. The URL has to be absolute, because Vite rewrites a
 * bare external or a `data:` URL to its own `/@id/` path.
 *
 * @packageDocumentation
 */

import type { ContributionContracts } from "../contracts/bundle.ts";
import type { SharedSpecifier } from "./specifiers.ts";
import { SHARED_SPECIFIERS, SHIM_DEV_PATH, sharedModuleName } from "./specifiers.ts";

/** The shared CommonJS packages, whose shell wrappers also carry a default export. */
const WITH_DEFAULT_EXPORT: ReadonlySet<SharedSpecifier> = new Set(["react", "react-dom"]);

/**
 * Returns the absolute URL of a shared specifier's shim on a module's development server.
 *
 * @example
 * ```ts
 * shimUrl("http://localhost:5174", "react/jsx-dev-runtime"); // "http://localhost:5174/@parison-shim/react-jsx-dev-runtime.js"
 * ```
 *
 * @param origin - the server's origin, without a trailing slash
 * @param specifier - the shared specifier
 * @returns the URL
 */
export function shimUrl(origin: string, specifier: SharedSpecifier): string {
  return `${origin}${SHIM_DEV_PATH}${sharedModuleName(specifier)}.js`;
}

/**
 * Returns the source of a shim: a re-export of the bare specifier, plus its default export for React and React DOM.
 *
 * @param specifier - the shared specifier
 * @returns the JavaScript source
 */
export function shimSource(specifier: SharedSpecifier): string {
  const json = JSON.stringify(specifier);
  return `export * from ${json};\n` + (WITH_DEFAULT_EXPORT.has(specifier) ? `export { default } from ${json};\n` : "");
}

/**
 * Finds the shared specifier a shim path stands for.
 *
 * @param path - a request path without query, such as `/@parison-shim/react.js`
 * @returns the specifier, or `undefined` if the path is not a shim
 */
export function shimSpecifier(path: string): SharedSpecifier | undefined {
  if (!path.startsWith(SHIM_DEV_PATH) || !path.endsWith(".js")) {
    return undefined;
  }
  const name = path.slice(SHIM_DEV_PATH.length, -".js".length);
  return SHARED_SPECIFIERS.find((specifier) => sharedModuleName(specifier) === name);
}

/** The values the build fixes in a bundle's identity probe, next to the React functions. */
export interface ProbeFields {
  /** The SDK version the bundle was compiled against. */
  readonly sdk: string;
  /** The version of each contribution contract the bundle implements. */
  readonly contracts: ContributionContracts;
}

/**
 * Returns the statements appended to a module's entry: the identity probe export.
 *
 * @remarks
 * The shell compares the probe's functions with its own using `===`; a bundle linked against another React fails
 * the comparison and is not mounted. The build-time fields are inlined as literals. The imports are aliased so they
 * never clash with the entry's own names.
 *
 * @param exportName - the probe's export name
 * @param fields - the values fixed at build time
 * @returns the JavaScript source
 */
export function probeSource(exportName: string, fields: ProbeFields): string {
  const literals = `sdk: ${JSON.stringify(fields.sdk)}, contracts: Object.freeze(${JSON.stringify(fields.contracts)})`;
  return [
    "",
    "import { useState as __parisonProbeUseState } from \"react\";",
    "import { jsx as __parisonProbeJsx } from \"react/jsx-runtime\";",
    `export const ${exportName} = Object.freeze({ useState: __parisonProbeUseState, jsx: __parisonProbeJsx, `
      + `${literals} });`,
    "",
  ].join("\n");
}
