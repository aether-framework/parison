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
 * The Vite preset for module UIs.
 *
 * @packageDocumentation
 */

import { mkdirSync, rmSync, writeFileSync } from "node:fs";
import type { IncomingMessage, ServerResponse } from "node:http";
import * as nodePath from "node:path";
import { dirname, isAbsolute, relative, resolve } from "node:path";

import type { ConfigEnv, Plugin, PluginOption, ResolvedConfig, UserConfig } from "vite";

import { DEFAULT_DESCRIPTOR, DEFAULT_ENTRY, DEFAULT_OUT_DIR, DEFAULT_SHELL_ORIGIN } from "../contracts/build.ts";
import type { ParisonModuleOptions } from "../contracts/build.ts";
import type { DevModuleDescriptor, SharedVersions } from "../contracts/bundle.ts";
import {
  BUNDLE_DESCRIPTOR_FORMAT_VERSION,
  CONTRIBUTION_CONTRACTS,
  DEV_DESCRIPTOR_PATH,
  PROBE_EXPORT,
} from "../contracts/bundle.ts";
import { MODULE_ID_PATTERN } from "../contracts/module.ts";
import { SDK_VERSION } from "../contracts/version.ts";
import { apiImportMessage, emitApiPackage, isApiPackageSpecifier } from "./api.ts";
import type { TypeScript } from "./api.ts";
import { checkChunks, FORBIDDEN_IN_BUNDLE } from "./bundleGuard.ts";
import type { GuardedChunk } from "./bundleGuard.ts";
import { checkStylesheet } from "./cssGuard.ts";
import { scopeStylesheet } from "./cssScope.ts";
import { createDescriptor, listFiles } from "./descriptor.ts";
import { probeSource, shimSource, shimSpecifier, shimUrl } from "./shims.ts";
import type { SharedSpecifier } from "./specifiers.ts";
import { isSharedSpecifier, SHARED_SPECIFIERS } from "./specifiers.ts";
import { rewriteTailwindImport } from "./tailwind.ts";
import type { PackageResolver } from "./tools.ts";
import { findPackageJson, findPackageRoot, importFromRoot, installedVersion, packageResolver } from "./tools.ts";

/** The port a module's development server uses unless the configuration names one. */
export const DEFAULT_DEV_PORT = 5174;

/** The major version of Vite the preset is written for. */
const VITE_MAJOR = 8;

/**
 * The prefix of the virtual modules that stand for a shared package when a CommonJS module `require()`s it; the NUL
 * byte keeps other plugins from touching them.
 */
const REQUIRED_PREFIX = "\0parison-required:";

/** The ids of stylesheets Vite compiles, with an optional query. */
const STYLESHEET = /\.(?:css|less|sass|scss|styl|stylus|pcss|postcss|sss)(?:$|\?)/;

/** The host names of the loopback interface, as they appear in an origin. */
const LOOPBACK_HOSTS = ["localhost", "127.0.0.1", "[::1]"] as const;

/** The options of `@vitejs/plugin-react` the preset sets. */
interface ReactPluginOptions {
  /** The origin whose React Refresh runtime the module's components register with. */
  readonly reactRefreshHost: string;
}

/** The module namespace of `@vitejs/plugin-react`. */
interface ReactPluginModule {
  /** The plugin factory. */
  readonly default: (options: ReactPluginOptions) => PluginOption;
}

/** The module namespace of `@tailwindcss/vite`. */
interface TailwindPluginModule {
  /** The plugin factory. */
  readonly default: () => PluginOption;
}

/** The default output directory of the extension API package, relative to `src/main/web`. */
export const DEFAULT_API_OUT_DIR = "../../../target/dist-api";

/** The extension API options with every default applied. */
interface ResolvedApi {
  /** The API source file, relative to the Vite root or absolute. */
  readonly entry: string;
  /** The package's output directory, relative to the Vite root or absolute. */
  readonly outDir: string;
  /** The TypeScript of the module's tree. */
  readonly compiler: TypeScript;
}

/** The options with every default applied. */
interface ResolvedOptions {
  /** The module id. */
  readonly id: string;
  /** The entry module, relative to the Vite root or absolute. */
  readonly entry: string;
  /** The output directory, relative to the Vite root or absolute. */
  readonly outDir: string;
  /** The descriptor file, relative to the Vite root or absolute. */
  readonly descriptor: string;
  /** The shell development server's origin. */
  readonly shellOrigin: string;
  /** The versions the bundle is built against. */
  readonly versions: SharedVersions;
  /** The package root the build tools were loaded from. */
  readonly packageRoot: string;
  /** The extension API package, if the module has one. */
  readonly api: ResolvedApi | undefined;
}

/**
 * Returns the Vite plugins that build a module UI for Parison and serve it to the shell in development.
 *
 * @remarks
 * Build: library mode, ES modules only, production React, every shared specifier external, hashed file names, one
 * stylesheet, the output directory emptied first, and the bundle descriptor written. The build fails when a chunk
 * contains React itself, imports a bare specifier that is not shared, imports one of the entry points the shell keeps
 * for itself (`@parison/module-sdk/host`, `/testing`, `/vite`, `@parison/ui/shell`, `react-dom/client`) or
 * `react/jsx-dev-runtime`, or when a stylesheet has global rules.
 *
 * Serve: the shared specifiers resolve to shims of the shell's instances, also inside pre-bundled dependencies, and
 * React Refresh connects to the shell's development server. Under Vitest the preset leaves module resolution alone,
 * so a module's tests run with the module's own React and can import `@parison/module-sdk/testing`.
 *
 * With `api`, the build also writes the module's extension API package: the file is checked to hold types only (a
 * value export fails the build), compiled to declarations and written, with a `package.json`, to `apiOutDir`. A
 * bundle never imports another module's package at run time: an import of `@parison-api/<id>` fails the build, in
 * development too, and the bundle guard checks the finished chunks for it. Types are imported with `import type`;
 * behavior is reached through slots.
 *
 * The build tools (`vite`, `@vitejs/plugin-react`, `@tailwindcss/vite`, and `typescript` for the API) are loaded from the module's own dependency
 * tree, so the preset works outside the Parison repository.
 *
 * In detail:
 *
 * - The module's package root is the nearest directory at or above `options.root`, by default the working
 *   directory, with a `package.json`; run Vite from the module's package, as `npm run build` does, or pass `root`
 *   when Vite is started elsewhere. A Vite root that belongs to another package stops the build with a message.
 * - The output holds `entry-<hash>.js`, `chunks/<name>-<hash>.js`, `assets/<name>-<hash><ext>` and at most one
 *   `style-<hash>.css`. The public directory is not copied: assets are imported, so they are hashed.
 * - The entry gains the export `__parisonProbe`, the React functions the bundle is linked against.
 * - A CommonJS dependency that `require()`s a shared package gets the shell's instance, in the build and in
 *   development.
 * - A stylesheet that writes `@import "tailwindcss";` compiles Tailwind's utilities only: the theme as a reference,
 *   no preflight, no variables, only the classes used in the files below the entry's directory (by default `src/`),
 *   plus the `@parison/ui` preset when that package is installed.
 * - Every stylesheet the module imports is checked and scoped, in the build and in development. A rule that is not
 *   tied to a class or an id, and a `@keyframes`, `@font-face` family, `@counter-style` or `@property` whose name
 *   does not start with the module's prefix (`pm-` and the id with `.` written as `--`, then `-`; for
 *   `core.translation` that is `pm-core--translation-`) fails. Tailwind's own `@layer properties`, `@property --tw-*`
 *   and `@keyframes spin`, `ping`, `pulse` and `bounce` pass. Then every selector `S` becomes
 *   `S:where(.pm-core--translation, .pm-core--translation *)`, so the module's rules apply only inside the element
 *   the shell mounts the module into, with unchanged specificity. Stylesheets imported with `?inline` or `?raw` are
 *   refused, because they would reach the page unchecked.
 * - The descriptor is written after the bundle and lists exactly the files in the output directory; an older
 *   descriptor is deleted when a build starts, so a failed build never leaves one behind. It must lie outside the
 *   output directory and outside the sources.
 * - The development server listens on port 5174 unless configured otherwise, and serves the module's description
 *   at `/@parison-module.json` for the shell, readable from the shell's origin; for a shell on `localhost`, also
 *   from `127.0.0.1` and `[::1]` on the same port.
 *
 * @example
 * ```ts
 * export default defineConfig(async () => ({ plugins: await parisonModule({ id: "core.translation" }) }));
 * ```
 *
 * @param options - the module id and the paths
 * @returns a promise of the plugins
 * @throws Error if `options.id` is not a valid module id, the descriptor lies inside the output directory or the
 *   sources, or the API package's output directory would destroy sources or the bundle
 */
export async function parisonModule(options: ParisonModuleOptions): Promise<PluginOption[]> {
  if (!MODULE_ID_PATTERN.test(options.id)) {
    throw new Error(`"${options.id}" is not a module id: lower-case segments separated by dots, such as `
      + "\"core.translation\".");
  }
  const entry = options.entry ?? DEFAULT_ENTRY;
  const outDir = options.outDir ?? DEFAULT_OUT_DIR;
  const descriptor = options.descriptor ?? DEFAULT_DESCRIPTOR;
  const shellOrigin = parseOrigin(options.shellOrigin ?? DEFAULT_SHELL_ORIGIN);
  const base = options.root === undefined ? process.cwd() : resolve(options.root);
  checkLayout(base, entry, outDir, descriptor);
  const api = options.api === undefined ? undefined
    : { entry: options.api, outDir: options.apiOutDir ?? DEFAULT_API_OUT_DIR };
  if (api !== undefined) {
    checkApiLayout(base, entry, outDir, descriptor, api);
  }

  const packageRoot = findPackageRoot(base);
  const resolver = packageResolver(packageRoot);
  checkViteVersion(resolver);
  const react = await importFromRoot<ReactPluginModule>(resolver, "@vitejs/plugin-react", "to compile JSX");
  const tailwind = await importFromRoot<TailwindPluginModule>(resolver, "@tailwindcss/vite", "to compile Tailwind");
  const compiler = api === undefined ? undefined
    : await importFromRoot<{ readonly default: TypeScript }>(resolver, "typescript", "to compile the extension API");
  const withKit = findPackageJson(resolver, "@parison/ui") !== undefined;
  const resolved: ResolvedOptions = {
    id: options.id,
    entry,
    outDir,
    descriptor,
    shellOrigin,
    versions: readVersions(resolver),
    packageRoot,
    api: api === undefined || compiler === undefined ? undefined : { ...api, compiler: compiler.default },
  };
  return [
    tailwindImportPlugin(withKit, entry),
    react.default({ reactRefreshHost: shellOrigin }),
    tailwind.default(),
    stylesheetPlugin(resolved),
    probePlugin(resolved),
    ...(resolved.api === undefined ? [] : [apiPlugin(resolved)]),
    buildPlugin(resolved),
    servePlugin(resolved),
  ];
}

/**
 * Normalizes the shell's origin.
 *
 * @param value - an origin or URL
 * @returns the origin, without path or trailing slash
 * @throws Error if the value is not an http or https URL
 */
function parseOrigin(value: string): string {
  let url: URL;
  try {
    url = new URL(value);
  } catch (cause) {
    throw new Error(`shellOrigin "${value}" is not a URL.`, { cause });
  }
  if (url.protocol !== "http:" && url.protocol !== "https:") {
    throw new Error(`shellOrigin "${value}" must be an http or https URL.`);
  }
  return url.origin;
}

/**
 * Returns the origins allowed to read the module's development server: the shell's origin and, when it is a loopback
 * address, the same port on the other loopback names.
 *
 * @example
 * ```ts
 * allowedOrigins("http://localhost:5173");
 * // ["http://localhost:5173", "http://127.0.0.1:5173", "http://[::1]:5173"]
 * allowedOrigins("https://shell.example"); // ["https://shell.example"]
 * ```
 *
 * @param shellOrigin - the shell's origin
 * @returns the origins, the shell's first
 */
export function allowedOrigins(shellOrigin: string): readonly string[] {
  const url = new URL(shellOrigin);
  if (!(LOOPBACK_HOSTS as readonly string[]).includes(url.hostname)) {
    return [shellOrigin];
  }
  const port = url.port === "" ? "" : `:${url.port}`;
  return [shellOrigin, ...LOOPBACK_HOSTS.map((host) => `${url.protocol}//${host}${port}`)
    .filter((origin) => origin !== shellOrigin)];
}

/**
 * Checks that the paths cannot destroy sources or describe themselves: the descriptor lies outside the output
 * directory and outside the sources, and the output directory contains neither the root nor the entry.
 *
 * @remarks
 * The sources are the entry's directory and the root's `src` directory. The descriptor is deleted when a build
 * starts, so a descriptor path among the sources would delete a source file.
 *
 * @param root - the Vite root the paths are resolved against
 * @param entry - the entry module
 * @param outDir - the output directory
 * @param descriptor - the descriptor file
 * @throws Error naming the conflicting paths
 */
function checkLayout(root: string, entry: string, outDir: string, descriptor: string): void {
  const out = resolve(root, outDir);
  const descriptorPath = resolve(root, descriptor);
  const entryPath = resolve(root, entry);
  if (isInside(descriptorPath, out)) {
    throw new Error(`The descriptor ${descriptor} lies inside the output directory ${outDir}; it must lie outside, `
      + "because the output directory holds exactly the files the descriptor lists.");
  }
  if (isInside(resolve(root), out) || isInside(entryPath, out)) {
    throw new Error(`The output directory ${outDir} contains the sources; it is emptied before every build.`);
  }
  if (isInside(descriptorPath, dirname(entryPath)) || isInside(descriptorPath, resolve(root, "src"))) {
    throw new Error(`The descriptor ${descriptor} lies among the sources; it is deleted before every build, so it `
      + "must lie outside them, for example in target/.");
  }
}

/**
 * Checks that the extension API package's output directory cannot destroy anything it must not: it is emptied before
 * every build.
 *
 * @param root - the Vite root the paths are resolved against
 * @param entry - the bundle's entry module
 * @param outDir - the bundle's output directory
 * @param descriptor - the descriptor file
 * @param api - the API source file and output directory
 * @throws Error naming the conflicting paths
 */
function checkApiLayout(root: string, entry: string, outDir: string, descriptor: string,
  api: { readonly entry: string; readonly outDir: string }): void {
  const out = resolve(root, api.outDir);
  const bundle = resolve(root, outDir);
  if (isInside(resolve(root), out) || isInside(resolve(root, api.entry), out) || isInside(resolve(root, entry), out)
    || isInside(resolve(root, "src"), out)) {
    throw new Error(`The API output directory ${api.outDir} contains the sources; it is emptied before every build.`);
  }
  if (isInside(out, bundle) || isInside(bundle, out)) {
    throw new Error(`The API output directory ${api.outDir} and the bundle's output directory ${outDir} overlap; `
      + "each is emptied before every build.");
  }
  if (isInside(resolve(root, descriptor), out)) {
    throw new Error(`The descriptor ${descriptor} lies inside the API output directory ${api.outDir}, which is `
      + "emptied before every build.");
  }
}

/**
 * Tells whether a path is a directory or lies inside it.
 *
 * @param path - an absolute path
 * @param directory - an absolute directory
 * @returns `true` if `path` equals `directory` or lies below it
 */
function isInside(path: string, directory: string): boolean {
  const rest = relative(directory, path);
  return rest === "" || (!rest.startsWith("..") && !isAbsolute(rest));
}

/**
 * Checks that the module's tree has a Vite of the major version the preset is written for.
 *
 * @param resolver - the module's package root
 * @throws Error if Vite is missing or of another major version
 */
function checkViteVersion(resolver: PackageResolver): void {
  const version = installedVersion(resolver, "vite");
  if (version === undefined) {
    throw new Error(`"vite" is not installed in ${resolver.root}; add vite@${VITE_MAJOR} to the module's `
      + "devDependencies.");
  }
  if (Number.parseInt(version, 10) !== VITE_MAJOR) {
    throw new Error(`The module has vite ${version}; @parison/module-sdk ${SDK_VERSION} builds with vite `
      + `${VITE_MAJOR}.`);
  }
}

/**
 * Reads the versions the bundle is built against from the module's tree.
 *
 * @remarks
 * The SDK version comes from the SDK's `package.json` in the module's tree, falling back to the running SDK's own
 * version. Radix is the copy behind `@parison/ui` when the kit is installed, otherwise the module's own.
 *
 * @param resolver - the module's package root
 * @returns the versions
 * @throws Error if React, Tailwind or Radix is not installed
 */
function readVersions(resolver: PackageResolver): SharedVersions {
  const require = (name: string, hint: string): string => {
    const version = installedVersion(resolver, name);
    if (version === undefined) {
      throw new Error(`"${name}" is not installed in ${resolver.root}; ${hint}`);
    }
    return version;
  };
  const kit = findPackageJson(resolver, "@parison/ui");
  const radix = kit === undefined ? undefined : installedVersion(packageResolver(dirname(kit)), "radix-ui");
  return {
    sdk: installedVersion(resolver, "@parison/module-sdk") ?? SDK_VERSION,
    react: require("react", "add react to the module's devDependencies."),
    radix: radix ?? require("radix-ui", "add @parison/ui to the module's dependencies."),
    tailwindcss: require("tailwindcss", "add tailwindcss to the module's devDependencies."),
  };
}

/**
 * Tells whether the preset runs under Vitest, where module resolution is left to Vitest.
 *
 * @param env - the command and mode Vite was started with
 * @returns `true` in a Vitest run
 */
function isVitest(env: ConfigEnv): boolean {
  return env.mode === "test" || process.env["VITEST"] !== undefined;
}

/**
 * Writes a path with `/` separators, the form Vite uses for module ids on every platform.
 *
 * @param path - a path
 * @returns the path with every `\` replaced by `/`
 */
function slash(path: string): string {
  return path.replaceAll("\\", "/");
}

/**
 * Tells whether a Vite module id is the entry module.
 *
 * @example
 * ```ts
 * isEntryId("C:/m/src/index.ts?t=1", "C:\\m\\src\\index.ts"); // true
 * ```
 *
 * @param id - the module id, possibly with a query
 * @param entry - the entry's absolute path, with the platform's separators
 * @returns `true` if the id names the entry
 */
export function isEntryId(id: string, entry: string): boolean {
  return slash(stripQuery(id)) === slash(entry);
}

/**
 * Returns the entry's URL path on the module's development server, relative to its origin.
 *
 * @remarks
 * An entry inside the Vite root is served at its path relative to the root; one outside it at Vite's `/@fs/` path of
 * its absolute file name, which on Windows starts with the drive letter.
 *
 * @example
 * ```ts
 * devEntryPath("/m", "src/index.ts");                          // "src/index.ts"
 * devEntryPath("/m", "../shared/index.ts");                    // "@fs/shared/index.ts"
 * devEntryPath("C:\\m", "..\\x\\index.ts", nodePath.win32);    // "@fs/C:/x/index.ts"
 * ```
 *
 * @param root - the Vite root
 * @param entry - the entry, relative to the root or absolute
 * @param paths - the path functions of the platform
 * @returns the URL path without a leading `/`
 */
export function devEntryPath(root: string, entry: string, paths: typeof nodePath.win32 = nodePath): string {
  const absolute = paths.resolve(root, entry);
  const path = paths.relative(root, absolute);
  if (path.startsWith("..") || paths.isAbsolute(path)) {
    return `@fs/${slash(absolute).replace(/^\/+/, "")}`;
  }
  return slash(path);
}

/**
 * The plugin that compiles a plain `@import "tailwindcss";` as utilities only, scanning the entry's directory.
 *
 * @param withKit - whether to add the `@parison/ui` preset
 * @param entry - the entry module, relative to the Vite root or absolute
 * @returns the plugin, ordered before Tailwind's
 */
function tailwindImportPlugin(withKit: boolean, entry: string): Plugin {
  let sources = "";
  return {
    name: "parison-module:tailwind-import",
    enforce: "pre",
    configResolved(config: ResolvedConfig): void {
      sources = dirname(resolve(config.root, entry));
    },
    transform(code: string, id: string): string | undefined {
      if (!/\.css(\?|$)/.test(id)) {
        return undefined;
      }
      const from = relative(dirname(stripQuery(id)), sources);
      return rewriteTailwindImport(code, withKit, from === "" ? "./" : slash(from));
    },
  };
}

/**
 * The plugin that checks and scopes every stylesheet the module imports, after Vite has compiled it.
 *
 * @remarks
 * It runs in Vite's normal phase, after Tailwind and Vite's own CSS compilation and before Vite turns the CSS into a
 * module, so the checks see each source file's complete CSS and the build's hashes cover the scoped text.
 *
 * @param options - the resolved options
 * @returns the plugin
 */
function stylesheetPlugin(options: ResolvedOptions): Plugin {
  let root = "";
  return {
    name: "parison-module:stylesheet",
    configResolved(config: ResolvedConfig): void {
      root = config.root;
    },
    transform(code: string, id: string): { code: string; map: null } | undefined {
      if (!STYLESHEET.test(id) || id.startsWith("\0")) {
        return undefined;
      }
      const query = new URLSearchParams(id.includes("?") ? id.slice(id.indexOf("?") + 1) : "");
      const name = slash(relative(root, stripQuery(id)));
      if (query.has("inline") || query.has("raw")) {
        this.error(`${name} is imported with ?${query.has("inline") ? "inline" : "raw"}; a module's stylesheets reach `
          + "the page only as plain imports, which the preset checks and scopes");
      }
      if (query.has("url") || query.has("worker") || query.has("sharedworker")) {
        return undefined;
      }
      const problems = checkStylesheet(code, options.id);
      if (problems.length > 0) {
        this.error(`${name} cannot run in the shell:\n- ${problems.join("\n- ")}`);
      }
      return { code: scopeStylesheet(code, options.id), map: null };
    },
  };
}

/**
 * The plugin that adds the identity probe to the entry module, in the build and in development, and checks that
 * Vite runs in the module's package.
 *
 * @param options - the resolved options
 * @returns the plugin
 */
function probePlugin(options: ResolvedOptions): Plugin {
  let entry = "";
  let vitest = false;
  return {
    name: "parison-module:probe",
    config(_config: UserConfig, env: ConfigEnv): undefined {
      vitest = isVitest(env);
      return undefined;
    },
    configResolved(config: ResolvedConfig): void {
      entry = resolve(config.root, options.entry);
      const packageRoot = findPackageRoot(config.root);
      if (!vitest && resolve(packageRoot) !== resolve(options.packageRoot)) {
        throw new Error(`The Vite root ${config.root} belongs to the package ${packageRoot}, but Vite was started in `
          + `${options.packageRoot}, whose build tools the preset loaded. Run Vite from ${packageRoot}.`);
      }
    },
    transform(code: string, id: string): string | undefined {
      return isEntryId(id, entry)
        ? code + probeSource(PROBE_EXPORT, { sdk: options.versions.sdk, contracts: CONTRIBUTION_CONTRACTS })
        : undefined;
    },
  };
}

/**
 * The plugin that writes the module's extension API package when the build or the development server starts, and
 * again whenever a file beside the API source changes.
 *
 * @remarks
 * It does nothing under Vitest, and nothing for a module without `api`.
 *
 * @param options - the resolved options
 * @returns the plugin
 */
function apiPlugin(options: ResolvedOptions): Plugin {
  let root = "";
  let vitest = false;
  const emit = (api: ResolvedApi): readonly string[] => emitApiPackage(api.compiler, {
    id: options.id,
    entry: resolve(root, api.entry),
    outDir: resolve(root, api.outDir),
    packageRoot: options.packageRoot,
    sdkVersion: options.versions.sdk,
    base: root,
  }).problems;
  const fail = (problems: readonly string[]): string =>
    `The extension API of ${options.id} cannot be published:\n- ${problems.join("\n- ")}`;
  return {
    name: "parison-module:api",
    config(_config: UserConfig, env: ConfigEnv): undefined {
      vitest = isVitest(env);
      return undefined;
    },
    configResolved(config: ResolvedConfig): void {
      root = config.root;
    },
    buildStart(): void {
      if (options.api === undefined || vitest) {
        return;
      }
      const problems = emit(options.api);
      if (problems.length > 0) {
        this.error(fail(problems));
      }
    },
    configureServer(server): void {
      const api = options.api;
      if (api === undefined || vitest) {
        return;
      }
      const directory = dirname(resolve(root, api.entry));
      const outDir = resolve(root, api.outDir);
      server.watcher.add(directory);
      const refresh = (file: string): void => {
        if (isInside(resolve(file), directory) && !isInside(resolve(file), outDir)) {
          const problems = emit(api);
          if (problems.length > 0) {
            server.config.logger.error(fail(problems));
          }
        }
      };
      server.watcher.on("change", refresh).on("add", refresh).on("unlink", refresh);
    },
  };
}

/**
 * Removes the query of a module id.
 *
 * @param id - the id
 * @returns the id up to the first `?`
 */
function stripQuery(id: string): string {
  const query = id.indexOf("?");
  return query === -1 ? id : id.slice(0, query);
}

/**
 * The resolver of the shared specifiers, for the build, the development server and its dependency optimizer.
 *
 * @remarks
 * - An import of a shared specifier stays external: bare in the build, for the shell's import map; as the absolute
 *   URL of a shim in development.
 * - A `require()` of a shared specifier, from a CommonJS dependency, resolves to a virtual ES module that re-exports
 *   the specifier. The bundler turns `require()` of an ES module into its namespace, so the dependency gets the
 *   shell's instance; an external `require()` would compile to a helper that throws in the browser.
 * - An import of an entry point the shell keeps for itself fails at once, naming the importer, and so does an import
 *   of another module's extension API package, which has no run-time part.
 *
 * @param shared - maps a shared specifier to the external id it resolves to
 * @returns the plugin
 */
function sharedResolver(shared: (specifier: SharedSpecifier) => string): Plugin {
  return {
    name: "parison-module:shared",
    enforce: "pre",
    resolveId(id: string, importer: string | undefined, extra: { readonly kind?: string }) {
      if (id.startsWith(REQUIRED_PREFIX)) {
        return id;
      }
      if (isSharedSpecifier(id)) {
        return extra.kind === "require-call" ? `${REQUIRED_PREFIX}${id}` : { id: shared(id), external: true };
      }
      if (isApiPackageSpecifier(id)) {
        this.error(apiImportMessage(importer ?? "", id));
      }
      if (FORBIDDEN_IN_BUNDLE.includes(id) || id === "react-dom/client") {
        const from = importer === undefined ? "" : ` (imported by ${importer})`;
        this.error(`"${id}" cannot be imported by a module UI${from}; it belongs to the shell. A module's tests and `
          + "its vite.config.ts may import it; its bundle never does.");
      }
      return undefined;
    },
    load(id: string): string | undefined {
      if (!id.startsWith(REQUIRED_PREFIX)) {
        return undefined;
      }
      const specifier = id.slice(REQUIRED_PREFIX.length);
      return isSharedSpecifier(specifier) ? shimSource(specifier) : undefined;
    },
  };
}

/**
 * The build plugin: the output shape, the guards and the descriptor.
 *
 * @param options - the resolved options
 * @returns the plugins
 */
function buildPlugin(options: ResolvedOptions): Plugin[] {
  let outDir = "";
  let descriptorPath = "";
  const resolver = sharedResolver((specifier) => specifier);
  return [{ ...resolver, name: "parison-module:build-shared", apply: "build" }, {
    name: "parison-module:build",
    apply: "build",
    enforce: "post",
    config(): UserConfig {
      return {
        base: "./",
        define: { "process.env.NODE_ENV": JSON.stringify("production") },
        build: {
          outDir: options.outDir,
          emptyOutDir: true,
          copyPublicDir: false,
          cssCodeSplit: false,
          lib: { entry: options.entry, formats: ["es"], cssFileName: "style" },
          rolldownOptions: {
            output: {
              entryFileNames: "entry-[hash].js",
              chunkFileNames: "chunks/[name]-[hash].js",
              assetFileNames: (asset) => asset.names.some((name) => name.endsWith(".css"))
                ? "style-[hash].css"
                : "assets/[name]-[hash][extname]",
              sanitizeFileName: (name: string) => name.replace(/[^A-Za-z0-9._\-/]/g, "_"),
              minify: true,
            },
          },
        },
      };
    },
    configResolved(config: ResolvedConfig): void {
      checkLayout(config.root, options.entry, config.build.outDir, options.descriptor);
      outDir = resolve(config.root, config.build.outDir);
      descriptorPath = resolve(config.root, options.descriptor);
    },
    buildStart(): void {
      rmSync(descriptorPath, { force: true });
    },
    generateBundle(_output, bundle): void {
      const fileNames = new Set(Object.keys(bundle));
      const chunks: GuardedChunk[] = [];
      const problems: string[] = [];
      for (const file of Object.values(bundle)) {
        if (file.type === "chunk") {
          chunks.push(file);
        } else if (file.fileName.endsWith(".css")) {
          const css = typeof file.source === "string" ? file.source : new TextDecoder().decode(file.source);
          problems.push(...checkStylesheet(css, options.id, { scoped: true })
            .map((problem) => `${file.fileName}: ${problem}`));
        }
      }
      problems.unshift(...checkChunks(chunks, fileNames));
      if (problems.length > 0) {
        this.error(`The module bundle of ${options.id} cannot run in the shell:\n- ${problems.join("\n- ")}`);
      }
    },
    writeBundle: {
      sequential: true,
      order: "post",
      handler(_output, bundle): void {
        const files = Object.keys(bundle);
        const entries = Object.values(bundle).filter((file) => file.type === "chunk" && file.isEntry);
        const entry = entries[0];
        if (entries.length !== 1 || entry === undefined) {
          this.error(`The module bundle of ${options.id} must have exactly one entry chunk, not ${entries.length}.`);
        }
        const styles = files.filter((file) => file.endsWith(".css"));
        const onDisk = listFiles(outDir);
        const expected = [...files].sort();
        if (onDisk.join("\n") !== expected.join("\n")) {
          this.error(`The output directory ${outDir} does not hold exactly the bundle's files.\n`
            + `On disk: ${onDisk.join(", ")}\nIn the bundle: ${expected.join(", ")}`);
        }
        const descriptor = createDescriptor(options.id, entry.fileName, styles, files, options.versions);
        mkdirSync(dirname(descriptorPath), { recursive: true });
        writeFileSync(descriptorPath, `${JSON.stringify(descriptor, null, 2)}\n`);
      },
    },
  }];
}

/**
 * The development plugin: shared imports become shims of the shell's instances, also inside pre-bundled
 * dependencies, and the module is described to the shell.
 *
 * @remarks
 * It applies to the development server only, never to Vitest: tests run the module with its own React.
 *
 * @param options - the resolved options
 * @returns the plugin
 */
function servePlugin(options: ResolvedOptions): Plugin {
  let origin = "";
  let root = "";
  const resolver = sharedResolver((specifier) => shimUrl(origin, specifier));
  const origins = allowedOrigins(options.shellOrigin);
  return {
    ...resolver,
    name: "parison-module:serve",
    apply: (_config: UserConfig, env: ConfigEnv) => env.command === "serve" && !isVitest(env),
    config(config: UserConfig): UserConfig {
      const port = config.server?.port ?? DEFAULT_DEV_PORT;
      origin = config.server?.origin ?? `http://localhost:${port}`;
      return {
        define: { "process.env.NODE_ENV": JSON.stringify("development") },
        server: {
          port,
          strictPort: config.server?.strictPort ?? true,
          origin,
          cors: config.server?.cors ?? { origin: [...origins] },
        },
        optimizeDeps: {
          exclude: [...SHARED_SPECIFIERS],
          rolldownOptions: { plugins: [{ ...resolver, name: "parison-module:optimized-shared" }] },
        },
      };
    },
    configResolved(config: ResolvedConfig): void {
      root = config.root;
    },
    configureServer(server): void {
      server.middlewares.use((request: IncomingMessage, response: ServerResponse, next: () => void) => {
        const path = stripQuery(request.url ?? "");
        const specifier = shimSpecifier(path);
        const allowed = readerOrigin(request, origins);
        if (specifier !== undefined) {
          send(response, "text/javascript", shimSource(specifier), allowed);
        } else if (path === DEV_DESCRIPTOR_PATH) {
          send(response, "application/json", `${JSON.stringify(devDescriptor(options, root), null, 2)}\n`, allowed);
        } else {
          next();
        }
      });
    },
  };
}

/**
 * Picks the origin to allow for a request: the request's own origin when it is one of the allowed ones, otherwise
 * the shell's.
 *
 * @param request - the request
 * @param origins - the allowed origins, the shell's first
 * @returns the origin for `Access-Control-Allow-Origin`
 */
function readerOrigin(request: IncomingMessage, origins: readonly string[]): string {
  const origin = request.headers.origin;
  return origin !== undefined && origins.includes(origin) ? origin : (origins[0] ?? "");
}

/**
 * Describes the module served in development.
 *
 * @param options - the resolved options
 * @param root - the Vite root
 * @returns the descriptor, with the entry's URL path relative to the server's origin and no files
 */
function devDescriptor(options: ResolvedOptions, root: string): DevModuleDescriptor {
  return {
    formatVersion: BUNDLE_DESCRIPTOR_FORMAT_VERSION,
    module: options.id,
    entry: devEntryPath(root, options.entry),
    styles: [],
    files: [],
    ...options.versions,
  };
}

/**
 * Answers a request with a fresh, cross-origin readable body.
 *
 * @param response - the response
 * @param type - the content type, without parameters
 * @param body - the body
 * @param allowedOrigin - the origin allowed to read it
 */
function send(response: ServerResponse, type: string, body: string, allowedOrigin: string): void {
  response.statusCode = 200;
  response.setHeader("Content-Type", `${type}; charset=utf-8`);
  response.setHeader("Cache-Control", "no-cache");
  response.setHeader("Access-Control-Allow-Origin", allowedOrigin);
  response.setHeader("Vary", "Origin");
  response.end(body);
}
