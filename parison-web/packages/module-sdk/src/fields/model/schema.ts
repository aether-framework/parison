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
 * Reading and writing field schemas in their stored JSON form, with the same rules the server applies, and resolving
 * the presets fields name.
 *
 * @packageDocumentation
 */

import type { Field, FieldKind, FieldSchema, FieldText, FieldType } from "../../contracts/fields.ts";

/** Every kind of field, as written in JSON. */
const KINDS: readonly FieldKind[] = [
  "text",
  "multiline",
  "int",
  "float",
  "bool",
  "color",
  "choice",
  "flags",
  "list",
  "group",
  "file",
  "reference",
  "custom",
];

/** How deep types may nest: lists in lists, groups in groups. */
export const FIELD_TYPE_MAX_DEPTH = 32;

/** The longest field id. */
const MAX_ID_LENGTH = 48;

/** The longest option and custom type id. */
const MAX_NAME_LENGTH = 64;

/** The most options of a choice. */
const MAX_OPTIONS = 256;

/** The longest label, placeholder or translation. */
const MAX_TEXT_LENGTH = 200;

/** The form of a field id. */
const ID = /^[a-z][a-z0-9_]*$/;

/** The form of a custom type id: the module id, a slash and a name. */
const CUSTOM = /^[a-z][a-z0-9._-]*\/[a-z](?:-?[a-z0-9])*$/;



/** The largest value of a 32-bit length. */
const MAX_INT = 2 ** 31 - 1;

/**
 * The outcome of reading a field schema: the schema, or the reason it was refused.
 *
 * @category Fields
 */
export type FieldSchemaReading =
  | { readonly schema: FieldSchema; readonly error?: undefined }
  | { readonly schema?: undefined; readonly error: string };

/**
 * A schema that fails a rule while it is read.
 */
class Refused extends Error {}

/**
 * Reads a field schema from its stored JSON form.
 *
 * @remarks
 * The reader applies the server's rules: every field has an id of lower-case letters, digits and underscores, a label
 * and a type; a type carries exactly the parts its kind uses (options for `choice` and `flags`, an item type for
 * `list`, fields for `group`, document types for `reference`, a custom type id for `custom`); bounds are finite and in
 * order; a pattern compiles; a maximum length is at least one; ids are unique among their siblings; presets are a list
 * of fields that name no preset themselves. A flag must be a JSON boolean and a bound a number; nothing is converted.
 * `null` for an attribute counts as absent and unknown attributes are ignored.
 *
 * A pattern is a regular expression for the server; one that does not compile in the browser is kept, and only the
 * server checks values against it.
 *
 * @example
 * ```ts
 * const reading = readFieldSchema(stored);
 * if (reading.error !== undefined) {
 *   showProblem(reading.error);
 * } else {
 *   renderForm(reading.schema);
 * }
 * ```
 *
 * @param json - the parsed JSON
 * @returns the schema, or the reason it was refused
 * @category Fields
 */
export function readFieldSchema(json: unknown): FieldSchemaReading {
  try {
    return { schema: schemaFrom(json) };
  } catch (failure) {
    if (failure instanceof Refused) {
      return { error: `Invalid field schema: ${failure.message}` };
    }
    throw failure;
  }
}

/**
 * Writes a field schema in its stored JSON form, the form the server writes.
 *
 * @remarks
 * Attributes at their default are left out: `mandatory` and `readOnly` when false, `includedInExport` when true, empty
 * translations, options, fields and document types, and `presets` when there are none. Presets are written as a list.
 *
 * @param schema - the schema
 * @returns its JSON form
 * @category Fields
 */
export function writeFieldSchema(schema: FieldSchema): Record<string, unknown> {
  const json: Record<string, unknown> = { fields: schema.fields.map(writeField) };
  const presets = Object.values(schema.presets);
  if (presets.length > 0) {
    json.presets = presets.map(writeField);
  }
  return json;
}

/**
 * Returns a field with its preset applied, inside groups and list items too.
 *
 * @remarks
 * The field's own attributes win; the preset fills those the field leaves open. `mandatory` and `readOnly` hold if
 * either sets them and `includedInExport` only if both do. A preset the schema lacks, or one of another type, is
 * ignored, and {@link fieldPresetProblems} names it.
 *
 * @param schema - the schema whose presets apply
 * @param field - one of its fields
 * @returns the field as forms and checks use it
 * @category Fields
 */
export function resolveField(schema: FieldSchema, field: Field): Field {
  let merged = field;
  const preset = field.preset === undefined ? undefined : presetOf(schema, field.preset);
  if (preset !== undefined && sameType(preset.type, field.type)) {
    merged = {
      id: field.id,
      label: field.label,
      type: field.type,
      mandatory: field.mandatory || preset.mandatory,
      readOnly: field.readOnly || preset.readOnly,
      ...optional("unit", field.unit ?? preset.unit),
      ...optional("placeholder", field.placeholder ?? preset.placeholder),
      ...optional("defaultValue", field.defaultValue ?? preset.defaultValue),
      ...optional("min", field.min ?? preset.min),
      ...optional("max", field.max ?? preset.max),
      ...optional("pattern", field.pattern ?? preset.pattern),
      ...optional("maxLength", field.maxLength ?? preset.maxLength),
      includedInExport: field.includedInExport && preset.includedInExport,
    };
  }
  return { ...merged, type: resolveType(schema, merged.type) };
}

/**
 * Names the fields whose preset is missing from the schema or has another type, inside groups too.
 *
 * @param schema - the schema
 * @returns one sentence per problem, empty if every preset applies
 * @category Fields
 */
export function fieldPresetProblems(schema: FieldSchema): string[] {
  const problems: string[] = [];
  collectPresetProblems(schema, "", schema.fields, problems);
  return problems;
}

/**
 * Collects the preset problems of some fields.
 *
 * @param schema - the schema
 * @param path - the path of the fields' parent, empty at the top
 * @param fields - the fields
 * @param problems - receives the problems
 */
function collectPresetProblems(schema: FieldSchema, path: string, fields: readonly Field[], problems: string[]): void {
  for (const field of fields) {
    const at = path === "" ? field.id : `${path}.${field.id}`;
    if (field.preset !== undefined) {
      const preset = presetOf(schema, field.preset);
      if (preset === undefined) {
        problems.push(`The field ${at} names the preset ${field.preset}, which the schema lacks`);
      } else if (!sameType(preset.type, field.type)) {
        problems.push(`The field ${at} has another type than its preset ${preset.id}`);
      }
    }
    let type = field.type;
    while (type.item !== undefined) {
      type = type.item;
    }
    if (type.kind === "group") {
      collectPresetProblems(schema, at, type.fields, problems);
    }
  }
}

/**
 * Returns a type with the presets of the fields inside it applied.
 *
 * @param schema - the schema whose presets apply
 * @param type - the type
 * @returns the resolved type
 */
function resolveType(schema: FieldSchema, type: FieldType): FieldType {
  if (type.item !== undefined) {
    return { ...type, item: resolveType(schema, type.item) };
  }
  if (type.fields.length > 0) {
    return { ...type, fields: type.fields.map((field) => resolveField(schema, field)) };
  }
  return type;
}

/**
 * Returns a preset by id, never an inherited property.
 *
 * @param schema - the schema
 * @param id - the preset id
 * @returns the preset, or `undefined`
 */
function presetOf(schema: FieldSchema, id: string): Field | undefined {
  return Object.hasOwn(schema.presets, id) ? schema.presets[id] : undefined;
}

/**
 * Tells whether two types are equal in every part.
 *
 * @param a - one type
 * @param b - the other
 * @returns whether they are equal
 */
function sameType(a: FieldType, b: FieldType): boolean {
  return canonical(writeType(a)) === canonical(writeType(b));
}

/**
 * Writes a value as JSON with sorted object keys, so equal values give equal text.
 *
 * @param value - the value
 * @returns its canonical text
 */
function canonical(value: unknown): string {
  return JSON.stringify(value, (_key, inner: unknown) =>
    isObject(inner) ? Object.fromEntries(Object.entries(inner).sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0))) : inner,
  );
}

/**
 * Returns an object with one attribute, or none if the value is absent.
 *
 * @param name - the attribute
 * @param value - its value
 * @returns the object to spread
 */
function optional<K extends string, V>(name: K, value: V | undefined): Partial<Record<K, V>> {
  return value === undefined ? {} : ({ [name]: value } as Record<K, V>);
}

/**
 * Writes a field, leaving out attributes at their default.
 *
 * @param field - the field
 * @returns its JSON form
 */
function writeField(field: Field): Record<string, unknown> {
  const json: Record<string, unknown> = { id: field.id, label: writeText(field.label), type: writeType(field.type) };
  if (field.mandatory) {
    json.mandatory = true;
  }
  if (field.readOnly) {
    json.readOnly = true;
  }
  Object.assign(
    json,
    optional("unit", field.unit),
    optional("placeholder", field.placeholder === undefined ? undefined : writeText(field.placeholder)),
    optional("defaultValue", field.defaultValue === undefined ? undefined : structuredClone(field.defaultValue)),
    optional("min", field.min),
    optional("max", field.max),
    optional("pattern", field.pattern),
    optional("maxLength", field.maxLength),
  );
  if (!field.includedInExport) {
    json.includedInExport = false;
  }
  return Object.assign(json, optional("preset", field.preset));
}

/**
 * Writes a type with only the parts its kind uses.
 *
 * @param type - the type
 * @returns its JSON form
 */
function writeType(type: FieldType): Record<string, unknown> {
  const json: Record<string, unknown> = { kind: type.kind };
  if (type.options.length > 0) {
    json.options = [...type.options];
  }
  if (type.item !== undefined) {
    json.item = writeType(type.item);
  }
  if (type.fields.length > 0) {
    json.fields = type.fields.map(writeField);
  }
  if (type.documentTypes.length > 0) {
    json.documentTypes = [...type.documentTypes];
  }
  return Object.assign(json, optional("custom", type.custom));
}

/**
 * Writes a localized text, its translations sorted by tag as the server keeps them.
 *
 * @param text - the text
 * @returns its JSON form
 */
function writeText(text: FieldText): Record<string, unknown> {
  const tags = Object.keys(text.translations).sort((a, b) => (a < b ? -1 : a > b ? 1 : 0));
  if (tags.length === 0) {
    return { text: text.text };
  }
  return { text: text.text, translations: Object.fromEntries(tags.map((tag) => [tag, text.translations[tag]])) };
}

/**
 * Reads a schema.
 *
 * @param json - the JSON form
 * @returns the schema
 * @throws Refused if a rule fails
 */
function schemaFrom(json: unknown): FieldSchema {
  const node = object(json, "the schema");
  const fields = fieldsFrom(required(node, "fields", "the schema"), "fields", 0);
  uniqueIds(fields, "The schema has two fields with the id");
  const presets: Record<string, Field> = {};
  const presetsNode = attribute(node, "presets");
  if (presetsNode !== undefined) {
    for (const preset of fieldsFrom(presetsNode, "presets", 0)) {
      if (Object.hasOwn(presets, preset.id)) {
        throw new Refused(`The schema has two presets with the id ${preset.id}`);
      }
      if (preset.preset !== undefined) {
        throw new Refused(`The preset ${preset.id} names a preset itself`);
      }
      presets[preset.id] = preset;
    }
  }
  return { fields, presets };
}

/**
 * Reads a list of fields.
 *
 * @param json - the list
 * @param where - names it in a message
 * @param depth - how deep its types nest
 * @returns the fields
 * @throws Refused if a rule fails
 */
function fieldsFrom(json: unknown, where: string, depth: number): Field[] {
  if (!Array.isArray(json)) {
    throw new Refused(`${where} is not a list`);
  }
  return json.map((field: unknown, index) => fieldFrom(field, `${where}[${index}]`, depth));
}

/**
 * Reads a field.
 *
 * @param json - its JSON form
 * @param where - names it in a message
 * @param depth - how deep its type nests
 * @returns the field
 * @throws Refused if a rule fails
 */
function fieldFrom(json: unknown, where: string, depth: number): Field {
  const node = object(json, where);
  const id = text(required(node, "id", where), `${where}.id`);
  checkId(id, "field id");
  const at = `${where} (${id})`;
  const label = textFrom(required(node, "label", at), `${at}.label`);
  const type = typeFrom(required(node, "type", at), `${at}.type`, depth + 1);
  const placeholderNode = attribute(node, "placeholder");
  const defaultValue = attribute(node, "defaultValue");
  const min = numberAttribute(node, "min", at);
  const max = numberAttribute(node, "max", at);
  if (min !== undefined && max !== undefined && min > max) {
    throw new Refused(`The field ${id} has a least value above its greatest`);
  }
  const pattern = textAttribute(node, "pattern", at);
  if (pattern !== undefined && compiles(pattern) === undefined) {
    throw new Refused(`The pattern of the field ${id} does not compile`);
  }
  const maxLengthNode = attribute(node, "maxLength");
  if (
    maxLengthNode !== undefined &&
    (typeof maxLengthNode !== "number" || !Number.isInteger(maxLengthNode) || Math.abs(maxLengthNode) > MAX_INT)
  ) {
    throw new Refused(`${at}.maxLength is not a whole number`);
  }
  if (maxLengthNode !== undefined && maxLengthNode < 1) {
    throw new Refused(`The maximum length of the field ${id} is below one`);
  }
  const preset = textAttribute(node, "preset", at);
  if (preset !== undefined) {
    checkId(preset, "preset id");
  }
  return {
    id,
    label,
    type,
    mandatory: flag(node, "mandatory", false, at),
    readOnly: flag(node, "readOnly", false, at),
    ...optional("unit", textAttribute(node, "unit", at)),
    ...optional("placeholder", placeholderNode === undefined ? undefined : textFrom(placeholderNode, `${at}.placeholder`)),
    ...optional("defaultValue", defaultValue === undefined ? undefined : structuredClone(defaultValue)),
    ...optional("min", min),
    ...optional("max", max),
    ...optional("pattern", pattern),
    ...optional("maxLength", maxLengthNode),
    includedInExport: flag(node, "includedInExport", true, at),
    ...optional("preset", preset),
  };
}

/**
 * Reads a type.
 *
 * @param json - its JSON form
 * @param where - names it in a message
 * @param depth - how deep it nests
 * @returns the type
 * @throws Refused if a rule fails or the type nests too deep
 */
function typeFrom(json: unknown, where: string, depth: number): FieldType {
  if (depth > FIELD_TYPE_MAX_DEPTH) {
    throw new Refused(`${where} nests more than ${FIELD_TYPE_MAX_DEPTH} types deep`);
  }
  const node = object(json, where);
  const kindName = text(required(node, "kind", where), `${where}.kind`);
  const kind = KINDS.find((candidate) => candidate === kindName);
  if (kind === undefined) {
    throw new Refused(`${where}.kind "${kindName}" is not a kind of field`);
  }
  const options = texts(node, "options", where);
  const itemNode = attribute(node, "item");
  const item = itemNode === undefined ? undefined : typeFrom(itemNode, `${where}.item`, depth + 1);
  const fieldsNode = attribute(node, "fields");
  const fields = fieldsNode === undefined ? [] : fieldsFrom(fieldsNode, `${where}.fields`, depth);
  const documentTypes = texts(node, "documentTypes", where);
  const custom = textAttribute(node, "custom", where);
  const choice = kind === "choice" || kind === "flags";
  requirePart(choice === options.length > 0, kind, "options", choice);
  requirePart((kind === "list") === (item !== undefined), kind, "an item type", kind === "list");
  requirePart((kind === "group") === fields.length > 0, kind, "fields", kind === "group");
  requirePart((kind === "reference") === documentTypes.length > 0, kind, "document types", kind === "reference");
  requirePart((kind === "custom") === (custom !== undefined), kind, "a custom type id", kind === "custom");
  if (options.length > MAX_OPTIONS) {
    throw new Refused(`A ${kind} type has ${options.length} options; the maximum is ${MAX_OPTIONS}`);
  }
  distinct(options, "option");
  distinct(documentTypes, "document type");
  for (const option of options) {
    if (serverBlank(option) || option.length > MAX_NAME_LENGTH) {
      throw new Refused(`The option "${option}" is blank or longer than ${MAX_NAME_LENGTH} characters`);
    }
  }
  uniqueIds(fields, "The group has two fields with the id");
  if (custom !== undefined && (custom.length > MAX_NAME_LENGTH || !CUSTOM.test(custom))) {
    throw new Refused(`Invalid custom type id "${custom}": use the module id, a slash and a name`);
  }
  return {
    kind,
    options,
    ...optional("item", item),
    fields,
    documentTypes,
    ...optional("custom", custom),
  };
}

/**
 * Reads a localized text.
 *
 * @param json - its JSON form
 * @param where - names it in a message
 * @returns the text
 * @throws Refused if a rule fails
 */
function textFrom(json: unknown, where: string): FieldText {
  const node = object(json, where);
  const value = text(required(node, "text", where), `${where}.text`);
  checkText("The text", value);
  const translations: Record<string, string> = {};
  const translationsNode = attribute(node, "translations");
  const languages = new Map<string, string>();
  if (translationsNode !== undefined) {
    for (const [tag, translated] of Object.entries(object(translationsNode, `${where}.translations`))) {
      if (!isLanguageTag(tag)) {
        throw new Refused(`The translation tag "${tag}" is not a well-formed BCP 47 language tag`);
      }
      const translation = text(translated, `${where}.translations.${tag}`);
      checkText(`The translation for "${tag}"`, translation);
      const previous = languages.get(tag.toLowerCase());
      if (previous !== undefined) {
        throw new Refused(`The translations "${previous}" and "${tag}" are for the same language; keep one`);
      }
      languages.set(tag.toLowerCase(), tag);
      translations[tag] = translation;
    }
  }
  return { text: value, translations };
}

/**
 * Tells whether a text is a well-formed BCP 47 language tag.
 *
 * @param tag - the text
 * @returns whether it is one
 */
function isLanguageTag(tag: string): boolean {
  if (tag === "") {
    return false;
  }
  try {
    Intl.getCanonicalLocales(tag);
    return true;
  } catch {
    return false;
  }
}

/**
 * Tells whether a text is blank as the server judges labels and options: empty, or only characters it counts as white
 * space, which are the Unicode space separators except the non-breaking ones, the line and paragraph separators, and
 * the controls tab, line feed, vertical tab, form feed, carriage return and the four information separators.
 *
 * @param value - the text
 * @returns whether it is blank
 */
function serverBlank(value: string): boolean {
  for (let index = 0; index < value.length; index++) {
    const code = value.charCodeAt(index);
    const control = (code >= 0x09 && code <= 0x0d) || (code >= 0x1c && code <= 0x20);
    const separator =
      code === 0x1680 ||
      (code >= 0x2000 && code <= 0x200a && code !== 0x2007) ||
      code === 0x2028 ||
      code === 0x2029 ||
      code === 0x205f ||
      code === 0x3000;
    if (!control && !separator) {
      return false;
    }
  }
  return true;
}

/**
 * Tells whether a UTF-16 code unit is a control character, which labels and translations never contain.
 *
 * @param code - the code unit
 * @returns whether it is one
 */
function isControl(code: number): boolean {
  return code <= 0x1f || (code >= 0x7f && code <= 0x9f);
}

/**
 * Fails unless a label, placeholder or translation is a non-blank line of at most 200 characters.
 *
 * @param what - names the text in a message
 * @param value - the text
 * @throws Refused if it breaks a rule
 */
function checkText(what: string, value: string): void {
  if (serverBlank(value)) {
    throw new Refused(`${what} is blank`);
  }
  if (value.length > MAX_TEXT_LENGTH) {
    throw new Refused(`${what} is ${value.length} characters long, the maximum is ${MAX_TEXT_LENGTH}`);
  }
  if ([...value].some((character) => isControl(character.charCodeAt(0)))) {
    throw new Refused(`${what} contains a control character such as a line break`);
  }
}

/**
 * Fails unless an id has the form of a field id.
 *
 * @param id - the id
 * @param what - what it names
 * @throws Refused if it breaks the rules
 */
function checkId(id: string, what: string): void {
  if (id.length > MAX_ID_LENGTH || !ID.test(id)) {
    throw new Refused(`Invalid ${what} "${id}"`);
  }
}

/**
 * Fails if two fields share an id.
 *
 * @param fields - the fields
 * @param message - the message, completed by the id
 * @throws Refused if an id repeats
 */
function uniqueIds(fields: readonly Field[], message: string): void {
  const ids = new Set<string>();
  for (const field of fields) {
    if (ids.has(field.id)) {
      throw new Refused(`${message} ${field.id}`);
    }
    ids.add(field.id);
  }
}

/**
 * Fails if a list repeats a value.
 *
 * @param values - the values
 * @param what - what a value is
 * @throws Refused if a value repeats
 */
function distinct(values: readonly string[], what: string): void {
  if (new Set(values).size !== values.length) {
    throw new Refused(`A ${what} is listed twice`);
  }
}

/**
 * Fails if a part of a type is set without being used, or missing while needed.
 *
 * @param consistent - whether presence and need agree
 * @param kind - the kind
 * @param what - the part
 * @param needed - whether the kind needs it
 * @throws Refused if they disagree
 */
function requirePart(consistent: boolean, kind: FieldKind, what: string, needed: boolean): void {
  if (!consistent) {
    throw new Refused(needed ? `A ${kind} type needs ${what}` : `A ${kind} type has no ${what}`);
  }
}

/**
 * Compiles a pattern as the value check uses it: the whole text must match.
 *
 * @param pattern - the regular expression
 * @returns the compiled expression, or `undefined` if it compiles neither with nor without Unicode mode
 */
export function compiles(pattern: string): RegExp | undefined {
  for (const flags of ["u", ""]) {
    try {
      return new RegExp(`^(?:${pattern})$`, flags);
    } catch {
      // Try the next dialect.
    }
  }
  return undefined;
}

/**
 * Tells whether a value is a JSON object.
 *
 * @param value - the value
 * @returns whether it is a non-null, non-array object
 */
export function isObject(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * Returns a value as an object.
 *
 * @param value - the value
 * @param where - names it in a message
 * @returns the object
 * @throws Refused if it is none
 */
function object(value: unknown, where: string): Record<string, unknown> {
  if (!isObject(value)) {
    throw new Refused(`${where} is not an object`);
  }
  return value;
}

/**
 * Returns an attribute that may be absent; `null` counts as absent.
 *
 * @param node - the object
 * @param name - the attribute
 * @returns its value, or `undefined`
 */
function attribute(node: Record<string, unknown>, name: string): unknown {
  const value = Object.hasOwn(node, name) ? node[name] : undefined;
  return value === null ? undefined : value;
}

/**
 * Returns an attribute that must be there.
 *
 * @param node - the object
 * @param name - the attribute
 * @param where - names the object in a message
 * @returns its value
 * @throws Refused if it is absent
 */
function required(node: Record<string, unknown>, name: string, where: string): unknown {
  const value = attribute(node, name);
  if (value === undefined) {
    throw new Refused(`${where} has no ${name}`);
  }
  return value;
}

/**
 * Returns a value as a string.
 *
 * @param value - the value
 * @param where - names it in a message
 * @returns the string
 * @throws Refused if it is none
 */
function text(value: unknown, where: string): string {
  if (typeof value !== "string") {
    throw new Refused(`${where} is not text`);
  }
  return value;
}

/**
 * Returns an optional string attribute.
 *
 * @param node - the object
 * @param name - the attribute
 * @param where - names the object in a message
 * @returns the string, or `undefined`
 * @throws Refused if it is there but no string
 */
function textAttribute(node: Record<string, unknown>, name: string, where: string): string | undefined {
  const value = attribute(node, name);
  return value === undefined ? undefined : text(value, `${where}.${name}`);
}

/**
 * Returns an optional list of strings.
 *
 * @param node - the object
 * @param name - the attribute
 * @param where - names the object in a message
 * @returns the strings, empty if absent
 * @throws Refused if it is there but no list of strings
 */
function texts(node: Record<string, unknown>, name: string, where: string): string[] {
  const value = attribute(node, name);
  if (value === undefined) {
    return [];
  }
  if (!Array.isArray(value)) {
    throw new Refused(`${where}.${name} is not a list`);
  }
  return value.map((entry: unknown, index) => text(entry, `${where}.${name}[${index}]`));
}

/**
 * Returns an optional number attribute.
 *
 * @param node - the object
 * @param name - the attribute
 * @param where - names the object in a message
 * @returns the number, or `undefined`
 * @throws Refused if it is there but no finite number
 */
function numberAttribute(node: Record<string, unknown>, name: string, where: string): number | undefined {
  const value = attribute(node, name);
  if (value === undefined) {
    return undefined;
  }
  if (typeof value !== "number" || !Number.isFinite(value)) {
    throw new Refused(`${where}.${name} is not a number`);
  }
  return value;
}

/**
 * Returns a boolean attribute.
 *
 * @param node - the object
 * @param name - the attribute
 * @param fallback - the value if absent
 * @param where - names the object in a message
 * @returns the flag
 * @throws Refused if it is there but no boolean
 */
function flag(node: Record<string, unknown>, name: string, fallback: boolean, where: string): boolean {
  const value = attribute(node, name);
  if (value === undefined) {
    return fallback;
  }
  if (typeof value !== "boolean") {
    throw new Refused(`${where}.${name} is not true or false`);
  }
  return value;
}
