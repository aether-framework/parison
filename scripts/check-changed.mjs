#!/usr/bin/env node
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
 * Runs the checks and tests of what a change touches, and of what depends on it: the fast loop while working.
 *
 * @remarks
 * ```
 * node scripts/check-changed.mjs                 # against main
 * node scripts/check-changed.mjs --base feature  # against another branch or commit
 * node scripts/check-changed.mjs --list          # print the plan, run nothing
 * ```
 *
 * **What counts as changed.** Every file that differs between the merge base of `--base` (default `main`) and the
 * working tree: committed on this branch, staged, unstaged and untracked (ignored files never).
 *
 * **Where a file belongs.**
 * - A file inside an npm workspace package belongs to that package: the shell (`parison-web`), its packages
 *   (`@parison/module-sdk`, `@parison/ui`) or a module's UI (`src/main/web`). Packages without a `verify` script of
 *   their own, such as the SDK and the UI kit, are checked by the package around them, the shell. `parison-web/scripts`
 *   and the root `package.json`, `package-lock.json` and `.npmrc` serve every package and reach all of them.
 * - Any other file belongs to the Maven module of the nearest `pom.xml`; a `pom.xml` always belongs to its module, and
 *   the pom of a parent reaches every module below it.
 * - The root `pom.xml`, `.mvn/` and `build-config/` (Checkstyle and the license header) reach everything. `scripts/`
 *   runs its own tests. Every other file outside a module (documentation, notes, anything else) runs nothing,
 *   and the plan says so.
 *
 * **What depends on what.** Maven modules reach the modules that depend on them, read from the poms (dependencies of
 * any scope, a parent's dependencies counting for its children). Web packages reach the packages that depend on them
 * in the npm workspace, including a `file:` dependency on another module's `target/dist-api`. A change in the SDK or
 * the UI kit therefore checks the shell and every module UI; a change in the module API or the server reaches the
 * server's tests, a change in one module UI only that UI (and Glazz2D's, for the Map UI it builds against).
 *
 * **What runs.** In this order, each step's output printed in one piece when it ends:
 * 1. the npm workspace install, skipped by its own script while `node_modules` matches the lock file;
 * 2. the build of `@parison/module-sdk` and `@parison/ui` into their `target/dist`, when a module UI is checked or
 *    built and the build is missing, older than their sources, or they changed;
 * 3. the web checks of every affected package, side by side, the same lanes its `verify` runs (license headers,
 *    ESLint, the type check, the pure and the component tests, the build), with the seeded tests at their gate share;
 *    a UI that builds against another module's `target/dist-api` waits for that module's build. While a module UI
 *    uses the libraries, the shell's lanes leave out `build:packages`, which empties their `target/dist` first: they
 *    were built in step 2 or are up to date, and a UI loading them must never find them gone;
 * 4. `mvn -B verify -pl <modules> -am` for the affected Maven modules: the UIs checked in step 3 are not built again
 *    (`-Dparison.web.<name>.skip=true`), the UI of a module whose own files (its pom, say) changed runs its full
 *    `verify` as in the gate, and the other UIs the reactor carries only run their Vite build for the jar
 *    (`-Dparison.web.<name>.script=build`);
 * 5. the tests of `scripts/`, when it changed.
 *
 * With the plan it prints the source layout findings of `structure.mjs` that concern the changed files (a crowded
 * package or directory they sit in, a long file, a deep or internal import); like that report, they never fail.
 *
 * **The server's tests** run when the server, the module API or a module jar the tests load changed, through the
 * dependency graph. They run on H2 alone (`-Dparison.test.postgres.skip=true`, which makes the H2 run include the
 * SQL-heavy classes) unless the change touches SQL: then both runs go as in the gate, the SQL-heavy classes on
 * PostgreSQL. A change touches SQL when it changes, in the server, a resource below `src/main/resources/db/`, an
 * `application` configuration, a file of a `persistence` package, a Java file whose text uses JDBC or JPA, or a test
 * class of the PostgreSQL selection; or any pom of the server or its test modules; or anything that reaches everything.
 *
 * The exit code is 0 when every step passed, 1 when one failed, and 2 for a wrong command line or base. A summary at
 * the end lists each step with its time.
 *
 * @packageDocumentation
 */

import { execFileSync, spawn } from "node:child_process";
import { existsSync, readFileSync, readdirSync, statSync } from "node:fs";
import { dirname, join, posix, resolve } from "node:path";
import { performance } from "node:perf_hooks";
import { fileURLToPath, pathToFileURL } from "node:url";

import { analyze, format as formatLayout, scan as scanLayout } from "./structure.mjs";

/** The repository root: the parent of this script's directory. */
const repositoryRoot = resolve(dirname(fileURLToPath(import.meta.url)), "..");

/** The module the server's tests run from; changes to it are checked for SQL. */
export const SERVER_MODULE = "parison-server";

/** The module of the server's H2 test run. */
export const H2_MODULE = "parison-server-tests/h2";

/** The module of the server's PostgreSQL test run. */
export const POSTGRES_MODULE = "parison-server-tests/postgresql";

/** The module that holds the two server test runs; any pom in it counts as an SQL change. */
export const SERVER_TESTS_MODULE = "parison-server-tests";

/** Files and directories at the root that reach every module and package. */
const EVERYTHING = ["pom.xml", ".mvn/", "build-config/"];

/** Files and directories that reach every web package. */
const ALL_WEB = ["package.json", "package-lock.json", ".npmrc", "parison-web/scripts/"];

/** The directory of the repository's own scripts, whose tests run when it changes. */
const SCRIPTS = "scripts/";

/** Text in a Java file of the server that marks it as reading or writing the database. */
const SQL_TEXT = new RegExp(
  "\\b(JdbcTemplate|JdbcClient|NamedParameterJdbcTemplate|EntityManager|createNativeQuery)\\b"
  + "|@Query\\b|@Entity\\b|@Table\\b",
);

// ---------------------------------------------------------------------------------------------------------------------
// The command line
// ---------------------------------------------------------------------------------------------------------------------

/**
 * Reads the command line.
 *
 * @param argv - the arguments after the script's name
 * @returns the base to compare against, whether to only list the plan, and whether help was asked for
 * @throws Error if an argument is unknown or `--base` has no value
 */
export function parseArguments(argv) {
  const options = { base: "main", list: false, help: false };
  for (let index = 0; index < argv.length; index++) {
    const argument = argv[index];
    if (argument === "--list") {
      options.list = true;
    } else if (argument === "--help" || argument === "-h") {
      options.help = true;
    } else if (argument === "--base") {
      const value = argv[++index];
      if (value === undefined || value.startsWith("--")) {
        throw new Error("--base needs a branch, tag or commit");
      }
      options.base = value;
    } else if (argument.startsWith("--base=")) {
      options.base = argument.slice("--base=".length);
      if (options.base.length === 0) {
        throw new Error("--base needs a branch, tag or commit");
      }
    } else {
      throw new Error(`unknown argument: ${argument}`);
    }
  }
  return options;
}

// ---------------------------------------------------------------------------------------------------------------------
// The Maven reactor
// ---------------------------------------------------------------------------------------------------------------------

/**
 * Removes XML comments and every block of the given elements from a pom's text.
 *
 * @param text - the pom's text
 * @param elements - the names of the elements whose blocks go
 * @returns the text without them
 */
function strip(text, elements) {
  let result = text.replace(/<!--[\s\S]*?-->/g, "");
  for (const element of elements) {
    result = result.replace(new RegExp(`<${element}>[\\s\\S]*?</${element}>`, "g"), "");
  }
  return result;
}

/**
 * Reads the Maven reactor below a root directory, following `<modules>` from the root pom.
 *
 * @param root - the absolute repository root
 * @returns the modules by directory (relative, with `/`; `""` for the root), each with its artifact id, whether it
 *   is an aggregator, its parent's directory, its children, the artifact ids of the reactor modules it depends on
 *   directly (any scope, its parents' dependencies included), the web switch name its pom declares
 *   (`parison.web.<name>.script`), and the pom's text without comments
 */
export function readReactor(root) {
  const raw = new Map();
  const visit = (directory, parent) => {
    const text = readFileSync(join(root, directory, "pom.xml"), "utf8");
    const plain = strip(text, []);
    const own = strip(plain, ["parent"]);
    const artifactId = /<artifactId>\s*([^<\s]+)\s*<\/artifactId>/.exec(own)?.[1] ?? directory;
    const packaging = /<packaging>\s*([^<\s]+)\s*<\/packaging>/.exec(own)?.[1] ?? "jar";
    const modulesBlock = /<modules>([\s\S]*?)<\/modules>/.exec(strip(own, ["profiles"]))?.[1] ?? "";
    const children = [...modulesBlock.matchAll(/<module>\s*([^<\s]+)\s*<\/module>/g)]
      .map((match) => posix.normalize(posix.join(directory, match[1])));
    const dependencyText = strip(own, ["dependencyManagement", "build", "pluginManagement"]);
    const dependencies = [...dependencyText.matchAll(/<dependency>([\s\S]*?)<\/dependency>/g)]
      .map((match) => /<artifactId>\s*([^<\s]+)\s*<\/artifactId>/.exec(match[1])?.[1])
      .filter((id) => id !== undefined);
    const webSwitch = /<parison\.web\.([A-Za-z0-9-]+)\.script>/.exec(plain)?.[1];
    raw.set(directory, { directory, artifactId, packaging, parent, children, dependencies, webSwitch, text: plain });
    for (const child of children) {
      visit(child, directory);
    }
  };
  visit("", null);
  const ids = new Set([...raw.values()].map((module) => module.artifactId));
  const modules = new Map();
  for (const module of raw.values()) {
    const inherited = new Set();
    for (let current = module; current !== undefined && current !== null; current = raw.get(current.parent)) {
      for (const id of current.dependencies) {
        if (ids.has(id) && id !== module.artifactId) {
          inherited.add(id);
        }
      }
      if (current.parent === null) {
        break;
      }
    }
    modules.set(module.directory, { ...module, dependencies: [...inherited].sort() });
  }
  return modules;
}

/**
 * Lists a module's directory and those of every module below it.
 *
 * @param modules - the reactor
 * @param directory - the module's directory
 * @returns the directories, the module's own first
 */
function withDescendants(modules, directory) {
  const result = [directory];
  for (const child of modules.get(directory)?.children ?? []) {
    result.push(...withDescendants(modules, child));
  }
  return result;
}

/**
 * Adds every module that depends on one of the given modules, directly or not.
 *
 * @param modules - the reactor
 * @param selected - the directories of the changed modules
 * @returns the directories of the changed modules and of all their dependents, sorted
 */
export function mavenDependents(modules, selected) {
  const byId = new Map([...modules.values()].map((module) => [module.artifactId, module.directory]));
  const result = new Set(selected);
  let grew = true;
  while (grew) {
    grew = false;
    for (const module of modules.values()) {
      if (!result.has(module.directory)
        && module.dependencies.some((id) => result.has(byId.get(id)))) {
        result.add(module.directory);
        grew = true;
      }
    }
  }
  return [...result].sort();
}

/**
 * Adds every module the given modules depend on, directly or not, and their parents: what `-am` builds.
 *
 * @param modules - the reactor
 * @param selected - the directories of the selected modules
 * @returns the directories of the selected modules and everything they need, sorted
 */
export function mavenUpstream(modules, selected) {
  const byId = new Map([...modules.values()].map((module) => [module.artifactId, module.directory]));
  const result = new Set();
  const visit = (directory) => {
    if (directory === null || directory === undefined || result.has(directory)) {
      return;
    }
    result.add(directory);
    const module = modules.get(directory);
    visit(module.parent);
    for (const id of module.dependencies) {
      visit(byId.get(id));
    }
  };
  for (const directory of selected) {
    visit(directory);
  }
  return [...result].sort();
}

// ---------------------------------------------------------------------------------------------------------------------
// The npm workspace
// ---------------------------------------------------------------------------------------------------------------------

/**
 * Reads the npm workspace of the root `package.json`; a pattern may end in `/*` for every directory below it.
 *
 * @param root - the absolute repository root
 * @returns the packages by name, each with its directory (relative, with `/`), its scripts, the names of the
 *   workspace packages it depends on, and the directories its `file:` dependencies point to (relative)
 */
export function readWorkspace(root) {
  const manifest = JSON.parse(readFileSync(join(root, "package.json"), "utf8"));
  const directories = [];
  for (const pattern of manifest.workspaces ?? []) {
    if (pattern.endsWith("/*")) {
      const parent = pattern.slice(0, -2);
      if (existsSync(join(root, parent))) {
        for (const entry of readdirSync(join(root, parent)).sort()) {
          if (existsSync(join(root, parent, entry, "package.json"))) {
            directories.push(posix.join(parent, entry));
          }
        }
      }
    } else if (existsSync(join(root, pattern, "package.json"))) {
      directories.push(posix.normalize(pattern));
    }
  }
  const packages = new Map();
  const raw = directories.map((directory) => ({
    directory,
    manifest: JSON.parse(readFileSync(join(root, directory, "package.json"), "utf8")),
  }));
  const names = new Set(raw.map((entry) => entry.manifest.name));
  for (const { directory, manifest: pkg } of raw) {
    const all = { ...pkg.dependencies, ...pkg.devDependencies, ...pkg.peerDependencies, ...pkg.optionalDependencies };
    const dependencies = Object.keys(all).filter((name) => names.has(name)).sort();
    const fileDependencies = Object.values(all)
      .filter((version) => typeof version === "string" && version.startsWith("file:"))
      .map((version) => posix.normalize(posix.join(directory, version.slice("file:".length))));
    packages.set(pkg.name, { name: pkg.name, directory, scripts: pkg.scripts ?? {}, dependencies, fileDependencies });
  }
  return packages;
}

/**
 * Tells whether a path lies in a directory or is that directory.
 *
 * @param path - a relative path with `/`
 * @param directory - a relative directory with `/`; `""` is the root
 * @returns `true` if the path is the directory or below it
 */
function inside(path, directory) {
  return directory === "" || path === directory || path.startsWith(`${directory}/`);
}

/**
 * Returns the package that checks a package: itself when it has a `verify` script, otherwise the nearest package
 * around it that has one.
 *
 * @param packages - the workspace
 * @param name - the package's name
 * @returns the checking package's name, or `undefined` if none checks it
 */
export function checkerOf(packages, name) {
  const target = packages.get(name);
  if (target.scripts.verify !== undefined) {
    return name;
  }
  let best;
  for (const candidate of packages.values()) {
    if (candidate.scripts.verify !== undefined && candidate.name !== name
      && inside(target.directory, candidate.directory)
      && (best === undefined || candidate.directory.length > best.directory.length)) {
      best = candidate;
    }
  }
  return best?.name;
}

/**
 * Returns the package that builds a `file:` dependency: the package that lies in the module whose directory holds
 * the dependency, the module being the nearest one around it.
 *
 * @param packages - the workspace
 * @param modules - the reactor
 * @param path - the dependency's directory, relative
 * @returns the producing package's name, or `undefined` if no package builds it
 */
export function producerOf(packages, modules, path) {
  const module = nearestModule(modules, path);
  if (module === undefined || module === "") {
    return undefined;
  }
  return [...packages.values()].find((candidate) => inside(candidate.directory, module)
    && candidate.scripts.verify !== undefined)?.name;
}

/**
 * Adds every package that depends on one of the given packages, by name or through a `file:` dependency on what
 * one of them builds, directly or not.
 *
 * @param packages - the workspace
 * @param modules - the reactor
 * @param selected - the names of the changed packages
 * @returns the names of the changed packages and of all their dependents, sorted
 */
export function webDependents(packages, modules, selected) {
  const result = new Set(selected);
  let grew = true;
  while (grew) {
    grew = false;
    for (const pkg of packages.values()) {
      if (result.has(pkg.name)) {
        continue;
      }
      const producers = pkg.fileDependencies.map((path) => producerOf(packages, modules, path));
      if (pkg.dependencies.some((name) => result.has(name))
        || producers.some((name) => name !== undefined && result.has(name))) {
        result.add(pkg.name);
        grew = true;
      }
    }
  }
  return [...result].sort();
}

// ---------------------------------------------------------------------------------------------------------------------
// Classifying the changed files
// ---------------------------------------------------------------------------------------------------------------------

/**
 * Returns the directory of the Maven module a path belongs to: the nearest module around it, never the root.
 *
 * @param modules - the reactor
 * @param path - a relative path with `/`
 * @returns the module's directory, or `undefined` outside every module
 */
function nearestModule(modules, path) {
  let best;
  for (const directory of modules.keys()) {
    if (directory !== "" && inside(path, directory) && (best === undefined || directory.length > best.length)) {
      best = directory;
    }
  }
  return best;
}

/**
 * Returns the workspace package a path belongs to: the nearest package around it.
 *
 * @param packages - the workspace
 * @param path - a relative path with `/`
 * @returns the package's name, or `undefined` outside every package
 */
function nearestPackage(packages, path) {
  let best;
  for (const pkg of packages.values()) {
    if (inside(path, pkg.directory) && (best === undefined || pkg.directory.length > best.directory.length)) {
      best = pkg;
    }
  }
  return best?.name;
}

/**
 * Tells whether a path matches one of the given prefixes: a directory ending in `/`, or a file named exactly.
 *
 * @param path - a relative path with `/`
 * @param prefixes - the prefixes
 * @returns `true` if one matches
 */
function matchesAny(path, prefixes) {
  return prefixes.some((prefix) => (prefix.endsWith("/") ? path.startsWith(prefix) : path === prefix));
}

/**
 * Translates Surefire's class patterns into regular expressions over a class's path without extension.
 *
 * @param patterns - the comma-separated patterns, such as `de/acme/**` followed by `/*Test`
 * @returns the expressions
 */
export function classPatterns(patterns) {
  return patterns.split(",").map((part) => part.trim()).filter((part) => part.length > 0).map((part) => {
    let regex = "";
    let index = 0;
    const glob = part.replace(/\.(class|java)$/, "");
    while (index < glob.length) {
      if (glob.startsWith("**/", index)) {
        regex += "(?:[^/]+/)*";
        index += 3;
      } else if (glob.startsWith("**", index)) {
        regex += ".*";
        index += 2;
      } else {
        const character = glob[index];
        if (character === "*") {
          regex += "[^/]*";
        } else if (character === "?") {
          regex += "[^/]";
        } else {
          regex += character.replace(/[.+^${}()|[\]\\]/g, "\\$&");
        }
        index++;
      }
    }
    return new RegExp(`^${regex}$`);
  });
}

/**
 * Tells whether a changed file of the server or its test modules touches SQL (see the rule in the description).
 *
 * @param path - the file's relative path
 * @param text - the file's current text, or `undefined` if it was deleted or is not read
 * @param sqlTests - the PostgreSQL selection as regular expressions over class paths
 * @returns `true` if the change touches SQL
 */
export function touchesSql(path, text, sqlTests) {
  if (path.endsWith("/pom.xml") && (inside(path, SERVER_MODULE) || inside(path, SERVER_TESTS_MODULE))) {
    return true;
  }
  if (!inside(path, SERVER_MODULE)) {
    return false;
  }
  const local = path.slice(SERVER_MODULE.length + 1);
  if (local.startsWith("src/main/resources/db/") || /^src\/main\/resources\/application[^/]*$/.test(local)) {
    return true;
  }
  if (/\/persistence\//.test(local)) {
    return true;
  }
  const test = /^src\/test\/java\/(.+)\.java$/.exec(local);
  if (test !== null && sqlTests.some((pattern) => pattern.test(test[1]))) {
    return true;
  }
  return local.endsWith(".java") && text !== undefined && SQL_TEXT.test(text);
}

/**
 * Sorts the changed files into the modules and packages they belong to.
 *
 * @param files - the changed files, relative with `/`
 * @param model - the reactor (`modules`), the workspace (`packages`) and the PostgreSQL selection (`sqlTests`)
 * @param read - reads a file's current text, `undefined` if it is gone
 * @returns for each file where it belongs (`files`), the changed Maven modules (`maven`), the changed packages
 *   (`web`), whether the repository scripts changed (`scripts`), whether a change touches SQL (`sql`) and whether one
 *   reaches everything (`everything`)
 */
export function classify(files, model, read) {
  const { modules, packages, sqlTests } = model;
  const maven = new Set();
  const web = new Set();
  const placed = [];
  let scripts = false;
  let sql = false;
  let everything = false;
  for (const path of files) {
    if (matchesAny(path, EVERYTHING)) {
      everything = true;
      sql = true;
      placed.push({ path, place: "everything" });
      continue;
    }
    if (matchesAny(path, ALL_WEB)) {
      for (const name of packages.keys()) {
        web.add(name);
      }
      placed.push({ path, place: "every web package" });
      continue;
    }
    if (path.startsWith(SCRIPTS)) {
      scripts = true;
      placed.push({ path, place: "repository scripts" });
      continue;
    }
    const isPom = path === "pom.xml" || path.endsWith("/pom.xml");
    const pkg = isPom ? undefined : nearestPackage(packages, path);
    if (pkg !== undefined) {
      web.add(pkg);
      placed.push({ path, place: `web ${pkg}` });
      continue;
    }
    const module = nearestModule(modules, path);
    if (module !== undefined) {
      const reached = isPom && path === `${module}/pom.xml` ? withDescendants(modules, module) : [module];
      for (const directory of reached) {
        maven.add(directory);
      }
      if (touchesSql(path, read(path), sqlTests)) {
        sql = true;
      }
      placed.push({ path, place: `maven ${module}` });
      continue;
    }
    placed.push({ path, place: "outside any module" });
  }
  if (everything) {
    for (const directory of modules.keys()) {
      if (directory !== "") {
        maven.add(directory);
      }
    }
    for (const name of packages.keys()) {
      web.add(name);
    }
  }
  return { files: placed, maven: [...maven].sort(), web: [...web].sort(), scripts, sql, everything };
}

// ---------------------------------------------------------------------------------------------------------------------
// The plan
// ---------------------------------------------------------------------------------------------------------------------

/**
 * Returns the newest modification time of the files below a path, `0` if there are none.
 *
 * @param path - an absolute file or directory
 * @returns the time in milliseconds
 */
function newest(path) {
  if (!existsSync(path)) {
    return 0;
  }
  const stat = statSync(path);
  if (!stat.isDirectory()) {
    return stat.mtimeMs;
  }
  let result = 0;
  for (const entry of readdirSync(path)) {
    if (entry !== "node_modules" && entry !== "target") {
      result = Math.max(result, newest(join(path, entry)));
    }
  }
  return result;
}

/**
 * Tells whether a package's build output is missing or older than its sources.
 *
 * @param root - the absolute repository root
 * @param directory - the package's directory, relative
 * @param output - the build output's directory, relative to the package
 * @returns `true` if it needs building
 */
function stale(root, directory, output) {
  const built = join(root, directory, output);
  if (!existsSync(built)) {
    return true;
  }
  let oldest = Infinity;
  const walk = (path) => {
    for (const entry of readdirSync(path)) {
      const child = join(path, entry);
      const stat = statSync(child);
      if (stat.isDirectory()) {
        walk(child);
      } else {
        oldest = Math.min(oldest, stat.mtimeMs);
      }
    }
  };
  walk(built);
  return oldest === Infinity || newest(join(root, directory)) > oldest;
}

/**
 * Reads the lanes of a package's `verify` script, if it runs them through `run-lanes.mjs`.
 *
 * @param script - the `verify` script
 * @returns the path of `run-lanes.mjs` as written and the lanes, or `undefined` for another kind of script
 */
export function lanesOf(script) {
  const match = /(?:^|&&\s*)node\s+(\S*run-lanes\.mjs)\s+([^&]+)$/.exec(script.trim());
  if (match === null) {
    return undefined;
  }
  return { runner: match[1], lanes: match[2].trim().split(/\s+/) };
}

/**
 * Plans the steps for a classification.
 *
 * @param classification - the result of {@link classify}
 * @param model - the reactor (`modules`) and the workspace (`packages`)
 * @param state - `stale(directory, output)` tells whether a package's build output must be built first
 * @returns the affected Maven modules (`maven`), the checked web packages (`web`), the decision about the server's
 *   tests (`serverTests`), and the steps, each with an id, a title, a working directory (relative), a command, its
 *   arguments, the ids it waits for, and whether its output streams (`stream`)
 */
export function plan(classification, model, state) {
  const { modules, packages } = model;
  const steps = [];
  const add = (step) => {
    steps.push({ after: [], stream: false, ...step });
    return step.id;
  };

  // The web packages to check.
  const reachedWeb = webDependents(packages, modules, classification.web);
  const checkers = [...new Set(reachedWeb.map((name) => checkerOf(packages, name)))]
    .filter((name) => name !== undefined)
    .sort();

  // The Maven modules to build, and what -am adds.
  let maven = mavenDependents(modules, classification.maven)
    .filter((directory) => directory !== "" && !(modules.get(directory).packaging === "pom"
      && modules.get(directory).children.length > 0));
  let serverTests = "not affected";
  const definedProperties = [];
  if (maven.includes(H2_MODULE) || maven.includes(POSTGRES_MODULE)) {
    if (classification.sql) {
      serverTests = "H2 and PostgreSQL, as in the gate: the change touches SQL";
      maven = [...new Set([...maven, H2_MODULE, POSTGRES_MODULE])].sort();
    } else {
      serverTests = "H2 only, every class: the change touches no SQL";
      maven = [...new Set([...maven, H2_MODULE])].filter((directory) => directory !== POSTGRES_MODULE).sort();
      definedProperties.push("-Dparison.test.postgres.skip=true");
    }
  }
  const reactor = maven.length === 0 ? [] : mavenUpstream(modules, maven);

  // The packages whose build output a check or a Maven build needs.
  const ownerOf = (name) => nearestModule(modules, packages.get(name).directory);
  const builtInMaven = reactor
    .filter((directory) => modules.get(directory).webSwitch !== undefined)
    .map((directory) => [...packages.values()].find((pkg) => pkg.scripts.verify !== undefined
      && nearestModule(modules, pkg.directory) === directory)?.name)
    .filter((name) => name !== undefined && !checkers.includes(name));
  const consumers = [...checkers, ...builtInMaven];
  const libraries = new Set();
  const producers = new Set();
  for (const name of consumers) {
    const pkg = packages.get(name);
    for (const dependency of pkg.dependencies) {
      const library = packages.get(dependency);
      if (!inside(library.directory, pkg.directory) && library.scripts.build !== undefined) {
        libraries.add(dependency);
      }
    }
    // A package Maven builds finds what it builds against built earlier in the same reactor.
    if (checkers.includes(name)) {
      for (const path of pkg.fileDependencies) {
        const producer = producerOf(packages, modules, path);
        if (producer !== undefined) {
          producers.add(producer);
        }
      }
    }
  }
  // Libraries are built in the order they depend on each other.
  const orderedLibraries = [...libraries].sort((left, right) => {
    const leftNeedsRight = packages.get(left).dependencies.includes(right);
    const rightNeedsLeft = packages.get(right).dependencies.includes(left);
    return leftNeedsRight ? 1 : rightNeedsLeft ? -1 : left.localeCompare(right);
  });
  const buildLibraries = orderedLibraries.length > 0
    && orderedLibraries.some((name) => reachedWeb.includes(name)
      || state.stale(packages.get(name).directory, "target/dist"));

  const webInvolved = checkers.length > 0
    || reactor.some((directory) => modules.get(directory).webSwitch !== undefined);
  const install = webInvolved
    ? add({
      id: "install",
      title: "npm workspace install",
      cwd: "",
      command: "node",
      args: ["parison-web/scripts/install-workspace.mjs"],
    })
    : undefined;
  const libraryStep = buildLibraries
    ? add({
      id: "libraries",
      title: `build ${orderedLibraries.join(", ")}`,
      cwd: "",
      command: "npm",
      args: ["run", "--silent", "build", ...orderedLibraries.flatMap((name) => ["--workspace", name])],
      after: [install],
    })
    : undefined;
  const base = [install, libraryStep].filter((id) => id !== undefined);

  // Producers of file: dependencies that are not checked here but missing or stale.
  const producerSteps = new Map();
  for (const producer of producers) {
    if (checkers.includes(producer)) {
      producerSteps.set(producer, `web:${producer}`);
    } else if (state.stale(packages.get(producer).directory, "../../../target/dist-api")) {
      producerSteps.set(producer, add({
        id: `build:${producer}`,
        title: `build ${producer} (for the packages built against it)`,
        cwd: "",
        command: "npm",
        args: ["run", "--silent", "build", "--workspace", producer],
        after: base,
      }));
    }
  }

  // A package that holds the libraries other checked packages use must not build them in its own lanes: the build
  // empties their output first, and a package loading it at that moment fails. The libraries step built them already,
  // or they were up to date. A package whose verify cannot be split into lanes builds them as before, and the other
  // users of the libraries wait for it.
  const ownsLibraries = (name) => [...libraries]
    .some((library) => inside(packages.get(library).directory, packages.get(name).directory));
  const splits = (name) => lanesOf(packages.get(name).scripts.verify) !== undefined
    && packages.get(name).scripts.verify.startsWith("node ");
  const rebuilders = checkers.filter((name) => ownsLibraries(name) && !splits(name)).map((name) => `web:${name}`);
  for (const name of checkers) {
    const pkg = packages.get(name);
    const usesLibraries = pkg.dependencies.some((dependency) => libraries.has(dependency));
    const waits = [...base, ...pkg.fileDependencies
      .map((path) => producerSteps.get(producerOf(packages, modules, path)))
      .filter((id) => id !== undefined && id !== `web:${name}`),
    ...(usesLibraries ? rebuilders.filter((id) => id !== `web:${name}`) : [])];
    const lanes = lanesOf(pkg.scripts.verify);
    if (lanes !== undefined && ownsLibraries(name) && splits(name)) {
      // The libraries are built already, or up to date: the same lanes without building them again.
      const trimmed = lanes.lanes
        .map((lane) => lane.split(",").filter((script) => script !== "build:packages").join(","))
        .filter((lane) => lane.length > 0);
      add({
        id: `web:${name}`,
        title: `web checks of ${name}`,
        cwd: pkg.directory,
        command: "node",
        args: [lanes.runner, ...trimmed],
        after: waits,
      });
    } else {
      add({
        id: `web:${name}`,
        title: `web checks of ${name}`,
        cwd: "",
        command: "npm",
        args: ["run", "--silent", "verify", "--workspace", name],
        after: waits,
      });
    }
  }

  if (maven.length > 0) {
    for (const directory of reactor) {
      const module = modules.get(directory);
      if (module.webSwitch === undefined) {
        continue;
      }
      // Checked above: not again. A module that changed itself: its full web verify, as in the gate. Otherwise only
      // the Vite build its jar carries.
      if (checkers.some((name) => ownerOf(name) === directory)) {
        definedProperties.push(`-Dparison.web.${module.webSwitch}.skip=true`);
      } else if (!classification.maven.includes(directory)) {
        definedProperties.push(`-Dparison.web.${module.webSwitch}.script=build`);
      }
    }
    add({
      id: "maven",
      title: `Maven: ${maven.join(", ")}`,
      cwd: "",
      command: "mvn",
      args: ["-B", "-ntp", "verify", "-pl", maven.join(","), "-am", ...definedProperties],
      after: steps.map((step) => step.id),
      stream: true,
    });
  }

  if (classification.scripts) {
    add({
      id: "scripts",
      title: "tests of the repository scripts",
      cwd: "",
      command: "node",
      args: ["--test", "scripts/"],
    });
  }

  return { maven, reactor, web: checkers, serverTests, steps };
}

// ---------------------------------------------------------------------------------------------------------------------
// Running
// ---------------------------------------------------------------------------------------------------------------------

/**
 * Lists the files that differ from the merge base of a ref: committed, staged, unstaged and untracked.
 *
 * @param root - the absolute repository root
 * @param base - the branch, tag or commit to compare against
 * @returns the merge base and the files, relative with `/`, sorted
 * @throws Error if the base cannot be resolved
 */
export function changedFiles(root, base) {
  const git = (...args) => execFileSync("git", args, { cwd: root, encoding: "utf8", maxBuffer: 64 * 1024 * 1024 });
  let mergeBase;
  try {
    mergeBase = git("merge-base", base, "HEAD").trim();
  } catch {
    throw new Error(`cannot find the merge base of ${base} and HEAD`);
  }
  const changed = git("diff", "--name-only", "--no-renames", "-z", mergeBase).split("\0");
  const untracked = git("ls-files", "--others", "--exclude-standard", "-z").split("\0");
  return {
    mergeBase,
    files: [...new Set([...changed, ...untracked].filter((path) => path.length > 0))].sort(),
  };
}

/**
 * Reads the PostgreSQL selection (`parison.test.sql.tests`) from the reactor's poms.
 *
 * @param modules - the reactor
 * @returns the selection as regular expressions; empty if no pom defines it
 */
function sqlSelection(modules) {
  for (const module of modules.values()) {
    const match = /<parison\.test\.sql\.tests>([^<]*)<\/parison\.test\.sql\.tests>/.exec(module.text);
    if (match !== null) {
      return classPatterns(match[1]);
    }
  }
  return [];
}

/**
 * Reads the reactor, the workspace and the PostgreSQL selection of a repository.
 *
 * @param root - the absolute repository root
 * @returns the model {@link classify} and {@link plan} take
 */
export function readModel(root) {
  const modules = readReactor(root);
  return { modules, packages: readWorkspace(root), sqlTests: sqlSelection(modules) };
}

/**
 * Formats a step's command line for printing.
 *
 * @param step - the step
 * @returns the command line, with its directory when it is not the root
 */
function commandLine(step) {
  const quoted = [step.command, ...step.args].map((part) => (/[\s*]/.test(part) ? `"${part}"` : part)).join(" ");
  return step.cwd === "" ? quoted : `(cd ${step.cwd} && ${quoted})`;
}

/**
 * Runs one step, its output buffered and printed when it ends, or streamed.
 *
 * @param root - the absolute repository root
 * @param step - the step
 * @returns whether it succeeded, and its time in seconds
 */
function runStep(root, step) {
  const started = performance.now();
  const windows = process.platform === "win32";
  const command = windows && (step.command === "npm" || step.command === "mvn") ? `${step.command}.cmd` : step.command;
  return new Promise((resolvePromise) => {
    if (step.stream) {
      process.stdout.write(`\n> ${step.title}\n  ${commandLine(step)}\n`);
    }
    const child = spawn(command, step.args, {
      cwd: join(root, step.cwd),
      stdio: step.stream ? ["ignore", "inherit", "inherit"] : ["ignore", "pipe", "pipe"],
      shell: windows && command.endsWith(".cmd"),
    });
    const output = [];
    child.stdout?.on("data", (chunk) => output.push(chunk));
    child.stderr?.on("data", (chunk) => output.push(chunk));
    child.on("error", (error) => output.push(Buffer.from(`${error.message}\n`)));
    child.on("close", (code, signal) => {
      const seconds = (performance.now() - started) / 1000;
      const succeeded = code === 0;
      const status = succeeded ? "done" : `FAILED (${signal ?? `exit code ${code}`})`;
      if (step.stream) {
        process.stdout.write(`> ${step.title}: ${status} in ${seconds.toFixed(1)} s\n`);
      } else {
        process.stdout.write(`\n> ${step.title}: ${status} in ${seconds.toFixed(1)} s\n  ${commandLine(step)}\n`
          + Buffer.concat(output).toString());
      }
      resolvePromise({ succeeded, seconds });
    });
  });
}

/**
 * Runs the steps, each as soon as the steps it waits for have passed; a step whose prerequisite failed does not run.
 *
 * @param root - the absolute repository root
 * @param steps - the planned steps
 * @returns each step's outcome: `passed`, `failed` or `not run`, with its time
 */
async function execute(root, steps) {
  const byId = new Map(steps.map((step) => [step.id, step]));
  const running = new Map();
  const outcomes = new Map();
  const run = (id) => {
    if (!running.has(id)) {
      running.set(id, (async () => {
        const step = byId.get(id);
        const prerequisites = await Promise.all(step.after.map(run));
        let outcome = { status: "not run", seconds: 0 };
        if (prerequisites.every((prerequisite) => prerequisite.status === "passed")) {
          const result = await runStep(root, step);
          outcome = { status: result.succeeded ? "passed" : "failed", seconds: result.seconds };
        }
        outcomes.set(id, outcome);
        return outcome;
      })());
    }
    return running.get(id);
  };
  await Promise.all(steps.map((step) => run(step.id)));
  return outcomes;
}

/**
 * Prints the plan.
 *
 * @param base - the base compared against
 * @param mergeBase - the merge base
 * @param classification - the classification
 * @param planned - the plan
 */
function printPlan(base, mergeBase, classification, planned) {
  const count = classification.files.length;
  const plural = count === 1 ? "" : "s";
  const lines = [`Changes against ${base} (merge base ${mergeBase.slice(0, 10)}): ${count} file${plural}`];
  const groups = new Map();
  for (const { path, place } of classification.files) {
    groups.set(place, [...(groups.get(place) ?? []), path]);
  }
  for (const [place, paths] of [...groups.entries()].sort()) {
    lines.push(`  ${place}: ${paths.length} file${paths.length === 1 ? "" : "s"}`);
    for (const path of paths.slice(0, 5)) {
      lines.push(`    ${path}`);
    }
    if (paths.length > 5) {
      lines.push(`    ... and ${paths.length - 5} more`);
    }
  }
  if (groups.has("outside any module")) {
    lines.push("  Files outside any module run nothing.");
  }
  lines.push(`Web packages checked: ${planned.web.length === 0 ? "none" : planned.web.join(", ")}`);
  lines.push(`Maven modules: ${planned.maven.length === 0 ? "none" : planned.maven.join(", ")}`);
  if (planned.maven.length > 0) {
    const extra = planned.reactor.filter((directory) => directory !== "" && !planned.maven.includes(directory));
    lines.push(`  built for them (-am): ${extra.length === 0 ? "none" : extra.join(", ")}`);
  }
  lines.push(`Server tests: ${planned.serverTests}`);
  if (planned.steps.length === 0) {
    lines.push("Nothing to run.");
  } else {
    lines.push("Steps:");
    planned.steps.forEach((step, index) => {
      const waits = step.after.length === 0 ? "" : ` (after ${step.after.join(", ")})`;
      lines.push(`  ${index + 1}. ${step.id}${waits}: ${commandLine(step)}`);
    });
  }
  process.stdout.write(`${lines.join("\n")}\n`);
}

/**
 * Prints the source layout findings that concern the changed files. A report only: a failure to read the sources is
 * printed as such and changes nothing.
 *
 * @param files - the changed files, relative to the repository root
 */
function printLayout(files) {
  try {
    const { files: sources, packages } = scanLayout(repositoryRoot);
    process.stdout.write(`\n${formatLayout(analyze(sources, packages), files)}\n`);
  } catch (error) {
    process.stdout.write(`\nSource layout: not reported (${error.message.split("\n")[0]})\n`);
  }
}

/**
 * Runs the script: finds the changes, prints the plan, and runs it unless `--list` was given.
 *
 * @param argv - the arguments after the script's name
 * @returns the exit code
 */
async function main(argv) {
  let options;
  try {
    options = parseArguments(argv);
  } catch (error) {
    process.stderr.write(`${error.message}\nUsage: node scripts/check-changed.mjs [--base <ref>] [--list]\n`);
    return 2;
  }
  if (options.help) {
    process.stdout.write("Usage: node scripts/check-changed.mjs [--base <ref>] [--list]\n"
      + "Runs the checks and tests of what changed against <ref> (default main) and of what depends on it.\n");
    return 0;
  }
  let changes;
  try {
    changes = changedFiles(repositoryRoot, options.base);
  } catch (error) {
    process.stderr.write(`${error.message}\n`);
    return 2;
  }
  const model = readModel(repositoryRoot);
  const read = (path) => {
    const absolute = join(repositoryRoot, ...path.split("/"));
    return existsSync(absolute) && statSync(absolute).isFile() ? readFileSync(absolute, "utf8") : undefined;
  };
  const classification = classify(changes.files, model, read);
  const planned = plan(classification, model, {
    stale: (directory, output) => stale(repositoryRoot, directory, output),
  });
  printPlan(options.base, changes.mergeBase, classification, planned);
  printLayout(changes.files);
  if (options.list || planned.steps.length === 0) {
    return 0;
  }
  const started = performance.now();
  const outcomes = await execute(repositoryRoot, planned.steps);
  const total = (performance.now() - started) / 1000;
  const lines = ["", "Summary:"];
  for (const step of planned.steps) {
    const outcome = outcomes.get(step.id);
    const time = outcome.status === "not run" ? "" : ` in ${outcome.seconds.toFixed(1)} s`;
    lines.push(`  ${outcome.status.padEnd(7)} ${step.title}${time}`);
  }
  const failed = [...outcomes.values()].some((outcome) => outcome.status !== "passed");
  lines.push(`${failed ? "FAILED" : "Passed"} in ${total.toFixed(1)} s`);
  process.stdout.write(`${lines.join("\n")}\n`);
  return failed ? 1 : 0;
}

if (process.argv[1] !== undefined && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  process.exitCode = await main(process.argv.slice(2));
}
