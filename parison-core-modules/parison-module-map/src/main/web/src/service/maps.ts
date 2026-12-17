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
 * The maps of a project as another module's code reads them in the browser: the service `core.map/maps@1` and the
 * types of its answers.
 *
 * @remarks
 * The service answers what the browser can answer from a map's head and the few chunks and buckets a question
 * touches; a map stored in parts is never read whole in the browser. Walkability, routes, problems and locations need
 * whole maps or other modules' Java code and are answered by the server's service of the same id only.
 *
 * @packageDocumentation
 */

import { defineService } from "@parison/module-sdk";
import type { ServiceDefinition } from "@parison/module-sdk";

export type { MapOrientation, MapLayerKind, MapLayerSummary, MapSummary, CellPoint, CellRect, MapFileRef, MapProperty, MapText, MapObjectShape, MapObject, MapCells, PlacedObject, MapRegion, Maps } from "./mapsTypes.ts";

/** The most cells `Maps.region` answers at once: 1,048,576, such as 1,024 by 1,024. */
export const MAX_REGION_CELLS = 1 << 20;

/**
 * The most chunks and buckets `Maps.region` reads for one area, over all layers: 65,536.
 *
 * @remarks
 * An area within {@link MAX_REGION_CELLS} that is very long and thin, or a map with very many layers, can touch more;
 * such an area answers `null`. Ask for it in pieces.
 */
export const MAX_REGION_PARTS = 1 << 16;


/**
 * The service `core.map/maps@1` in the browser, version 1.1: the maps the person may see, one cell, and an area's
 * cells and objects.
 *
 * @remarks
 * Its answers are computed by `answers.ts`, loaded when another module first asks, so the module's entry stays small.
 */
export const mapsService: ServiceDefinition<"core.map/maps@1"> = defineService("core.map/maps@1", {
  version: "1.1",
  create: (context) => ({
    maps: async () => (await import("./answers.ts")).mapsOf(context),
    map: async (id) => (await import("./answers.ts")).mapOf(context, id),
    cell: async (map, layer, x, y) => (await import("./answers.ts")).cellOf(context, map, layer, x, y),
    region: async (map, area) => (await import("./answers.ts")).regionOf(context, map, area),
    subscribe: (listener) => context.subscribe(listener),
  }),
});
