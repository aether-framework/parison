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
 * The bundle descriptor: which files a build produced, which is the entry, and which versions it was built against.
 *
 * @packageDocumentation
 */

import { readdirSync } from "node:fs";
import { join } from "node:path";

import type { BundleDescriptor, SharedVersions } from "../contracts/bundle.ts";
import { BUNDLE_DESCRIPTOR_FORMAT_VERSION } from "../contracts/bundle.ts";

/** One path segment of a bundle file. */
const SEGMENT = /^[A-Za-z0-9._-]+$/;

/** The longest path of a bundle file. */
export const MAX_PATH_LENGTH = 200;

/** A base name Windows reserves for a device, compared without case. */
const RESERVED_NAME = /^(?:con|prn|aux|nul|com[0-9]|lpt[0-9])$/i;

/**
 * Checks a bundle file path, by the same rules as the module manifest of the server.
 *
 * @remarks
 * A valid path has 1 to {@link MAX_PATH_LENGTH} characters and consists of segments of `A-Z`, `a-z`, `0-9`, `.`, `_`
 * and `-`, separated by single `/`. No segment ends in `.`, which rules out `.` and `..` and names that Windows stores
 * without their trailing dots, and no segment is a name Windows reserves for a device, in any case and with or without
 * an extension: `CON`, `PRN`, `AUX`, `NUL`, `COM0` to `COM9` and `LPT0` to `LPT9`, such as `con.js`. A segment may
 * start with a dot. Whether two paths differ only in case is a question about a set of paths, which
 * {@link createDescriptor} answers.
 *
 * @example
 * ```ts
 * pathProblem("chunks/MapEditor-1a2b3c4d.js"); // undefined
 * pathProblem("chunks/con.js");                  // a message: CON is a device name
 * ```
 *
 * @param path - the path relative to the output directory
 * @returns the problem, or `undefined` if the path is valid
 */
export function pathProblem(path: string): string | undefined {
  if (path.length === 0 || path.length > MAX_PATH_LENGTH) {
    return `"${path}" must have 1 to ${MAX_PATH_LENGTH} characters`;
  }
  for (const segment of path.split("/")) {
    if (!SEGMENT.test(segment)) {
      return `"${path}" may only consist of segments of letters, digits, ".", "_" and "-" separated by "/"`;
    }
    if (segment.endsWith(".")) {
      return `"${path}" has a segment that ends in "."`;
    }
    const dot = segment.indexOf(".");
    if (RESERVED_NAME.test(dot === -1 ? segment : segment.slice(0, dot))) {
      return `"${path}" has the segment "${segment}", a name Windows reserves for a device`;
    }
  }
  return undefined;
}

/**
 * Finds the paths that differ only in case from an earlier one, which a file system that ignores case cannot hold
 * together.
 *
 * @param sorted - the paths, sorted by code units
 * @returns one message per collision, naming the earlier path first
 */
function caseCollisions(sorted: readonly string[]): string[] {
  const folded = new Map<string, string>();
  const problems: string[] = [];
  for (const path of sorted) {
    const key = path.toLowerCase();
    const other = folded.get(key);
    if (other === undefined) {
      folded.set(key, path);
    } else {
      problems.push(`the file paths ${other} and ${path} differ only in case; a file system that ignores case cannot `
        + "hold both");
    }
  }
  return problems;
}

/**
 * Creates the descriptor of a build.
 *
 * @param module - the module id
 * @param entry - the entry chunk's file name
 * @param styles - the stylesheets' file names, in insertion order
 * @param files - every output file name, in any order
 * @param versions - the versions the bundle was built against
 * @returns the descriptor, with `files` sorted by code units
 * @throws Error listing every invalid path and every two paths that differ only in case, or if the entry is not a
 *   `.js` file or a style not a `.css` file
 */
export function createDescriptor(module: string, entry: string, styles: readonly string[], files: Iterable<string>,
  versions: SharedVersions): BundleDescriptor {
  const sorted = [...new Set(files)].sort();
  const problems = sorted.map((file) => pathProblem(file)).filter((problem) => problem !== undefined);
  problems.push(...caseCollisions(sorted));
  if (!entry.endsWith(".js")) {
    problems.push(`the entry "${entry}" must be a .js file`);
  }
  for (const style of styles) {
    if (!style.endsWith(".css")) {
      problems.push(`the stylesheet "${style}" must be a .css file`);
    }
  }
  for (const file of [entry, ...styles]) {
    if (!sorted.includes(file)) {
      problems.push(`"${file}" is not among the output files`);
    }
  }
  if (problems.length > 0) {
    throw new Error(`The module bundle cannot be described:\n- ${problems.join("\n- ")}`);
  }
  return {
    formatVersion: BUNDLE_DESCRIPTOR_FORMAT_VERSION,
    module,
    entry,
    styles: [...styles],
    files: sorted,
    sdk: versions.sdk,
    react: versions.react,
    radix: versions.radix,
    tailwindcss: versions.tailwindcss,
  };
}

/**
 * Lists every regular file below a directory as `/`-separated paths relative to it.
 *
 * @param directory - the directory
 * @returns the paths, sorted by code units
 */
export function listFiles(directory: string): string[] {
  const files: string[] = [];
  const walk = (current: string, prefix: string): void => {
    for (const entry of readdirSync(current, { withFileTypes: true })) {
      const path = prefix === "" ? entry.name : `${prefix}/${entry.name}`;
      if (entry.isDirectory()) {
        walk(join(current, entry.name), path);
      } else {
        files.push(path);
      }
    }
  };
  walk(directory, "");
  return files.sort();
}
