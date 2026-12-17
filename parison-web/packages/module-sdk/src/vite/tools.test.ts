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
 * Tests of loading the build tools and reading versions from a module's tree.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { mkdirSync, mkdtempSync, realpathSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join, sep } from "node:path";
import { describe, test } from "node:test";
import { fileURLToPath } from "node:url";

import { findPackageJson, findPackageRoot, importFromRoot, installedVersion, packageResolver } from "./tools.ts";

/** The SDK package's directory, whose tree holds the build tools as development dependencies. */
const SDK_ROOT = fileURLToPath(new URL("../../", import.meta.url)).replace(/[\\/]$/, "");

describe("findPackageRoot", () => {
  test("finds the nearest directory with a package.json", () => {
    const directory = realpathSync(mkdtempSync(join(tmpdir(), "parison-root-")));
    try {
      mkdirSync(join(directory, "web", "src", "deep"), { recursive: true });
      writeFileSync(join(directory, "web", "package.json"), "{}");
      assert.equal(findPackageRoot(join(directory, "web", "src", "deep")), join(directory, "web"));
      assert.equal(findPackageRoot(join(directory, "web")), join(directory, "web"));
    } finally {
      rmSync(directory, { recursive: true, force: true });
    }
  });

  test("finds the SDK's own root from its sources", () => {
    assert.equal(findPackageRoot(join(SDK_ROOT, "src", "vite")), SDK_ROOT);
  });
});

describe("findPackageJson", () => {
  test("uses an exported package.json", () => {
    const path = findPackageJson(packageResolver(SDK_ROOT), "vite");
    assert.ok(path?.endsWith(`${sep}vite${sep}package.json`), String(path));
  });

  test("walks up from the main entry when package.json is not exported", () => {
    const path = findPackageJson(packageResolver(SDK_ROOT), "@vitejs/plugin-react");
    assert.ok(path?.endsWith(`${sep}@vitejs${sep}plugin-react${sep}package.json`), String(path));
  });

  test("returns undefined for a package that is not installed", () => {
    assert.equal(findPackageJson(packageResolver(SDK_ROOT), "parison-no-such-package"), undefined);
  });
});

describe("installedVersion", () => {
  test("reads the installed versions", () => {
    const resolver = packageResolver(SDK_ROOT);
    assert.equal(installedVersion(resolver, "vite"), "8.3.8");
    assert.equal(installedVersion(resolver, "react"), "19.3.1");
    assert.equal(installedVersion(resolver, "tailwindcss"), "4.3.5");
    assert.equal(installedVersion(resolver, "@vitejs/plugin-react"), "6.3.0");
    assert.equal(installedVersion(resolver, "parison-no-such-package"), undefined);
  });
});

describe("importFromRoot", () => {
  test("imports a package from the root's tree", async () => {
    const module = await importFromRoot<{ readonly default: unknown }>(packageResolver(SDK_ROOT), "@tailwindcss/vite", "x");
    assert.equal(typeof module.default, "function");
  });

  test("names the package, the root and the reason when the package is missing", async () => {
    const directory = realpathSync(mkdtempSync(join(tmpdir(), "parison-missing-")));
    try {
      writeFileSync(join(directory, "package.json"), "{}");
      await assert.rejects(importFromRoot(packageResolver(directory), "@vitejs/plugin-react", "to compile JSX"), {
        message: `"@vitejs/plugin-react" is not installed in ${directory}; a module UI needs it to compile JSX. `
          + "Add it to the module's devDependencies.",
      });
    } finally {
      rmSync(directory, { recursive: true, force: true });
    }
  });
});
