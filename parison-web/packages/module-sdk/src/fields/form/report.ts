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
 * The verdicts a form shows: every violation by place, which values no longer fit their field, and which values have
 * no field.
 *
 * @packageDocumentation
 */

import type { FieldSchema, FieldViolation } from "../../contracts/fields.ts";
import { checkFieldValues, type CustomFieldCheck } from "../model/check.ts";
import { fieldPathText, type FieldPath } from "./paths.ts";

/**
 * The verdicts on an object of values, as a form asks for them by place.
 *
 * @category Fields
 */
export interface FieldFormReport {
  /** Every violation, in the order the check found them. */
  readonly violations: readonly FieldViolation[];
  /** The top-level keys that hold a value but name no field of the schema, such as a field that was removed. */
  readonly unknown: readonly string[];
  /**
   * The violations of the value at exactly a place.
   *
   * @param path - the place
   * @returns its violations, empty if it fits
   */
  at(path: FieldPath): readonly FieldViolation[];
  /**
   * Tells whether the value at a place no longer fits its field: it has another type, is not one of the options, or
   * holds a line break where one line is expected. Such a value stays as it is until a person decides about it; a
   * form never shows it in a control that would change it.
   *
   * @param path - the place
   * @returns whether it does not fit
   */
  misfit(path: FieldPath): boolean;
  /**
   * The indexes of the items below a place that do not fit, such as flags that are no option any more.
   *
   * @param path - the place of the list
   * @returns the indexes, ascending
   */
  misfitItems(path: FieldPath): readonly number[];
}

/** The codes that mean a value does not fit its field's type. */
const MISFIT_CODES: ReadonlySet<string> = new Set(["type", "option", "one-line", "repeated"]);

/** An item index at the end of a path text. */
const ITEM = /\[(\d+)\]$/;

/**
 * Checks values for a form and indexes the verdicts by place.
 *
 * @remarks
 * Uses {@link checkFieldValues}, so the verdicts are the server's; the values are never changed.
 *
 * @example
 * ```ts
 * const report = checkFieldForm(schema, values);
 * if (report.misfit(["color"])) {
 *   // show the stored value with "keep", "replace" and "discard"
 * }
 * ```
 *
 * @param schema - the schema
 * @param values - the object of values
 * @param customTypes - the checks of custom types by id
 * @returns the report
 * @category Fields
 */
export function checkFieldForm(schema: FieldSchema, values: unknown, customTypes?: ReadonlyMap<string, CustomFieldCheck>): FieldFormReport {
  const violations = checkFieldValues(schema, values, customTypes);
  const byPath = new Map<string, FieldViolation[]>();
  for (const violation of violations) {
    const list = byPath.get(violation.path);
    if (list === undefined) {
      byPath.set(violation.path, [violation]);
    } else {
      list.push(violation);
    }
  }
  const known = new Set(schema.fields.map((field) => field.id));
  const unknown = typeof values === "object" && values !== null && !Array.isArray(values) ? Object.keys(values).filter((key) => !known.has(key)) : [];
  return {
    violations,
    unknown,
    at: (path) => byPath.get(fieldPathText(path)) ?? [],
    misfit: (path) => (byPath.get(fieldPathText(path)) ?? []).some((violation) => MISFIT_CODES.has(violation.code)),
    misfitItems: (path) => {
      const prefix = fieldPathText(path);
      const indexes = new Set<number>();
      for (const violation of violations) {
        if (violation.path.startsWith(`${prefix}[`) && MISFIT_CODES.has(violation.code)) {
          const match = ITEM.exec(violation.path);
          if (match !== null && violation.path === `${prefix}[${match[1] ?? ""}]`) {
            indexes.add(Number(match[1]));
          }
        }
      }
      return [...indexes].sort((left, right) => left - right);
    },
  };
}
