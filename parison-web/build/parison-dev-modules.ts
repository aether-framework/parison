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
 * The shell's development-only Vite plugin that points module UIs at their own development servers.
 *
 * @packageDocumentation
 */

import { loadEnv } from "vite";
import type { Logger, Plugin } from "vite";

import type { DevModuleDescriptor, DevModuleOverride, DevModuleOverrides } from "../packages/module-sdk/src/contracts/bundle.ts";
import {
  DEV_DESCRIPTOR_PATH,
  DEV_MODULES_FORMAT_VERSION,
  DEV_MODULES_PATH,
} from "../packages/module-sdk/src/contracts/bundle.ts";
import { MODULE_ID_PATTERN } from "../packages/module-sdk/src/contracts/module.ts";

/** The environment variable that lists the module servers. */
export const DEV_MODULES_VARIABLE = "PARISON_DEV_MODULES";

/** The longest the shell waits for a module server's description, in milliseconds. */
const DESCRIPTOR_TIMEOUT = 3_000;

/**
 * One module whose UI the shell loads from the module's own development server, as `PARISON_DEV_MODULES` lists it.
 */
export interface DevModuleServer {
  /** The module id. */
  readonly id: string;
  /** The origin of the module's development server, for example `http://localhost:5174`. */
  readonly origin: string;
}

/**
 * Parses the value of `PARISON_DEV_MODULES`.
 *
 * @remarks
 * The value is a comma-separated list of `<module id>=<origin>` pairs; blanks around items and empty items are
 * ignored. Each origin is an `http:` or `https:` URL with no path other than `/`, no query, no fragment and no user
 * information. The entry is not part of the value: the shell asks each server for it, see {@link parisonDevModules}.
 *
 * @example
 * ```ts
 * parseDevModules("core.translation=http://localhost:5174");
 * // [{ id: "core.translation", origin: "http://localhost:5174" }]
 * parseDevModules(undefined); // []
 * ```
 *
 * @param value - the variable's value; `undefined` or blank for none
 * @returns the module servers, in the order listed
 * @throws Error if an item has no `=`, an invalid module id, a URL that is not an origin, or an id or origin that was
 *   already listed
 */
export function parseDevModules(value: string | undefined): readonly DevModuleServer[] {
  const servers: DevModuleServer[] = [];
  for (const item of (value ?? "").split(",").map((part) => part.trim())) {
    if (item === "") {
      continue;
    }
    const separator = item.indexOf("=");
    if (separator < 0) {
      throw new Error(`${DEV_MODULES_VARIABLE}: "${item}" is not of the form <module id>=<origin>`);
    }
    const id = item.slice(0, separator).trim();
    const location = item.slice(separator + 1).trim();
    if (!MODULE_ID_PATTERN.test(id)) {
      throw new Error(`${DEV_MODULES_VARIABLE}: "${id}" is not a module id`);
    }
    if (servers.some((server) => server.id === id)) {
      throw new Error(`${DEV_MODULES_VARIABLE}: ${id} is listed twice`);
    }
    let url: URL;
    try {
      url = new URL(location);
    } catch {
      throw new Error(`${DEV_MODULES_VARIABLE}: "${location}" for ${id} is not an absolute URL`);
    }
    if (url.protocol !== "http:" && url.protocol !== "https:") {
      throw new Error(`${DEV_MODULES_VARIABLE}: "${location}" for ${id} is not an http or https URL`);
    }
    if (url.pathname !== "/" || url.search !== "" || url.hash !== "" || location.includes("#") || location.includes("?")
      || url.username !== "" || url.password !== "") {
      throw new Error(`${DEV_MODULES_VARIABLE}: "${location}" for ${id} is not an origin; give the module server's `
        + `origin, such as http://localhost:5174, and the shell asks it for the entry`);
    }
    const other = servers.find((server) => server.origin === url.origin);
    if (other !== undefined) {
      throw new Error(`${DEV_MODULES_VARIABLE}: ${id} and ${other.id} name the same server ${url.origin}; one server `
        + "serves one module");
    }
    servers.push({ id, origin: url.origin });
  }
  return servers;
}

/**
 * Asks a module's development server for its entry, at {@link DEV_DESCRIPTOR_PATH}.
 *
 * @remarks
 * The entry comes from the server's description, so a module whose entry is not `src/index.ts` needs no extra
 * setting. The description must name the expected module, and its entry must be a path on the same server.
 *
 * @param server - the module server
 * @param fetcher - the fetch function, replaceable in tests
 * @returns the override, or the reason it could not be made
 */
export async function resolveDevModule(server: DevModuleServer, fetcher: typeof fetch = fetch):
  Promise<DevModuleOverride | { readonly problem: string }> {
  const url = `${server.origin}${DEV_DESCRIPTOR_PATH}`;
  let descriptor: Partial<DevModuleDescriptor>;
  try {
    const response = await fetcher(url, { signal: AbortSignal.timeout(DESCRIPTOR_TIMEOUT) });
    if (!response.ok) {
      return { problem: `${server.id}: ${url} answered ${response.status}; is the module's development server running?` };
    }
    descriptor = (await response.json()) as Partial<DevModuleDescriptor>;
  } catch (cause) {
    return { problem: `${server.id}: ${url} cannot be read (${(cause as Error).message}); start the module's `
      + "development server, then reload the shell" };
  }
  if (descriptor.module !== server.id) {
    return { problem: `${server.id}: ${server.origin} serves the module ${String(descriptor.module)}, not ${server.id}` };
  }
  const entry = descriptor.entry;
  if (typeof entry !== "string" || entry === "" || entry.startsWith("/") || /^[a-z][a-z0-9+.-]*:/i.test(entry)) {
    return { problem: `${server.id}: ${url} names the entry ${JSON.stringify(entry)}, not a path on that server` };
  }
  const resolved = new URL(entry, `${server.origin}/`);
  if (resolved.origin !== server.origin) {
    return { problem: `${server.id}: the entry ${entry} leaves ${server.origin}` };
  }
  return { id: server.id, origin: server.origin, entry: resolved.href };
}

/**
 * Serves the module overrides of `PARISON_DEV_MODULES` to the shell in development.
 *
 * @remarks
 * The plugin applies only to the development server. It reads `PARISON_DEV_MODULES` from the environment or from the
 * shell's `.env` files (the environment wins), for example `core.translation=http://localhost:5174`. An invalid
 * value stops the server at start with a message naming the item (see {@link parseDevModules}).
 *
 * Each request for `/@parison-dev/modules.json` asks every listed module server for its description, so the module
 * servers may start before or after the shell, and the entry is whatever the module's preset serves. The answer is
 * not cached. A module whose server does not answer, or answers for another module, is left out, so the shell loads
 * that module from its jar, and the shell's terminal says why, once per reason. With nothing listed the document
 * lists no modules, so the shell can always fetch it in development.
 *
 * @returns the plugin
 */
export function parisonDevModules(): Plugin {
  let servers: readonly DevModuleServer[] = [];
  let logger: Logger | undefined;
  const reported = new Set<string>();

  return {
    name: "parison-dev-modules",
    apply: "serve",

    configResolved(config) {
      const value = loadEnv(config.mode, config.envDir || config.root, DEV_MODULES_VARIABLE)[DEV_MODULES_VARIABLE];
      servers = parseDevModules(value);
      logger = config.logger;
      for (const server of servers) {
        config.logger.info(`  ${server.id} is loaded from the development server at ${server.origin}`);
      }
    },

    configureServer(server) {
      server.middlewares.use((request, response, next) => {
        const path = (request.url ?? "").split("?")[0];
        if (path !== DEV_MODULES_PATH) {
          next();
          return;
        }
        void Promise.all(servers.map((module) => resolveDevModule(module))).then((results) => {
          const modules: DevModuleOverride[] = [];
          for (const result of results) {
            if ("problem" in result) {
              if (!reported.has(result.problem)) {
                reported.add(result.problem);
                logger?.warn(`  ${result.problem}; the shell loads it from its jar instead`);
              }
            } else {
              modules.push(result);
            }
          }
          const body: DevModuleOverrides = { formatVersion: DEV_MODULES_FORMAT_VERSION, modules };
          response.setHeader("Content-Type", "application/json");
          response.setHeader("Cache-Control", "no-store");
          response.end(JSON.stringify(body));
        });
      });
    },
  };
}
