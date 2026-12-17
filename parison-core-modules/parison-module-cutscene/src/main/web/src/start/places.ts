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
 * The named places of a map.
 *
 * @packageDocumentation
 */

import type { Maps } from "@parison-api/core.map";

/** The edge of the area an endless map is read in, in cells. */
const ENDLESS = 1_000;

/** How far beyond the edge of a map places are looked for, in cells. */
const BEYOND = 32;

/** The most cells read at once. */
const MOST_CELLS = 1_048_576;

/**
 * Reads the names of the places on a map.
 *
 * @param maps - the maps
 * @param id - the map document's id
 * @returns the names by the objects' ids, and whether these are all; fails when the map or its places cannot be read
 */
export async function namesOn(maps: Maps, id: string): Promise<{ readonly names: ReadonlyMap<string, string>; readonly whole: boolean }> {
  const map = await maps.map(id);
  if (map === null) throw new Error("The map cannot be read.");
  const wide = { x: -BEYOND, y: -BEYOND, width: map.width + 2 * BEYOND, height: map.height + 2 * BEYOND };
  const whole = !map.infinite && wide.width * wide.height <= MOST_CELLS;
  const region = await maps.region(id, whole ? wide : { x: -ENDLESS / 2, y: -ENDLESS / 2, width: ENDLESS, height: ENDLESS });
  if (region === null) throw new Error("The places of the map cannot be read.");
  return { names: new Map(region.objects.map((placed) => [placed.id, placed.object.name])), whole };
}
