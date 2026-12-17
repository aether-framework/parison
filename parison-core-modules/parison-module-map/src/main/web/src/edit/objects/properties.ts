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
 * Changes to an object's custom properties as the server stores them: a value set at a place in the tree of members
 * and items, a property added or taken away.
 *
 * @remarks
 * Every change works on the stored list and copies only what it changes, so what the browser does not know of a
 * property (the form its file wrote it in, a reference it resolved) stays as it was. A place is a path of names, one
 * per level of class members, and item indexes for lists, so the same change applies to several selected objects
 * whose lists are ordered differently.
 *
 * @packageDocumentation
 */

import type { LiveJson } from "@parison/module-sdk";

/** One stored property, as JSON. */
export type StoredProperty = Readonly<Record<string, LiveJson>>;

/** A place in the tree of properties: a name per level of members, an index per level of list items. */
export type PropertyPath = readonly (string | number)[];

/** What a property looks like when a change has to create it: Tiled's type and project type. */
export interface PropertyShape {
  /** Tiled's type, `string` when absent. */
  readonly type: string;
  /** The project type, absent for none. */
  readonly propertyType?: string;
}

/** What a change sets on a property: its value text, and for references the target. */
export interface PropertyChange {
  /** The value as Tiled's text. */
  readonly value: string;
  /** For an object property: the stable id of the target, or `null` to point at none known. */
  readonly object?: string | null;
  /** For a file property: the file, or `null` for none. */
  readonly file?: Readonly<{ asset: string; revision?: number }> | null;
  /** For a file property: the document, or `null` for none. */
  readonly document?: string | null;
}

/**
 * Returns a stored list as properties.
 *
 * @param value - the stored list
 * @returns the properties; none when it is no list
 */
export function storedProperties(value: LiveJson | undefined): readonly StoredProperty[] {
  return Array.isArray(value) ? value.filter((entry): entry is StoredProperty => typeof entry === "object" && entry !== null && !Array.isArray(entry)) : [];
}

/**
 * Finds the property at a place.
 *
 * @param properties - the stored list
 * @param path - the place
 * @returns the property, or `undefined` when there is none
 */
export function propertyAt(properties: readonly StoredProperty[], path: PropertyPath): StoredProperty | undefined {
  let level = properties;
  let found: StoredProperty | undefined;
  for (let at = 0; at < path.length; at++) {
    const step = path[at];
    found = typeof step === "number" ? level[step] : level.find((entry) => entry.name === step);
    if (found === undefined) {
      return undefined;
    }
    level = storedProperties(typeof path[at + 1] === "number" ? found.items : found.members);
  }
  return found;
}

/**
 * Returns a property with a change applied: the value, and the target of a reference.
 *
 * @param property - the stored property
 * @param change - the change
 * @returns the changed copy
 */
function applied(property: StoredProperty, change: PropertyChange): StoredProperty {
  const next: Record<string, LiveJson> = { ...property, value: change.value };
  if (change.object !== undefined) {
    if (change.object === null) {
      delete next.object;
    } else {
      next.object = change.object;
    }
  }
  if (change.file !== undefined) {
    if (change.file === null) {
      delete next.file;
    } else {
      next.file = { ...change.file };
      delete next.document;
    }
  }
  if (change.document !== undefined) {
    if (change.document === null) {
      delete next.document;
    } else {
      next.document = { document: change.document };
      delete next.file;
    }
  }
  return next;
}

/**
 * Returns a new property of a shape.
 *
 * @param name - the name, empty for a list item
 * @param shape - Tiled's type and project type
 * @returns the property, without a value
 */
function created(name: string, shape: PropertyShape): StoredProperty {
  return {
    name,
    ...(shape.type === "string" ? {} : { type: shape.type }),
    ...(shape.propertyType === undefined ? {} : { propertyType: shape.propertyType }),
  };
}

/**
 * Sets a value at a place, creating the property and the class values above it that are not set yet.
 *
 * @example
 * ```ts
 * // Sets the member x of the class value "where", adding "where" as a Point first if it is not set.
 * const next = withValueAt(stored, ["where", "x"], { value: "4" }, [{ type: "class", propertyType: "Point" }, { type: "float" }]);
 * ```
 *
 * @param properties - the stored list
 * @param path - the place, at least one step
 * @param change - the value and reference
 * @param shapes - the shape of each step, used where a property has to be created
 * @returns the changed list
 */
export function withValueAt(properties: readonly StoredProperty[], path: PropertyPath, change: PropertyChange, shapes: readonly PropertyShape[]): StoredProperty[] {
  const [step, ...rest] = path;
  if (step === undefined) {
    return [...properties];
  }
  const shape = shapes[0] ?? { type: "string" };
  const index = typeof step === "number" ? step : properties.findIndex((entry) => entry.name === step);
  const current = index >= 0 && index < properties.length ? (properties[index] as StoredProperty) : created(typeof step === "number" ? "" : step, shape);
  let next: StoredProperty;
  if (rest.length === 0) {
    next = applied(current, change);
  } else {
    const key = typeof rest[0] === "number" ? "items" : "members";
    next = { ...current, [key]: withValueAt(storedProperties(current[key]), rest, change, shapes.slice(1)) as LiveJson };
    if (next.value !== undefined && next.value !== "") {
      // A class or list value holds members or items, never a text of its own.
      next = { ...next, value: "" };
    }
  }
  const out = [...properties];
  if (index >= 0 && index < properties.length) {
    out[index] = next;
  } else {
    out.push(next);
  }
  return out;
}

/**
 * Takes the property at a place away.
 *
 * @param properties - the stored list
 * @param path - the place, at least one step
 * @returns the changed list; the same contents when there is nothing at the place
 */
export function withoutAt(properties: readonly StoredProperty[], path: PropertyPath): StoredProperty[] {
  const [step, ...rest] = path;
  const index = typeof step === "number" ? step : properties.findIndex((entry) => entry.name === step);
  if (step === undefined || index < 0 || index >= properties.length) {
    return [...properties];
  }
  const out = [...properties];
  if (rest.length === 0) {
    out.splice(index, 1);
    return out;
  }
  const current = properties[index] as StoredProperty;
  const key = typeof rest[0] === "number" ? "items" : "members";
  out[index] = { ...current, [key]: withoutAt(storedProperties(current[key]), rest) as LiveJson };
  return out;
}

/**
 * Adds a property at the end of the list, or at the end of a class value's members or a list's items.
 *
 * @param properties - the stored list
 * @param parent - the place of the class or list value, empty for the top level
 * @param name - the name, empty for a list item
 * @param shape - Tiled's type and project type
 * @param value - the value as Tiled's text
 * @returns the changed list; the same contents when the parent is not there
 */
export function withAdded(properties: readonly StoredProperty[], parent: PropertyPath, name: string, shape: PropertyShape, value: string): StoredProperty[] {
  const added: StoredProperty = { ...created(name, shape), value };
  if (parent.length === 0) {
    return [...properties, added];
  }
  const [step, ...rest] = parent;
  const index = typeof step === "number" ? step : properties.findIndex((entry) => entry.name === step);
  if (index < 0 || index >= properties.length) {
    return [...properties];
  }
  const current = properties[index] as StoredProperty;
  const out = [...properties];
  if (rest.length === 0) {
    const key = current.type === "list" ? "items" : "members";
    out[index] = { ...current, [key]: [...storedProperties(current[key]), added] as LiveJson };
  } else {
    const key = typeof rest[0] === "number" ? "items" : "members";
    out[index] = { ...current, [key]: withAdded(storedProperties(current[key]), rest, name, shape, value) as LiveJson };
  }
  return out;
}
