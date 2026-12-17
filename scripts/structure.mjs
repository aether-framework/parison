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
 * Reports how the sources are laid out, so that a crowded package or a reach into another artifact's insides is seen
 * while it is still small. It only reports: the exit code is 0 whatever it finds.
 *
 * @remarks
 * ```
 * node scripts/structure.mjs           # the report for the whole repository
 * ```
 *
 * It reads the tracked files (`git ls-files`) and names:
 * - **crowded packages and directories**: a Java package with more than {@link LIMITS}`.files` main sources (or test
 *   sources, counted apart; `package-info.java` does not count), and a TypeScript directory with more than that many
 *   sources that are not tests (`*.test.*` and `*.test-support.*` sit next to their source and do not count);
 * - **long files**: a Java, TypeScript or JavaScript source with more than {@link LIMITS}`.lines` lines. A long file
 *   is fine while its purpose is clear; the list says where to look, not what to split;
 * - **deep imports**: an import from outside a package into that package's `src`, which bypasses the package's
 *   `exports` map: a specifier `@parison/<package>/src/...`, or a relative specifier that climbs into another
 *   package's `src` directory. Only module specifiers count (static `import`/`export ... from` at the start of a
 *   line, and `import(...)`, `require(...)` and `vi.mock(...)` outside strings and comments), so a text that merely
 *   mentions such a path, as in a test's sample source, does not. `parison-web/build/` and `parison-web/scripts/`
 *   are exempt: they build the packages;
 * - **internal imports**: a Java import of a package with an `internal` segment from another artifact than the one
 *   that holds it. The server, which hosts every module, is exempt, and so are the hosts listed in
 *   {@link INTERNAL_HOSTS}.
 *
 * Fixtures (`/fixtures/`), `node_modules` and build output are left out.
 *
 * @packageDocumentation
 */

import { execFileSync } from "node:child_process";
import { readFileSync } from "node:fs";
import { dirname, join, posix, resolve } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

/** The repository root: the parent of this script's directory. */
const repositoryRoot = resolve(dirname(fileURLToPath(import.meta.url)), "..");

/** The sizes past which a package, a directory or a file is named in the report. */
export const LIMITS = Object.freeze({ files: 25, lines: 1500 });

/** The artifact that may import every artifact's `internal` packages: the server hosts every module. */
export const SERVER = "parison-server";

/**
 * Further artifacts that may import an artifact's `internal` packages: an API's own implementation.
 * Keys and values are artifact directories.
 */
export const INTERNAL_HOSTS = Object.freeze({
  "parison-core-modules/parison-module-map-api": ["parison-core-modules/parison-module-map"],
  "parison-core-modules/parison-module-translation-api": ["parison-core-modules/parison-module-translation"],
});

/** Directories whose files may import another package's `src` on purpose: they build the packages. */
export const DEEP_IMPORT_EXEMPT = Object.freeze(["parison-web/build/", "parison-web/scripts/"]);

/** Paths that are never sources of the repository. */
const IGNORED = /(^|\/)(node_modules|target|dist|fixtures)\//;

/**
 * Describes where a tracked file belongs for the report.
 *
 * @param path - the path relative to the repository root, with `/`
 * @returns `{ language, kind, artifact, unit }` for a Java or TypeScript source, where `unit` is the Java package
 *   (dotted) or the TypeScript directory and `kind` is `main` or `test`; `{ language: "other" }` for another
 *   JavaScript source, which only counts for long files; `null` for anything else
 */
export function classifySource(path) {
  if (IGNORED.test(path)) {
    return null;
  }
  const java = /^(.+?)\/src\/(main|test)\/java\/(.+)\/[^/]+\.java$/.exec(path);
  if (java) {
    return { language: "java", kind: java[2], artifact: java[1], unit: java[3].replaceAll("/", ".") };
  }
  if (/\.(ts|tsx)$/.test(path)) {
    const test = /\.test(-support)?\./.test(posix.basename(path));
    return { language: "ts", kind: test ? "test" : "main", artifact: null, unit: posix.dirname(path) };
  }
  if (/\.(mjs|cjs|js)$/.test(path)) {
    return { language: "other" };
  }
  return null;
}

/**
 * Analyzes a set of sources.
 *
 * @param files - the sources: `{ path, text }`, with `path` relative to the repository root
 * @param packages - npm package names mapped to their directories, for deep imports
 * @returns the findings: `crowded` (`{ language, kind, artifact, unit, count }`), `long` (`{ path, lines }`),
 *   `deepImports` (`{ path, specifier }`) and `internalImports` (`{ path, imported, owner }`), each sorted
 */
export function analyze(files, packages) {
  const counts = new Map();
  const long = [];
  const deepImports = [];
  const internalImports = [];
  const owners = new Map();
  const sources = [];
  for (const file of files) {
    const where = classifySource(file.path);
    if (where === null) {
      continue;
    }
    sources.push({ ...file, where });
    const lines = lineCount(file.text);
    if (lines > LIMITS.lines) {
      long.push({ path: file.path, lines });
    }
    if (where.language === "other") {
      continue;
    }
    if (where.language === "java" && where.kind === "main") {
      owners.set(where.unit, where.artifact);
    }
    const counted = where.language === "ts" ? where.kind === "main" : !file.path.endsWith("/package-info.java");
    if (counted) {
      const key = `${where.language}\u0000${where.kind}\u0000${where.artifact ?? ""}\u0000${where.unit}`;
      counts.set(key, (counts.get(key) ?? 0) + 1);
    }
  }
  for (const { path, text, where } of sources) {
    if (where.language === "ts" || where.language === "other") {
      if (DEEP_IMPORT_EXEMPT.some((prefix) => path.startsWith(prefix))) {
        continue;
      }
      for (const specifier of moduleSpecifiers(text)) {
        if (reachesIntoSource(path, specifier, packages)) {
          deepImports.push({ path, specifier });
        }
      }
    } else if (where.language === "java") {
      for (const match of text.matchAll(/^import\s+(?:static\s+)?([\w.]+)\s*;/gm)) {
        const imported = match[1];
        const segments = imported.split(".");
        const at = segments.indexOf("internal");
        if (at < 0) {
          continue;
        }
        const owner = owners.get(segments.slice(0, at + 1).join("."))
          ?? [...owners].find(([unit]) => unit.startsWith(`${segments.slice(0, at + 1).join(".")}.`))?.[1];
        if (owner === undefined || owner === where.artifact || where.artifact === SERVER
          || (INTERNAL_HOSTS[owner] ?? []).includes(where.artifact)) {
          continue;
        }
        internalImports.push({ path, imported, owner });
      }
    }
  }
  const crowded = [];
  for (const [key, count] of counts) {
    if (count > LIMITS.files) {
      const [language, kind, artifact, unit] = key.split("\u0000");
      crowded.push({ language, kind, artifact: artifact || null, unit, count });
    }
  }
  crowded.sort((a, b) => b.count - a.count || a.unit.localeCompare(b.unit));
  long.sort((a, b) => b.lines - a.lines || a.path.localeCompare(b.path));
  deepImports.sort((a, b) => a.path.localeCompare(b.path) || a.specifier.localeCompare(b.specifier));
  internalImports.sort((a, b) => a.path.localeCompare(b.path) || a.imported.localeCompare(b.imported));
  return { crowded, long, deepImports, internalImports };
}

/** Static imports and re-exports: `import ... from "x"` or `export ... from "x"`, starting a line. */
const STATIC_IMPORT = /^[ \t]*(?:import|export)\b[^;]*?\bfrom[ \t]*(["'])([^"'\n]+)\1/gm;

/** Imports for their effect only: `import "x"`, starting a line. */
const BARE_IMPORT = /^[ \t]*import[ \t]*(["'])([^"'\n]+)\1/gm;

/** Calls that load a module: `import("x")`, `require("x")`, `vi.mock("x")` and `vi.doMock("x")`. */
const CALL_IMPORT = /\b(?:import|require|vi\.(?:do)?[mM]ock)\(\s*(["'`])([^"'`\n]+)\1/g;

/**
 * Returns the module specifiers a source imports.
 *
 * @remarks
 * The scan is textual, not a parse. Static imports count where they start a line; a call such as `import("x")` counts
 * unless it sits inside a string or after `//` on its line, so the sample sources a test holds in strings are not
 * taken for imports.
 *
 * @param text - the source
 * @returns the specifiers, in the order they appear
 */
export function moduleSpecifiers(text) {
  const found = [];
  for (const pattern of [STATIC_IMPORT, BARE_IMPORT]) {
    for (const match of text.matchAll(pattern)) {
      found.push({ at: match.index, specifier: match[2] });
    }
  }
  for (const match of text.matchAll(CALL_IMPORT)) {
    const lineStart = text.lastIndexOf("\n", match.index) + 1;
    if (codeContinues(text.slice(lineStart, match.index))) {
      found.push({ at: match.index, specifier: match[2] });
    }
  }
  return found.sort((a, b) => a.at - b.at).map((entry) => entry.specifier);
}

/**
 * Returns whether the end of a line's beginning is code: not inside a string, not after `//`, and not a line of a
 * block comment.
 *
 * @param prefix - the line up to the point in question
 * @returns `true` when what follows the prefix is code
 */
function codeContinues(prefix) {
  if (/^\s*\*/.test(prefix)) {
    return false;
  }
  let quote = null;
  for (let index = 0; index < prefix.length; index++) {
    const char = prefix[index];
    if (quote !== null) {
      if (char === "\\") {
        index++;
      } else if (char === quote) {
        quote = null;
      }
    } else if (char === "\"" || char === "'" || char === "`") {
      quote = char;
    } else if (char === "/" && prefix[index + 1] === "/") {
      return false;
    }
  }
  return quote === null;
}

/**
 * Returns whether an import reaches into the `src` of a package other than the importing file's own.
 *
 * @param path - the importing file, relative to the repository root
 * @param specifier - the module specifier
 * @param packages - npm package names mapped to their directories
 * @returns `true` for `@parison/<package>/src/...` from outside that package, and for a relative specifier that
 *   resolves into the `src` directory of a package that does not hold the importing file
 */
export function reachesIntoSource(path, specifier, packages) {
  const named = /^(@parison\/[^/]+)\/src\//.exec(specifier);
  if (named) {
    const directory = packages.get(named[1]);
    return directory === undefined || !path.startsWith(`${directory}/`);
  }
  if (!specifier.startsWith(".")) {
    return false;
  }
  const target = posix.normalize(posix.join(posix.dirname(path), specifier));
  for (const directory of packages.values()) {
    if (target.startsWith(`${directory}/src/`) && !path.startsWith(`${directory}/`)) {
      return true;
    }
  }
  return false;
}

/**
 * Counts the lines of a text as an editor shows them: a final line break does not start another line.
 *
 * @param text - the text
 * @returns the number of lines
 */
export function lineCount(text) {
  if (text.length === 0) {
    return 0;
  }
  const breaks = text.split("\n").length - 1;
  return text.endsWith("\n") ? breaks : breaks + 1;
}

/**
 * Returns whether a finding concerns one of some paths: the path itself, or a package or directory that holds it.
 *
 * @param finding - a finding of {@link analyze}
 * @param paths - the paths, relative to the repository root
 * @returns whether any of the paths is concerned
 */
export function concerns(finding, paths) {
  for (const path of paths) {
    if (finding.path !== undefined && finding.path === path) {
      return true;
    }
    if (finding.unit !== undefined) {
      const where = classifySource(path);
      if (where !== null && where.language === finding.language && where.kind === finding.kind
        && where.unit === finding.unit && (where.artifact ?? null) === finding.artifact) {
        return true;
      }
    }
  }
  return false;
}

/**
 * Formats the findings as the report.
 *
 * @param findings - the findings of {@link analyze}
 * @param only - when given, only the findings that concern these paths (see {@link concerns})
 * @returns the report's lines, joined
 */
export function format(findings, only) {
  const pick = (list) => (only === undefined ? list : list.filter((finding) => concerns(finding, only)));
  const crowded = pick(findings.crowded);
  const long = pick(findings.long);
  const deep = pick(findings.deepImports);
  const internal = pick(findings.internalImports);
  const number = (value) => value.toLocaleString("en-US");
  const lines = [`Source layout${only === undefined ? "" : " of what changed"} (a report; it never fails the build)`];
  lines.push(`  Packages and directories over ${LIMITS.files} files: ${crowded.length}`);
  for (const entry of crowded) {
    const where = entry.language === "java" ? `${entry.artifact} ${entry.unit}` : entry.unit;
    lines.push(`    ${String(entry.count).padStart(5)}  ${entry.language.padEnd(4)} ${entry.kind.padEnd(4)}  ${where}`);
  }
  lines.push(`  Files over ${number(LIMITS.lines)} lines: ${long.length}`);
  for (const entry of long) {
    lines.push(`    ${number(entry.lines).padStart(6)}  ${entry.path}`);
  }
  lines.push(`  Deep imports into another package's src: ${deep.length}`);
  for (const entry of deep) {
    lines.push(`    ${entry.path}: ${entry.specifier}`);
  }
  lines.push(`  Imports of internal packages from outside their artifact: ${internal.length}`);
  for (const entry of internal) {
    lines.push(`    ${entry.path}: ${entry.imported} (internal to ${entry.owner})`);
  }
  return lines.join("\n");
}

/**
 * Reads the tracked sources of a repository and the names of its npm packages.
 *
 * @param root - the repository root
 * @returns `{ files, packages }` for {@link analyze}
 * @throws Error if `git` cannot list the files, as outside a checkout
 */
export function scan(root) {
  const tracked = execFileSync("git", ["-C", root, "ls-files", "-z"], { encoding: "utf8", maxBuffer: 1 << 28 })
    .split("\0").filter(Boolean);
  const files = [];
  const packages = new Map();
  for (const path of tracked) {
    if (path.endsWith("package.json") && !IGNORED.test(path)) {
      try {
        const name = JSON.parse(readFileSync(join(root, path), "utf8")).name;
        if (typeof name === "string") {
          packages.set(name, posix.dirname(path));
        }
      } catch {
        // a manifest that does not parse names no package
      }
      continue;
    }
    if (classifySource(path) === null) {
      continue;
    }
    try {
      files.push({ path, text: readFileSync(join(root, path), "utf8") });
    } catch {
      // deleted in the working tree but still tracked: nothing to measure
    }
  }
  return { files, packages };
}

/**
 * Prints the report for the repository. Never fails: when the files cannot be listed it says so and ends.
 *
 * @returns the exit code, always 0
 */
function main() {
  try {
    const { files, packages } = scan(repositoryRoot);
    process.stdout.write(`${format(analyze(files, packages))}\n`);
  } catch (error) {
    process.stdout.write(`Source layout: not reported (${error.message.split("\n")[0]})\n`);
  }
  return 0;
}

if (process.argv[1] !== undefined && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  process.exitCode = main();
}
