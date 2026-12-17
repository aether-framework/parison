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
 * Fails the build when a TypeScript, JavaScript or CSS source file does not start with the Apache 2.0 license header.
 *
 * @remarks
 * The header is read from `build-config/license-header.txt` in the repository root, the same file Checkstyle uses for
 * Java sources. That file holds one regular expression per line, so the Java and the web build enforce the identical
 * header.
 *
 * Without an argument the shell is checked: `src/`, `scripts/`, `build/`, `test/` and `packages/` with every package
 * below it, and the configuration files (`*.config.ts`, `*.config.js`, `*.config.mjs`) of the shell and of each
 * package. With a directory argument, resolved against the working directory, that package is checked the same way;
 * module web sources use this:
 *
 * ```
 * node ../../../../parison-web/scripts/check-license-headers.mjs .
 * ```
 *
 * Generated output (`target/`) and dependencies (`node_modules/`) are never checked.
 *
 * @packageDocumentation
 */

import { existsSync, readdirSync, readFileSync, statSync } from "node:fs";
import { dirname, join, relative, resolve } from "node:path";
import { fileURLToPath } from "node:url";

/** The directory of the shell package, which holds this script. */
const shellRoot = join(dirname(fileURLToPath(import.meta.url)), "..");

/** The package to check: the argument, or the shell. */
const packageRoot = process.argv[2] === undefined ? shellRoot : resolve(process.cwd(), process.argv[2]);

/** One regular expression per header line, anchored to the whole line. */
const headerLines = readFileSync(join(shellRoot, "..", "build-config", "license-header.txt"), "utf8")
  .split(/\r\n|\n|\r/)
  .filter((line) => line.length > 0)
  .map((line) => new RegExp(line));

/** The extensions of the files that need the header. */
const checkedExtensions = [".ts", ".tsx", ".js", ".mjs", ".css"];

/** The directories of a package that are searched recursively, where they exist. */
const checkedDirectories = ["src", "scripts", "build", "test", "packages", "fixtures"];

/** Directories that hold generated output or dependencies and are never searched. */
const skippedDirectories = new Set(["target", "node_modules"]);

/** The configuration files in a package root that need the header. */
const configFile = /\.config\.(ts|js|mjs)$/;

/**
 * Collects every checked file below a directory.
 *
 * @param directory - the absolute directory to search
 * @returns the absolute paths of the files with a checked extension, in directory order
 */
function collect(directory) {
  const files = [];
  for (const entry of readdirSync(directory)) {
    const path = join(directory, entry);
    if (statSync(path).isDirectory()) {
      if (!skippedDirectories.has(entry)) {
        files.push(...collect(path));
      }
    } else if (checkedExtensions.some((extension) => entry.endsWith(extension))) {
      files.push(path);
    }
  }
  return files;
}

/**
 * Collects the configuration files directly in a directory and in each package directory below `packages/`.
 *
 * @param root - the absolute package root
 * @returns the absolute paths of the configuration files
 */
function configFiles(root) {
  const roots = [root];
  const packages = join(root, "packages");
  if (existsSync(packages)) {
    roots.push(...readdirSync(packages).map((entry) => join(packages, entry)).filter((path) => statSync(path).isDirectory()));
  }
  return roots.flatMap((directory) =>
    readdirSync(directory).filter((entry) => configFile.test(entry)).map((entry) => join(directory, entry)));
}

/**
 * Tells whether a file starts with the license header.
 *
 * @param path - the absolute path of the file
 * @returns `true` if the first lines of the file match the header expressions line by line
 */
function hasHeader(path) {
  const lines = readFileSync(path, "utf8").split(/\r\n|\n|\r/);
  return headerLines.every((expression, index) => expression.test(lines[index] ?? ""));
}

const files = [
  ...checkedDirectories
    .map((directory) => join(packageRoot, directory))
    .filter((directory) => existsSync(directory))
    .flatMap((directory) => collect(directory)),
  ...configFiles(packageRoot),
];
const missing = files.filter((file) => !hasHeader(file));

if (missing.length > 0) {
  for (const file of missing) {
    console.error(`Missing or wrong license header: ${relative(packageRoot, file)}`);
  }
  console.error("Copy the header from build-config/license-header.txt (as a /* */ comment) to the top of each file.");
  process.exit(1);
}
console.log(`License headers present in ${files.length} files.`);
