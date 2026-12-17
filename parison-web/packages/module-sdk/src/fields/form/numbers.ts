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
 * Reading numbers people type, by their literal form only.
 *
 * @packageDocumentation
 */

/**
 * What a typed number gave: its value, or why it is none.
 *
 * @remarks
 * `whole` - a whole number was expected; `number` - the text is no number; `range` - the number is too large to hold
 * exactly (whole numbers) or at all.
 *
 * @category Fields
 */
export type ParsedFieldNumber = { readonly value: number; readonly problem?: undefined } | { readonly problem: "whole" | "number" | "range"; readonly value?: undefined };

/** A whole number as people write it. */
const WHOLE = /^[-+]?\d+$/;

/** A decimal number as people write it, with an optional exponent. */
const DECIMAL = /^[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?$/;

/**
 * Reads the text of a number field.
 *
 * @remarks
 * Only the literal forms count: `12` for a whole number, `1.5`, `.5` or `1e3` for a number. `12.0` is no whole
 * number and `1,5` no number; nothing is rounded or guessed. Surrounding white space is ignored.
 *
 * @param kind - `int` or `float`
 * @param text - the typed text
 * @returns the value or the problem, `undefined` for an empty text
 * @category Fields
 */
export function parseFieldNumber(kind: "int" | "float", text: string): ParsedFieldNumber | undefined {
  const trimmed = text.trim();
  if (trimmed === "") {
    return undefined;
  }
  if (kind === "int") {
    if (!WHOLE.test(trimmed)) {
      return { problem: "whole" };
    }
    const value = Number(trimmed);
    return Number.isSafeInteger(value) ? { value } : { problem: "range" };
  }
  if (!DECIMAL.test(trimmed)) {
    return { problem: "number" };
  }
  const value = Number(trimmed);
  return Number.isFinite(value) ? { value } : { problem: "range" };
}
