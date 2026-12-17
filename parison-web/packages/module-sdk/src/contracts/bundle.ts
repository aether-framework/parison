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
 * The files that describe a module UI bundle and the shell it runs in: the bundle descriptor (`bundle.json`), the
 * shell manifest (`parison-shell.json`), the UI part of a module's server info, and the identity probe.
 *
 * @packageDocumentation
 */

import type { useState } from "react";
import type { jsx } from "react/jsx-runtime";

import { MODULE_ID_PATTERN } from "./module.ts";

/** The format version of `bundle.json` this SDK writes. */
export const BUNDLE_DESCRIPTOR_FORMAT_VERSION = 1;

/** The format version of `parison-shell.json` this SDK describes. */
export const SHELL_MANIFEST_FORMAT_VERSION = 1;

/**
 * The versions a bundle was built against, or the shell provides, as plain semantic versions.
 */
export interface SharedVersions {
  /** The version of `@parison/module-sdk`. */
  readonly sdk: string;
  /** The version of `react` and `react-dom`. */
  readonly react: string;
  /** The version of `radix-ui` behind `@parison/ui`. */
  readonly radix: string;
  /** The version of `tailwindcss` that compiled the stylesheets. */
  readonly tailwindcss: string;
}

/**
 * The descriptor the build preset writes next to a module's UI output, read by the module manifest writer.
 *
 * @remarks
 * It lives outside the UI directory (by default `target/parison-ui/bundle.json`), so it never ends up among the files
 * it lists. Every path is relative to the UI directory, uses `/` and consists of segments of `[A-Za-z0-9._-]`.
 *
 * @example
 * ```json
 * { "formatVersion": 1, "module": "acme.tilemap", "entry": "entry-3f2a1b9c.js", "styles": ["style-9a8b7c6d.css"],
 *   "files": ["chunks/MapEditor-1a2b3c4d.js", "entry-3f2a1b9c.js", "style-9a8b7c6d.css"],
 *   "sdk": "0.1.0", "react": "19.3.1", "radix": "1.8.1", "tailwindcss": "4.3.5" }
 * ```
 */
export interface BundleDescriptor extends SharedVersions {
  /** The format version, {@link BUNDLE_DESCRIPTOR_FORMAT_VERSION}. */
  readonly formatVersion: number;
  /** The module id the bundle was built for. */
  readonly module: string;
  /** The entry module, a `.js` file with a content hash in its name. */
  readonly entry: string;
  /** The stylesheets to insert before the entry is imported, `.css` files, in order. */
  readonly styles: readonly string[];
  /** Exactly the files of the bundle's output, sorted by their code units. */
  readonly files: readonly string[];
}

/**
 * The manifest the shell build writes beside `index.html`, read by the server at start.
 *
 * @remarks
 * The server checks installed module bundles against its versions and uses the hash of the inline import map for its
 * content security policy.
 *
 * @example
 * ```json
 * { "formatVersion": 1, "sdk": "0.1.0", "react": "19.3.1", "radix": "1.8.1", "tailwindcss": "4.3.5",
 *   "imports": { "react": "/assets/shared-react-CD6MAYV1.js" }, "importMapSha256": "sha256-…" }
 * ```
 */
export interface ShellManifest extends SharedVersions {
  /** The format version, {@link SHELL_MANIFEST_FORMAT_VERSION}. */
  readonly formatVersion: number;
  /** The import map's entries: each shared specifier mapped to the absolute path of its module. */
  readonly imports: Readonly<Record<string, string>>;
  /** The hash of the inline import map's text in SRI form, `sha256-<base64>`. */
  readonly importMapSha256: string;
}

/**
 * The UI part of a module's server info (`ModuleInfo.ui`), from which the shell loads the bundle.
 */
export interface ModuleUiInfo {
  /** The absolute path of the entry module, such as `/modules/acme.tilemap/0.1.0-3f2a1b9c/entry-3f2a1b9c.js`. */
  readonly entry: string;
  /** The absolute paths of the stylesheets, in order. */
  readonly styles: readonly string[];
  /** The SDK version the bundle was built with. */
  readonly sdk: string;
  /** Whether the bundle is served from a local folder in development mode. */
  readonly development: boolean;
  /**
   * The data version each document type's views were written for, by type name.
   *
   * @remarks
   * The shell refuses to mount a view for a document in another data version and shows the document's data instead.
   */
  readonly documents: Readonly<Record<string, number>>;
}

/**
 * The path under which a module's development server describes the module to the shell, a
 * {@link DevModuleDescriptor}.
 */
export const DEV_DESCRIPTOR_PATH = "/@parison-module.json";

/**
 * How a module's development server describes the module it serves, at {@link DEV_DESCRIPTOR_PATH}.
 *
 * @remarks
 * The shape of a {@link BundleDescriptor}, except that `entry` is the entry module's URL path relative to the
 * server's origin and the server has no built files: `styles` and `files` are empty, because Vite serves the
 * stylesheets through the entry's imports.
 *
 * @example
 * ```json
 * { "formatVersion": 1, "module": "acme.tilemap", "entry": "src/index.ts", "styles": [], "files": [],
 *   "sdk": "0.1.0", "react": "19.3.1", "radix": "1.8.1", "tailwindcss": "4.3.5" }
 * ```
 */
export interface DevModuleDescriptor extends SharedVersions {
  /** The format version, {@link BUNDLE_DESCRIPTOR_FORMAT_VERSION}. */
  readonly formatVersion: number;
  /** The module id the server serves. */
  readonly module: string;
  /** The entry module's URL path relative to the server's origin, without a leading `/`. */
  readonly entry: string;
  /** Always empty in development. */
  readonly styles: readonly string[];
  /** Always empty in development. */
  readonly files: readonly string[];
}

/**
 * The path under which the shell's development server serves the module overrides, a {@link DevModuleOverrides}
 * document.
 */
export const DEV_MODULES_PATH = "/@parison-dev/modules.json";

/** The format version of the module overrides document this SDK describes. */
export const DEV_MODULES_FORMAT_VERSION = 1;

/**
 * One module whose UI the shell loads from the module's own development server instead of from its jar.
 */
export interface DevModuleOverride {
  /** The module id. */
  readonly id: string;
  /** The origin of the module's development server, for example `http://localhost:5174`. */
  readonly origin: string;
  /** The absolute URL of the module's entry on that server. */
  readonly entry: string;
}

/**
 * The document the shell's development server serves at {@link DEV_MODULES_PATH}; the shell's module loader reads
 * it in development to load the listed modules from their own servers.
 *
 * @example
 * ```json
 * { "formatVersion": 1,
 *   "modules": [{ "id": "acme.tilemap", "origin": "http://localhost:5174",
 *                 "entry": "http://localhost:5174/src/index.ts" }] }
 * ```
 */
export interface DevModuleOverrides {
  /** The format version, {@link DEV_MODULES_FORMAT_VERSION}. */
  readonly formatVersion: number;
  /** The overrides, in the order they were listed. */
  readonly modules: readonly DevModuleOverride[];
}

/** The name of the export the build preset adds to every module entry. */
export const PROBE_EXPORT = "__parisonProbe";

/**
 * Returns the CSS class that scopes a module's stylesheets: `pm-` followed by the module id, each `.` written as
 * `--`.
 *
 * @remarks
 * The build preset rewrites every selector `S` of a module's stylesheets to `S:where(.<class>, .<class> *)`, so a
 * rule matches only the element that carries the class and its descendants. `:where` adds no specificity, so the
 * module's rules keep the weight they were written with. The shell puts the class on the element it mounts a
 * module's views into, and the UI kit's portals render inside such an element; without the class, nothing of the
 * module's CSS applies.
 *
 * The same text followed by `-` is the prefix a module's global CSS names must carry: `@keyframes`, `@font-face`
 * families, `@counter-style`, `@font-palette-values` and `@property`. The class is stable for an id and differs for
 * different ids: an id never contains `--`, so writing `.` as `--` cannot make two ids meet.
 *
 * @example
 * ```ts
 * moduleScopeClass("acme.tilemap");    // "pm-acme--tilemap"
 * moduleScopeClass("acme.tile-maps.extra"); // "pm-acme--tile-maps--extra"
 * ```
 *
 * @param moduleId - the module id
 * @returns the class name, without the leading `.`
 * @throws Error if `moduleId` is not a module id
 */
export function moduleScopeClass(moduleId: string): string {
  if (!MODULE_ID_PATTERN.test(moduleId)) {
    throw new Error(`"${moduleId}" is not a module id: lower-case segments separated by dots, such as `
      + "\"acme.tilemap\".");
  }
  return `pm-${moduleId.replaceAll(".", "--")}`;
}

/**
 * The version of each contribution point a bundle was written against.
 *
 * @remarks
 * An incompatible change to what the shell gives a contribution, such as a document view, raises that point's
 * version; the shell keeps an adapter for the previous version for at least one minor release and refuses a bundle
 * whose version it does not know. More contribution points may follow; a bundle built before one existed lacks it.
 */
export interface ContributionContracts {
  /** The version of the document view contract: what a view gets from `ViewScope` and the SDK's hooks. */
  readonly documentView: number;
  /**
   * The major of the shell's onboarding slot, `shell/onboarding@<major>`, that the SDK describes; missing in bundles
   * built before the slot existed.
   */
  readonly onboarding?: number;
  /**
   * The major of the shell's places slot, `shell/places@<major>`, that the SDK describes; missing in bundles built
   * before the slot existed.
   */
  readonly places?: number;
  /**
   * The major of the shell's demo slot, `shell/demo@<major>`, that the SDK describes; missing in bundles built before
   * the slot existed.
   */
  readonly demo?: number;
  /**
   * The major of the shell's background slot, `shell/background@<major>`, that the SDK describes; missing in bundles
   * built before the slot existed.
   */
  readonly background?: number;
}

/**
 * The contribution contracts of this SDK, the ones a bundle built with it is written against.
 */
export const CONTRIBUTION_CONTRACTS: ContributionContracts = Object.freeze({ documentView: 1, onboarding: 1, places: 1, demo: 1, background: 1 });

/**
 * The identity probe of a module bundle: the React functions the bundle was linked against, and the facts of its
 * build.
 *
 * @remarks
 * The shell compares `useState` and `jsx` with its own using `===`. A bundle that carries its own React fails the
 * comparison and is not mounted, because its hooks would break inside the shell's tree.
 *
 * `sdk` and `contracts` are written into the bundle by the build preset as literals, from the SDK the module was
 * built with. They cannot come from code the bundle runs: `@parison/module-sdk` is shared, so anything a bundle
 * reads from it at run time, `SDK_VERSION` included, is the shell's own.
 *
 * @example
 * ```ts
 * // what the preset appends to a module's entry
 * import { useState } from "react";
 * import { jsx } from "react/jsx-runtime";
 * export const __parisonProbe = { useState, jsx, sdk: "0.1.0", contracts: { documentView: 1 } };
 * ```
 */
export interface ParisonProbe {
  /** The `useState` the bundle imports. */
  readonly useState: typeof useState;
  /** The `jsx` the bundle imports. */
  readonly jsx: typeof jsx;
  /** The version of the SDK the bundle was built with, as a literal. */
  readonly sdk: string;
  /** The contribution contracts of that SDK, as literals. */
  readonly contracts: ContributionContracts;
}
