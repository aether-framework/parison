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
 * Loading the build tools and reading package versions from the module's own dependency tree.
 *
 * @remarks
 * A module built outside the Parison repository brings its own Vite, React plugin and Tailwind. The preset never
 * imports them from its own location: it resolves each from the module's package root with `createRequire`, so the
 * module's installed versions build the bundle and are the versions the descriptor records.
 *
 * @packageDocumentation
 */

import { existsSync, readFileSync } from "node:fs";
import { createRequire } from "node:module";
import { dirname, join, parse } from "node:path";
import { pathToFileURL } from "node:url";

/**
 * The resolver of one package root: `require.resolve` anchored at the root's `package.json`.
 */
export interface PackageResolver {
  /** The directory that holds the module's `package.json`. */
  readonly root: string;
  /**
   * Resolves a specifier as Node would from the package root.
   *
   * @param specifier - the bare specifier
   * @returns the absolute file path
   * @throws Error if the package is not installed in the root's tree
   */
  resolve(specifier: string): string;
}

/**
 * Finds the nearest directory at or above `start` that contains a `package.json`.
 *
 * @param start - the directory to start in
 * @returns the directory
 * @throws Error if no directory up to the file system root contains one
 */
export function findPackageRoot(start: string): string {
  let directory = start;
  for (;;) {
    if (existsSync(join(directory, "package.json"))) {
      return directory;
    }
    const parent = dirname(directory);
    if (parent === directory) {
      throw new Error(`No package.json found in ${start} or any directory above it; run Vite from the module's package.`);
    }
    directory = parent;
  }
}

/**
 * Creates the resolver of a package root.
 *
 * @param root - the directory that holds the `package.json`
 * @returns the resolver
 */
export function packageResolver(root: string): PackageResolver {
  const require = createRequire(join(root, "package.json"));
  return {
    root,
    resolve(specifier: string): string {
      return require.resolve(specifier);
    },
  };
}

/**
 * Finds the `package.json` of an installed package.
 *
 * @remarks
 * Tries `<name>/package.json` first. Packages that do not export it are found by resolving their main entry and
 * walking up to the `package.json` whose `name` matches.
 *
 * @param resolver - the package root to resolve from
 * @param name - the package name
 * @returns the absolute path, or `undefined` if the package is not installed
 */
export function findPackageJson(resolver: PackageResolver, name: string): string | undefined {
  try {
    return resolver.resolve(`${name}/package.json`);
  } catch {
    // Not exported or not installed; try the main entry below.
  }
  let entry: string;
  try {
    entry = resolver.resolve(name);
  } catch {
    return undefined;
  }
  let directory = dirname(entry);
  const top = parse(directory).root;
  while (directory !== top) {
    const candidate = join(directory, "package.json");
    if (existsSync(candidate) && readPackageName(candidate) === name) {
      return candidate;
    }
    directory = dirname(directory);
  }
  return undefined;
}

/**
 * Reads the `name` of a `package.json`.
 *
 * @param path - the file
 * @returns the name, or `undefined` if the file has none
 */
function readPackageName(path: string): string | undefined {
  const manifest = JSON.parse(readFileSync(path, "utf8")) as { readonly name?: unknown };
  return typeof manifest.name === "string" ? manifest.name : undefined;
}

/**
 * Reads the version of an installed package.
 *
 * @param resolver - the package root to resolve from
 * @param name - the package name
 * @returns the version, or `undefined` if the package is not installed
 * @throws Error if the package's `package.json` has no string `version`
 */
export function installedVersion(resolver: PackageResolver, name: string): string | undefined {
  const path = findPackageJson(resolver, name);
  if (path === undefined) {
    return undefined;
  }
  const manifest = JSON.parse(readFileSync(path, "utf8")) as { readonly version?: unknown };
  if (typeof manifest.version !== "string") {
    throw new Error(`${path} has no version.`);
  }
  return manifest.version;
}

/**
 * Imports a package from the module's tree.
 *
 * @typeParam T - the type of the module namespace
 * @param resolver - the package root to resolve from
 * @param name - the package name
 * @param reason - why the module needs the package, for the error message
 * @returns the module namespace
 * @throws Error naming the package and the root if it is not installed there
 */
export async function importFromRoot<T>(resolver: PackageResolver, name: string, reason: string): Promise<T> {
  let path: string;
  try {
    path = resolver.resolve(name);
  } catch (cause) {
    throw new Error(`"${name}" is not installed in ${resolver.root}; a module UI needs it ${reason}. `
      + `Add it to the module's devDependencies.`, { cause });
  }
  return (await import(pathToFileURL(path).href)) as T;
}
