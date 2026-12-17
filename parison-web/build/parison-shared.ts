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
 * The shell's Vite plugin that shares its runtime with module UIs through an import map.
 *
 * @remarks
 * Module bundles import the shared specifiers bare and leave them external. The shell's `index.html` carries one
 * inline import map that resolves each of them to a module of the shell, so a module renders with the shell's React,
 * the shell's SDK and the shell's UI kit, never with copies of its own.
 *
 * @packageDocumentation
 */

import { execFileSync } from "node:child_process";
import { createHash } from "node:crypto";
import { readFileSync, writeFileSync } from "node:fs";
import { createRequire } from "node:module";
import { dirname, join, resolve, sep } from "node:path";
import { fileURLToPath } from "node:url";

import type { Plugin } from "vite";

import type { SharedVersions, ShellManifest } from "../packages/module-sdk/src/contracts/bundle.ts";
import { SHELL_MANIFEST_FORMAT_VERSION } from "../packages/module-sdk/src/contracts/bundle.ts";
import type { SharedSpecifier } from "../packages/module-sdk/src/vite/specifiers.ts";
import { SHARED_DEV_PATH, SHARED_SPECIFIERS, sharedModuleName } from "../packages/module-sdk/src/vite/specifiers.ts";

/** The prefix of the virtual module ids of the wrappers; the NUL byte keeps other plugins from touching them. */
const VIRTUAL_PREFIX = "\0parison-shared:";

/** The prefix of the build inputs, and so of the chunk file names, of the wrappers. */
const INPUT_PREFIX = "shared-";

/** The file name of the shell manifest, written beside `index.html`. */
export const SHELL_MANIFEST_FILE = "parison-shell.json";

/** Matches an export name that a re-export list can carry without quoting. */
const IDENTIFIER = /^[A-Za-z_$][\w$]*$/;

/** Matches the inline import map in an HTML document and captures its text. */
const IMPORT_MAP_PATTERN = /<script type="importmap">([\s\S]*?)<\/script>/;

/** The script that checks the built shell, run once the build has written its files. */
const CHECK_SCRIPT = fileURLToPath(new URL("../scripts/check-shared.mjs", import.meta.url));

/**
 * The module format of a shared package, which decides how its wrapper re-exports it.
 */
export type ModuleFormat = "commonjs" | "esm";

/**
 * One generated wrapper: a module that re-exports a shared specifier so that its exports survive as a separate file.
 */
export interface SharedWrapper {
  /** The shared specifier the wrapper stands for. */
  readonly specifier: SharedSpecifier;
  /** The file name stem, from `sharedModuleName`. */
  readonly name: string;
  /** The format of the package behind the specifier. */
  readonly format: ModuleFormat;
  /** The wrapper's source code. */
  readonly code: string;
}

/**
 * Returns the npm package name a specifier belongs to: the first segment, or the first two for a scoped name.
 *
 * @example
 * ```ts
 * packageName("react/jsx-runtime");   // "react"
 * packageName("@parison/module-sdk"); // "@parison/module-sdk"
 * ```
 *
 * @param specifier - a bare import specifier
 * @returns the package name
 */
export function packageName(specifier: string): string {
  const segments = specifier.split("/");
  return specifier.startsWith("@") ? segments.slice(0, 2).join("/") : (segments[0] ?? specifier);
}

/**
 * Reads the `package.json` of the package behind a specifier, as installed for the given root.
 *
 * @param root - the directory whose `node_modules` resolution applies
 * @param specifier - a bare import specifier
 * @returns the parsed manifest and the package's directory
 */
function readPackage(root: string, specifier: string): { readonly manifest: Record<string, unknown>; readonly dir: string } {
  const require = createRequire(join(root, "package.json"));
  const file = require.resolve(`${packageName(specifier)}/package.json`);
  return { manifest: JSON.parse(readFileSync(file, "utf8")) as Record<string, unknown>, dir: dirname(file) };
}

/**
 * Tells the module format of the package behind a specifier from its `package.json`.
 *
 * @remarks
 * A package with `"type": "module"` is ES modules; every other package is treated as CommonJS, which is what React
 * and react-dom ship.
 *
 * @param root - the directory whose `node_modules` resolution applies
 * @param specifier - a bare import specifier
 * @returns the format
 */
export function moduleFormat(root: string, specifier: string): ModuleFormat {
  return readPackage(root, specifier).manifest["type"] === "module" ? "esm" : "commonjs";
}

/**
 * Returns the installed version of the package behind a specifier.
 *
 * @param root - the directory whose `node_modules` resolution applies
 * @param specifier - a bare import specifier
 * @returns the `version` of its `package.json`
 * @throws Error if the manifest has no version
 */
export function installedVersion(root: string, specifier: string): string {
  const version = readPackage(root, specifier).manifest["version"];
  if (typeof version !== "string") {
    throw new Error(`parison-shared: ${packageName(specifier)} has no version in its package.json`);
  }
  return version;
}

/**
 * Lists the export names of a CommonJS module, united over its production and its development build.
 *
 * @remarks
 * CommonJS has no static export list, and `export *` from a CommonJS module yields no named exports, neither in the
 * Rolldown build nor in Vite's dependency interop. The names therefore come from loading the module, once with
 * `NODE_ENV=production` and once with `development`, because React's two builds differ (`act` and
 * `captureOwnerStack` exist only in development). The package's entries are dropped from the require cache before
 * each load, so the second load reads the other build, and again afterwards, so no later `require` in the same process
 * gets the build of whichever mode ran last. `NODE_ENV` is restored afterwards. Names that are not plain
 * identifiers, and `default`, are left out; the wrapper re-exports the default separately.
 *
 * @param root - the directory whose `node_modules` resolution applies
 * @param specifier - a bare specifier of a CommonJS module
 * @returns the names, sorted by their code units
 */
export function commonJsExportNames(root: string, specifier: string): readonly string[] {
  const require = createRequire(join(root, "package.json"));
  const packageDir = readPackage(root, specifier).dir + sep;
  const names = new Set<string>();
  const previous = process.env["NODE_ENV"];
  const forget = (): void => {
    for (const key of Object.keys(require.cache)) {
      if (key.startsWith(packageDir)) {
        Reflect.deleteProperty(require.cache, key);
      }
    }
  };
  try {
    for (const mode of ["production", "development"]) {
      process.env["NODE_ENV"] = mode;
      forget();
      const exports = require(specifier) as Record<string, unknown>;
      for (const name of Object.keys(exports)) {
        if (name !== "default" && IDENTIFIER.test(name)) {
          names.add(name);
        }
      }
    }
  } finally {
    forget();
    if (previous === undefined) {
      delete process.env["NODE_ENV"];
    } else {
      process.env["NODE_ENV"] = previous;
    }
  }
  return [...names].sort();
}

/**
 * Generates the source of a wrapper module.
 *
 * @remarks
 * A CommonJS package is re-exported by an explicit name list plus its default export, the one form that both Rolldown
 * and Vite's dependency interop turn into real named ES exports. An ES module package is re-exported with
 * `export *`.
 *
 * @example
 * ```ts
 * wrapperSource("react", "commonjs", ["useState", "version"]);
 * // export { useState, version } from "react";
 * // export { default } from "react";
 * wrapperSource("@parison/ui", "esm", []);
 * // export * from "@parison/ui";
 * ```
 *
 * @param specifier - the shared specifier
 * @param format - the format of the package behind it
 * @param names - the export names of a CommonJS module; ignored for ES modules
 * @returns the source code
 */
export function wrapperSource(specifier: string, format: ModuleFormat, names: readonly string[]): string {
  const from = JSON.stringify(specifier);
  if (format === "esm") {
    return `export * from ${from};\n`;
  }
  const list = names.length > 0 ? `export { ${names.join(", ")} } from ${from};\n` : "";
  return `${list}export { default } from ${from};\n`;
}

/**
 * Generates the wrappers of every shared specifier for the given root.
 *
 * @param root - the shell's root directory
 * @returns the wrappers, in the order of the shared specifiers
 */
export function createWrappers(root: string): readonly SharedWrapper[] {
  return SHARED_SPECIFIERS.map((specifier) => {
    const format = moduleFormat(root, specifier);
    const names = format === "commonjs" ? commonJsExportNames(root, specifier) : [];
    return { specifier, name: sharedModuleName(specifier), format, code: wrapperSource(specifier, format, names) };
  });
}

/**
 * Returns the import map entries of the development server: each shared specifier at its fixed URL.
 *
 * @remarks
 * The URLs never change while the server runs. Vite rewrites the bare import inside each wrapper to the URL of the
 * pre-bundled dependency the shell's own code uses, so a re-optimization changes what a wrapper points at, never the
 * map.
 *
 * @param base - the public base path of the shell, ending in `/`
 * @returns the entries, in the order of the shared specifiers
 */
export function devImports(base: string): Readonly<Record<string, string>> {
  const prefix = base.replace(/\/$/, "") + SHARED_DEV_PATH;
  return Object.fromEntries(SHARED_SPECIFIERS.map((specifier) => [specifier, `${prefix}${sharedModuleName(specifier)}.js`]));
}

/**
 * Serializes an import map as it is written into `index.html`: compact JSON with the entries in the given order.
 *
 * @param imports - the entries
 * @returns the text of the `<script type="importmap">` element
 */
export function importMapText(imports: Readonly<Record<string, string>>): string {
  return JSON.stringify({ imports });
}

/**
 * Computes the content security policy hash of an inline script's text.
 *
 * @example
 * ```ts
 * scriptHash("{}"); // "sha256-RBNvo1WzZ4oRRq0W9+hknpT7T8If536DEMBg9hyq/4o="
 * ```
 *
 * @param text - the exact text between the script's tags
 * @returns the hash in the form `sha256-<base64>`
 */
export function scriptHash(text: string): string {
  return `sha256-${createHash("sha256").update(text, "utf8").digest("base64")}`;
}

/**
 * Extracts the text of the inline import map from an HTML document.
 *
 * @param html - the document
 * @returns the text between the tags, or `undefined` if there is no import map
 */
export function extractImportMap(html: string): string | undefined {
  return IMPORT_MAP_PATTERN.exec(html)?.[1];
}

/**
 * Reads the versions the shell provides to module bundles from the installed packages.
 *
 * @param root - the shell's root directory
 * @returns the versions of the SDK, React, Radix and Tailwind CSS
 */
export function sharedVersions(root: string): SharedVersions {
  return {
    sdk: installedVersion(root, "@parison/module-sdk"),
    react: installedVersion(root, "react"),
    radix: installedVersion(root, "radix-ui"),
    tailwindcss: installedVersion(root, "tailwindcss"),
  };
}

/**
 * Builds the shell manifest from the inline import map's text and the shared versions.
 *
 * @param mapText - the exact text of the inline import map
 * @param versions - the versions the shell provides
 * @returns the manifest
 */
export function shellManifest(mapText: string, versions: SharedVersions): ShellManifest {
  const parsed = JSON.parse(mapText) as { readonly imports: Readonly<Record<string, string>> };
  return {
    formatVersion: SHELL_MANIFEST_FORMAT_VERSION,
    ...versions,
    imports: parsed.imports,
    importMapSha256: scriptHash(mapText),
  };
}

/** Matches a plain inline script, one without attributes, with the indentation before it, and captures its text. */
const PLAIN_SCRIPT_PATTERN = /[ \t]*<script>([\s\S]*?)<\/script>\n?/g;

/**
 * Takes the plain inline scripts out of a page's `<head>`, so that they can be put back behind the import map.
 *
 * @remarks
 * Vite places the import map directly before the first module script and knows nothing of the scripts above it, while
 * the map has to come before every script. Scripts with attributes, such as module scripts, stay where they are, and so
 * does everything in the body.
 *
 * @param html - the page
 * @returns the page without these scripts, and their texts in order
 */
export function liftHeadScripts(html: string): { readonly html: string; readonly scripts: readonly string[] } {
  const end = html.search(/<\/head>/i);
  if (end < 0) {
    return { html, scripts: [] };
  }
  const scripts: string[] = [];
  const head = html.slice(0, end).replace(PLAIN_SCRIPT_PATTERN, (_match, text: string) => {
    scripts.push(text);
    return "";
  });
  return { html: head + html.slice(end), scripts };
}

/**
 * Shares the shell's React, SDK and UI kit with module UIs.
 *
 * @remarks
 * - **Wrappers.** Every shared specifier becomes a virtual wrapper module (see {@link wrapperSource}). In the build
 *   each wrapper is an extra Rolldown input named `shared-<name>`, with `preserveEntrySignatures: "strict"` so that
 *   the bundler keeps every export although no code it sees imports them. The shell imports the same packages
 *   normally, so Rolldown puts each implementation into one chunk that the shell and the wrapper both import.
 * - **Import map.** `index.html` gets one inline `<script type="importmap">`, injected at the top of `<head>`. Vite
 *   then places it directly before the first module script or module preload, so it precedes every one of them,
 *   including Vite's client and the React Refresh preamble in development; only elements that load no script, such as
 *   `<meta>` and `<title>`, can stay above it. In the build it maps each specifier to the hashed file of its wrapper; in development to the fixed
 *   `/@parison-shared/<name>.js` URLs, which the plugin serves.
 * - **Inline scripts.** The plain inline scripts of the page's own `<head>` move to the head's end, behind the map (see
 *   {@link liftHeadScripts}). They still run before there is a body, so before anything is painted.
 * - **Manifest.** The build writes `parison-shell.json` beside `index.html` with the map, the hash of its exact text
 *   for the content security policy, and the shared versions. The server reads it at start; it is the one record of
 *   the versions the shell provides.
 * - **Check.** After the build has written its files, `scripts/check-shared.mjs` checks the output and fails the
 *   build on any problem.
 *
 * The CommonJS entries are listed in `optimizeDeps.include`, so the development server pre-bundles them at start;
 * a late discovery would force a re-optimization and a full reload.
 *
 * @returns the plugin
 */
export function parisonShared(): Plugin {
  let wrappers: ReadonlyMap<string, SharedWrapper> = new Map();
  let root = process.cwd();
  let base = "/";
  let command: "build" | "serve" = "serve";
  let outDir = "";

  return {
    name: "parison-shared",
    enforce: "pre",

    config(config, env) {
      root = resolve(config.root ?? process.cwd());
      command = env.command;
      const generated = createWrappers(root);
      wrappers = new Map(generated.map((wrapper) => [wrapper.name, wrapper]));
      const input: Record<string, string> = { index: join(root, "index.html") };
      for (const wrapper of generated) {
        input[`${INPUT_PREFIX}${wrapper.name}`] = `${VIRTUAL_PREFIX}${wrapper.name}`;
      }
      return {
        optimizeDeps: {
          include: generated.filter((wrapper) => wrapper.format === "commonjs").map((wrapper) => wrapper.specifier),
        },
        build: { rolldownOptions: { input, preserveEntrySignatures: "strict" } },
      };
    },

    configResolved(config) {
      base = config.base;
      outDir = resolve(config.root, config.build.outDir);
    },

    resolveId(id) {
      if (id.startsWith(VIRTUAL_PREFIX)) {
        return id;
      }
      if (command === "serve" && id.startsWith(SHARED_DEV_PATH)) {
        const name = id.slice(SHARED_DEV_PATH.length).replace(/\.js(\?.*)?$/, "");
        if (wrappers.has(name)) {
          return `${VIRTUAL_PREFIX}${name}`;
        }
      }
      return null;
    },

    load(id) {
      return id.startsWith(VIRTUAL_PREFIX) ? (wrappers.get(id.slice(VIRTUAL_PREFIX.length))?.code ?? null) : null;
    },

    transformIndexHtml: {
      order: "post",
      handler(html, context) {
        let imports: Readonly<Record<string, string>>;
        if (context.bundle === undefined) {
          imports = devImports(base);
        } else {
          const files = new Map<string, string>();
          for (const output of Object.values(context.bundle)) {
            if (output.type === "chunk" && output.isEntry && output.facadeModuleId?.startsWith(VIRTUAL_PREFIX)) {
              files.set(output.facadeModuleId.slice(VIRTUAL_PREFIX.length), `${base}${output.fileName}`);
            }
          }
          imports = Object.fromEntries(
            [...wrappers.values()].map((wrapper) => {
              const file = files.get(wrapper.name);
              if (file === undefined) {
                throw new Error(`parison-shared: no chunk was emitted for ${wrapper.specifier}`);
              }
              return [wrapper.specifier, file];
            }),
          );
        }
        const lifted = liftHeadScripts(html);
        return {
          html: lifted.html,
          tags: [
            { tag: "script", attrs: { type: "importmap" }, children: importMapText(imports), injectTo: "head-prepend" },
            ...lifted.scripts.map((children) => ({ tag: "script", children, injectTo: "head" as const })),
          ],
        };
      },
    },

    writeBundle(_options, bundle) {
      const html = bundle["index.html"];
      if (html === undefined || html.type !== "asset") {
        throw new Error("parison-shared: the build emitted no index.html");
      }
      const source = typeof html.source === "string" ? html.source : new TextDecoder().decode(html.source);
      const mapText = extractImportMap(source);
      if (mapText === undefined) {
        throw new Error("parison-shared: the built index.html carries no import map");
      }
      const versions = sharedVersions(root);
      writeFileSync(join(outDir, SHELL_MANIFEST_FILE), `${JSON.stringify(shellManifest(mapText, versions), null, 2)}\n`);
    },

    closeBundle(error) {
      if (command === "build" && error === undefined) {
        execFileSync(process.execPath, [CHECK_SCRIPT, outDir], { stdio: "inherit" });
      }
    },
  };
}
