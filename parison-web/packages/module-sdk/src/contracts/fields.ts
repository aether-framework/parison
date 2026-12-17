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
 * The shapes of field schemas: the typed fields a module declares for values that people fill in a form.
 *
 * @packageDocumentation
 */

/**
 * The kind of a field's value.
 *
 * @remarks
 * `text` and `multiline` hold a string, `int` a whole number, `float` any number, `bool` a boolean, `color` a string
 * `#rrggbb` or `#rrggbbaa`, `choice` one of the options, `flags` a list of distinct options, `list` a list of items, `group`
 * an object of fields, `file` an object `{ asset }`, `reference` an object `{ document }` and `custom` any value its
 * editor understands.
 *
 * @category Fields
 */
export type FieldKind =
  | "text"
  | "multiline"
  | "int"
  | "float"
  | "bool"
  | "color"
  | "choice"
  | "flags"
  | "list"
  | "group"
  | "file"
  | "reference"
  | "custom";

/**
 * A text a module writes once and may translate.
 *
 * @category Fields
 */
export interface FieldText {
  /** The module's own wording. */
  readonly text: string;
  /** The translations, by language tag. */
  readonly translations: Readonly<Record<string, string>>;
}

/**
 * The type of a field's value.
 *
 * @category Fields
 */
export interface FieldType {
  /** The kind of the value. */
  readonly kind: FieldKind;
  /** The options of a `choice` or `flags` field; empty for every other kind. */
  readonly options: readonly string[];
  /** The type of the items of a `list` field; absent for every other kind. */
  readonly item?: FieldType;
  /** The fields of a `group`; empty for every other kind. */
  readonly fields: readonly Field[];
  /** The ids of the document types a `reference` field may name, `<module>/<type>`; empty for every other kind. */
  readonly documentTypes: readonly string[];
  /** The id of a `custom` type, `<module>/<name>`; absent for every other kind. */
  readonly custom?: string;
}

/**
 * One field of a schema.
 *
 * @category Fields
 */
export interface Field {
  /** The key of the field's value in its object. */
  readonly id: string;
  /** The label people see. */
  readonly label: FieldText;
  /** The type of the value. */
  readonly type: FieldType;
  /** Whether the value must be present. */
  readonly mandatory: boolean;
  /** Whether people see the value but cannot change it. */
  readonly readOnly: boolean;
  /** The unit shown after a number, such as `px`. */
  readonly unit?: string;
  /** The hint shown in an empty input. */
  readonly placeholder?: FieldText;
  /** The value a new object starts with. */
  readonly defaultValue?: unknown;
  /** The smallest number allowed. */
  readonly min?: number;
  /** The largest number allowed. */
  readonly max?: number;
  /** A regular expression the whole text must match. */
  readonly pattern?: string;
  /** The most characters of a text. */
  readonly maxLength?: number;
  /** Whether the value goes into exports. */
  readonly includedInExport: boolean;
  /** The id of the preset the field takes its attributes from. */
  readonly preset?: string;
}

/**
 * The fields a module declares for one kind of object, with the presets fields may build on.
 *
 * @category Fields
 */
export interface FieldSchema {
  /** The fields in the order a form shows them. */
  readonly fields: readonly Field[];
  /** The presets, by id. */
  readonly presets: Readonly<Record<string, Field>>;
}

/**
 * One value that does not fit its schema: where, a stable code for the program and a message for people.
 *
 * @category Fields
 */
export interface FieldViolation {
  /** The path of the value, such as `stats[0].hp`; empty for the object as a whole. */
  readonly path: string;
  /**
   * What is wrong, as a stable code: one of the field violation codes the SDK exports (`type`, `required`, `min`,
   * `option`, …) or a custom type's own code.
   */
  readonly code: string;
  /** What is wrong with it, in English. */
  readonly message: string;
}
