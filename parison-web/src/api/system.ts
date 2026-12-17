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
 * The truthful reading of two descriptions of the running server: whether it was updated, or only restarted.
 *
 * @packageDocumentation
 */

import type { SystemInfo } from "./types.ts";

/**
 * What happened to the server between two readings of `GET /api/v1/system`.
 *
 * - `none`: the same run of the same build and modules.
 * - `restarted`: a new run of the same version and modules. Nothing the page loaded is outdated; show nothing, or at
 *   most a quiet "Reconnected." if requests failed meanwhile.
 * - `updated`: Parison or a module changed. The page's files may be outdated; offer a reload.
 */
export type SystemChange = "none" | "restarted" | "updated";

/**
 * Compares what the page saw at start with what the server reports now.
 *
 * @remarks
 * Only the version and the module fingerprint decide `updated`; the boot id, which is new at every start, alone makes
 * `restarted`.
 *
 * @example
 * ```ts
 * compareSystem(
 *   { name: "Parison", version: "0.1.0", bootId: "a", modulesHash: "m1" },
 *   { name: "Parison", version: "0.1.0", bootId: "b", modulesHash: "m1" },
 * ); // "restarted"
 * ```
 *
 * @param baseline - the reading taken when the page started
 * @param current - the reading taken now
 * @returns what happened to the server in between
 */
export function compareSystem(baseline: SystemInfo, current: SystemInfo): SystemChange {
  if (baseline.version !== current.version) {
    return "updated";
  }
  if (baseline.modulesHash !== current.modulesHash) {
    return "updated";
  }
  return baseline.bootId === current.bootId ? "none" : "restarted";
}
