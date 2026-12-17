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
 * What happens to a group or a layer that one side removed while the other one moved a layer out of it, into it or
 * inside it: it comes back with everything in it before the two versions are merged, so the move stands.
 *
 * @remarks
 * Internal to the SDK; the parts store uses it for the head. The server keeps no removed layer, so a removal that is
 * saved already can be taken back only from the version the moving side started from, and only while that is what was
 * stored last. A save that removes something therefore says in its id what it removed ({@link marksOf}): the moving
 * side brings back a layer it finds there exactly as it knows it, and nothing else.
 *
 * @packageDocumentation
 */

import type { JsonPath } from "../../contracts/document.ts";
import { isJsonObject } from "../store/diff.ts";
import { spotsOf, type Spot } from "../store/moves.ts";
import { bringBack, placeAsIn } from "./layersBack.ts";

/** Merges the changes of one element over another version of it. */
type MergeElement = (base: unknown, mine: unknown, stored: unknown) => unknown;

/** The elements of a version. */
type Spots = ReturnType<typeof spotsOf>;

/** How many marks an id of a save has room for. */
const MARKS_LIMIT = 5;

/** The length of a mark: two characters for the element's id, six for the element. */
const MARK_LENGTH = 8;

/** The characters of a mark, 64 of them. */
const DIGITS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

/**
 * Writes a hash of a value's JSON text; the order of an object's fields does not matter.
 *
 * @param value - the value
 * @param length - how many characters to write, at most 6
 * @returns the 32-bit FNV-1a hash in characters a save's id may have
 */
function hashOf(value: unknown, length: number): string {
  const sorted = (_key: string, each: unknown): unknown =>
    isJsonObject(each) ? Object.fromEntries(Object.entries(each).sort(([one], [other]) => (one < other ? -1 : 1))) : each;
  const text = JSON.stringify(value, sorted);
  let hash = 0x811c9dc5;
  for (let index = 0; index < text.length; index++) {
    hash = Math.imul(hash ^ text.charCodeAt(index), 0x01000193);
  }
  let result = "";
  for (let digit = 0; digit < length; digit++) {
    result += DIGITS.charAt(hash & 63);
    hash >>>= 6;
  }
  return result;
}

/**
 * Returns the mark of an element: which one it is, where it was and what it held.
 *
 * @param spot - the element as it was stored
 * @returns the mark
 */
function markOf(spot: Spot): string {
  return hashOf(spot.id, 2) + hashOf([spot.array, spot.after, spot.element], MARK_LENGTH - 2);
}

/**
 * Returns the id of the element that holds an array.
 *
 * @param spot - an element in the array
 * @returns the id, or `undefined` for an array at the top
 */
function holderOf(spot: Spot): string | number | undefined {
  const holder = spot.path.findLast((segment) => typeof segment === "object");
  return holder?.id;
}

/**
 * Returns the marks of a save of the head: those of what it removes, and those the version it changes had already, so
 * that a later save does not hide which state of a layer was the last one.
 *
 * @param base - the stored head the save is based on
 * @param known - the marks of that head
 * @param next - the head the save stores
 * @returns the marks, the newest first; none for an element that is in the head
 */
export function marksAfter(base: unknown, known: readonly string[], next: unknown): readonly string[] {
  const before = spotsOf(base).spots;
  const after = spotsOf(next).spots;
  const gone: string[] = [];
  for (const [id, spot] of before) {
    const holder = holderOf(spot);
    if (!after.has(id) && (holder === undefined || after.has(holder))) {
      gone.push(markOf(spot));
    }
  }
  const settled = new Set([...gone.map((mark) => mark.slice(0, 2)), ...[...after.keys()].filter((id) => !before.has(id)).map((id) => hashOf(id, 2))]);
  return [...gone, ...known.filter((mark) => !settled.has(mark.slice(0, 2)))].slice(0, MARKS_LIMIT);
}

/**
 * Reads the marks out of the id of the save that last wrote the head.
 *
 * @param saveId - the id, absent when the save had none
 * @returns the marks, the newest first
 */
export function marksOf(saveId: string | null | undefined): readonly string[] {
  const text = /^[a-z]+_[0-9a-f]{16}_((?:[\w-]{8})+)$/u.exec(saveId ?? "")?.[1] ?? "";
  return text.match(/.{8}/gu) ?? [];
}

/**
 * Finds the elements a removal has to give back for the moves of the other side.
 *
 * @param base - the elements of the version both started from
 * @param mover - the elements of the side that moves
 * @param remover - the elements of the side that removes
 * @returns for each move that meets a removal, the moved element's id and the removed elements it touches: itself,
 *   what it was in and what it is in now
 */
function touchedBy(base: Spots, mover: Spots, remover: Spots): Map<string | number, readonly (string | number)[]> {
  const moves = new Map<string | number, readonly (string | number)[]>();
  for (const [id, was] of base.spots) {
    const is = mover.spots.get(id);
    const there = remover.spots.get(id);
    if (is === undefined || is.array === was.array || there?.array === is.array || base.repeated.has(id) || mover.repeated.has(id) || remover.repeated.has(id)) {
      continue;
    }
    const touched = new Set<string | number>();
    const climb = (version: Spots, start: string | number | undefined): void => {
      for (let at = start; at !== undefined && !remover.spots.has(at); at = holderOf(version.spots.get(at) as Spot)) {
        if (base.spots.has(at)) {
          touched.add(at);
        }
      }
    };
    climb(base, id);
    climb(mover, id);
    climb(base, holderOf(was));
    climb(mover, holderOf(is));
    if (touched.size > 0) {
      moves.set(id, [...touched]);
    }
  }
  return moves;
}

/** Two versions that are ready to be merged, and what could not be brought back. */
export interface Rejoined {
  /** The person's version, with what the other side's moves need of it. */
  readonly mine: unknown;
  /** The server's version, with what the person's moves need of it. */
  readonly theirs: unknown;
  /** Where the person's version has the elements whose move does not stand, as what they moved is gone. */
  readonly held: readonly JsonPath[];
}

/**
 * Gives each side of a merge back what it removed and the other side moved something out of, into or inside of.
 *
 * @remarks
 * What comes back is whole, as the moving side has it, except for what the removing side put elsewhere. A move of the
 * person that meets a saved removal of something they do not know in its last state does not bring it back: the moved
 * layer goes back to where it was, and the caller lists the move.
 *
 * @param base - the version both sides started from
 * @param mine - the person's version
 * @param theirs - the server's version
 * @param marks - the marks of the server's version
 * @param mergeElement - merges the changes of one element over another version of it
 * @returns the two versions to merge, and the person's moves that do not stand
 */
export function rejoin(base: unknown, mine: unknown, theirs: unknown, marks: readonly string[], mergeElement: MergeElement): Rejoined {
  const inBase = spotsOf(base);
  const inMine = spotsOf(mine);
  const inTheirs = spotsOf(theirs);
  const ofTheirs = [...touchedBy(inBase, inTheirs, inMine).values()].flat();
  const ofMine = new Set<string | number>();
  const held: JsonPath[] = [];
  let own = mine;
  // A removal takes the outermost element with everything in it, so that one carries the mark.
  const isKnown = (id: string | number): boolean => {
    const spot = inBase.spots.get(id) as Spot;
    const holder = holderOf(spot);
    return holder === undefined || inTheirs.spots.has(holder) ? marks.includes(markOf(spot)) : isKnown(holder);
  };
  for (const [id, touched] of touchedBy(inBase, inMine, inTheirs)) {
    if (touched.every(isKnown)) {
      touched.forEach((each) => ofMine.add(each));
      continue;
    }
    held.push([...(inMine.spots.get(id) as Spot).path, { id }]);
    own = placeAsIn(base, own, [...(inBase.spots.get(id) as Spot).path, { id }], mergeElement);
  }
  return {
    mine: ofTheirs.length === 0 ? own : bringBack(theirs, own, ofTheirs, new Map(), mergeElement).value,
    theirs: ofMine.size === 0 ? theirs : bringBack(mine, theirs, [...ofMine], new Map(), mergeElement).value,
    held,
  };
}
