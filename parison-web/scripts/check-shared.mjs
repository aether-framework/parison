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
 * Checks that a built shell shares its runtime with module UIs correctly, and exits with status 1 if it does not.
 *
 * @remarks
 * The shell build runs this script on its output after writing it, so every `vite build`, and with it the Maven
 * build, fails on a broken import map. Usage, from `parison-web`:
 *
 * ```
 * node scripts/check-shared.mjs target/classes/static
 * ```
 *
 * The checks:
 *
 * - React, react-dom and `react/jsx-runtime` each have their implementation in exactly one file. A second copy would
 *   give modules a React whose hooks fail inside the shell's tree. An implementation is recognized by the assignment
 *   that defines its internals (`__CLIENT_INTERNALS_…`, `__DOM_INTERNALS_…`) or `jsxs`; the wrappers only read them.
 * - `index.html` carries exactly one inline import map, inside `<head>` and ahead of every script and every
 *   preloaded module, so the browser knows the map before it resolves the first import. `<meta charset>` still lies
 *   within the first 1024 bytes, where browsers look for it.
 * - The map lists exactly the shared specifiers, and each target is an existing `.js` file of the build.
 * - `parison-shell.json` repeats the map's entries, and its `importMapSha256` is the hash of the map's exact text.
 *   The server puts that hash into its content security policy, so any difference blocks the map.
 * - No file other than a script mentions a boot id. `index.html` and the manifests are static, which the hash relies
 *   on; the boot id of a server run is read from the API at run time.
 *
 * @packageDocumentation
 */

import { createHash } from "node:crypto";
import { existsSync, readdirSync, readFileSync, statSync } from "node:fs";
import { join, relative, resolve, sep } from "node:path";
import { fileURLToPath } from "node:url";

import { SHARED_SPECIFIERS } from "../packages/module-sdk/src/vite/specifiers.ts";

/** The implementations that must exist exactly once, each with the assignment that only its implementation makes. */
const IMPLEMENTATIONS = [
  { name: "react", pattern: /\.__CLIENT_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE\s*=(?!=)/ },
  { name: "react-dom", pattern: /\.__DOM_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE\s*=(?!=)/ },
  { name: "react/jsx-runtime", pattern: /\.jsxs\s*=(?!=)/ },
];

/** Matches an inline import map and captures its text. */
const IMPORT_MAP = /<script type="importmap">([\s\S]*?)<\/script>/g;

/** Matches an element that runs or preloads a script, which the import map has to precede. */
const SCRIPT_OR_PRELOAD = /<script\b|<link\b[^>]*\brel\s*=\s*["']?(?:modulepreload|preload)\b/i;

/** Matches any spelling of a boot id. */
const BOOT_ID = /boot[-_]?id/i;

/**
 * Lists every file below a directory.
 *
 * @param {string} dir - the directory
 * @returns {string[]} the absolute paths of the files
 */
function listFiles(dir) {
  return readdirSync(dir, { recursive: true, withFileTypes: true })
    .filter((entry) => entry.isFile())
    .map((entry) => join(entry.parentPath, entry.name));
}

/**
 * Tells whether a file is a script, judged by its extension.
 *
 * @param {string} file - the path
 * @returns {boolean} `true` for `.js` and `.mjs` files
 */
function isScript(file) {
  return file.endsWith(".js") || file.endsWith(".mjs");
}

/**
 * Tells whether a file holds text worth searching, judged by its extension.
 *
 * @param {string} file - the path
 * @returns {boolean} `true` for HTML, JSON, CSS, SVG, XML and plain text
 */
function isText(file) {
  return /\.(?:html|json|webmanifest|css|svg|xml|txt)$/i.test(file);
}

/**
 * Checks a built shell.
 *
 * @param {string} dir - the build's output directory, the one that holds `index.html`
 * @returns {string[]} the problems found, empty when the build is correct
 */
export function checkShared(dir) {
  const problems = [];
  const root = resolve(dir);
  const indexFile = join(root, "index.html");
  if (!existsSync(indexFile)) {
    return [`${indexFile} does not exist`];
  }
  const files = listFiles(root);
  const name = (file) => relative(root, file).split(sep).join("/");

  for (const { name: implementation, pattern } of IMPLEMENTATIONS) {
    const holders = files.filter((file) => isScript(file) && pattern.test(readFileSync(file, "utf8")));
    if (holders.length !== 1) {
      const where = holders.length === 0 ? "no file" : holders.map(name).join(", ");
      problems.push(`the implementation of ${implementation} must be in exactly one file, found in ${where}`);
    }
  }

  const html = readFileSync(indexFile, "utf8");
  const maps = [...html.matchAll(IMPORT_MAP)];
  if (maps.length !== 1) {
    problems.push(`index.html must carry exactly one inline import map, found ${maps.length}`);
    return problems;
  }
  const map = maps[0];
  const mapText = map[1];
  const headStart = html.search(/<head\b[^>]*>/i);
  const headEnd = html.search(/<\/head>/i);
  if (headStart < 0 || headEnd < 0 || map.index < headStart || map.index > headEnd) {
    problems.push("the import map must be inside <head>");
  } else if (SCRIPT_OR_PRELOAD.test(html.slice(headStart, map.index).replace(/^<head\b[^>]*>/i, ""))) {
    problems.push("the import map must come before every script and preload in <head>");
  }
  const charset = /<meta\s+charset\s*=\s*["']?utf-8["']?\s*\/?>/i.exec(html);
  if (charset === null || Buffer.byteLength(html.slice(0, charset.index + charset[0].length), "utf8") > 1024) {
    problems.push("<meta charset> must lie within the first 1024 bytes of index.html");
  }

  let imports;
  try {
    imports = JSON.parse(mapText).imports;
  } catch (error) {
    problems.push(`the import map is not valid JSON: ${error.message}`);
    return problems;
  }
  if (typeof imports !== "object" || imports === null) {
    problems.push("the import map has no imports");
    return problems;
  }
  const mapped = Object.keys(imports);
  if (JSON.stringify(mapped) !== JSON.stringify(SHARED_SPECIFIERS)) {
    problems.push(`the import map must list exactly ${SHARED_SPECIFIERS.join(", ")} in this order, found ${mapped.join(", ")}`);
  }
  for (const [specifier, url] of Object.entries(imports)) {
    const target = typeof url === "string" && url.startsWith("/") ? join(root, url) : undefined;
    if (target === undefined || !target.startsWith(root + sep) || !isScript(target)) {
      problems.push(`the import map target of ${specifier} must be an absolute path to a script, found ${url}`);
    } else if (!existsSync(target) || !statSync(target).isFile()) {
      problems.push(`the import map target of ${specifier} does not exist: ${url}`);
    }
  }

  const manifestFile = join(root, "parison-shell.json");
  if (!existsSync(manifestFile)) {
    problems.push("parison-shell.json does not exist");
  } else {
    const manifest = JSON.parse(readFileSync(manifestFile, "utf8"));
    const hash = `sha256-${createHash("sha256").update(mapText, "utf8").digest("base64")}`;
    if (manifest.importMapSha256 !== hash) {
      problems.push(`parison-shell.json has importMapSha256 ${manifest.importMapSha256}, the inline import map hashes to ${hash}`);
    }
    if (JSON.stringify(manifest.imports) !== JSON.stringify(imports)) {
      problems.push("parison-shell.json lists other imports than the inline import map");
    }
    if (manifest.formatVersion !== 1) {
      problems.push(`parison-shell.json has formatVersion ${manifest.formatVersion}, expected 1`);
    }
    for (const key of ["sdk", "react", "radix", "tailwindcss"]) {
      if (typeof manifest[key] !== "string" || !/^\d+\.\d+\.\d+/.test(manifest[key])) {
        problems.push(`parison-shell.json has no version for ${key}`);
      }
    }
  }

  for (const file of files) {
    if (!isScript(file) && isText(file) && BOOT_ID.test(readFileSync(file, "utf8"))) {
      problems.push(`${name(file)} mentions a boot id; static files must not depend on a server run`);
    }
  }
  return problems;
}

if (process.argv[1] !== undefined && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const dir = process.argv[2];
  if (dir === undefined) {
    console.error("usage: node scripts/check-shared.mjs <shell output directory>");
    process.exit(2);
  }
  const problems = checkShared(dir);
  if (problems.length > 0) {
    console.error(`The shell build does not share its runtime correctly (${dir}):`);
    for (const problem of problems) {
      console.error(`  - ${problem}`);
    }
    process.exit(1);
  }
  console.log(`Shared runtime checked: ${relative(process.cwd(), resolve(dir)) || "."}`);
}
