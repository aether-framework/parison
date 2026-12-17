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
 * Property schemas in the browser: what a typed property looks like, read from the JSON form the server writes for
 * schemas and from the project's types (Tiled's classes and enums), how a typed value is written as Tiled's text and
 * read back, and what is wrong with a value.
 *
 * @remarks
 * One schema model serves every source of typed properties: a class of the project's types is a schema, and so is
 * any schema the server describes in its JSON form. The inspector takes schemas and never asks where they came from.
 *
 * The JSON form, shared with the server:
 *
 * ```json
 * { "closed": false,
 *   "fields": [ { "name": "face", "type": "enum", "label": { "en": "Facing", "de": "Blickrichtung" },
 *                 "values": ["down", "up"], "storage": "string", "propertyType": "Facing", "default": "down" } ] }
 * ```
 *
 * Only the keys a field needs are present. Values are always kept as the text Tiled writes ({@link toTiled},
 * {@link fromTiled}); a field's `default` is such a text too.
 *
 * @packageDocumentation
 */

/** The kinds of values a schema field holds. */
export type ValueType =
  | "text"
  | "multiline"
  | "int"
  | "float"
  | "bool"
  | "color"
  | "enum"
  | "vector"
  | "list"
  | "class"
  | "file"
  | "object"
  | "location"
  | "map"
  | "reference";

/** Every value type, in the order of the JSON form's documentation. */
export const VALUE_TYPES: readonly ValueType[] = ["text", "multiline", "int", "float", "bool", "color", "enum", "vector", "list", "class", "file", "object", "location", "map", "reference"];

/** The units a number field may be measured in. */
export type Unit = "pixels" | "cells" | "seconds" | "milliseconds" | "degrees" | "percent";

/** Every unit. */
export const UNITS: readonly Unit[] = ["pixels", "cells", "seconds", "milliseconds", "degrees", "percent"];

/** A text in the interface languages; `en` is always present, the others fall back to it. */
export interface LocalizedText {
  /** English. */
  readonly en: string;
  /** German, when given. */
  readonly de?: string;
  /** Japanese, when given. */
  readonly ja?: string;
}

/** One field of a schema: a property with a name, a value type and what is allowed. */
export interface SchemaField {
  /** The property's name, as Tiled writes it; empty for the item of a list. */
  readonly name: string;
  /** The value type. */
  readonly type: ValueType;
  /** The name people read; absent to show the property's name in words. */
  readonly label?: LocalizedText;
  /** What the field means, shown beside it. */
  readonly description?: LocalizedText;
  /** Whether a value must be given. */
  readonly required: boolean;
  /** The value, as Tiled's text, that holds while the property is not set. */
  readonly default?: string;
  /** The unit of a number. */
  readonly unit?: Unit;
  /** The smallest number allowed, included. */
  readonly min?: number;
  /** The largest number allowed, included. */
  readonly max?: number;
  /** The step numbers keep to, counted from `min` or from 0. */
  readonly step?: number;
  /** A regular expression a text must match whole. */
  readonly pattern?: string;
  /** The most characters a text may have, counted in code points. */
  readonly maxLength?: number;
  /** The names of an enum's values, in order. */
  readonly values?: readonly string[];
  /** Whether an enum holds any number of its values at once. */
  readonly flags?: boolean;
  /** How an enum is written: by name (`string`) or by index or bit mask (`int`). */
  readonly storage?: "string" | "int";
  /** How many numbers a vector holds. */
  readonly arity?: number;
  /** The members of a class value. */
  readonly members?: PropertySchema;
  /** What each item of a list is. */
  readonly item?: SchemaField;
  /** The reference kind a reference points at, such as `core.map/location`. */
  readonly reference?: string;
  /** The object kinds an object or location reference accepts; absent for any. */
  readonly kinds?: readonly string[];
  /** The name of the project type a class or enum value is written as. */
  readonly propertyType?: string;
}

/** The fields of a typed set of properties. */
export interface PropertySchema {
  /** Whether properties the schema does not name are refused; open schemas allow them, as Tiled does. */
  readonly closed: boolean;
  /** The fields, in the order people see them. */
  readonly fields: readonly SchemaField[];
}

/** A schema without fields, open to anything. */
export const EMPTY_SCHEMA: PropertySchema = Object.freeze({ closed: false, fields: Object.freeze([]) });

/** A JSON object. */
type Json = Readonly<Record<string, unknown>>;

/**
 * Returns a value as a JSON object.
 *
 * @param value - the value
 * @returns the object, or an empty one
 */
function object(value: unknown): Json {
  return typeof value === "object" && value !== null && !Array.isArray(value) ? (value as Json) : {};
}

/**
 * Returns a value as an array.
 *
 * @param value - the value
 * @returns the array, or an empty one
 */
function array(value: unknown): readonly unknown[] {
  return Array.isArray(value) ? value : [];
}

/**
 * Returns a value as a finite number, or `undefined`.
 *
 * @param value - the value
 * @returns the number
 */
function finite(value: unknown): number | undefined {
  return typeof value === "number" && Number.isFinite(value) ? value : undefined;
}

/**
 * Reads a localized text.
 *
 * @param value - the encoded text
 * @returns the text, or `undefined` when it has no English
 */
export function readLocalizedText(value: unknown): LocalizedText | undefined {
  const json = object(value);
  if (typeof json.en !== "string") {
    return undefined;
  }
  return {
    en: json.en,
    ...(typeof json.de === "string" ? { de: json.de } : {}),
    ...(typeof json.ja === "string" ? { ja: json.ja } : {}),
  };
}

/**
 * Reads one field of the JSON form.
 *
 * @param value - the encoded field
 * @returns the field, or `null` when it names no known value type
 */
export function readField(value: unknown): SchemaField | null {
  const json = object(value);
  const type = json.type;
  if (typeof type !== "string" || !(VALUE_TYPES as readonly string[]).includes(type)) {
    return null;
  }
  const label = readLocalizedText(json.label);
  const description = readLocalizedText(json.description);
  const values = array(json.values).filter((entry): entry is string => typeof entry === "string");
  const kinds = array(json.kinds).filter((entry): entry is string => typeof entry === "string");
  const item = json.item === undefined ? null : readField(json.item);
  const min = finite(json.min);
  const max = finite(json.max);
  const step = finite(json.step);
  const maxLength = finite(json.maxLength);
  const arity = finite(json.arity);
  return {
    name: typeof json.name === "string" ? json.name : "",
    type: type as ValueType,
    ...(label === undefined ? {} : { label }),
    ...(description === undefined ? {} : { description }),
    required: json.required === true,
    ...(typeof json.default === "string" ? { default: json.default } : {}),
    ...(typeof json.unit === "string" && (UNITS as readonly string[]).includes(json.unit) ? { unit: json.unit as Unit } : {}),
    ...(min === undefined ? {} : { min }),
    ...(max === undefined ? {} : { max }),
    ...(step === undefined || step <= 0 ? {} : { step }),
    ...(typeof json.pattern === "string" ? { pattern: json.pattern } : {}),
    ...(maxLength === undefined || maxLength < 0 ? {} : { maxLength: Math.floor(maxLength) }),
    ...(values.length > 0 || type === "enum" ? { values } : {}),
    ...(json.flags === true ? { flags: true } : {}),
    ...(json.storage === "int" || json.storage === "string" ? { storage: json.storage } : {}),
    ...(arity === undefined || arity < 1 ? {} : { arity: Math.floor(arity) }),
    ...(json.members === undefined ? {} : { members: readSchema(json.members) }),
    ...(item === null ? {} : { item }),
    ...(typeof json.reference === "string" ? { reference: json.reference } : {}),
    ...(kinds.length > 0 ? { kinds } : {}),
    ...(typeof json.propertyType === "string" && json.propertyType !== "" ? { propertyType: json.propertyType } : {}),
  };
}

/**
 * Reads a schema in its JSON form, keeping every field it understands and leaving out fields of a value type it does
 * not know, so a later server's schema still shows what this browser can show.
 *
 * @param value - the encoded schema
 * @returns the schema
 */
export function readSchema(value: unknown): PropertySchema {
  const json = object(value);
  return {
    closed: json.closed === true,
    fields: array(json.fields)
      .map(readField)
      .filter((field): field is SchemaField => field !== null),
  };
}

/**
 * Returns a field's text in a language.
 *
 * @param text - the localized text, or `undefined`
 * @param language - the interface language, such as `de`
 * @returns the text in that language, else the English, else `undefined`
 */
export function localized(text: LocalizedText | undefined, language: string): string | undefined {
  if (text === undefined) {
    return undefined;
  }
  const base = language.split("-")[0];
  return (base === "de" ? text.de : base === "ja" ? text.ja : undefined) ?? text.en;
}

// ---------------------------------------------------------------------------------------------------------------
// Project types

/** A member of a class of the project's types. */
export interface TypeMemberJson {
  /** The name. */
  readonly name: string;
  /** Tiled's type: `string`, `int`, `float`, `bool`, `color`, `file`, `object`, `class` or `list`. */
  readonly type: string;
  /** The class or enum it is an instance of, empty for none. */
  readonly propertyType: string;
  /** The default as a scalar's text; empty for classes, lists and null. */
  readonly value: string;
}

/** A class or an enum of the project's types. */
export interface ProjectTypeJson {
  /** The name. */
  readonly name: string;
  /** `class` or `enum`; anything else is kept and ignored. */
  readonly type: string;
  /** Where a class may be used, such as `object` or `property`; empty when the file named none. */
  readonly useAs: readonly string[];
  /** The members of a class. */
  readonly members: readonly TypeMemberJson[];
  /** How an enum is written: `string` or `int`. */
  readonly storageType: "string" | "int";
  /** The values of an enum. */
  readonly values: readonly string[];
  /** Whether an enum's values combine as flags. */
  readonly valuesAsFlags: boolean;
  /** The color objects of a class are drawn in, as Tiled writes it, or `null`. */
  readonly color: string | null;
}

/** The project's types, every types document of the project together. */
export interface ProjectTypes {
  /** The types, the first of each name. */
  readonly types: readonly ProjectTypeJson[];
}

/** No project types. */
export const NO_TYPES: ProjectTypes = Object.freeze({ types: Object.freeze([]) });

/**
 * Reads the content of a types document as the server stores it.
 *
 * @param value - the stored content
 * @returns the types
 */
export function readProjectTypes(value: unknown): ProjectTypes {
  const types = array(object(value).types).map((entry): ProjectTypeJson => {
    const json = object(entry);
    return {
      name: typeof json.name === "string" ? json.name : "",
      type: typeof json.type === "string" ? json.type : "",
      useAs: array(json.useAs).filter((use): use is string => typeof use === "string"),
      members: array(json.members).map((member): TypeMemberJson => {
        const read = object(member);
        const stored = object(read.value);
        return {
          name: typeof read.name === "string" ? read.name : "",
          type: typeof read.type === "string" ? read.type : "string",
          propertyType: typeof read.propertyType === "string" ? read.propertyType : "",
          value: typeof stored.text === "string" && stored.kind !== "object" && stored.kind !== "array" ? stored.text : "",
        };
      }),
      storageType: json.storageType === "int" ? "int" : "string",
      values: array(json.values).filter((name): name is string => typeof name === "string"),
      valuesAsFlags: json.valuesAsFlags === true,
      color: typeof json.color === "string" ? json.color : null,
    };
  });
  return { types: types.filter((type) => type.name !== "") };
}

/**
 * Puts the types of several types documents together; where two define a name, the first one counts, as the order of
 * the documents gives it.
 *
 * @param documents - the types of each document
 * @returns the types together
 */
export function mergeProjectTypes(documents: readonly ProjectTypes[]): ProjectTypes {
  const seen = new Set<string>();
  const types: ProjectTypeJson[] = [];
  for (const document of documents) {
    for (const type of document.types) {
      if (!seen.has(type.name)) {
        seen.add(type.name);
        types.push(type);
      }
    }
  }
  return { types };
}

/**
 * Returns the names of the classes an object's class may be chosen from: classes that may be used for objects, or
 * that name no use at all, by name.
 *
 * @param types - the project's types
 * @returns the class names, sorted
 */
export function objectClassNames(types: ProjectTypes): readonly string[] {
  return classNamesFor(types, "object");
}

/**
 * Returns the names of the classes something may be given: classes whose `useAs` names that use, or that name no use
 * at all, by name.
 *
 * @param types - the project's types
 * @param use - Tiled's name of the use, such as `object`, `tile` or `tileset`
 * @returns the class names, sorted
 */
export function classNamesFor(types: ProjectTypes, use: string): readonly string[] {
  return types.types
    .filter((type) => type.type === "class" && (type.useAs.length === 0 || type.useAs.includes(use)))
    .map((type) => type.name)
    .sort((a, b) => a.localeCompare(b));
}

/**
 * Turns a member of a class into a field.
 *
 * @param types - the project's types
 * @param member - the member
 * @param inside - the names of the classes being turned into schemas around the member
 * @returns the field
 */
function fieldOfMember(types: ProjectTypes, member: TypeMemberJson, inside: ReadonlySet<string>): SchemaField {
  const named = member.propertyType === "" ? undefined : types.types.find((type) => type.name === member.propertyType);
  const base = { name: member.name, required: false, ...(member.value === "" ? {} : { default: member.value }) };
  if (named?.type === "enum") {
    return {
      ...base,
      type: "enum",
      values: named.values,
      ...(named.valuesAsFlags ? { flags: true } : {}),
      storage: named.storageType,
      propertyType: named.name,
    };
  }
  if (member.type === "class") {
    return {
      ...base,
      type: "class",
      members: named?.type === "class" ? schemaOf(types, named, inside) : EMPTY_SCHEMA,
      ...(member.propertyType === "" ? {} : { propertyType: member.propertyType }),
    };
  }
  const type: ValueType =
    member.type === "int" || member.type === "float" || member.type === "bool" || member.type === "color" || member.type === "file" || member.type === "object" || member.type === "list"
      ? member.type
      : "text";
  return type === "list" ? { ...base, type, item: { name: "", type: "text", required: false } } : { ...base, type };
}

/**
 * Turns a class into a schema. A class met again inside itself, directly or through other classes, has an empty
 * schema there, as the server's schemas of project classes have, so both sides check the same members.
 *
 * @param types - the project's types
 * @param type - the class
 * @param inside - the names of the classes being turned into schemas around this one
 * @returns the schema
 */
function schemaOf(types: ProjectTypes, type: ProjectTypeJson, inside: ReadonlySet<string>): PropertySchema {
  if (inside.has(type.name)) {
    return EMPTY_SCHEMA;
  }
  const within = new Set(inside).add(type.name);
  return { closed: false, fields: type.members.map((member) => fieldOfMember(types, member, within)) };
}

/**
 * Returns the schema of a class of the project's types: one field per member, typed by the member's type, with the
 * member's value as the default. Members of an enum type are enum fields with the enum's values, flags and storage;
 * members of a class type nest that class's schema, except where the class lies inside itself, which nests as an
 * empty schema. Like Tiled, the schema is open: an object of the class may carry other properties too.
 *
 * @example
 * ```ts
 * const types = readProjectTypes(document.content);
 * const spawn = schemaOfClass(types, "Spawn");
 * // { closed: false, fields: [{ name: "count", type: "int", default: "0", required: false }, …] }
 * ```
 *
 * @param types - the project's types
 * @param className - the class's name, as an object's `type` names it
 * @returns the schema, or `null` when the types have no class of that name
 */
export function schemaOfClass(types: ProjectTypes, className: string): PropertySchema | null {
  const type = types.types.find((candidate) => candidate.name === className && candidate.type === "class");
  return type === undefined ? null : schemaOf(types, type, new Set());
}

// ---------------------------------------------------------------------------------------------------------------
// Tiled's text

/** The type a property is written to Tiled with. */
export interface TiledForm {
  /** Tiled's type: `string`, `int`, `float`, `bool`, `color`, `file`, `object`, `class` or `list`. */
  readonly type: string;
  /** The project type a class or enum value names; absent for none. */
  readonly propertyType?: string;
}

/**
 * Returns the type a field is written to Tiled with: enums by their storage and with their project type, classes as
 * `class` with theirs, vectors, locations, maps and references as text.
 *
 * @param field - the field
 * @returns Tiled's type and project type
 */
export function tiledFormOf(field: SchemaField): TiledForm {
  const named = field.propertyType === undefined ? {} : { propertyType: field.propertyType };
  switch (field.type) {
    case "int":
    case "float":
    case "bool":
    case "color":
    case "file":
    case "object":
    case "list":
      return { type: field.type };
    case "class":
      return { type: "class", ...named };
    case "enum":
      return { type: field.storage === "int" ? "int" : "string", ...named };
    default:
      return { type: "string" };
  }
}

/** A value as a field holds it, typed. */
export type FieldValue = string | number | boolean | readonly string[] | readonly number[];

/**
 * Splits a list written with commas.
 *
 * @param text - the text
 * @returns the parts without surrounding white space; none for an empty text
 */
function commaParts(text: string): string[] {
  return text.trim() === "" ? [] : text.split(",").map((part) => part.trim());
}

/**
 * Writes a typed value as the text Tiled keeps: numbers in their shortest form, booleans as `true` or `false`, enum
 * names by the field's storage (a name, an index, comma-joined names for flags or a bit mask), vectors as numbers
 * joined by commas, everything else as it is.
 *
 * @example
 * ```ts
 * toTiled({ name: "face", type: "enum", values: ["down", "up"], storage: "int", required: false }, ["up"]); // "1"
 * toTiled({ name: "tint", type: "vector", arity: 3, required: false }, [1, 0.5, 0]); // "1,0.5,0"
 * ```
 *
 * @param field - the field
 * @param value - the typed value
 * @returns the text
 */
export function toTiled(field: SchemaField, value: FieldValue): string {
  if (field.type === "enum") {
    const names = typeof value === "string" ? commaParts(value) : Array.isArray(value) ? (value as readonly unknown[]).map(String) : [String(value)];
    const values = field.values ?? [];
    if (field.storage === "int") {
      if (field.flags === true) {
        // A bit per value, by the value's index; names the enum does not have are left out.
        return String(names.reduce((mask, name) => (values.indexOf(name) >= 0 ? mask | (1 << values.indexOf(name)) : mask), 0));
      }
      const index = values.indexOf(names[0] ?? "");
      return index < 0 ? "" : String(index);
    }
    return field.flags === true ? names.join(",") : (names[0] ?? "");
  }
  if (Array.isArray(value)) {
    return (value as readonly (string | number)[]).map(String).join(",");
  }
  if (typeof value === "boolean") {
    return value ? "true" : "false";
  }
  return String(value);
}

/**
 * Reads Tiled's text of a value as the field's type: numbers, booleans, enum names (always a list, one name for a
 * single enum), vector numbers, and the text itself for every other type.
 *
 * @param field - the field
 * @param text - the text as Tiled writes it
 * @returns the typed value, or `null` when the text is not a value of the field's type
 */
export function fromTiled(field: SchemaField, text: string): FieldValue | null {
  switch (field.type) {
    case "int": {
      return /^[+-]?\d+$/.test(text.trim()) ? Number(text.trim()) : null;
    }
    case "float": {
      const trimmed = text.trim();
      const number = Number(trimmed);
      return trimmed !== "" && Number.isFinite(number) && /^[+-]?(\d+\.?\d*|\.\d+)([eE][+-]?\d+)?$/.test(trimmed) ? number : null;
    }
    case "bool":
      return text === "true" ? true : text === "false" ? false : null;
    case "enum": {
      const values = field.values ?? [];
      if (field.storage === "int") {
        if (!/^\d+$/.test(text.trim())) {
          return text.trim() === "" ? [] : null;
        }
        const number = Number(text.trim());
        if (field.flags === true) {
          if (number >= 2 ** values.length) {
            return null;
          }
          return values.filter((_, index) => (number & (1 << index)) !== 0);
        }
        const name = values[number];
        return name === undefined ? null : [name];
      }
      const names = field.flags === true ? commaParts(text) : text === "" ? [] : [text];
      return names.every((name) => values.includes(name)) ? names : null;
    }
    case "vector": {
      const parts = commaParts(text);
      const numbers = parts.map(Number);
      const arity = field.arity ?? parts.length;
      return parts.length === arity && parts.every((part) => part !== "" && Number.isFinite(Number(part))) ? numbers : null;
    }
    default:
      return text;
  }
}

// ---------------------------------------------------------------------------------------------------------------
// Checks

/** Why a value does not fit its field. */
export type ProblemCode = "required" | "integer" | "number" | "min" | "max" | "step" | "bool" | "color" | "enum" | "vector" | "pattern" | "max-length" | "object";

/** What is wrong with a value, for the inspector to put in words beside its field. */
export interface SchemaProblem {
  /** The field's name. */
  readonly field: string;
  /** Why. */
  readonly code: ProblemCode;
  /** What the words name: the limit for `min`, `max`, `step` and `max-length`, the count for `vector`. */
  readonly limit?: number;
}

/**
 * Counts the code points of a text, so a character outside the Basic Multilingual Plane counts once.
 *
 * @param text - the text
 * @returns the count
 */
function codePoints(text: string): number {
  return Array.from(text).length;
}

/**
 * Checks a number against a field's range and step.
 *
 * @param field - the field
 * @param number - the number
 * @returns the problem, or `null`
 */
function checkRange(field: SchemaField, number: number): SchemaProblem | null {
  if (field.min !== undefined && number < field.min) {
    return { field: field.name, code: "min", limit: field.min };
  }
  if (field.max !== undefined && number > field.max) {
    return { field: field.name, code: "max", limit: field.max };
  }
  if (field.step !== undefined) {
    const steps = (number - (field.min ?? 0)) / field.step;
    // Decimal steps such as 0.1 are not exact in binary; a value within a millionth of a step counts as on it.
    if (Math.abs(steps - Math.round(steps)) > 1e-6) {
      return { field: field.name, code: "step", limit: field.step };
    }
  }
  return null;
}

/**
 * Checks a value, as Tiled's text, against its field: a required value is not empty; a number is one, within its range
 * and on its step; a boolean is `true` or `false`; a color is `#RRGGBB` or `#AARRGGBB` (or empty for none); an enum
 * names its values; a vector has its count of numbers; a text matches its pattern and length; an object reference is a
 * Tiled id. An empty value of a field that is not required is always fine. Lists and classes are checked member by
 * member, not here.
 *
 * @example
 * ```ts
 * const radius = { name: "radius", type: "float", unit: "pixels", min: 0, max: 1024, required: true } as const;
 * checkValue(radius, "2000"); // { field: "radius", code: "max", limit: 1024 }
 * checkValue(radius, "64"); // null
 * ```
 *
 * @param field - the field
 * @param text - the value as Tiled's text
 * @returns the first problem found, or `null` when the value fits
 */
export function checkValue(field: SchemaField, text: string): SchemaProblem | null {
  if (field.type === "list" || field.type === "class") {
    return null;
  }
  // Only text fields hold white space as a value; anywhere else it is no value at all.
  const empty = field.type === "text" || field.type === "multiline" ? text === "" : text.trim() === "";
  if (empty) {
    return field.required && field.type !== "bool" ? { field: field.name, code: "required" } : null;
  }
  switch (field.type) {
    case "int": {
      const value = fromTiled(field, text);
      return typeof value === "number" ? checkRange(field, value) : { field: field.name, code: "integer" };
    }
    case "float": {
      const value = fromTiled(field, text);
      return typeof value === "number" ? checkRange(field, value) : { field: field.name, code: "number" };
    }
    case "bool":
      return fromTiled(field, text) === null ? { field: field.name, code: "bool" } : null;
    case "color":
      return /^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$/.test(text) ? null : { field: field.name, code: "color" };
    case "enum":
      return fromTiled(field, text) === null ? { field: field.name, code: "enum" } : null;
    case "vector":
      return fromTiled(field, text) === null ? { field: field.name, code: "vector", limit: field.arity ?? commaParts(text).length } : null;
    case "object":
      return /^\d+$/.test(text.trim()) ? null : { field: field.name, code: "object" };
    case "text":
    case "multiline": {
      if (field.maxLength !== undefined && codePoints(text) > field.maxLength) {
        return { field: field.name, code: "max-length", limit: field.maxLength };
      }
      if (field.pattern !== undefined) {
        let pattern: RegExp | null;
        try {
          pattern = new RegExp(`^(?:${field.pattern})$`, "u");
        } catch {
          // A pattern this browser cannot read checks nothing; the server checks it again.
          pattern = null;
        }
        if (pattern !== null && !pattern.test(text)) {
          return { field: field.name, code: "pattern" };
        }
      }
      return null;
    }
    default:
      return null;
  }
}
