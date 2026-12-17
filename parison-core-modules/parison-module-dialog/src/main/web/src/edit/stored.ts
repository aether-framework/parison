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
 * Reading and copying stored objects without losing a field nobody here knows.
 *
 * @packageDocumentation
 */

/**
 * Returns an object without some of its fields.
 *
 * @param object - the object
 * @param fields - the names of the fields
 * @returns a copy without them; every other field stays, also one nobody here knows
 */
export function without(object: object, ...fields: readonly string[]): Readonly<Record<string, unknown>> {
  return Object.fromEntries(Object.entries(object).filter(([name]) => !fields.includes(name)));
}

/**
 * Returns an object with one field changed.
 *
 * @param object - the object
 * @param field - the name of the field
 * @param value - the value; `undefined` takes the field away
 * @returns the same object when the field holds an equal value already
 */
export function withField<T extends object>(object: T, field: string, value: unknown): T {
  const before = (object as Readonly<Record<string, unknown>>)[field];
  if (JSON.stringify(before) === JSON.stringify(value)) return object;
  return (value === undefined ? without(object, field) : { ...object, [field]: value }) as T;
}
