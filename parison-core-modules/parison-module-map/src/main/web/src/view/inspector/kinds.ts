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
 * The object kinds other modules contribute, as the browser reads their descriptions: id, name, icon, shapes, the
 * class Tiled sees and the schema of their properties.
 *
 * @remarks
 * The server describes the contributions to `core.map/object-kinds@1` of the modules enabled in the project. A kind's
 * id is its contributor and its name, `acme.npc:spot`; an object is of a kind when its class (`type`) is the kind's
 * `tmxType`. A description the browser cannot read is left out.
 *
 * @packageDocumentation
 */

import { useDescribedContributions } from "@parison/module-sdk";
import type { DescribedContribution } from "@parison/module-sdk";
import { useMemo } from "react";

import type { MapObjectShape } from "../../api.ts";
import { humanize } from "../../model/objects.ts";
import { localized, readLocalizedText, readSchema } from "../../model/schema.ts";
import type { LocalizedText, PropertySchema } from "../../model/schema.ts";
import { isMapIconName } from "../layers/mapIcons.ts";
import type { KindSchema } from "./schemas.ts";

/** The extension point object kinds are contributed to. */
export const OBJECT_KINDS_POINT = "core.map/object-kinds@1";

/** The shapes a kind may name. */
const SHAPES: readonly MapObjectShape[] = ["rectangle", "ellipse", "point", "polygon", "polyline", "text", "capsule"];

/** An object kind another module contributes. */
export interface ObjectKindInfo {
  /** The kind's id, `<contributor>:<name>`. */
  readonly id: string;
  /** The contributing module. */
  readonly contributor: string;
  /** The kind's name within its module. */
  readonly name: string;
  /** The name people read. */
  readonly displayName: LocalizedText;
  /** The icon, one of the map's icons; `map-pin` for a name outside its set. */
  readonly icon: string;
  /** The shapes its objects may have, never empty. */
  readonly shapes: readonly MapObjectShape[];
  /** The shape new objects get. */
  readonly defaultShape: MapObjectShape;
  /** The class its objects carry, as Tiled writes it. */
  readonly tmxType: string;
  /** Whether its objects are locations other documents may point at. */
  readonly location: boolean;
  /** The schema of its properties. */
  readonly schema: PropertySchema;
}

/** No kinds, one array for every render. */
export const NO_OBJECT_KINDS: readonly ObjectKindInfo[] = Object.freeze([]);

/**
 * Reads one described kind.
 *
 * @param item - the contribution
 * @returns the kind, or `null` when its description is not readable
 */
export function readObjectKind(item: DescribedContribution): ObjectKindInfo | null {
  const data = item.data;
  if (typeof data !== "object" || data === null || Array.isArray(data)) {
    return null;
  }
  const json = data as Readonly<Record<string, unknown>>;
  const name = json.name;
  const tmxType = json.tmxType;
  if (typeof name !== "string" || name === "" || typeof tmxType !== "string" || tmxType === "") {
    return null;
  }
  const shapes = (Array.isArray(json.shapes) ? json.shapes : []).filter((shape): shape is MapObjectShape => SHAPES.includes(shape as MapObjectShape));
  const usable: readonly MapObjectShape[] = shapes.length === 0 ? ["point"] : shapes;
  const defaultShape = SHAPES.includes(json.defaultShape as MapObjectShape) && usable.includes(json.defaultShape as MapObjectShape) ? (json.defaultShape as MapObjectShape) : (usable[0] ?? "point");
  const icon = typeof json.icon === "string" && isMapIconName(json.icon) ? json.icon : "map-pin";
  return {
    id: `${item.contributor}:${name}`,
    contributor: item.contributor,
    name,
    displayName: readLocalizedText(json.displayName) ?? { en: name },
    icon,
    shapes: usable,
    defaultShape,
    tmxType,
    location: json.location === true,
    schema: readSchema(json.schema),
  };
}

/**
 * Returns the object kinds of the modules enabled in the project, read once per project and page.
 *
 * @returns the kinds, in the server's order; none while they load, when the point is unknown or the read failed
 */
export function useObjectKinds(): readonly ObjectKindInfo[] {
  const described = useDescribedContributions(OBJECT_KINDS_POINT);
  const items = described.status === "ready" ? described.items : null;
  return useMemo(() => {
    if (items === null) {
      return NO_OBJECT_KINDS;
    }
    const kinds: ObjectKindInfo[] = [];
    const seen = new Set<string>();
    for (const item of items) {
      const kind = readObjectKind(item);
      if (kind !== null && !seen.has(kind.id)) {
        seen.add(kind.id);
        kinds.push(kind);
      }
    }
    return kinds;
  }, [items]);
}

/**
 * Turns kinds into the schemas the inspector types objects with, the first kind winning a class two kinds claim.
 *
 * @param kinds - the kinds
 * @returns the schemas by class
 */
export function kindSchemasOf(kinds: readonly ObjectKindInfo[]): readonly KindSchema[] {
  const seen = new Set<string>();
  const schemas: KindSchema[] = [];
  for (const kind of kinds) {
    if (!seen.has(kind.tmxType)) {
      seen.add(kind.tmxType);
      schemas.push({ tmxType: kind.tmxType, label: kind.displayName, schema: kind.schema });
    }
  }
  return schemas;
}

/**
 * Returns the kind an object's class makes it, the first kind claiming the class.
 *
 * @param kinds - the kinds
 * @param className - the object's class
 * @returns the kind, or `undefined`
 */
export function kindOfClass(kinds: readonly ObjectKindInfo[], className: string | undefined | null): ObjectKindInfo | undefined {
  return className === undefined || className === null || className === "" ? undefined : kinds.find((kind) => kind.tmxType === className);
}

/**
 * Returns the name people read for a class: the name of the kind that claims it, or the class's name made readable.
 *
 * @param kinds - the object kinds other modules contribute
 * @param className - the class
 * @param language - the interface language
 * @returns the name
 */
export function classLabelOf(kinds: readonly ObjectKindInfo[], className: string, language: string): string {
  const kind = kindOfClass(kinds, className);
  return kind === undefined ? humanize(className) : (localized(kind.displayName, language) ?? kind.name);
}
