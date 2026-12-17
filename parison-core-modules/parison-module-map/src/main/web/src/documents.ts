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
 * The document types of the Map module, as the Java side declares them.
 *
 * @remarks
 * Kept free of React and the UI kit, so the module's entry stays small. The views read the stored records themselves
 * (`model/head.ts`), so the types carry no parser.
 *
 * @packageDocumentation
 */

import { documentType } from "@parison/module-sdk";
import type { DocumentTypeRef } from "@parison/module-sdk";

import { describeTilesetChange, describeTilesetPlace, tilesetMatchArray } from "./tileset/merging.ts";

/**
 * The id of the module, the same as the Java side declares.
 */
export const MODULE_ID = "core.map";

/**
 * Tile maps: one document per map, stored in parts.
 */
export const MAP: DocumentTypeRef<unknown> = documentType(MODULE_ID, "map");

/**
 * Tilesets: the tiles of one image or of an image collection, with their properties and animations. Two people's
 * changes to different tiles, properties, shapes, frames or terrains merge element by element, and the notices name
 * the place, such as "probability of tile 12".
 */
export const TILESET: DocumentTypeRef<unknown> = documentType(MODULE_ID, "tileset", {
  matchArray: tilesetMatchArray,
  describe: describeTilesetPlace,
  describeChange: describeTilesetChange,
});

/**
 * Worlds: maps placed beside each other.
 */
export const WORLD: DocumentTypeRef<unknown> = documentType(MODULE_ID, "world");

/**
 * Project types: the classes and enums a project defines for its properties.
 */
export const TYPES: DocumentTypeRef<unknown> = documentType(MODULE_ID, "types");
