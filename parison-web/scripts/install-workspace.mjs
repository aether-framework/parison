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
 * Installs the npm workspace with `npm ci`, unless the installed tree already came from exactly these manifests.
 *
 * @remarks
 * `npm ci` deletes `node_modules` and installs every package of the root `package-lock.json` again, without running
 * any install script, which takes several seconds on every build although the lock file rarely changes. After a
 * successful install this script records a SHA-256 over the lock file and every workspace's `package.json` in
 * `node_modules/.parison-install`; the next build skips the install when that fingerprint still matches, and runs
 * `npm ci` again when anything in it changed, when the record is missing, or when `node_modules` is gone. A failed
 * install removes the record, so it is never skipped after a failure. The script finds the repository root from its
 * own location, so it runs from any directory:
 *
 * ```
 * node parison-web/scripts/install-workspace.mjs
 * ```
 *
 * Deleting `node_modules` (or only the record) forces a fresh install.
 *
 * @packageDocumentation
 */

import { spawnSync } from "node:child_process";
import { createHash } from "node:crypto";
import { existsSync, readdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

/** The repository root, which holds the workspace's `package.json` and `package-lock.json`. */
const root = join(dirname(fileURLToPath(import.meta.url)), "..", "..");

/** The record of the last successful install. */
const record = join(root, "node_modules", ".parison-install");

/**
 * Computes the fingerprint of everything `npm ci` installs from: the lock file and every workspace manifest.
 *
 * @returns the hexadecimal SHA-256
 */
function fingerprint() {
  const manifest = JSON.parse(readFileSync(join(root, "package.json"), "utf8"));
  const hash = createHash("sha256");
  for (const file of ["package.json", "package-lock.json", ...workspaceManifests(manifest.workspaces ?? [])]) {
    hash.update(`${file}\0`).update(readFileSync(join(root, file))).update("\0");
  }
  return hash.digest("hex");
}

/**
 * Lists the manifests of the workspaces, in a fixed order.
 *
 * @param patterns - the root manifest's `workspaces`: directories, or directories followed by `/*`
 * @returns the paths of the workspaces' `package.json` files, relative to the root
 */
function workspaceManifests(patterns) {
  const directories = patterns.flatMap((pattern) => {
    if (!pattern.endsWith("/*")) {
      return [pattern];
    }
    const parent = pattern.slice(0, -2);
    return readdirSync(join(root, parent), { withFileTypes: true })
      .filter((entry) => entry.isDirectory())
      .map((entry) => `${parent}/${entry.name}`);
  });
  return directories
    .map((directory) => `${directory}/package.json`)
    .filter((file) => existsSync(join(root, file)))
    .sort();
}

const expected = fingerprint();
if (existsSync(record) && readFileSync(record, "utf8").trim() === expected) {
  console.log("node_modules is installed from the current package-lock.json; npm ci skipped.");
  process.exit(0);
}

/** The npm command line: the npm that started this script, or `npm` from the path. */
const npm = process.env.npm_execpath === undefined
  ? { command: process.platform === "win32" ? "npm.cmd" : "npm", prefix: [] }
  : { command: process.execPath, prefix: [process.env.npm_execpath] };
rmSync(record, { force: true });
const result = spawnSync(npm.command, [...npm.prefix, "ci", "--ignore-scripts", "--no-audit", "--no-fund"], {
  cwd: root,
  stdio: "inherit",
  shell: npm.prefix.length === 0 && process.platform === "win32",
});
if (result.status !== 0) {
  console.error(`npm ci failed (${result.error?.message ?? `exit code ${result.status}`}).`);
  process.exit(1);
}
writeFileSync(record, `${expected}\n`);
