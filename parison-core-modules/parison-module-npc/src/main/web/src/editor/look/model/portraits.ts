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
 * Changes of a character's portraits, one expression at a time.
 *
 * @packageDocumentation
 */

import type { AssetRefJson } from "../../../appearance/compose/compose.ts";
import type { JsonValue } from "../../inherit/model/inheritance.ts";

/**
 * Sets or removes the portrait of one expression and keeps all others.
 *
 * @param portraits - the stored portraits, or `undefined` while there are none
 * @param expression - the expression's id
 * @param portrait - the picture, or `null` to remove it
 * @returns the portraits after the change
 */
export function withPortrait(portraits: JsonValue | undefined, expression: string, portrait: AssetRefJson | null): JsonValue {
  const others = Object.entries((portraits ?? {}) as Readonly<Record<string, JsonValue>>).filter(([key]) => portrait !== null || key !== expression);
  return Object.fromEntries(portrait === null ? others : [...others, [expression, portrait as unknown as JsonValue]]) as JsonValue;
}
