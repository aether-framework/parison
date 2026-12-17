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
 * Where each module's UI is loaded from: the server's module info, or, in the shell's development server, a module's
 * own development server.
 *
 * @packageDocumentation
 */

import {
  DEV_DESCRIPTOR_PATH,
  DEV_MODULES_PATH,
  type DevModuleDescriptor,
  type DevModuleOverrides,
} from "@parison/module-sdk/host";

import type { ModuleInfo } from "../../api/types.ts";
import type { ModuleSource } from "./loader.ts";

/**
 * A module the shell's development server loads from the module's own development server.
 */
export interface DevSource {
  /** The module id. */
  readonly id: string;
  /** The absolute URL of the entry on the module's development server. */
  readonly entry: string;
  /** The SDK version the module's development server builds with. */
  readonly sdk: string;
}

/**
 * Tells whether a URL of a module's UI is one of the module's own files on this server.
 *
 * @remarks
 * The server serves every module's files below `/modules/<id>/`; an entry or stylesheet anywhere else, on another
 * origin or below another module's path, is never loaded.
 *
 * @param moduleId - the module id
 * @param url - the URL, relative or absolute
 * @returns `true` for a same-origin URL below `/modules/<id>/`
 */
export function isModuleAsset(moduleId: string, url: string): boolean {
  const origin = typeof location === "undefined" ? "http://parison.invalid" : location.origin;
  let parsed: URL;
  try {
    parsed = new URL(url, origin);
  } catch {
    return false;
  }
  return parsed.origin === origin && parsed.pathname.startsWith(`/modules/${moduleId}/`);
}

/**
 * Builds the source of a module's UI from its server info, or from a development override of it.
 *
 * @remarks
 * Only an active module has a source. An override replaces the entry and the SDK and loads no stylesheets, because
 * the module's development server injects its styles through the entry; the data versions come from the server's
 * info, from the UI part where there is one, else from the module's document types. A UI whose entry or stylesheets
 * are not the module's own files on this server ({@link isModuleAsset}) has no source.
 *
 * @param info - the module's server info
 * @param override - the development override of the module, if any
 * @returns the source, or `null` when the module has no UI to load
 */
export function sourceOf(info: ModuleInfo, override?: DevSource): ModuleSource | null {
  if (info.id === null || info.state !== "ACTIVE") {
    return null;
  }
  const documents = info.ui?.documents
    ?? Object.fromEntries(info.documents.map((document) => [document.name, document.dataVersion]));
  if (override !== undefined) {
    return { id: info.id, entry: override.entry, styles: [], sdk: override.sdk, documents, development: true };
  }
  if (info.ui === null || info.ui === undefined) {
    return null;
  }
  const id = info.id;
  if (!isModuleAsset(id, info.ui.entry) || !info.ui.styles.every((url) => isModuleAsset(id, url))) {
    return null;
  }
  return { id: info.id, entry: info.ui.entry, styles: info.ui.styles, sdk: info.ui.sdk, documents, development: info.ui.development };
}

/**
 * Reads the module overrides of the shell's development server and asks each module's server for its entry.
 *
 * @remarks
 * Only the shell's development server serves the overrides; a module server that does not answer is left out, so the
 * shell falls back to the module's UI from the jar.
 *
 * @param fetcher - fetches a URL, as `window.fetch` does
 * @returns the overrides by module id
 */
export async function readDevSources(fetcher: (url: string) => Promise<Response>): Promise<ReadonlyMap<string, DevSource>> {
  const sources = new Map<string, DevSource>();
  let overrides: DevModuleOverrides;
  try {
    const response = await fetcher(DEV_MODULES_PATH);
    if (!response.ok) {
      return sources;
    }
    overrides = (await response.json()) as DevModuleOverrides;
  } catch {
    return sources;
  }
  await Promise.all((overrides.modules ?? []).map(async (override) => {
    try {
      const response = await fetcher(`${override.origin}${DEV_DESCRIPTOR_PATH}`);
      if (!response.ok) {
        return;
      }
      const descriptor = (await response.json()) as DevModuleDescriptor;
      if (descriptor.module !== override.id) {
        return;
      }
      sources.set(override.id, { id: override.id, entry: `${override.origin}/${descriptor.entry}`, sdk: descriptor.sdk });
    } catch {
      // A module server that is not running leaves the module to its jar.
    }
  }));
  return sources;
}

/**
 * Reads the stamp of a module UI's URL: the path segment after the module id, its version or `dev-<millis>`.
 *
 * @param moduleId - the module id
 * @param entry - the entry URL
 * @returns the stamp, or `null` when the URL is not below `/modules/<id>/`
 */
export function stampOf(moduleId: string, entry: string): string | null {
  const prefix = `/modules/${moduleId}/`;
  const at = entry.indexOf(prefix);
  if (at < 0) {
    return null;
  }
  const rest = entry.slice(at + prefix.length);
  const end = rest.indexOf("/");
  return end < 0 ? null : rest.slice(0, end);
}

/**
 * Reads one event of the development event stream: a module whose UI was rebuilt and its new stamp.
 *
 * @param data - the event's data
 * @returns the module id and stamp, or `null` when the data is not such an event
 */
export function parseDevEvent(data: unknown): { readonly id: string; readonly stamp: string } | null {
  if (typeof data !== "string") {
    return null;
  }
  try {
    const value: unknown = JSON.parse(data);
    if (typeof value === "object" && value !== null && "id" in value && "stamp" in value
      && typeof value.id === "string" && typeof value.stamp === "string") {
      return { id: value.id, stamp: value.stamp };
    }
  } catch {
    // Not an event of ours.
  }
  return null;
}
