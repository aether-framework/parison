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
 * Editing a field schema: adding, ordering, changing and removing fields, and keeping presets. Every edit returns a
 * new schema and leaves the input as it is; no edit ever touches stored values.
 *
 * @packageDocumentation
 */

import type { Field, FieldKind, FieldSchema, FieldType } from "../../contracts/fields.ts";
import { readFieldSchema, resolveField, writeFieldSchema } from "../model/schema.ts";

/** The longest id a field may have. */
const MAX_ID_LENGTH = 48;

/** Letters a decomposition does not reduce to plain ones. */
const SPELLED: Readonly<Record<string, string>> = { ß: "ss", æ: "ae", œ: "oe", ø: "o", đ: "d", ł: "l", þ: "th" };

/**
 * Returns a schema without fields and presets.
 *
 * @returns the empty schema
 * @category Fields
 */
export function emptyFieldSchema(): FieldSchema {
  return { fields: [], presets: {} };
}

/**
 * Makes the id of a new field from its label, unlike every id already taken.
 *
 * @remarks
 * The id is what values are stored under, so it is made once and never changes, even when the label does. It uses
 * lower-case letters, digits and underscores and starts with a letter: `Voice actor` gives `voice_actor`, a second
 * one `voice_actor_2`; a label without Latin letters, such as `好きな色`, gives `field`.
 *
 * @param label - the label
 * @param taken - the ids already in use among the field's siblings and the presets
 * @returns the id
 * @category Fields
 */
export function fieldIdFor(label: string, taken: Iterable<string>): string {
  const used = new Set(taken);
  let base = [...label.normalize("NFKD").toLowerCase()]
    .map((character) => SPELLED[character] ?? character)
    .join("")
    .replace(/\p{M}/gu, "")
    .replace(/[^a-z0-9]+/g, "_")
    .replace(/^_+|_+$/g, "");
  if (base === "") {
    base = "field";
  } else if (!/^[a-z]/.test(base)) {
    base = `field_${base}`;
  }
  base = base.slice(0, MAX_ID_LENGTH - 4).replace(/_+$/, "");
  if (!used.has(base)) {
    return base;
  }
  for (let number = 2; ; number += 1) {
    const candidate = `${base}_${String(number)}`;
    if (!used.has(candidate)) {
      return candidate;
    }
  }
}

/**
 * Returns a type of a kind with nothing chosen yet: no options, a text item for a list, no member fields.
 *
 * @param kind - the kind
 * @returns the type
 * @category Fields
 */
export function fieldTypeOf(kind: FieldKind): FieldType {
  return {
    kind,
    options: [],
    fields: [],
    documentTypes: [],
    ...(kind === "list" ? { item: fieldTypeOf("text") } : {}),
  };
}

/**
 * Makes a field with a label and a kind and every attribute at its default: optional, editable, included in export.
 *
 * @param id - the id, see {@link fieldIdFor}
 * @param label - the label in the team's language
 * @param kind - the kind
 * @returns the field
 * @category Fields
 */
export function newField(id: string, label: string, kind: FieldKind): Field {
  return { id, label: { text: label, translations: {} }, type: fieldTypeOf(kind), mandatory: false, readOnly: false, includedInExport: true };
}

/**
 * Gives a field another kind and keeps everything else about it.
 *
 * @remarks
 * Attributes the new kind does not use (a unit on a text, a pattern on a number) stay and come back into use when the
 * kind changes back. Options move between `choice` and `flags`; a list gets a text item, a group no members yet. The
 * values stored under the field are not touched: those that do not fit the new kind stay and are shown for a person
 * to decide about.
 *
 * @param field - the field
 * @param kind - the new kind
 * @returns the changed field
 * @category Fields
 */
export function changeFieldKind(field: Field, kind: FieldKind): Field {
  if (field.type.kind === kind) {
    return field;
  }
  const choices = (kind === "choice" || kind === "flags") && (field.type.kind === "choice" || field.type.kind === "flags");
  return { ...field, type: { ...fieldTypeOf(kind), ...(choices ? { options: field.type.options } : {}) } };
}

/**
 * Adds a field at the end.
 *
 * @param schema - the schema
 * @param field - the new field
 * @returns the changed schema
 * @throws Error if a field with the id exists already
 * @category Fields
 */
export function addField(schema: FieldSchema, field: Field): FieldSchema {
  if (schema.fields.some((each) => each.id === field.id)) {
    throw new Error(`A field with the id ${field.id} exists already`);
  }
  return { ...schema, fields: [...schema.fields, field] };
}

/**
 * Replaces a field with a changed version of itself.
 *
 * @param schema - the schema
 * @param id - the field's id
 * @param field - the changed field, with the same id
 * @returns the changed schema
 * @throws Error if no field has the id, or the changed field has another id
 * @category Fields
 */
export function replaceField(schema: FieldSchema, id: string, field: Field): FieldSchema {
  if (field.id !== id) {
    throw new Error(`A field keeps its id: ${id} cannot become ${field.id}`);
  }
  const index = indexOf(schema, id);
  const fields = [...schema.fields];
  fields[index] = field;
  return { ...schema, fields };
}

/**
 * Removes a field from the schema. The values stored under it stay with each document; forms list them as values
 * without a field.
 *
 * @param schema - the schema
 * @param id - the field's id
 * @returns the changed schema
 * @throws Error if no field has the id
 * @category Fields
 */
export function removeField(schema: FieldSchema, id: string): FieldSchema {
  indexOf(schema, id);
  return { ...schema, fields: schema.fields.filter((field) => field.id !== id) };
}

/**
 * Moves a field to another position; a position past the end moves it to the end.
 *
 * @param schema - the schema
 * @param id - the field's id
 * @param to - the new index, counted in the list without the field
 * @returns the changed schema
 * @throws Error if no field has the id
 * @category Fields
 */
export function moveField(schema: FieldSchema, id: string, to: number): FieldSchema {
  const index = indexOf(schema, id);
  const fields = [...schema.fields];
  const [field] = fields.splice(index, 1);
  fields.splice(Math.max(0, Math.min(to, fields.length)), 0, field as Field);
  return { ...schema, fields };
}

/**
 * Keeps a field as a preset other fields can start from.
 *
 * @param schema - the schema
 * @param preset - the preset; its id names it, and it names no preset itself
 * @returns the changed schema
 * @throws Error if a preset with the id exists already
 * @category Fields
 */
export function savePreset(schema: FieldSchema, preset: Field): FieldSchema {
  if (Object.hasOwn(schema.presets, preset.id)) {
    throw new Error(`A preset with the id ${preset.id} exists already`);
  }
  const own: Field = { ...preset };
  Reflect.deleteProperty(own, "preset");
  return { ...schema, presets: { ...schema.presets, [preset.id]: own } };
}

/**
 * Adds a field that starts from a preset: of the preset's type, with the preset's attributes until the field sets
 * its own.
 *
 * @param schema - the schema
 * @param presetId - the preset's id
 * @param label - the new field's label
 * @returns the changed schema
 * @throws Error if the schema has no such preset
 * @category Fields
 */
export function addFieldFromPreset(schema: FieldSchema, presetId: string, label: string): FieldSchema {
  const preset = schema.presets[presetId];
  if (preset === undefined) {
    throw new Error(`The schema has no preset ${presetId}`);
  }
  const id = fieldIdFor(label, schema.fields.map((field) => field.id));
  return addField(schema, { ...newField(id, label, preset.type.kind), type: preset.type, preset: presetId });
}

/**
 * Removes a preset; the fields that used it keep what it gave them as their own attributes.
 *
 * @param schema - the schema
 * @param presetId - the preset's id
 * @returns the changed schema
 * @throws Error if the schema has no such preset
 * @category Fields
 */
export function removePreset(schema: FieldSchema, presetId: string): FieldSchema {
  if (!Object.hasOwn(schema.presets, presetId)) {
    throw new Error(`The schema has no preset ${presetId}`);
  }
  const presets = Object.fromEntries(Object.entries(schema.presets).filter(([id]) => id !== presetId));

  /**
   * Inlines the preset into fields that use it, inside groups and list items too.
   *
   * @param fields - the fields
   * @returns the fields without the preset
   */
  function inline(fields: readonly Field[]): readonly Field[] {
    return fields.map((field) => {
      // The resolved field also resolves the presets of its members; only its own attributes are taken from it, and
      // the members are inlined one by one, so fields that use other presets keep them.
      const own = field.preset === presetId ? withoutPreset(resolveField(schema, field)) : field;
      return { ...own, type: inlineType(field.type) };
    });
  }

  /**
   * Inlines the preset in the members of a type.
   *
   * @param type - the type
   * @returns the type without the preset
   */
  function inlineType(type: FieldType): FieldType {
    return {
      ...type,
      fields: inline(type.fields),
      ...(type.item === undefined ? {} : { item: inlineType(type.item) }),
    };
  }

  return { fields: inline(schema.fields), presets };
}

/**
 * Tells why a schema cannot be stored, by reading back what would be stored.
 *
 * @param schema - the schema
 * @returns the reason in English, or `undefined` if it can be stored
 * @category Fields
 */
export function fieldSchemaProblem(schema: FieldSchema): string | undefined {
  return readFieldSchema(writeFieldSchema(schema)).error;
}

/**
 * Finds the index of a field.
 *
 * @param schema - the schema
 * @param id - the id
 * @returns the index
 * @throws Error if no field has the id
 */
function indexOf(schema: FieldSchema, id: string): number {
  const index = schema.fields.findIndex((field) => field.id === id);
  if (index < 0) {
    throw new Error(`The schema has no field ${id}`);
  }
  return index;
}

/**
 * Returns a field without its preset.
 *
 * @param field - the field
 * @returns the field without `preset`
 */
function withoutPreset(field: Field): Field {
  const own: Field = { ...field };
  Reflect.deleteProperty(own, "preset");
  return own;
}
