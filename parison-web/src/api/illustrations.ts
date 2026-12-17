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
 * The pictures modules ship, as the server checked and serves them.
 *
 * @packageDocumentation
 */

import { request } from "./client.ts";
import type { Illustration, IllustrationInfo, ModuleInfo } from "./types.ts";

/**
 * The paths illustrations are served under: a module's, and the releases' (where Parison's own pictures live); a
 * listed path elsewhere is not followed.
 */
const ILLUSTRATIONS = /^\/api\/v1\/(?:modules|releases)\/[^/?#]+\/illustrations\/[^/?#]+$/;

/**
 * Finds one of a module's illustrations by name.
 *
 * @param module - the module as the server lists it, or `undefined` while it is not known
 * @param name - the illustration's name, or `undefined` for none
 * @returns the illustration's listing, or `null` when the module declares none of that name
 */
export function findIllustration(module: Pick<ModuleInfo, "illustrations"> | undefined, name: string | undefined): IllustrationInfo | null {
  if (module === undefined || name === undefined) {
    return null;
  }
  const found = (module.illustrations ?? []).find((candidate) => candidate.name === name);
  return found !== undefined && ILLUSTRATIONS.test(found.url) ? found : null;
}

/**
 * Reads a checked illustration.
 *
 * @param info - the illustration's listing
 * @param signal - aborts the request
 * @returns the illustration: its picture as a tree of elements and its scene
 */
export function getIllustration(info: IllustrationInfo, signal?: AbortSignal): Promise<Illustration> {
  return request("GET", info.url, undefined, signal);
}
