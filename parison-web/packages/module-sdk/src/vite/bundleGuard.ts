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
 * The bundle guard: a module bundle links against the shell's React and imports nothing the shell does not map.
 *
 * @remarks
 * A bundle that carries its own React renders, but its first hook call fails inside the shell's tree. A bundle that
 * imports a bare specifier the import map does not resolve fails to load at all. Both are reported at build time,
 * where the author can still fix them.
 *
 * The preset already refuses the forbidden entry points while it resolves imports; the guard looks at the finished
 * chunks as a second line, for whatever a plugin, an alias or a dependency's own bundle slipped past the resolver.
 *
 * @packageDocumentation
 */

import { apiImportMessage, isApiPackageSpecifier } from "./api.ts";
import { FORBIDDEN_IN_BUNDLE as FORBIDDEN_SPECIFIERS, isSharedSpecifier } from "./specifiers.ts";

/**
 * The entry points a bundle must never import, from `specifiers.ts`, typed for lookups of any string.
 */
export const FORBIDDEN_IN_BUNDLE: readonly string[] = FORBIDDEN_SPECIFIERS;

/** The part of an output chunk the guard reads. */
export interface GuardedChunk {
  /** The chunk's file name in the output directory. */
  readonly fileName: string;
  /** The absolute ids of the modules the chunk contains. */
  readonly moduleIds: readonly string[];
  /** The chunk's static imports: file names of other chunks or external specifiers. */
  readonly imports: readonly string[];
  /** The chunk's dynamic imports, in the same form. */
  readonly dynamicImports: readonly string[];
  /** The chunk's code. */
  readonly code: string;
}

/** A module id inside an extension API package, installed or linked. */
const API_PACKAGE_MODULE = /[\\/]node_modules[\\/](@parison-api[\\/][^\\/]+)[\\/]/;

/** A module id inside React's or React DOM's installed package. */
const REACT_IMPLEMENTATION = /[\\/]node_modules[\\/](react|react-dom)[\\/]/;

/**
 * The assignments only React's and React DOM's implementations make, also when a dependency ships them inlined in
 * its own bundle.
 */
const REACT_IN_CODE = /\.__(?:CLIENT|DOM)_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE\s*=(?!=)/;

/** The text of Rolldown's helper for a `require()` it could not resolve at build time. */
const REQUIRE_HELPER = "Calling `require` for";

/**
 * A module id inside the SDK's shell, test or build part, or the UI kit's shell part, from the workspace or from a
 * package installation, as sources or as the built `target/dist`.
 */
const FORBIDDEN_MODULE = new RegExp("[\\\\/](?:@parison[\\\\/]module-sdk|packages[\\\\/]module-sdk)[\\\\/]"
  + "(?:target[\\\\/]dist|src)[\\\\/](host|testing|vite)[\\\\/]"
  + "|[\\\\/](?:@parison[\\\\/]ui|packages[\\\\/]ui)[\\\\/](?:target[\\\\/]dist|src)[\\\\/](shell)\\.[jt]sx?$");

/**
 * Checks the chunks of a module bundle.
 *
 * @remarks
 * An import counts as a chunk of the bundle when its name is one of `fileNames`; every other import is a specifier
 * left for the browser, and only the shared specifiers pass, except `react/jsx-dev-runtime`, whose `jsxDEV` the
 * production shell does not have. URLs fail too: a module loads code only from its own bundle and the shell.
 *
 * A chunk also fails when it contains React or React DOM, by module id or by the code of an inlined copy; when it
 * contains the SDK's shell, test or build part or the UI kit's shell part; or when it calls Rolldown's `require`
 * helper, which throws in the browser.
 *
 * @example
 * ```ts
 * checkChunks([{ fileName: "entry-1a2b3c4d.js", moduleIds: [], imports: ["react", "lucide-react"], dynamicImports: [],
 *   code: "" }], new Set(["entry-1a2b3c4d.js"]));
 * // ['entry-1a2b3c4d.js imports "lucide-react", which the shell does not provide; …']
 * ```
 *
 * @param chunks - the output chunks
 * @param fileNames - the file names of every output file
 * @returns one message per problem, in chunk order; empty when the bundle passes
 */
export function checkChunks(chunks: readonly GuardedChunk[], fileNames: ReadonlySet<string>): string[] {
  const problems: string[] = [];
  for (const chunk of chunks) {
    const react = chunk.moduleIds.filter((id) => REACT_IMPLEMENTATION.test(id)).map((id) => packagePath(id));
    if (react.length > 0) {
      problems.push(`${chunk.fileName} contains React itself (${react.join(", ")}); React must come from the shell, `
        + "so react and react-dom stay external. A plugin or configuration overrides the preset's externals");
    } else if (REACT_IN_CODE.test(chunk.code)) {
      problems.push(`${chunk.fileName} contains a copy of React inside a dependency's bundle; React must come from the `
        + "shell, so use a build of that dependency that imports react instead of inlining it");
    }
    const apis = new Set(chunk.moduleIds.map((id) => API_PACKAGE_MODULE.exec(id)?.[1]?.replaceAll("\\", "/"))
      .filter((name) => name !== undefined));
    for (const name of apis) {
      problems.push(`${chunk.fileName} contains ${name}: ${apiImportMessage("", name)}`);
    }
    const parts = new Set(chunk.moduleIds.map((id) => FORBIDDEN_MODULE.exec(id))
      .filter((match) => match !== null)
      .map((match) => (match[2] === undefined ? `@parison/module-sdk/${match[1] ?? ""}` : "@parison/ui/shell")));
    for (const part of parts) {
      problems.push(`${chunk.fileName} contains ${part}, which never runs in a module bundle; a plugin or alias `
        + "resolved it past the preset");
    }
    if (chunk.code.includes(REQUIRE_HELPER)) {
      problems.push(`${chunk.fileName} calls require() for a package the bundle does not contain, which throws in the `
        + "browser; a CommonJS dependency requires a package that is neither bundled nor shared");
    }
    for (const specifier of [...chunk.imports, ...chunk.dynamicImports]) {
      const problem = importProblem(chunk.fileName, specifier, fileNames);
      if (problem !== undefined) {
        problems.push(problem);
      }
    }
  }
  return problems;
}

/**
 * Checks one import of a chunk.
 *
 * @param fileName - the importing chunk
 * @param specifier - the import
 * @param fileNames - the file names of every output file
 * @returns the message, or `undefined` if the import is allowed
 */
function importProblem(fileName: string, specifier: string, fileNames: ReadonlySet<string>): string | undefined {
  if (specifier === "react/jsx-dev-runtime") {
    return `${fileName} imports "react/jsx-dev-runtime", whose jsxDEV is undefined in the production shell; compile `
      + "JSX for production, or import \"react/jsx-runtime\"";
  }
  if (fileNames.has(specifier) || isSharedSpecifier(specifier)) {
    return undefined;
  }
  if (isApiPackageSpecifier(specifier)) {
    return `${fileName}: ${apiImportMessage("", specifier)}`;
  }
  if (FORBIDDEN_IN_BUNDLE.includes(specifier)) {
    const instead = specifier.startsWith("@parison/ui/") ? "@parison/ui" : "@parison/module-sdk";
    return `${fileName} imports "${specifier}", which never runs in a module bundle; import "${instead}" instead`;
  }
  if (specifier === "react-dom/client") {
    return `${fileName} imports "react-dom/client"; module views are rendered by the shell and never create roots`;
  }
  return `${fileName} imports "${specifier}", which the shell does not provide; bundle it instead of marking it `
    + "external";
}

/**
 * Shortens a module id to its path from the last `node_modules` on, with `/` separators.
 *
 * @param id - an absolute module id
 * @returns the shortened path
 */
function packagePath(id: string): string {
  const path = id.replaceAll("\\", "/");
  const index = path.lastIndexOf("/node_modules/");
  return index === -1 ? path : path.slice(index + "/node_modules/".length);
}
