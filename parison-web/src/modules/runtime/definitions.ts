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
 * The browser definitions of the modules a project uses, loaded as the contribution registry loads them, for shell
 * screens that render what modules declare without mounting module code.
 *
 * @packageDocumentation
 */

import type { ModuleUiDefinition } from "@parison/module-sdk";
import { useEffect, useMemo, useState } from "react";

import type { ModuleInfo } from "@/api/types";
import { useResource } from "@/data/resource";
import { enabledModules } from "@/modules/runtime/registry";
import { moduleRuntime } from "@/modules/runtime/runtime";
import { readDevSources, type DevSource } from "@/modules/runtime/sources";

/** The key under which the development overrides are read, the same as the module host's. */
const DEV_SOURCES_KEY = "@parison-dev/modules";

/** How long a module's bundle may take to load before it counts as one without a UI; slow networks get some room. */
export const DEFINITION_TIMEOUT_MS = 10_000;

/** No development overrides. */
const NO_DEV_SOURCES: ReadonlyMap<string, DevSource> = new Map();

/**
 * Loads the UI definitions of the modules enabled in a project, the same entries the contribution registry loads.
 *
 * @param project - the project
 * @param installed - the modules the server lists, once known
 * @returns the definitions by module id (`null` for a module without a UI or whose UI failed), and whether every one
 *   has settled
 */
export function useModuleDefinitions(
  project: { readonly modules: readonly string[] },
  installed: readonly ModuleInfo[] | undefined,
): { readonly definitions: ReadonlyMap<string, ModuleUiDefinition | null>; readonly settled: boolean } {
  const dev = useResource(import.meta.env.DEV ? DEV_SOURCES_KEY : null, () => readDevSources((url) => window.fetch(url)));
  const development = dev.data ?? NO_DEV_SOURCES;
  const enabled = useMemo(() => (installed === undefined ? null : enabledModules(project, installed, development)), [project, installed, development]);
  const [definitions, setDefinitions] = useState<ReadonlyMap<string, ModuleUiDefinition | null>>(new Map());
  useEffect(() => {
    if (enabled === null) {
      return undefined;
    }
    let live = true;
    const found = new Map<string, ModuleUiDefinition | null>();
    const timers: ReturnType<typeof setTimeout>[] = [];
    const settle = (id: string, definition: ModuleUiDefinition | null): void => {
      // The first answer counts: a bundle that arrives after its time is up does not change a screen already shown.
      if (found.has(id)) {
        return;
      }
      found.set(id, definition);
      if (live) {
        setDefinitions(new Map(found));
      }
    };
    for (const module of enabled) {
      const id = module.info.id;
      if (id === null) {
        continue;
      }
      if (module.source === null || module.info.state !== "ACTIVE") {
        settle(id, null);
        continue;
      }
      // A bundle that never answers counts as one without a UI, so a screen waiting for every module still opens.
      timers.push(setTimeout(() => settle(id, null), DEFINITION_TIMEOUT_MS));
      moduleRuntime()
        .loader.load(module.source)
        .then(
          (loaded) => settle(id, loaded.definition),
          () => settle(id, null),
        );
    }
    return () => {
      live = false;
      timers.forEach(clearTimeout);
    };
  }, [enabled]);
  const settled = enabled !== null && enabled.every((module) => module.info.id === null || definitions.has(module.info.id));
  return { definitions, settled };
}

