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
 * Checking values against a field schema, with the same verdicts as the server: problems are reported, values are
 * never converted or changed.
 *
 * @packageDocumentation
 */

import type { Field, FieldSchema, FieldType, FieldViolation } from "../../contracts/fields.ts";
import { compiles, isObject, resolveField } from "./schema.ts";

/**
 * The stable codes of field violations, the same on the server and in the browser.
 *
 * @remarks
 * `type` - the value has the wrong JSON type or form; `required` - a mandatory value is missing, blank or an empty
 * list; `one-line` - a one-line text holds a line break; `max-length` - a text is too long; `pattern` - a text does
 * not match the pattern; `min` and `max` - a number is out of bounds; `option` - a text is not one of the options;
 * `repeated` - a flag is listed twice; `max-items` - a list has too many items; `empty-item` - a list item is `null`;
 * `unknown-field` - a value has no field in the schema; `custom-failed` - a custom type could not check its value.
 * A custom type may report codes of its own.
 *
 * @category Fields
 */
export const FIELD_VIOLATION_CODES = {
  type: "type",
  required: "required",
  oneLine: "one-line",
  maxLength: "max-length",
  pattern: "pattern",
  min: "min",
  max: "max",
  option: "option",
  repeated: "repeated",
  maxItems: "max-items",
  emptyItem: "empty-item",
  unknownField: "unknown-field",
  customFailed: "custom-failed",
} as const;

/**
 * The check of a custom field type in the browser.
 *
 * @remarks
 * It receives a copy of the value, never `null`, and returns its violations with paths relative to the value (empty
 * for the value itself, `term` for an attribute, `[0]` for an item). A check that throws or returns no list is
 * reported as `custom-failed`.
 *
 * @param value - a copy of the value
 * @returns the violations, empty if the value fits
 * @category Fields
 */
export type CustomFieldCheck = (value: unknown) => readonly FieldViolation[];

/** The largest whole number both the server and the browser hold exactly. */
const MAX_SAFE = Number.MAX_SAFE_INTEGER;

/** The form of a color. */
const COLOR = /^#(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$/;

/** A text that is empty or only white space. */
const BLANK = /^\p{White_Space}*$/u;

/**
 * Checks values against a schema and reports every problem; it never changes the values.
 *
 * @remarks
 * Presets are applied first. A missing or `null` value is fine unless the field is mandatory; a value whose key is no
 * field is reported as `unknown-field`. Inside lists only the item's type counts; the field's own constraints (bounds,
 * length, pattern) apply to the field's value, and to a list its maximum number of items. A custom type the caller
 * does not know accepts any value. The verdicts match the server's, so a form can show what saving would report.
 *
 * @example
 * ```ts
 * const problems = checkFieldValues(schema, { name: "Mira", level: 120 });
 * // [{ path: "level", code: "max", message: "At most 99" }]
 * ```
 *
 * @param schema - the schema
 * @param values - the values, an object of fields
 * @param customTypes - the checks of custom types by id, such as `core.world/condition`
 * @returns the violations, empty if the values fit
 * @category Fields
 */
export function checkFieldValues(
  schema: FieldSchema,
  values: unknown,
  customTypes: ReadonlyMap<string, CustomFieldCheck> = new Map(),
): FieldViolation[] {
  const violations: FieldViolation[] = [];
  const patterns = new Map<string, RegExp | undefined>();

  /**
   * Records a violation.
   *
   * @param path - where
   * @param code - what
   * @param message - the message
   */
  function report(path: string, code: string, message: string): void {
    violations.push({ path, code, message });
  }

  /**
   * Checks an object of fields.
   *
   * @param path - the object's path, empty at the top
   * @param fields - its fields
   * @param value - the object
   */
  function objectOf(path: string, fields: readonly Field[], value: unknown): void {
    if (!isObject(value)) {
      report(path, "type", "Expected an object of fields");
      return;
    }
    const known = new Set<string>();
    for (const declared of fields) {
      const field = resolveField(schema, declared);
      known.add(field.id);
      const at = path === "" ? field.id : `${path}.${field.id}`;
      const inner = Object.hasOwn(value, field.id) ? value[field.id] : undefined;
      if (inner === undefined || inner === null) {
        if (field.mandatory) {
          report(at, "required", "A value is required");
        }
        continue;
      }
      check(at, field, field.type, false, inner);
    }
    for (const name of Object.keys(value)) {
      if (!known.has(name)) {
        report(path === "" ? name : `${path}.${name}`, "unknown-field", "Not a field of the schema");
      }
    }
  }

  /**
   * Checks one value.
   *
   * @param at - its path
   * @param field - the field it belongs to
   * @param type - its type
   * @param item - whether it is a list item, to which the field's own constraints do not apply
   * @param value - the value, not `null`
   */
  function check(at: string, field: Field, type: FieldType, item: boolean, value: unknown): void {
    const options = `Expected one of ${type.options.join(", ")}`;
    switch (type.kind) {
      case "text":
      case "multiline":
        textOf(at, field, type, item, value);
        return;
      case "int":
        if (typeof value !== "number" || !Number.isInteger(value) || Math.abs(value) > MAX_SAFE) {
          report(at, "type", "Expected a whole number");
        } else {
          bounds(at, field, item, value);
        }
        return;
      case "float":
        if (typeof value !== "number" || !Number.isFinite(value)) {
          report(at, "type", "Expected a number");
        } else {
          bounds(at, field, item, value);
        }
        return;
      case "bool":
        if (typeof value !== "boolean") {
          report(at, "type", "Expected yes or no");
        }
        return;
      case "color":
        if (typeof value !== "string" || !COLOR.test(value)) {
          report(at, "type", "Expected a color such as #a0c4ff");
        }
        return;
      case "choice":
        if (typeof value !== "string") {
          report(at, "type", options);
        } else if (!type.options.includes(value)) {
          report(at, "option", options);
        }
        return;
      case "flags":
        flagsOf(at, field, type, item, value, options);
        return;
      case "list":
        listOf(at, field, type, item, value);
        return;
      case "group":
        objectOf(at, type.fields, value);
        return;
      case "file":
        if (!isObject(value) || typeof attribute(value, "asset") !== "string") {
          report(at, "type", "Expected a file");
        }
        return;
      case "reference": {
        const document = isObject(value) ? attribute(value, "document") : undefined;
        if (typeof document !== "string" || BLANK.test(document)) {
          report(at, "type", "Expected a document");
        }
        return;
      }
      case "custom":
        customOf(at, type.custom ?? "", value);
        return;
    }
  }

  /**
   * Checks a text.
   *
   * @param at - its path
   * @param field - its field
   * @param type - its type
   * @param item - whether it is a list item
   * @param value - the value
   */
  function textOf(at: string, field: Field, type: FieldType, item: boolean, value: unknown): void {
    if (typeof value !== "string") {
      report(at, "type", "Expected text");
      return;
    }
    if (type.kind === "text" && (value.includes("\n") || value.includes("\r"))) {
      report(at, "one-line", "Expected one line of text");
    }
    if (item) {
      return;
    }
    if (field.mandatory && BLANK.test(value)) {
      report(at, "required", "A value is required");
    }
    if (field.maxLength !== undefined && value.length > field.maxLength) {
      report(at, "max-length", `At most ${field.maxLength} characters`);
    }
    if (field.pattern !== undefined && value !== "") {
      if (!patterns.has(field.pattern)) {
        patterns.set(field.pattern, compiles(field.pattern));
      }
      const pattern = patterns.get(field.pattern);
      if (pattern !== undefined && !pattern.test(value)) {
        report(at, "pattern", "Does not match the required pattern");
      }
    }
  }

  /**
   * Checks a list of flags.
   *
   * @param at - its path
   * @param field - its field
   * @param type - its type
   * @param item - whether it is a list item
   * @param value - the value
   * @param options - the message naming the options
   */
  function flagsOf(at: string, field: Field, type: FieldType, item: boolean, value: unknown, options: string): void {
    if (!Array.isArray(value)) {
      report(at, "type", "Expected a list of options");
      return;
    }
    const seen = new Set<string>();
    value.forEach((flag: unknown, index) => {
      if (typeof flag !== "string" || !type.options.includes(flag)) {
        report(`${at}[${index}]`, typeof flag === "string" ? "option" : "type", options);
      } else if (seen.has(flag)) {
        report(`${at}[${index}]`, "repeated", "Listed twice");
      } else {
        seen.add(flag);
      }
    });
    count(at, field, item, value.length);
  }

  /**
   * Checks a list.
   *
   * @param at - its path
   * @param field - its field
   * @param type - its type
   * @param item - whether it is itself a list item
   * @param value - the value
   */
  function listOf(at: string, field: Field, type: FieldType, item: boolean, value: unknown): void {
    if (!Array.isArray(value)) {
      report(at, "type", "Expected a list");
      return;
    }
    value.forEach((entry: unknown, index) => {
      if (entry === null) {
        report(`${at}[${index}]`, "empty-item", "An item is empty");
      } else if (type.item !== undefined) {
        check(`${at}[${index}]`, field, type.item, true, entry);
      }
    });
    count(at, field, item, value.length);
  }

  /**
   * Checks a value of a custom type with the caller's check, if it has one.
   *
   * @param at - its path
   * @param id - the custom type id
   * @param value - the value
   */
  function customOf(at: string, id: string, value: unknown): void {
    const custom = customTypes.get(id);
    if (custom === undefined) {
      return;
    }
    let found: unknown;
    try {
      found = custom(structuredClone(value));
    } catch {
      found = undefined;
    }
    if (!Array.isArray(found) || found.some((violation: unknown) => !isViolation(violation))) {
      report(at, "custom-failed", `The type ${id} could not check the value`);
      return;
    }
    for (const violation of found as FieldViolation[]) {
      violations.push({ ...violation, path: below(at, violation.path) });
    }
  }

  /**
   * Checks a number against the field's bounds.
   *
   * @param at - its path
   * @param field - its field
   * @param item - whether it is a list item
   * @param value - the number
   */
  function bounds(at: string, field: Field, item: boolean, value: number): void {
    if (item) {
      return;
    }
    if (field.min !== undefined && value < field.min) {
      report(at, "min", `At least ${plain(field.min)}`);
    }
    if (field.max !== undefined && value > field.max) {
      report(at, "max", `At most ${plain(field.max)}`);
    }
  }

  /**
   * Checks the number of items of a list.
   *
   * @param at - its path
   * @param field - its field
   * @param item - whether it is itself a list item
   * @param size - the number of items
   */
  function count(at: string, field: Field, item: boolean, size: number): void {
    if (item) {
      return;
    }
    if (field.maxLength !== undefined && size > field.maxLength) {
      report(at, "max-items", `At most ${field.maxLength} items`);
    }
    if (field.mandatory && size === 0) {
      report(at, "required", "A value is required");
    }
  }

  objectOf("", schema.fields, values);
  return violations;
}

/**
 * Returns an own attribute of an object.
 *
 * @param value - the object
 * @param name - the attribute
 * @returns its value, or `undefined`
 */
function attribute(value: Record<string, unknown>, name: string): unknown {
  return Object.hasOwn(value, name) ? value[name] : undefined;
}

/**
 * Tells whether a custom check returned a well-formed violation.
 *
 * @param value - one entry of its answer
 * @returns whether it has a path, a code and a message
 */
function isViolation(value: unknown): value is FieldViolation {
  return (
    isObject(value) &&
    typeof value.path === "string" &&
    typeof value.code === "string" &&
    typeof value.message === "string"
  );
}

/**
 * Places a relative path below a value's path.
 *
 * @param prefix - the value's path
 * @param path - the relative path
 * @returns the joined path
 */
function below(prefix: string, path: string): string {
  if (path === "") {
    return prefix;
  }
  if (prefix === "" || path.startsWith("[")) {
    return prefix + path;
  }
  return `${prefix}.${path}`;
}

/**
 * Writes a bound for a message, a whole number without a fraction.
 *
 * @param value - the bound
 * @returns its text
 */
function plain(value: number): string {
  return String(value);
}
