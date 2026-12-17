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
 * The change of a flag a moment sets or needs.
 *
 * @packageDocumentation
 */

import type { FlagRef } from "@parison-api/core.world";

import type { FlagMeaningKey, PointJson } from "../api.ts";
import { removeFlag } from "../model/points.ts";

/**
 * Changes which flag an entry names or what the moment does with it. The entry keeps its place and everything this
 * version does not know. If another entry says the same already, the changed one goes.
 *
 * @param point - the moment
 * @param id - the id of the entry, not of the flag
 * @param change - the flag and what the moment does with it
 * @returns the moment
 */
export function changeFlag(point: PointJson, id: string, change: { readonly flag: FlagRef; readonly meaning: FlagMeaningKey }): PointJson {
  const { flag, meaning } = change;
  const said = point.flags.some((use) => use.id !== id && use.meaning === meaning && use.flag.flag === flag.flag && use.flag.world.document === flag.world.document);
  if (said) return removeFlag(point, id);
  return point.flags.some((use) => use.id === id) ? { ...point, flags: point.flags.map((use) => (use.id === id ? { ...use, flag, meaning } : use)) } : point;
}
