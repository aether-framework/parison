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
 * The conflicts of the document a form edits, for the fields that sit at their places.
 *
 * @packageDocumentation
 */

import type { DocumentConflict, JsonPath, JsonPathSegment } from "@parison/module-sdk";
import { createContext, useContext } from "react";

/**
 * How long a note that another person changed a field's value must have been on screen before a key decides against
 * it, in milliseconds.
 *
 * @remarks
 * Measured with two people in real browsers: the live round trip from one person's Enter to the note on the other's
 * screen is 70 to 85 ms, and a second Enter that was already on its way lands 0 to 800 ms after the note appears,
 * before anyone could have read it. A second is past that window and well inside the time a person who did read the
 * note takes to decide. A key pressed earlier (Enter, Escape, an arrow that would store) decides nothing: the note
 * stays and is announced again.
 */
export const NOTE_READ_MS = 1000;

/**
 * The open conflicts of the document the fields below edit; empty where no view provides them, as in a map's
 * inspector, whose objects are saved in parts.
 */
export const FieldConflicts = createContext<readonly DocumentConflict[]>([]);

/**
 * What a field learns about a conflict at its place.
 */
export interface FieldConflict {
  /** The conflict. */
  readonly conflict: DocumentConflict;
  /**
   * Whether the conflict is about exactly the field's value, which the field then decides with Enter and Escape; a
   * field inside a larger place in conflict (one frame of an animation) only says that it is part of it.
   */
  readonly exact: boolean;
  /** The person's value at the field, as text. */
  readonly mine: string;
  /** The saved value at the field, as text. */
  readonly theirs: string;
}

/**
 * Tells whether two path segments name the same step.
 *
 * @param left - one segment
 * @param right - the other
 * @returns `true` when equal
 */
function sameSegment(left: JsonPathSegment, right: JsonPathSegment | undefined): boolean {
  if (typeof left === "object") {
    return typeof right === "object" && right.id === left.id && (right.key ?? "id") === (left.key ?? "id");
  }
  return left === right;
}

/**
 * Reads a value below a place, by the rest of a path.
 *
 * @param value - the value at the conflict's place
 * @param rest - the steps from there to the field
 * @returns the value at the field, or `undefined`
 */
function below(value: unknown, rest: JsonPath): unknown {
  let current = value;
  for (const segment of rest) {
    if (typeof segment === "object") {
      const name = segment.key ?? "id";
      current = Array.isArray(current) ? current.find((element: unknown) => typeof element === "object" && element !== null && (element as Record<string, unknown>)[name] === segment.id) : undefined;
    } else if (typeof segment === "number") {
      current = Array.isArray(current) ? current[segment] : undefined;
    } else {
      current = typeof current === "object" && current !== null && !Array.isArray(current) ? (current as Record<string, unknown>)[segment] : undefined;
    }
  }
  return current;
}

/**
 * Writes a field's value as the text the field shows.
 *
 * @param value - the value
 * @returns the text, empty for none
 */
function textOf(value: unknown): string {
  return value === undefined || value === null ? "" : typeof value === "object" ? JSON.stringify(value) : String(value);
}

/**
 * Tells whether an open conflict touches a place: lies at it, around it or inside it. A field whose value sits
 * somewhere inside the place (a member of a class value, an item of a list) uses it to know that a change the
 * document did not take was kept out by a conflict, although the field's own place has no path of its own.
 *
 * @param place - the place in the document, or `undefined` for none
 * @returns whether a conflict touches it
 */
export function useConflictAround(place: JsonPath | undefined): boolean {
  const conflicts = useContext(FieldConflicts);
  if (place === undefined) {
    return false;
  }
  return conflicts.some((conflict) => {
    const shared = Math.min(conflict.path.length, place.length);
    return conflict.path.slice(0, shared).every((segment, index) => sameSegment(segment, place[index]));
  });
}

/**
 * Finds the open conflict at a field's place: exactly there, or a larger place the field lies in.
 *
 * @param place - the field's place in the document, or `undefined` for a field without one (several tiles at once)
 * @returns what the field shows of the conflict, or `null` without one
 */
export function useFieldConflict(place: JsonPath | undefined): FieldConflict | null {
  const conflicts = useContext(FieldConflicts);
  if (place === undefined || conflicts.length === 0) {
    return null;
  }
  for (const conflict of conflicts) {
    const at = conflict.path;
    if (at.length <= place.length && at.every((segment, index) => sameSegment(segment, place[index]))) {
      const rest = place.slice(at.length);
      return { conflict, exact: rest.length === 0, mine: textOf(below(conflict.mine, rest)), theirs: textOf(below(conflict.theirs, rest)) };
    }
  }
  return null;
}
