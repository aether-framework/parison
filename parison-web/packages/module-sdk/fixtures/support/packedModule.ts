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
 * Installs a module outside the workspace from `npm pack` tarballs of the SDK and the UI kit, without the network.
 *
 * @remarks
 * The module gets a lockfile cut from the workspace's: every package it needs, at the exact version, place and
 * integrity the workspace pins, plus the two tarballs. The registry's packages are copied from the workspace's own
 * `node_modules`, so npm's cache may be empty, and `npm install --offline` adds the tarballs. The module thus builds
 * against its own tree, as a third-party module would, with no package version that the workspace has not vetted.
 *
 * @packageDocumentation
 */

import { execFileSync } from "node:child_process";
import { cpSync, existsSync, mkdirSync, readFileSync, symlinkSync, writeFileSync } from "node:fs";
import { join, relative } from "node:path";

import { patience } from "../../src/testing/patience.ts";

/** One entry of a version 3 lockfile's `packages`. */
interface LockEntry {
  /** The installed version. */
  readonly version?: string;
  /** Where the package comes from. */
  readonly resolved?: string;
  /** The tarball's integrity in SRI form. */
  readonly integrity?: string;
  /** Whether the entry links to a workspace directory. */
  readonly link?: boolean;
  /** The commands it brings, by name, with the file that runs each. */
  readonly bin?: Readonly<Record<string, string>>;
  /** The dependencies. */
  readonly dependencies?: Readonly<Record<string, string>>;
  /** The optional dependencies. */
  readonly optionalDependencies?: Readonly<Record<string, string>>;
  /** The peer dependencies. */
  readonly peerDependencies?: Readonly<Record<string, string>>;
  /** Which peer dependencies are optional. */
  readonly peerDependenciesMeta?: Readonly<Record<string, { readonly optional?: boolean }>>;
}

/** A version 3 lockfile. */
interface Lockfile {
  /** The entries by install path, `""` being the root project. */
  readonly packages: Readonly<Record<string, LockEntry>>;
}

/** The part of a module's `package.json` the installer reads. */
interface Manifest {
  /** The package name. */
  readonly name: string;
  /** The package version. */
  readonly version: string;
  /** The dependencies. */
  readonly dependencies: Record<string, string>;
  /** The development dependencies. */
  readonly devDependencies: Record<string, string>;
}

/**
 * Bounds every `npm` run: a run that hangs, for instance waiting on the cache another build holds, is killed after two
 * minutes (on CI as much later as `patience` says), so it fails the test instead of outliving it.
 */
const BOUNDED = { timeout: patience(120_000), killSignal: "SIGKILL" } as const;

/**
 * Runs npm: the npm that started this process, which needs no command file and so works on every platform, or the one
 * on the path.
 *
 * @param args - the arguments; on Windows a run without `npm_execpath` goes through the shell, so without spaces there
 * @param cwd - the directory it runs in
 * @returns what it printed to its standard output
 * @throws Error if it fails or is killed
 */
function npm(args: readonly string[], cwd: string): string {
  const script = process.env["npm_execpath"];
  const options = { cwd, encoding: "utf8", stdio: "pipe", ...BOUNDED } as const;
  if (script !== undefined && script !== "") {
    return execFileSync(process.execPath, [script, ...args], options);
  }
  const windows = process.platform === "win32";
  return execFileSync(windows ? "npm.cmd" : "npm", args, { ...options, shell: windows });
}

/** The part of a package's `package.json` that its lockfile entry repeats. */
type PackageManifest = Pick<LockEntry, "version" | "dependencies" | "peerDependencies" | "peerDependenciesMeta">;

/** One tarball written by `npm pack --json`. */
interface PackResult {
  /** The package name. */
  readonly name: string;
  /** The tarball's file name. */
  readonly filename: string;
  /** The tarball's integrity in SRI form. */
  readonly integrity: string;
}

/** The workspace packages that are packed. */
const PACKED = ["@parison/module-sdk", "@parison/ui"] as const;

/**
 * Packs the SDK and the UI kit, points the module at the tarballs and installs it offline.
 *
 * @param repository - the workspace root, which holds `package-lock.json`
 * @param tarballs - the directory the tarballs are written to; inside `moduleDirectory`, because an install that runs in
 *   a sandbox may read nothing else
 * @param moduleDirectory - the module's web directory, holding its `package.json`
 * @param others - the directories of further packages to pack and install, such as another module's types package. They
 *   belong into the same install: adding one later makes npm 10 look up the module's peers in the registry again
 * @throws Error if a package is missing from the workspace's lockfile, or if `npm` fails
 */
export function installPackedModule(repository: string, tarballs: string, moduleDirectory: string,
  others: readonly string[] = []): void {
  const packed = JSON.parse(npm(["pack", "--json", "--pack-destination", tarballs,
    ...PACKED.flatMap((name) => ["--workspace", name])], repository)) as PackResult[];
  const workspaceLock = JSON.parse(readFileSync(join(repository, "package-lock.json"), "utf8")) as Lockfile;
  const manifestPath = join(moduleDirectory, "package.json");
  const manifest = JSON.parse(readFileSync(manifestPath, "utf8")) as Manifest;

  const sources = packed.map((result) => ({ result, entry: workspaceEntryOf(workspaceLock, result.name) as PackageManifest }));
  for (const other of others) {
    const [result] = JSON.parse(npm(["pack", "--json", "--pack-destination", tarballs], other)) as PackResult[];
    if (result === undefined) {
      throw new Error(`npm packed nothing in ${other}.`);
    }
    sources.push({ result, entry: JSON.parse(readFileSync(join(other, "package.json"), "utf8")) as PackageManifest });
  }

  const packages: Record<string, LockEntry> = {};
  const pending: { readonly name: string; readonly from: string }[] = [];
  for (const { result, entry } of sources) {
    const spec = `file:${relative(moduleDirectory, join(tarballs, result.filename)).replaceAll("\\", "/")}`;
    manifest.dependencies[result.name] = spec;
    packages[`node_modules/${result.name}`] = {
      version: entry.version,
      resolved: spec,
      integrity: result.integrity,
      dependencies: entry.dependencies,
      peerDependencies: entry.peerDependencies,
      peerDependenciesMeta: entry.peerDependenciesMeta,
    };
    pending.push(...dependenciesOf(entry).map((name) => ({ name, from: "" })));
  }
  const packedNames: readonly string[] = sources.map(({ result }) => result.name);
  for (const name of [...Object.keys(manifest.dependencies), ...Object.keys(manifest.devDependencies)]) {
    if (!packedNames.includes(name)) {
      pending.push({ name, from: "" });
    }
  }
  for (let next = pending.pop(); next !== undefined; next = pending.pop()) {
    if (packedNames.includes(next.name)) {
      continue;
    }
    const path = locate(workspaceLock, next.from, next.name);
    if (path === undefined) {
      throw new Error(`${next.name}, needed at "${next.from}", is not in the workspace's lockfile.`);
    }
    if (packages[path] !== undefined) {
      continue;
    }
    const entry = workspaceLock.packages[path];
    if (entry === undefined || entry.link === true || !path.startsWith("node_modules/")) {
      throw new Error(`${path} is not an installed package of the workspace.`);
    }
    packages[path] = entry;
    pending.push(...dependenciesOf(entry).map((name) => ({ name, from: path })));
  }

  writeFileSync(manifestPath, `${JSON.stringify(manifest, null, 2)}\n`);
  const lockfile = {
    name: manifest.name,
    version: manifest.version,
    lockfileVersion: 3,
    requires: true,
    packages: {
      "": {
        name: manifest.name,
        version: manifest.version,
        dependencies: manifest.dependencies,
        devDependencies: manifest.devDependencies,
      },
      ...Object.fromEntries(Object.entries(packages).sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0))),
    },
  };
  writeFileSync(join(moduleDirectory, "package-lock.json"), `${JSON.stringify(lockfile, null, 2)}\n`);
  // The registry's packages come from the workspace, which has the locked versions installed: npm's cache may be empty.
  // The shortest path first, because a nested package lies inside its parent's directory.
  const external = Object.keys(packages).filter((path) => !packedNames.includes(path.slice("node_modules/".length)));
  const copied: Record<string, LockEntry | undefined> = {};
  for (const path of external.sort((a, b) => a.length - b.length)) {
    const installed = join(repository, path);
    if (existsSync(installed)) {
      // Without what is nested in it: the lockfile lists that itself, if the module needs it.
      const nested = join(installed, "node_modules");
      cpSync(installed, join(moduleDirectory, path), { recursive: true, filter: (source) => source !== nested });
      copied[path] = packages[path];
      const bins = join(moduleDirectory, path.slice(0, path.lastIndexOf("node_modules/")), "node_modules", ".bin");
      mkdirSync(bins, { recursive: true });
      for (const [command, file] of Object.entries(packages[path]?.bin ?? {})) {
        symlinkSync(relative(bins, join(moduleDirectory, path, file)), join(bins, command));
      }
    }
  }
  // npm's own record of an installed tree; without it, or without the commands above, npm fetches the packages again.
  writeFileSync(join(moduleDirectory, "node_modules", ".package-lock.json"), `${JSON.stringify({
    name: manifest.name, version: manifest.version, lockfileVersion: 3, requires: true, packages: copied,
  }, null, 2)}\n`);
  npm(["install", "--offline", "--ignore-scripts", "--no-audit", "--no-fund"], moduleDirectory);
}

/**
 * Finds the lockfile entry of a workspace package from its link.
 *
 * @param lock - the workspace's lockfile
 * @param name - the package name
 * @returns the entry
 * @throws Error if the package is not a workspace package
 */
function workspaceEntryOf(lock: Lockfile, name: string): LockEntry {
  const link = lock.packages[`node_modules/${name}`];
  const entry = link?.resolved === undefined ? undefined : lock.packages[link.resolved];
  if (link?.link !== true || entry === undefined) {
    throw new Error(`${name} is not a workspace package.`);
  }
  return entry;
}

/**
 * Lists the packages an entry needs installed: its dependencies, optional dependencies and required peers.
 *
 * @param entry - the lockfile entry
 * @returns the package names
 */
function dependenciesOf(entry: LockEntry): string[] {
  const peers = Object.keys(entry.peerDependencies ?? {})
    .filter((name) => entry.peerDependenciesMeta?.[name]?.optional !== true);
  return [...Object.keys(entry.dependencies ?? {}), ...Object.keys(entry.optionalDependencies ?? {}), ...peers];
}

/**
 * Resolves a package the way Node does, over lockfile paths: the nearest `node_modules/<name>` at or above `from`.
 *
 * @param lock - the lockfile
 * @param from - the install path of the dependent, `""` for the root
 * @param name - the package name
 * @returns the install path, or `undefined` if no entry matches
 */
function locate(lock: Lockfile, from: string, name: string): string | undefined {
  let base = from;
  for (;;) {
    const candidate = base === "" ? `node_modules/${name}` : `${base}/node_modules/${name}`;
    if (lock.packages[candidate] !== undefined) {
      return candidate;
    }
    if (base === "") {
      return undefined;
    }
    const cut = base.lastIndexOf("/node_modules/");
    base = cut === -1 ? "" : base.slice(0, cut);
  }
}
