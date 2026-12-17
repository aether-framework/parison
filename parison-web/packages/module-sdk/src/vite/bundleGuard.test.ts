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
 * Tests of the bundle guard.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { GuardedChunk } from "./bundleGuard.ts";
import { checkChunks, FORBIDDEN_IN_BUNDLE } from "./bundleGuard.ts";

/**
 * Creates a chunk.
 *
 * @param fileName - the file name
 * @param parts - the module ids and imports
 * @returns the chunk
 */
function chunk(fileName: string, parts: Partial<Omit<GuardedChunk, "fileName">>): GuardedChunk {
  return { fileName, moduleIds: [], imports: [], dynamicImports: [], code: "", ...parts };
}

describe("checkChunks", () => {
  test("accepts shared imports and imports of the bundle's own chunks", () => {
    const chunks = [
      chunk("entry-a.js", {
        moduleIds: ["/m/src/index.ts", "/m/node_modules/lucide-react/dist/esm/icons/check.mjs"],
        imports: ["react", "react/jsx-runtime", "@parison/module-sdk", "@parison/ui", "chunks/shared-b.js"],
        dynamicImports: ["chunks/View-c.js"],
      }),
      chunk("chunks/View-c.js", { imports: ["react-dom", "react/compiler-runtime"] }),
    ];
    assert.deepEqual(checkChunks(chunks, new Set(["entry-a.js", "chunks/shared-b.js", "chunks/View-c.js"])), []);
  });

  test("reports React and React DOM inside a chunk, once per chunk, but not the scheduler alone", () => {
    const chunks = [chunk("entry-a.js", {
      moduleIds: ["/m/node_modules/react/index.js", "C:\\m\\node_modules\\react-dom\\cjs\\react-dom.production.js",
        "/m/node_modules/scheduler/index.js", "/m/src/index.ts"],
    }), chunk("chunks/b.js", { moduleIds: ["/m/node_modules/scheduler/index.js"] })];
    assert.deepEqual(checkChunks(chunks, new Set(["entry-a.js", "chunks/b.js"])), [
      "entry-a.js contains React itself (react/index.js, react-dom/cjs/react-dom.production.js); "
        + "React must come from the shell, so react and react-dom stay external. A plugin or configuration overrides "
        + "the preset's externals",
    ]);
  });

  test("does not mistake packages whose names start with react for React", () => {
    const chunks = [chunk("entry-a.js", {
      moduleIds: ["/m/node_modules/react-remove-scroll/dist/index.js", "/m/node_modules/@radix-ui/react-slot/dist/index.mjs"],
    })];
    assert.deepEqual(checkChunks(chunks, new Set(["entry-a.js"])), []);
  });

  test("reports another module's types package, imported or linked into the chunk", () => {
    const chunks = [chunk("entry-a.js", {
      moduleIds: ["/m/node_modules/@parison-api/acme.npc/index.d.ts", "C:\\m\\node_modules\\@parison-api\\acme.npc\\x.js"],
      imports: ["@parison-api/acme.npc"],
    })];
    const problems = checkChunks(chunks, new Set(["entry-a.js"]));
    assert.equal(problems.length, 2);
    assert.match(problems[0] ?? "", /^entry-a\.js contains @parison-api\/acme\.npc: "@parison-api\/acme\.npc" cannot be imported at run time; it is another module's types package/);
    assert.match(problems[1] ?? "", /^entry-a\.js: "@parison-api\/acme\.npc" cannot be imported at run time; it is another module's types package/);
  });

  test("reports unmapped bare imports, static and dynamic", () => {
    const chunks = [chunk("entry-a.js", { imports: ["lucide-react"], dynamicImports: ["i18next"] })];
    assert.deepEqual(checkChunks(chunks, new Set(["entry-a.js"])), [
      "entry-a.js imports \"lucide-react\", which the shell does not provide; bundle it instead of marking it external",
      "entry-a.js imports \"i18next\", which the shell does not provide; bundle it instead of marking it external",
    ]);
  });

  test("reports URLs and missing chunks as unmapped", () => {
    const chunks = [chunk("entry-a.js", { imports: ["https://cdn.example/x.js", "./missing.js", "node:fs"] })];
    assert.equal(checkChunks(chunks, new Set(["entry-a.js"])).length, 3);
  });

  test("reports a copy of React inlined in a dependency's own bundle", () => {
    for (const code of ["e.__CLIENT_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE={H:null}",
      "t.__DOM_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE = n"]) {
      assert.deepEqual(checkChunks([chunk("entry-a.js", { code })], new Set(["entry-a.js"])), [
        "entry-a.js contains a copy of React inside a dependency's bundle; React must come from the shell, so use a "
          + "build of that dependency that imports react instead of inlining it",
      ], code);
    }
    const reads = "if(e.__CLIENT_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE==null)throw 0";
    assert.deepEqual(checkChunks([chunk("entry-a.js", { code: reads })], new Set(["entry-a.js"])), []);
  });

  test("reports the SDK's shell, test and build parts and the UI kit's shell part among the modules", () => {
    const chunks = [chunk("entry-a.js", {
      moduleIds: ["/m/node_modules/@parison/module-sdk/target/dist/host/index.js",
        "/w/parison-web/packages/module-sdk/src/testing/fakeHost.ts",
        "C:\\m\\node_modules\\@parison\\module-sdk\\target\\dist\\vite\\preset.js",
        "/m/node_modules/@parison/ui/target/dist/shell.js", "/m/node_modules/@parison/module-sdk/target/dist/index.js",
        "/m/src/host/index.ts"],
    })];
    assert.deepEqual(checkChunks(chunks, new Set(["entry-a.js"])), [
      "entry-a.js contains @parison/module-sdk/host, which never runs in a module bundle; a plugin or alias resolved it "
        + "past the preset",
      "entry-a.js contains @parison/module-sdk/testing, which never runs in a module bundle; a plugin or alias "
        + "resolved it past the preset",
      "entry-a.js contains @parison/module-sdk/vite, which never runs in a module bundle; a plugin or alias resolved it "
        + "past the preset",
      "entry-a.js contains @parison/ui/shell, which never runs in a module bundle; a plugin or alias resolved it past "
        + "the preset",
    ]);
  });

  test("reports Rolldown's require helper, which throws in the browser", () => {
    const code = "throw Error('Calling `require` for \"'+e+\"\" in an environment that doesn't expose it\")";
    assert.deepEqual(checkChunks([chunk("chunks/a.js", { code })], new Set(["chunks/a.js"])), [
      "chunks/a.js calls require() for a package the bundle does not contain, which throws in the browser; a CommonJS "
        + "dependency requires a package that is neither bundled nor shared",
    ]);
  });

  test("reports the development JSX runtime, which the production shell does not provide", () => {
    assert.deepEqual(checkChunks([chunk("entry-a.js", { imports: ["react/jsx-dev-runtime"] })], new Set(["entry-a.js"])), [
      "entry-a.js imports \"react/jsx-dev-runtime\", whose jsxDEV is undefined in the production shell; compile JSX "
        + "for production, or import \"react/jsx-runtime\"",
    ]);
  });

  test("reports imports of the SDK's shell, test and build parts and the UI kit's shell part, as a second line", () => {
    const chunks = [chunk("entry-a.js", { imports: [...FORBIDDEN_IN_BUNDLE] })];
    assert.deepEqual(checkChunks(chunks, new Set(["entry-a.js"])), [
      "entry-a.js imports \"@parison/module-sdk/host\", which never runs in a module bundle; import \"@parison/module-sdk\" instead",
      "entry-a.js imports \"@parison/module-sdk/testing\", which never runs in a module bundle; import \"@parison/module-sdk\" instead",
      "entry-a.js imports \"@parison/module-sdk/vite\", which never runs in a module bundle; import \"@parison/module-sdk\" instead",
      "entry-a.js imports \"@parison/ui/shell\", which never runs in a module bundle; import \"@parison/ui\" instead",
    ]);
  });

  test("reports react-dom/client with its reason", () => {
    const chunks = [chunk("entry-a.js", { imports: ["react-dom/client"] })];
    assert.deepEqual(checkChunks(chunks, new Set(["entry-a.js"])), [
      "entry-a.js imports \"react-dom/client\"; module views are rendered by the shell and never create roots",
    ]);
  });

  test("accepts no chunks", () => {
    assert.deepEqual(checkChunks([], new Set()), []);
  });
});

describe("FORBIDDEN_IN_BUNDLE", () => {
  test("lists the shell bridge, the test kit, the build preset and the shell's UI kit part, frozen", () => {
    assert.deepEqual(FORBIDDEN_IN_BUNDLE, ["@parison/module-sdk/host", "@parison/module-sdk/testing", "@parison/module-sdk/vite",
      "@parison/ui/shell"]);
    assert.equal(Object.isFrozen(FORBIDDEN_IN_BUNDLE), true);
  });
});
