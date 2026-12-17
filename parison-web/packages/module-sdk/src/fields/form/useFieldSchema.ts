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
 * Reading a stored field schema in a view.
 *
 * @packageDocumentation
 */

import { useMemo } from "react";

import type { FieldSchema, FieldText } from "../../contracts/fields.ts";
import { fieldPresetProblems, readFieldSchema } from "../model/schema.ts";

/**
 * A stored field schema as a view uses it.
 *
 * @category Fields
 */
export interface FieldSchemaView {
  /** The schema; an empty one when nothing is stored yet, `undefined` when the stored one was refused. */
  readonly schema: FieldSchema | undefined;
  /** Why the stored schema was refused, in English; `undefined` when it was read. */
  readonly error: string | undefined;
  /** Fields whose preset is missing or of another type; they are used without it. */
  readonly presetProblems: readonly string[];
}

/** The schema of a team that has not defined any field. */
const EMPTY: FieldSchema = Object.freeze({ fields: Object.freeze([]), presets: Object.freeze({}) });

/**
 * Reads a stored field schema, once per stored value.
 *
 * @remarks
 * `undefined` and `null` give the empty schema, so a team that has not defined fields yet sees an empty form and the
 * schema editor's first "Add a field". The result is the same object while `stored` is the same.
 *
 * @example
 * ```tsx
 * const { schema, error } = useFieldSchema(settings.fields);
 * if (schema === undefined) return <ErrorMessage>{error}</ErrorMessage>;
 * return <FieldForm schema={schema} values={character.fields} onChange={store} />;
 * ```
 *
 * @param stored - the stored JSON form of the schema
 * @returns the schema, or why it was refused
 * @category Fields
 */
export function useFieldSchema(stored: unknown): FieldSchemaView {
  return useMemo(() => {
    if (stored === undefined || stored === null) {
      return { schema: EMPTY, error: undefined, presetProblems: [] };
    }
    const reading = readFieldSchema(stored);
    if (reading.schema === undefined) {
      return { schema: undefined, error: reading.error, presetProblems: [] };
    }
    return { schema: reading.schema, error: undefined, presetProblems: fieldPresetProblems(reading.schema) };
  }, [stored]);
}

/**
 * Returns a field text in a language: its translation for the language or the language's base, else its text.
 *
 * @example
 * ```ts
 * fieldTextIn({ text: "Voice actor", translations: { de: "Sprecher" } }, "de-AT"); // "Sprecher"
 * ```
 *
 * @param text - the text with its translations
 * @param language - a BCP 47 tag
 * @returns the text to show
 * @category Fields
 */
export function fieldTextIn(text: FieldText, language: string): string {
  const exact = text.translations[language];
  if (exact !== undefined) {
    return exact;
  }
  const base = language.split("-")[0] ?? language;
  return text.translations[base] ?? text.text;
}
