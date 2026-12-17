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
 * Loads module UI bundles: checks what they were built for, inserts their stylesheets, imports their entry, and
 * refuses a bundle that would break inside the shell.
 *
 * @packageDocumentation
 */

import type { ModuleUiDefinition } from "@parison/module-sdk";
import type { ContributionContracts, ParisonProbe } from "@parison/module-sdk/host";

/** The name of the probe export the build preset adds to every entry. */
const PROBE = "__parisonProbe";

/**
 * Where a module's UI comes from: its server info, or a development server's descriptor.
 */
export interface ModuleSource {
  /** The module id. */
  readonly id: string;
  /** The URL of the entry module. */
  readonly entry: string;
  /** The URLs of the stylesheets, inserted in this order before the entry is imported. */
  readonly styles: readonly string[];
  /** The SDK version the bundle says it was built with. */
  readonly sdk: string;
  /** The data version each document type's views were written for, by type name. */
  readonly documents: Readonly<Record<string, number>>;
  /** Whether the bundle is served from a local folder or a module's own development server. */
  readonly development: boolean;
}

/**
 * Why a module UI could not be loaded.
 *
 * @remarks
 * - `newerParison`: the bundle needs a newer shell: its SDK is newer, it imports something the shell's shared
 *   packages do not export, or it was written against a contribution contract the shell does not know.
 * - `unreachable`: the entry or a stylesheet could not be fetched, for example because the server was updated and
 *   the old files are gone.
 * - `ownReact`: the bundle carries its own React, whose hooks would break inside the shell.
 * - `invalid`: the entry has no module definition, a definition of another module, no probe or a probe without
 *   contracts, or throws while it is evaluated.
 */
export type ModuleLoadFailure = "newerParison" | "unreachable" | "ownReact" | "invalid";

/**
 * A module UI that could not be loaded, with the reason the shell shows and the technical detail for administrators.
 */
export class ModuleLoadError extends Error {
  /** Why loading failed. */
  readonly reason: ModuleLoadFailure;

  /** The module id. */
  readonly moduleId: string;

  /**
   * Creates the error.
   *
   * @param moduleId - the module id
   * @param reason - why loading failed
   * @param detail - the technical detail, in English
   * @param cause - the error that caused it, if any
   */
  constructor(moduleId: string, reason: ModuleLoadFailure, detail: string, cause?: unknown) {
    super(detail, cause === undefined ? undefined : { cause });
    this.name = "ModuleLoadError";
    this.reason = reason;
    this.moduleId = moduleId;
  }
}

/**
 * A module UI the loader loaded and checked.
 */
export interface LoadedModule {
  /** Where it came from; its `documents` are the data versions this bundle's views understand. */
  readonly source: ModuleSource;
  /** The module's definition, the entry's default export. */
  readonly definition: ModuleUiDefinition;
  /** The version of the document view contract the bundle was written against; the shell mounts views by it. */
  readonly documentView: number;
}

/**
 * What the loader needs from the shell; tests pass their own.
 */
export interface LoaderDependencies {
  /**
   * Imports an ES module, as a dynamic `import()` does.
   *
   * @param url - the module's URL
   * @returns the module namespace
   */
  readonly importModule: (url: string) => Promise<unknown>;
  /**
   * Inserts a module's stylesheets, replacing the ones inserted for it before, and waits until they are loaded.
   *
   * @param moduleId - the module id
   * @param urls - the stylesheets, in order
   * @returns a promise that rejects when a stylesheet could not be loaded
   */
  readonly loadStyles: (moduleId: string, urls: readonly string[]) => Promise<void>;
  /** The shell's own `useState` and `jsx`, the identity a bundle's probe must match. */
  readonly shell: Pick<ParisonProbe, "useState" | "jsx">;
  /** The shell's SDK version. */
  readonly sdkVersion: string;
  /** The document view contract versions the shell can mount. */
  readonly documentViews: readonly number[];
  /**
   * Registers a module's strings.
   *
   * @param namespace - the module id
   * @param definition - the definition whose `messages` to register
   */
  readonly registerMessages: (namespace: string, definition: ModuleUiDefinition) => void;
  /** Called when a file of a bundle could not be fetched, so the shell checks whether the server changed. */
  readonly onUnreachable: () => void;
}

/**
 * Compares two semantic versions by major, minor and patch, ignoring a pre-release or snapshot suffix.
 *
 * @example
 * ```ts
 * compareVersions("0.2.0", "0.10.0");         // negative
 * compareVersions("0.1.0-SNAPSHOT", "0.1.0"); // 0
 * ```
 *
 * @param left - one version
 * @param right - the other version
 * @returns a negative number, 0 or a positive number as `left` is older, equal or newer; `NaN` when either is not a
 *   version
 */
export function compareVersions(left: string, right: string): number {
  const parse = (version: string): number[] | null => {
    const match = /^(\d+)\.(\d+)\.(\d+)(?:[-+].*)?$/.exec(version.trim());
    return match === null ? null : [Number(match[1]), Number(match[2]), Number(match[3])];
  };
  const a = parse(left);
  const b = parse(right);
  if (a === null || b === null) {
    return Number.NaN;
  }
  for (let index = 0; index < 3; index++) {
    const difference = (a[index] ?? 0) - (b[index] ?? 0);
    if (difference !== 0) {
      return difference;
    }
  }
  return 0;
}

/**
 * Tells whether an error is the one a browser throws when a module imports a name its dependency does not export.
 *
 * @remarks
 * Chromium and Firefox say "does not provide an export named", Safari "importing binding name … is not found".
 *
 * @param error - the error `import()` rejected with
 * @returns `true` for a link error
 */
export function isLinkError(error: unknown): boolean {
  return error instanceof SyntaxError
    && /does not provide an export named|importing binding name|is not exported|not found in module/i.test(error.message);
}

/**
 * Tells whether an error is the one a browser throws when it could not fetch a module.
 *
 * @remarks
 * Chromium says "Failed to fetch dynamically imported module", Firefox "error loading dynamically imported module",
 * Safari "Importing a module script failed"; a network failure may also surface as "Failed to fetch", "NetworkError"
 * or "Load failed". Any other `TypeError`, such as one the entry throws while it is evaluated, is not a failed fetch.
 *
 * @param error - the error `import()` rejected with
 * @returns `true` for a failed fetch
 */
export function isFetchError(error: unknown): boolean {
  return error instanceof TypeError
    && /failed to fetch dynamically imported module|error loading dynamically imported module|importing a module script failed|^failed to fetch\b|networkerror|^load failed$/i
      .test(error.message.trim());
}

/**
 * Tells whether a value is a module UI definition with views.
 *
 * @param value - the default export
 * @returns `true` for a definition
 */
function isDefinition(value: unknown): value is ModuleUiDefinition {
  return typeof value === "object" && value !== null
    && "id" in value && typeof value.id === "string"
    && "views" in value && Array.isArray(value.views);
}

/**
 * Reads the contribution contracts of a probe.
 *
 * @param probe - the probe
 * @returns the document view version; `null` when the contracts name none; `undefined` when the probe has no
 *   contracts at all, as no bundle of the Parison preset lacks them
 */
function documentViewOf(probe: object): number | null | undefined {
  if (!("contracts" in probe) || typeof probe.contracts !== "object" || probe.contracts === null) {
    return undefined;
  }
  const contracts = probe.contracts as Partial<ContributionContracts>;
  return typeof contracts.documentView === "number" ? contracts.documentView : null;
}

/**
 * The loader of module UIs, as {@link createModuleLoader} makes it.
 */
export interface ModuleLoader {
  /**
   * Loads a module's UI once per entry URL; a second call with the same entry returns the same promise.
   *
   * @remarks
   * A failed load is forgotten, so calling again retries it. Loading another entry of the same module, such as a
   * rebuilt development bundle, forgets the module's earlier entries.
   *
   * @param source - where the UI comes from
   * @returns a promise of the loaded module; it rejects with a {@link ModuleLoadError}
   */
  load(source: ModuleSource): Promise<LoadedModule>;
}

/**
 * Creates the loader of module UIs.
 *
 * @remarks
 * Loading a module takes these steps, and stops at the first that fails:
 *
 * 1. The SDK the server says the bundle was built with must not be newer than the shell's: a tab can outlive a
 *    server upgrade, and a module's development server skips the server's checks.
 * 2. The stylesheets are inserted and awaited, so a view never renders unstyled.
 * 3. The entry is imported. A link error, a name the bundle imports from a shared package that the shell's does not
 *    export, means the bundle needs a newer Parison.
 * 4. The default export must be the definition of the same module.
 * 5. The probe's `useState` and `jsx` must be the shell's own (`===`): a bundle with its own React is refused. The
 *    probe's `sdk` must not be newer than the shell's, and its document view contract must be one the shell mounts.
 * 6. The module's strings are registered under its id.
 *
 * A file that could not be fetched also tells the shell, which checks whether the server was updated.
 *
 * @example
 * ```ts
 * const loader = createModuleLoader({ importModule: (url) => import(url), loadStyles, shell: { useState, jsx }, ... });
 * const loaded = await loader.load({ id: "acme.tilemap", entry: info.ui.entry, ... });
 * ```
 *
 * @param dependencies - how to import and style, the shell's identity, and what to tell the shell
 * @returns the loader
 */
export function createModuleLoader(dependencies: LoaderDependencies): ModuleLoader {
  const loads = new Map<string, Promise<LoadedModule>>();

  const run = async (source: ModuleSource): Promise<LoadedModule> => {
    const fail = (reason: ModuleLoadFailure, detail: string, cause?: unknown): never => {
      throw new ModuleLoadError(source.id, reason, detail, cause);
    };
    if (!(compareVersions(source.sdk, dependencies.sdkVersion) <= 0)) {
      fail("newerParison", `The UI of ${source.id} was built with the SDK ${source.sdk}, newer than this shell's ${dependencies.sdkVersion}.`);
    }
    try {
      await dependencies.loadStyles(source.id, source.styles);
    } catch (error) {
      dependencies.onUnreachable();
      fail("unreachable", `A stylesheet of ${source.id} could not be loaded.`, error);
    }
    let namespace: unknown;
    try {
      namespace = await dependencies.importModule(source.entry);
    } catch (error) {
      if (isLinkError(error)) {
        fail("newerParison", `The UI of ${source.id} imports something this shell does not provide: ${(error as Error).message}`, error);
      }
      if (isFetchError(error)) {
        dependencies.onUnreachable();
        fail("unreachable", `The UI of ${source.id} could not be fetched from ${source.entry}.`, error);
      }
      fail("invalid", `The UI of ${source.id} failed while it was loaded: ${error instanceof Error ? error.message : String(error)}`, error);
    }
    const exports = (typeof namespace === "object" && namespace !== null ? namespace : {}) as Record<string, unknown>;
    const definition = exports.default;
    if (!isDefinition(definition)) {
      return fail("invalid", `The entry of ${source.id} has no module definition as its default export.`);
    }
    if (definition.id !== source.id) {
      fail("invalid", `The entry of ${source.id} defines the module ${definition.id}.`);
    }
    const probe = exports[PROBE];
    if (typeof probe !== "object" || probe === null) {
      return fail("invalid", `The entry of ${source.id} has no ${PROBE}; build it with the Parison module preset.`);
    }
    const { useState, jsx } = probe as Partial<ParisonProbe>;
    if (useState !== dependencies.shell.useState || jsx !== dependencies.shell.jsx) {
      fail("ownReact", `The UI of ${source.id} carries its own React instead of using the shell's.`);
    }
    const sdk = "sdk" in probe && typeof probe.sdk === "string" ? probe.sdk : source.sdk;
    if (!(compareVersions(sdk, dependencies.sdkVersion) <= 0)) {
      fail("newerParison", `The UI of ${source.id} was built with the SDK ${sdk}, newer than this shell's ${dependencies.sdkVersion}.`);
    }
    const documentView = documentViewOf(probe);
    if (documentView === undefined) {
      return fail("invalid", `The entry of ${source.id} has no contracts in its ${PROBE}; build it with the Parison module preset.`);
    }
    if (documentView === null) {
      return fail("newerParison", `The UI of ${source.id} names no document view contract this shell can mount.`);
    }
    if (!dependencies.documentViews.includes(documentView)) {
      return fail("newerParison", `The UI of ${source.id} was written for document view contract ${String(documentView)}, which this shell cannot mount.`);
    }
    dependencies.registerMessages(source.id, definition);
    return { source, definition, documentView };
  };

  return {
    load(source) {
      const key = `${source.id}\n${source.entry}`;
      const existing = loads.get(key);
      if (existing !== undefined) {
        return existing;
      }
      // A module's earlier entries, such as the stamps of earlier development builds, are never loaded again.
      for (const other of [...loads.keys()]) {
        if (other.startsWith(`${source.id}\n`)) {
          loads.delete(other);
        }
      }
      const loading = run(source);
      loads.set(key, loading);
      loading.catch(() => {
        if (loads.get(key) === loading) {
          loads.delete(key);
        }
      });
      return loading;
    },
  };
}
