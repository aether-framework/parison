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
 * The schemas the inspector types an object's properties with, by the object's class, from every source together:
 * the project's types documents now, and kinds other modules contribute.
 *
 * @packageDocumentation
 */

import { useModuleDocuments } from "@parison/module-sdk";
import { useMemo } from "react";

import { TYPES } from "../../documents.ts";
import { mergeProjectTypes, NO_TYPES, objectClassNames, readProjectTypes, schemaOfClass } from "../../model/schema.ts";
import type { LocalizedText, ProjectTypes, PropertySchema } from "../../model/schema.ts";

/** A kind of object with a schema of its own, matched by the class Tiled sees on the object. */
export interface KindSchema {
  /** The class an object of the kind carries, as Tiled writes it in `type`. */
  readonly tmxType: string;
  /** The name people read. */
  readonly label?: LocalizedText;
  /** Its properties. */
  readonly schema: PropertySchema;
}

/** No contributed kinds, one array for every render. */
const NO_KINDS: readonly KindSchema[] = Object.freeze([]);

/** What the inspector knows of classes: the ones to choose from, and the schema of each. */
export interface ObjectSchemas {
  /** The classes an object may be given, by the name Tiled writes, with the name people read where one is known. */
  readonly classes: readonly { readonly name: string; readonly label?: LocalizedText }[];
  /**
   * Returns the schema of a class.
   *
   * @param className - the class, as the object's `type` names it
   * @returns the schema, or `null` for a class no source types
   */
  readonly schemaOf: (className: string) => PropertySchema | null;
}

/**
 * Puts the sources of schemas together: kinds first, as a module that contributes a kind owns its class, then the
 * project's types.
 *
 * @param types - the project's types
 * @param kinds - the kinds other modules contribute
 * @returns the schemas
 */
export function objectSchemasOf(types: ProjectTypes, kinds: readonly KindSchema[] = []): ObjectSchemas {
  const byKind = new Map(kinds.map((kind) => [kind.tmxType, kind]));
  const names = new Set<string>();
  const classes: { name: string; label?: LocalizedText }[] = [];
  for (const kind of kinds) {
    if (!names.has(kind.tmxType)) {
      names.add(kind.tmxType);
      classes.push({ name: kind.tmxType, ...(kind.label === undefined ? {} : { label: kind.label }) });
    }
  }
  for (const name of objectClassNames(types)) {
    if (!names.has(name)) {
      names.add(name);
      classes.push({ name });
    }
  }
  return {
    classes,
    schemaOf: (className) => byKind.get(className)?.schema ?? schemaOfClass(types, className),
  };
}

/**
 * Reads the project's types documents and returns the schemas the inspector uses.
 *
 * @param kinds - the kinds other modules contribute
 * @returns the schemas, without project types while the documents load
 */
export function useObjectSchemas(kinds: readonly KindSchema[] = NO_KINDS): ObjectSchemas {
  const documents = useModuleDocuments(TYPES);
  const types = useMemo(
    () => (documents.documents.length === 0 ? NO_TYPES : mergeProjectTypes(documents.documents.map((document) => readProjectTypes(document.content)))),
    [documents.documents],
  );
  return useMemo(() => objectSchemasOf(types, kinds), [types, kinds]);
}
