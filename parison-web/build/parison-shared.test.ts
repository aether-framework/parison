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
 * Tests of the plugin that shares the shell's runtime with module UIs: the wrapper generation, the import map, the
 * shell manifest, and a real build and development server on a small fixture shell.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { mkdirSync, mkdtempSync, readdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { createRequire } from "node:module";
import { dirname, join } from "node:path";
import { after, before, describe, test } from "node:test";
import { fileURLToPath } from "node:url";

import { patience } from "../packages/module-sdk/src/testing/patience.ts";
import { build, createServer, defaultClientConditions } from "vite";

import {
  commonJsExportNames,
  createWrappers,
  devImports,
  extractImportMap,
  importMapText,
  installedVersion,
  liftHeadScripts,
  moduleFormat,
  packageName,
  parisonShared,
  scriptHash,
  sharedVersions,
  shellManifest,
  wrapperSource,
} from "./parison-shared.ts";

/** The shell's root directory. */
const ROOT = dirname(dirname(fileURLToPath(import.meta.url)));

/** What the fixture page runs before its first paint, with characters a careless replacement would change. */
const EARLY_SCRIPT = "document.documentElement.title = '$& $1';";

/** Every name React 19.3.1 exports, united over its production and development builds. */
const REACT_NAMES = [
  "Activity",
  "Children",
  "Component",
  "Fragment",
  "Profiler",
  "PureComponent",
  "StrictMode",
  "Suspense",
  "ViewTransition",
  "__CLIENT_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE",
  "__COMPILER_RUNTIME",
  "act",
  "addTransitionType",
  "cache",
  "cacheSignal",
  "captureOwnerStack",
  "cloneElement",
  "createContext",
  "createElement",
  "createRef",
  "forwardRef",
  "isValidElement",
  "lazy",
  "memo",
  "startTransition",
  "unstable_useCacheRefresh",
  "use",
  "useActionState",
  "useCallback",
  "useContext",
  "useDebugValue",
  "useDeferredValue",
  "useEffect",
  "useEffectEvent",
  "useId",
  "useImperativeHandle",
  "useInsertionEffect",
  "useLayoutEffect",
  "useMemo",
  "useOptimistic",
  "useReducer",
  "useRef",
  "useState",
  "useSyncExternalStore",
  "useTransition",
  "version",
];

/** The development URLs of the shared modules at the base `/`. */
const DEV_IMPORTS = {
  react: "/@parison-shared/react.js",
  "react/jsx-runtime": "/@parison-shared/react-jsx-runtime.js",
  "react/jsx-dev-runtime": "/@parison-shared/react-jsx-dev-runtime.js",
  "react/compiler-runtime": "/@parison-shared/react-compiler-runtime.js",
  "react-dom": "/@parison-shared/react-dom.js",
  "@parison/module-sdk": "/@parison-shared/parison-module-sdk.js",
  "@parison/ui": "/@parison-shared/parison-ui.js",
};

describe("packageName", () => {
  test("takes the first segment of a plain specifier", () => {
    assert.equal(packageName("react"), "react");
    assert.equal(packageName("react/jsx-runtime"), "react");
    assert.equal(packageName("react-dom"), "react-dom");
  });

  test("takes the first two segments of a scoped specifier", () => {
    assert.equal(packageName("@parison/module-sdk"), "@parison/module-sdk");
    assert.equal(packageName("@parison/module-sdk/host"), "@parison/module-sdk");
  });
});

describe("moduleFormat", () => {
  test("reads React and react-dom as CommonJS", () => {
    assert.equal(moduleFormat(ROOT, "react"), "commonjs");
    assert.equal(moduleFormat(ROOT, "react/jsx-runtime"), "commonjs");
    assert.equal(moduleFormat(ROOT, "react-dom"), "commonjs");
  });

  test("reads the SDK and the UI kit as ES modules", () => {
    assert.equal(moduleFormat(ROOT, "@parison/module-sdk"), "esm");
    assert.equal(moduleFormat(ROOT, "@parison/ui"), "esm");
  });
});

describe("commonJsExportNames", () => {
  test("unites React's production and development names, sorted, without default", () => {
    assert.deepEqual(commonJsExportNames(ROOT, "react"), REACT_NAMES);
  });

  test("lists the JSX runtimes and the compiler runtime", () => {
    assert.deepEqual(commonJsExportNames(ROOT, "react/jsx-runtime"), ["Fragment", "jsx", "jsxs"]);
    assert.deepEqual(commonJsExportNames(ROOT, "react/jsx-dev-runtime"), ["Fragment", "jsxDEV"]);
    assert.deepEqual(commonJsExportNames(ROOT, "react/compiler-runtime"), ["c"]);
  });

  test("lists react-dom's names, including its portal and its internals", () => {
    const names = commonJsExportNames(ROOT, "react-dom");
    assert.ok(names.includes("createPortal"));
    assert.ok(names.includes("flushSync"));
    assert.ok(names.includes("__DOM_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE"));
    assert.ok(!names.includes("createRoot"), "react-dom/client is not part of react-dom");
  });

  test("leaves no build of React in the require cache", () => {
    const require = createRequire(join(ROOT, "package.json"));
    const reactDir = dirname(require.resolve("react/package.json"));
    commonJsExportNames(ROOT, "react");
    assert.deepEqual(Object.keys(require.cache).filter((key) => key.startsWith(reactDir)), []);
  });

  test("restores NODE_ENV when it was set", () => {
    const previous = process.env["NODE_ENV"];
    process.env["NODE_ENV"] = "sentinel";
    try {
      commonJsExportNames(ROOT, "react");
      assert.equal(process.env["NODE_ENV"], "sentinel");
    } finally {
      if (previous === undefined) {
        delete process.env["NODE_ENV"];
      } else {
        process.env["NODE_ENV"] = previous;
      }
    }
  });

  test("leaves NODE_ENV unset when it was unset", () => {
    const previous = process.env["NODE_ENV"];
    delete process.env["NODE_ENV"];
    try {
      commonJsExportNames(ROOT, "react");
      assert.equal("NODE_ENV" in process.env, false);
    } finally {
      if (previous !== undefined) {
        process.env["NODE_ENV"] = previous;
      }
    }
  });
});

describe("wrapperSource", () => {
  test("re-exports a CommonJS module by name and its default", () => {
    assert.equal(
      wrapperSource("react", "commonjs", ["useState", "version"]),
      'export { useState, version } from "react";\nexport { default } from "react";\n',
    );
  });

  test("re-exports only the default of a CommonJS module without names", () => {
    assert.equal(wrapperSource("react/x", "commonjs", []), 'export { default } from "react/x";\n');
  });

  test("re-exports an ES module with export *", () => {
    assert.equal(wrapperSource("@parison/ui", "esm", ["ignored"]), 'export * from "@parison/ui";\n');
  });
});

describe("createWrappers", () => {
  test("generates one wrapper per shared specifier, in order", () => {
    const wrappers = createWrappers(ROOT);
    assert.deepEqual(
      wrappers.map((wrapper) => [wrapper.specifier, wrapper.name, wrapper.format]),
      [
        ["react", "react", "commonjs"],
        ["react/jsx-runtime", "react-jsx-runtime", "commonjs"],
        ["react/jsx-dev-runtime", "react-jsx-dev-runtime", "commonjs"],
        ["react/compiler-runtime", "react-compiler-runtime", "commonjs"],
        ["react-dom", "react-dom", "commonjs"],
        ["@parison/module-sdk", "parison-module-sdk", "esm"],
        ["@parison/ui", "parison-ui", "esm"],
      ],
    );
  });

  test("gives React's wrapper every name and the default", () => {
    const react = createWrappers(ROOT)[0];
    assert.equal(
      react?.code,
      `export { ${REACT_NAMES.join(", ")} } from "react";\nexport { default } from "react";\n`,
    );
  });

  test("gives the SDK's wrapper export *", () => {
    assert.equal(createWrappers(ROOT)[5]?.code, 'export * from "@parison/module-sdk";\n');
  });
});

describe("devImports", () => {
  test("maps every shared specifier to its fixed development URL", () => {
    assert.deepEqual(devImports("/"), DEV_IMPORTS);
  });

  test("puts the URLs below a base path", () => {
    assert.equal(devImports("/parison/")["react"], "/parison/@parison-shared/react.js");
  });
});

describe("importMapText", () => {
  test("writes compact JSON in the given order", () => {
    assert.equal(
      importMapText({ react: "/assets/a.js", "react-dom": "/assets/b.js" }),
      '{"imports":{"react":"/assets/a.js","react-dom":"/assets/b.js"}}',
    );
  });
});

describe("scriptHash", () => {
  test("hashes the exact text with SHA-256 in SRI form", () => {
    assert.equal(scriptHash("{}"), "sha256-RBNvo1WzZ4oRRq0W9+hknpT7T8If536DEMBg9hyq/4o=");
    assert.equal(scriptHash("Parison"), "sha256-7UNLqmg55VD7dUGAgCSz3qQewTymaDnXya7AfAv/48o=");
  });
});

describe("extractImportMap", () => {
  test("returns the text between the tags", () => {
    const html = '<head><script type="importmap">{"imports":{}}</script><script type="module" src="/a.js"></script>';
    assert.equal(extractImportMap(html), '{"imports":{}}');
  });

  test("returns undefined without an import map", () => {
    assert.equal(extractImportMap('<head><script type="module"></script></head>'), undefined);
  });
});

describe("liftHeadScripts", () => {
  test("takes the plain scripts of the head in order and leaves every other one", () => {
    const module = '<script type="module" src="/a.js"></script>';
    const page = `<head>\n  <script>one()</script>\n  ${module}\n  <script>two()</script>\n</head><body><script>three()</script></body>`;
    assert.deepEqual(liftHeadScripts(page), {
      html: `<head>\n  ${module}\n</head><body><script>three()</script></body>`,
      scripts: ["one()", "two()"],
    });
    assert.deepEqual(liftHeadScripts("<p>no head</p>"), { html: "<p>no head</p>", scripts: [] });
  });
});

describe("shared versions", () => {
  test("are the installed versions of the SDK, React, Radix and Tailwind CSS", () => {
    assert.deepEqual(sharedVersions(ROOT), { sdk: "0.1.0", react: "19.3.1", radix: "1.8.1", tailwindcss: "4.3.5" });
    assert.equal(installedVersion(ROOT, "react/jsx-runtime"), "19.3.1");
  });
});

describe("shellManifest", () => {
  test("carries the format, the versions, the entries and the hash of the exact text", () => {
    const versions = { sdk: "1.2.3", react: "19.3.1", radix: "1.8.1", tailwindcss: "4.3.5" };
    assert.deepEqual(shellManifest("{\"imports\":{\"react\":\"/r.js\"}}", versions), {
      formatVersion: 1,
      sdk: "1.2.3",
      react: "19.3.1",
      radix: "1.8.1",
      tailwindcss: "4.3.5",
      imports: { react: "/r.js" },
      importMapSha256: scriptHash("{\"imports\":{\"react\":\"/r.js\"}}"),
    });
  });
});

describe("parisonShared on a fixture shell", () => {
  let fixture = "";

  before(() => {
    const parent = join(ROOT, "target", "test-fixtures");
    mkdirSync(parent, { recursive: true });
    fixture = mkdtempSync(join(parent, "shared-"));
    writeFileSync(
      join(fixture, "index.html"),
      '<!doctype html>\n<html lang="en">\n  <head>\n    <meta charset="UTF-8" />\n    <title>Fixture</title>\n' +
        `    <script>${EARLY_SCRIPT}</script>\n  </head>\n` +
        '  <body>\n    <div id="root"></div>\n    <script type="module" src="/main.ts"></script>\n  </body>\n</html>\n',
    );
    writeFileSync(
      join(fixture, "main.ts"),
      'import { createElement, useState } from "react";\nimport { jsx } from "react/jsx-runtime";\n' +
        'import { createRoot } from "react-dom/client";\n' +
        "function App() { const [n] = useState(1); return jsx(\"p\", { children: n }); }\n" +
        'createRoot(document.getElementById("root")!).render(createElement(App));\n',
    );
  });

  after(() => {
    rmSync(fixture, { recursive: true, force: true });
  });

  const config = (): Parameters<typeof build>[0] => ({
    root: fixture,
    configFile: false,
    logLevel: "silent",
    plugins: [parisonShared()],
    resolve: { conditions: ["parison-source", ...defaultClientConditions] },
  });

  test("builds the wrappers, the import map and the manifests", { timeout: patience(120_000) }, async () => {
    await build({ ...config(), build: { outDir: "dist", emptyOutDir: true } });
    const dist = join(fixture, "dist");
    const html = readFileSync(join(dist, "index.html"), "utf8");
    const mapText = extractImportMap(html);
    assert.ok(mapText !== undefined, "the import map is injected");
    assert.ok(html.indexOf('<script type="importmap">') < html.indexOf("<script type=\"module\""), "the map precedes the entry");
    const early = html.indexOf(`<script>${EARLY_SCRIPT}</script>`);
    assert.ok(early > html.indexOf('<script type="importmap">'), "the map precedes the page's inline script");
    assert.ok(early < html.indexOf("</head>"), "the inline script runs before there is a body to paint");

    const imports = (JSON.parse(mapText) as { imports: Record<string, string> }).imports;
    assert.deepEqual(Object.keys(imports), Object.keys(DEV_IMPORTS));
    const assets = readdirSync(join(dist, "assets"));
    for (const [specifier, url] of Object.entries(imports)) {
      assert.match(url, /^\/assets\/shared-[a-z-]+-[\w-]+\.js$/, specifier);
      assert.ok(assets.includes(url.slice("/assets/".length)), `${url} exists`);
    }

    const reactWrapper = readFileSync(join(dist, imports["react"] ?? ""), "utf8");
    for (const name of ["useState", "createElement", "version", "default"]) {
      assert.match(reactWrapper, new RegExp(`as ${name}[,}]`), `the React wrapper keeps ${name}`);
    }

    const manifest = JSON.parse(readFileSync(join(dist, "parison-shell.json"), "utf8")) as Record<string, unknown>;
    assert.deepEqual(manifest, {
      formatVersion: 1,
      sdk: "0.1.0",
      react: "19.3.1",
      radix: "1.8.1",
      tailwindcss: "4.3.5",
      imports,
      importMapSha256: scriptHash(mapText),
    });
  });

  test("serves the wrappers at fixed URLs in development", { timeout: patience(120_000) }, async () => {
    const server = await createServer({ ...config(), server: { middlewareMode: true, hmr: false } });
    try {
      const html = await server.transformIndexHtml("/", readFileSync(join(fixture, "index.html"), "utf8"));
      const head = html.slice(html.indexOf("<head>") + "<head>".length).trimStart();
      assert.ok(head.startsWith(`<script type="importmap">${importMapText(DEV_IMPORTS)}</script>`), head.slice(0, 200));

      const react = await server.transformRequest("/@parison-shared/react.js");
      assert.match(react?.code ?? "", /\/node_modules\/\.vite\/deps\/react\.js\?v=[0-9a-f]+/);
      const sdk = await server.transformRequest("/@parison-shared/parison-module-sdk.js");
      assert.match(sdk?.code ?? "", /export \* from "\/[^"]*packages\/module-sdk\/src\/index\.ts"/);
    } finally {
      await server.close();
    }
  });
});
