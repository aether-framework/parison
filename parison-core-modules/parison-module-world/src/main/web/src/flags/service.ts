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
 * The flags of the project's world as a browser service, for modules whose documents name them.
 *
 * @packageDocumentation
 */

import { defineService, type ServiceContext } from "@parison/module-sdk";

import type { WorldFlag, WorldFlags } from "../api.ts";
import { followWorld } from "../followWorld.ts";

/**
 * Creates the flags of one project. They follow the project's world document.
 *
 * @param context - the project and its documents
 * @returns the flags
 */
export function createWorldFlags(context: Pick<ServiceContext, "documents" | "subscribe">): WorldFlags {
  const { current, subscribe } = followWorld<readonly WorldFlag[]>(context, "core.world/flags@1", (world) =>
    (world?.settings.flags ?? []).map(({ id, key, description, start }) => ({ ref: { world: { document: world?.id ?? "" }, flag: id }, key, description, start })),
  );
  return { flags: current, subscribe };
}

/** The service `core.world/flags@1`. */
export const FLAGS_SERVICE = defineService("core.world/flags@1", {
  version: "1.0",
  create: (context) => createWorldFlags(context),
});
