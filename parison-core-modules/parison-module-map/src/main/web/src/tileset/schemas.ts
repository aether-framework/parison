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
 * What types a tileset's tiles and the tileset itself: the project's classes, the property contracts other modules
 * declare for tiles and tilesets, and the tile data kinds they keep on tiles.
 *
 * @packageDocumentation
 */

import { useDescribedContributions, useModuleDocuments } from "@parison/module-sdk";
import { useMemo } from "react";

import { TYPES } from "../documents.ts";
import { classNamesFor, mergeProjectTypes, NO_TYPES, readLocalizedText, readProjectTypes, readSchema, schemaOfClass } from "../model/schema.ts";
import type { LocalizedText, ProjectTypes, PropertySchema } from "../model/schema.ts";

/** The extension point of property contracts. */
const CONTRACTS_POINT = "core.map/property-contracts@1";

/** The extension point of tile data kinds. */
const TILE_DATA_POINT = "core.map/tile-data@1";

/** Fields a module's contract adds to every tile or to the tileset. */
export interface ContractFields {
  /** The contributing module. */
  readonly contributor: string;
  /** The heading of the fields, or none. */
  readonly group: LocalizedText | undefined;
  /** The fields. */
  readonly schema: PropertySchema;
}

/** Data a module keeps on tiles. */
export interface TileDataInfo {
  /** The contributing module. */
  readonly contributor: string;
  /** The kind's name. */
  readonly name: string;
  /** The name people read. */
  readonly displayName: LocalizedText;
  /** Kept as tile properties, or as the module's payload. */
  readonly form: "properties" | "payload";
  /** The payload type of a payload kind, `<module>:<name>`. */
  readonly payload: string | null;
  /** The properties of a properties kind. */
  readonly schema: PropertySchema;
}

/** What types a tileset's tiles and the tileset itself. */
export interface TileSchemas {
  /** The classes a tile may be given. */
  readonly tileClasses: readonly string[];
  /** The classes the tileset may be given. */
  readonly tilesetClasses: readonly string[];
  /**
   * Returns the schema of a class.
   *
   * @param className - the class
   * @returns its schema, or `null` for a class no types document defines
   */
  readonly schemaOf: (className: string) => PropertySchema | null;
  /** The fields modules' contracts add to every tile. */
  readonly tileContracts: readonly ContractFields[];
  /** The fields modules' contracts add to the tileset. */
  readonly tilesetContracts: readonly ContractFields[];
  /** The data modules keep on tiles. */
  readonly tileData: readonly TileDataInfo[];
}

/**
 * Reads a JSON object, or an empty one.
 *
 * @param value - the value
 * @returns the object
 */
function object(value: unknown): Readonly<Record<string, unknown>> {
  return typeof value === "object" && value !== null && !Array.isArray(value) ? (value as Readonly<Record<string, unknown>>) : {};
}

/**
 * Puts the sources together.
 *
 * @param types - the project's types
 * @param contracts - the described contracts, as the server lists them
 * @param tileData - the described tile data kinds
 * @returns the schemas
 */
export function tileSchemasOf(
  types: ProjectTypes,
  contracts: readonly { readonly contributor: string; readonly data: unknown }[],
  tileData: readonly { readonly contributor: string; readonly data: unknown }[],
): TileSchemas {
  const read = (target: string): ContractFields[] =>
    contracts
      .filter((item) => object(item.data).target === target)
      .map((item) => ({ contributor: item.contributor, group: readLocalizedText(object(item.data).group), schema: readSchema(object(item.data).schema) }))
      .filter((entry) => entry.schema.fields.length > 0);
  return {
    tileClasses: classNamesFor(types, "tile"),
    tilesetClasses: classNamesFor(types, "tileset"),
    schemaOf: (className) => schemaOfClass(types, className),
    tileContracts: read("tile"),
    tilesetContracts: read("tileset"),
    tileData: tileData.flatMap((item) => {
      const data = object(item.data);
      const name = typeof data.name === "string" ? data.name : "";
      if (name === "") {
        return [];
      }
      const form = data.form === "payload" ? "payload" : "properties";
      return [
        {
          contributor: item.contributor,
          name,
          displayName: readLocalizedText(data.displayName) ?? { en: name },
          form,
          payload: typeof data.payload === "string" ? data.payload : null,
          schema: readSchema(data.schema),
        } satisfies TileDataInfo,
      ];
    }),
  };
}

/** No described items, one array for every render. */
const NONE: readonly { readonly contributor: string; readonly data: unknown }[] = Object.freeze([]);

/**
 * Reads the project's types and what other modules declare for tiles, and returns the schemas the tileset editor
 * types with.
 *
 * @returns the schemas; without project types or contributions while they load
 */
export function useTileSchemas(): TileSchemas {
  const documents = useModuleDocuments(TYPES);
  const contracts = useDescribedContributions(CONTRACTS_POINT);
  const tileData = useDescribedContributions(TILE_DATA_POINT);
  const types = useMemo(
    () => (documents.documents.length === 0 ? NO_TYPES : mergeProjectTypes(documents.documents.map((document) => readProjectTypes(document.content)))),
    [documents.documents],
  );
  const contractItems = contracts.status === "ready" ? contracts.items : NONE;
  const dataItems = tileData.status === "ready" ? tileData.items : NONE;
  return useMemo(() => tileSchemasOf(types, contractItems, dataItems), [types, contractItems, dataItems]);
}
