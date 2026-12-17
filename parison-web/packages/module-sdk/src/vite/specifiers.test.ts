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
 * Tests of the shared specifiers, the public contract every module bundle is linked against.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { FORBIDDEN_IN_BUNDLE, isSharedSpecifier, SHARED_SPECIFIERS, sharedModuleName } from "./specifiers.ts";

describe("SHARED_SPECIFIERS", () => {
  test("lists exactly the shared packages, in import map order", () => {
    assert.deepEqual(SHARED_SPECIFIERS, [
      "react",
      "react/jsx-runtime",
      "react/jsx-dev-runtime",
      "react/compiler-runtime",
      "react-dom",
      "@parison/module-sdk",
      "@parison/ui",
    ]);
  });

  test("does not share Radix, i18next, the router, the icons or react-dom/client", () => {
    for (const specifier of ["radix-ui", "i18next", "react-i18next", "react-router", "lucide-react", "react-dom/client"]) {
      assert.equal(isSharedSpecifier(specifier), false, specifier);
    }
  });

  test("is frozen", () => {
    assert.equal(Object.isFrozen(SHARED_SPECIFIERS), true);
    assert.equal(Object.isFrozen(FORBIDDEN_IN_BUNDLE), true);
  });

  test("never contains a specifier forbidden in a bundle", () => {
    for (const specifier of FORBIDDEN_IN_BUNDLE) {
      assert.equal(isSharedSpecifier(specifier), false, specifier);
    }
  });
});

describe("FORBIDDEN_IN_BUNDLE", () => {
  test("lists the shell's, the tests' and the build's entry points", () => {
    assert.deepEqual(FORBIDDEN_IN_BUNDLE, [
      "@parison/module-sdk/host",
      "@parison/module-sdk/testing",
      "@parison/module-sdk/vite",
      "@parison/ui/shell",
    ]);
  });

  test("names only entry points the packages export", async () => {
    const { readFile } = await import("node:fs/promises");
    const manifests = {
      "@parison/module-sdk": new URL("../../package.json", import.meta.url),
      "@parison/ui": new URL("../../../ui/package.json", import.meta.url),
    };
    for (const specifier of FORBIDDEN_IN_BUNDLE) {
      const name = specifier.startsWith("@parison/ui") ? "@parison/ui" : "@parison/module-sdk";
      const manifest = JSON.parse(await readFile(manifests[name], "utf8")) as { exports: Record<string, unknown> };
      assert.ok(Object.hasOwn(manifest.exports, `.${specifier.slice(name.length)}`), specifier);
    }
  });
});

describe("isSharedSpecifier", () => {
  test("accepts every shared specifier", () => {
    for (const specifier of SHARED_SPECIFIERS) {
      assert.equal(isSharedSpecifier(specifier), true, specifier);
    }
  });

  test("matches exactly, not by prefix", () => {
    assert.equal(isSharedSpecifier("@parison/module-sdk/host"), false);
    assert.equal(isSharedSpecifier("react/"), false);
    assert.equal(isSharedSpecifier("React"), false);
    assert.equal(isSharedSpecifier(""), false);
  });
});

describe("sharedModuleName", () => {
  test("drops the scope sign and replaces slashes", () => {
    assert.equal(sharedModuleName("react"), "react");
    assert.equal(sharedModuleName("react/jsx-runtime"), "react-jsx-runtime");
    assert.equal(sharedModuleName("react/jsx-dev-runtime"), "react-jsx-dev-runtime");
    assert.equal(sharedModuleName("react/compiler-runtime"), "react-compiler-runtime");
    assert.equal(sharedModuleName("react-dom"), "react-dom");
    assert.equal(sharedModuleName("@parison/module-sdk"), "parison-module-sdk");
    assert.equal(sharedModuleName("@parison/ui"), "parison-ui");
  });

  test("gives every shared specifier its own name", () => {
    const names = SHARED_SPECIFIERS.map((specifier) => sharedModuleName(specifier));
    assert.equal(new Set(names).size, names.length);
  });
});
