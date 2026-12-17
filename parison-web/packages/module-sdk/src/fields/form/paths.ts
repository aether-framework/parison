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
 * Places of values in an object of fields, and changes of one value that leave every other value as it is.
 *
 * @packageDocumentation
 */

/**
 * The place of a value: field ids and list indexes from the top, such as `["stats", 1, "hp"]`.
 *
 * @category Fields
 */
export type FieldPath = readonly (string | number)[];

/**
 * One change a form makes: a value set at a place, or the value at a place removed.
 *
 * @remarks
 * A form reports changes instead of whole objects, so a module can store each one as a small patch next to other
 * people's changes. {@link applyFieldChange} applies one to an object of values.
 *
 * @category Fields
 */
export type FieldChange =
  | { readonly path: FieldPath; readonly value: unknown; readonly remove?: undefined }
  | { readonly path: FieldPath; readonly remove: true; readonly value?: undefined };

/**
 * Writes a place the way violations name it: `stats[1].hp`, empty for the top.
 *
 * @example
 * ```ts
 * fieldPathText(["stats", 1, "hp"]); // "stats[1].hp"
 * ```
 *
 * @param path - the place
 * @returns its text
 * @category Fields
 */
export function fieldPathText(path: FieldPath): string {
  let text = "";
  for (const step of path) {
    text += typeof step === "number" ? `[${String(step)}]` : text === "" ? step : `.${step}`;
  }
  return text;
}

/**
 * Reads the value at a place; `undefined` where there is none or a step does not lead anywhere.
 *
 * @param values - the object of values
 * @param path - the place
 * @returns the value, or `undefined`
 * @category Fields
 */
export function fieldValueAt(values: unknown, path: FieldPath): unknown {
  let current = values;
  for (const step of path) {
    if (typeof step === "number") {
      if (!Array.isArray(current)) {
        return undefined;
      }
      current = current[step];
    } else {
      if (!isPlainObject(current) || !Object.hasOwn(current, step)) {
        return undefined;
      }
      current = current[step];
    }
  }
  return current;
}

/**
 * Applies one change and returns the new object of values; the input stays as it is.
 *
 * @remarks
 * Every value the change does not address is kept, values without a field in the schema included, and branches the
 * change does not pass through are shared with the input. A missing object or list on the way is made. A step that
 * meets a value which is no object (or no list, for an index) is refused with a `TypeError`: replacing that value
 * would lose it, so a form must let the person decide about it first. Removing a list item closes the gap.
 *
 * @example
 * ```ts
 * const next = applyFieldChange(values, { path: ["stats", 0, "hp"], value: 12 });
 * ```
 *
 * @param values - the object of values; anything but an object counts as empty only when it is `undefined` or `null`
 * @param change - the change
 * @returns the changed object
 * @throws TypeError if the path is empty, or passes through or ends in a place that holds a value of another form
 * @throws RangeError if an index is negative, not whole, or beyond the end of its list (the index just past the end
 *   appends)
 * @category Fields
 */
export function applyFieldChange(values: unknown, change: FieldChange): Record<string, unknown> {
  if (change.path.length === 0) {
    throw new TypeError("A change needs a path");
  }
  if (values !== undefined && values !== null && !isPlainObject(values)) {
    throw new TypeError("The values are no object of fields; decide about them before changing one");
  }
  return applyAt(values ?? {}, change, 0) as Record<string, unknown>;
}

/**
 * Applies a change below a container.
 *
 * @param container - the object or list at this step
 * @param change - the change
 * @param depth - the index of the step
 * @returns the changed copy of the container
 */
function applyAt(container: unknown, change: FieldChange, depth: number): unknown {
  const step = change.path[depth];
  const last = depth === change.path.length - 1;
  if (typeof step === "number") {
    if (!Array.isArray(container)) {
      throw new TypeError(`The value at ${fieldPathText(change.path.slice(0, depth))} is no list`);
    }
    if (!Number.isInteger(step) || step < 0 || step > container.length || (step === container.length && change.remove === true)) {
      throw new RangeError(`The list at ${fieldPathText(change.path.slice(0, depth))} has no item ${String(step)}`);
    }
    const copy = [...(container as unknown[])];
    if (last) {
      if (change.remove === true) {
        copy.splice(step, 1);
      } else {
        copy[step] = change.value;
      }
      return copy;
    }
    copy[step] = applyAt(inner(copy[step], change.path[depth + 1]), change, depth + 1);
    return copy;
  }
  if (step === undefined || !isPlainObject(container)) {
    throw new TypeError(`The value at ${fieldPathText(change.path.slice(0, depth))} is no object of fields`);
  }
  const copy: Record<string, unknown> = { ...container };
  if (last) {
    if (change.remove === true) {
      Reflect.deleteProperty(copy, step);
    } else {
      copy[step] = change.value;
    }
    return copy;
  }
  copy[step] = applyAt(inner(Object.hasOwn(container, step) ? container[step] : undefined, change.path[depth + 1]), change, depth + 1);
  return copy;
}

/**
 * Returns the container a step leads into, a new one where there is nothing yet.
 *
 * @param value - the value at the step
 * @param nextStep - the step after it, which decides between an object and a list
 * @returns the container to continue in
 */
function inner(value: unknown, nextStep: string | number | undefined): unknown {
  if (value === undefined || value === null) {
    return typeof nextStep === "number" ? [] : {};
  }
  return value;
}

/**
 * Tells whether a value is a plain JSON object.
 *
 * @param value - the value
 * @returns whether it is an object and no list
 */
function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}
