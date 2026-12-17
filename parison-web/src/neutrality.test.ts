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
 * Checks that the shell names no module: no source of the shell mentions the id of a module that lives in this
 * repository, in code, comments, styles or catalogs. The shell treats every module alike; what a module is called and
 * what it does is the module's own to say.
 *
 * The ids come from the repository itself: the declarations of the modules under `parison-core-modules` and
 * `parison-examples` and the ids their web builds are configured with, so a new module is covered without editing
 * this file. Tests of the shell are left out, because they may name a module as a fixture.
 */

import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, it } from "node:test";

/** The root of the repository. */
const REPOSITORY = fileURLToPath(new URL("../../", import.meta.url));

/** The shell's sources, whose files must not name a module. */
const SHELL = join(REPOSITORY, "parison-web", "src");

/** The directories that hold the modules of this repository. */
const MODULE_ROOTS = ["parison-core-modules", "parison-examples"];

/** Where a module id is written in a Java declaration. */
const JAVA_ID = /ModuleId\.of\("([a-z][a-z0-9-]*(?:\.[a-z][a-z0-9-]*)+)"\)/g;

/** Where a module id is written in the configuration of a module's web build. */
const BUILD_ID = /parisonModule\(\{\s*id:\s*"([a-z][a-z0-9-]*(?:\.[a-z][a-z0-9-]*)+)"/g;

/** The extensions of the shell files that are read. */
const TEXT_FILE = /\.(?:tsx?|css|json|md)$/;

/** The shell's own tests, which may name a module as a fixture. */
const TEST_FILE = /\.test\.tsx?$/;

/**
 * Lists the files under a directory, depth first, without the directories no source lives in.
 *
 * @param directory - the directory to walk
 * @returns the absolute paths of the files, in a stable order
 */
function filesUnder(directory: string): string[] {
  const found: string[] = [];
  for (const entry of readdirSync(directory, { withFileTypes: true }).sort((a, b) => a.name.localeCompare(b.name))) {
    if (entry.name === "node_modules" || entry.name === "target" || entry.name === "dist") {
      continue;
    }
    const path = join(directory, entry.name);
    if (entry.isDirectory()) {
      found.push(...filesUnder(path));
    } else {
      found.push(path);
    }
  }
  return found;
}

/**
 * Reads the module ids declared in the repository's modules.
 *
 * @returns the ids, sorted and without duplicates
 */
function moduleIds(): string[] {
  const ids = new Set<string>();
  for (const root of MODULE_ROOTS) {
    for (const file of filesUnder(join(REPOSITORY, root))) {
      const isJava = file.endsWith(".java") && file.includes(`${join("src", "main")}`);
      const isBuild = /vite\.config\.ts$/.test(file);
      if (!isJava && !isBuild) {
        continue;
      }
      const text = readFileSync(file, "utf8");
      for (const match of text.matchAll(isJava ? JAVA_ID : BUILD_ID)) {
        const id = match[1];
        if (id !== undefined) {
          ids.add(id);
        }
      }
    }
  }
  return [...ids].sort();
}

/**
 * Finds the module ids a text mentions: an id counts when it is not part of a longer name.
 *
 * @param text - the text to search
 * @param ids - the module ids
 * @returns the ids that occur in the text, in the order of `ids`
 */
export function mentionedIds(text: string, ids: readonly string[]): string[] {
  return ids.filter((id) => new RegExp(`(?<![a-z0-9.-])${id.replaceAll(".", "\\.")}(?![a-z0-9-])`).test(text));
}

describe("the shell names no module", () => {
  const ids = moduleIds();

  it("finds the modules of the repository", () => {
    assert.ok(ids.length > 0, `no module id found under ${MODULE_ROOTS.join(", ")}`);
    assert.ok(ids.includes("core.translation"), `the Translation module is not among ${ids.join(", ")}`);
    assert.ok(ids.includes("acme.npc"), `the example characters module of parison-examples is not among ${ids.join(", ")}`);
  });

  it("mentions no module id in any source of the shell", () => {
    const offenders: string[] = [];
    for (const file of filesUnder(SHELL)) {
      if (!TEXT_FILE.test(file) || TEST_FILE.test(file)) {
        continue;
      }
      for (const id of mentionedIds(readFileSync(file, "utf8"), ids)) {
        offenders.push(`${file.slice(REPOSITORY.length)} mentions ${id}`);
      }
    }
    assert.deepEqual(offenders, [], "the shell must not name a module; use a neutral id such as acme.tilemap in examples");
  });

  it("fails on a planted module id, in code and in a comment", () => {
    assert.deepEqual(mentionedIds('const kind = "core.translation";', ids), ["core.translation"]);
    assert.deepEqual(mentionedIds("// see /modules/core.translation/0.1.0/entry.js", ids), ["core.translation"]);
    assert.deepEqual(mentionedIds("core.translation:table", ids), ["core.translation"]);
  });

  it("does not take a longer name for a module id", () => {
    assert.deepEqual(mentionedIds("score.translation and core.translations and core.translation-extra", ids), []);
    assert.deepEqual(mentionedIds("acme.tilemap, acme.dialogue", ids), []);
  });
});
