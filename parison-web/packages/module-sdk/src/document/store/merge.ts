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
 * The three-way merge of document content: places only one side changed take that side's value, and a place both
 * changed differently is reported as a conflict.
 *
 * @remarks
 * Internal to the SDK. The store merges unsaved changes with newer content (a refused save, a re-read, a restored
 * backup) with the other side preferred and removals no stronger than edits, and holds every reported place as a
 * conflict for the person to decide; undo and redo merge with the other side preferred, removals included, and follow
 * an element whose key their change changed.
 *
 * @packageDocumentation
 */

import type { ArrayMatch, JsonPath, JsonPathSegment } from "../../contracts/document.ts";
import { followMoves } from "./moves.ts";
import { arrayKind, deepEqual, elementKeys, hasKey, isJsonObject, ownValue, segmentOf, setOwnValue, sharedKeyOf, type ArrayKind, type JsonObject } from "./diff.ts";

/**
 * Which side wins a place both sides changed.
 */
export type MergeSide = "mine" | "theirs";

/**
 * The options of {@link merge}.
 */
export interface MergeOptions {
  /** The side whose value a place takes when both sides changed it differently. */
  readonly prefer: MergeSide;
  /**
   * Whether removing an object or an array beats an edit inside it, whoever is preferred.
   *
   * @defaultValue true
   */
  readonly removalWins?: boolean;
  /**
   * How the elements of an array are matched where the default rule does not fit; the document type's
   * `matchArray` option.
   *
   * @defaultValue the default rule everywhere
   */
  readonly matchArray?: MatchArray;
  /**
   * Which objects are one value; the document type's `isOneValue` option.
   *
   * @defaultValue none: every object merges property by property
   */
  readonly isOneValue?: IsOneValue;
  /**
   * Whether an element of an array matched by `id` that one side moved into another such array, such as a layer into
   * a group, is followed there and merged once, with every side's changes. Only for contents whose ids name one
   * element in the whole content, as stable ids do; not with `matchArray`. Lists that number their elements each on
   * their own, which one id in two lists of one name shows, are never followed, nor an element both sides added to
   * different arrays under a number id, which two people may have taken for two elements at once.
   *
   * @defaultValue false
   */
  readonly followMoves?: boolean;
}

/**
 * Says how an array's elements are matched, as a document type's `matchArray` option does.
 */
export type MatchArray = (path: JsonPath, sides: { readonly base: readonly unknown[]; readonly mine: readonly unknown[]; readonly theirs: readonly unknown[] }) => ArrayMatch | undefined;

/**
 * Says whether an object is one value, as a document type's `isOneValue` option does.
 */
export type IsOneValue = (path: JsonPath, sides: { readonly base: unknown; readonly mine: Readonly<Record<string, unknown>>; readonly theirs: Readonly<Record<string, unknown>> }) => boolean;

/**
 * A place both sides changed, and how the merge decided it.
 */
export interface MergeConflict {
  /** The place, with `{ id }` segments inside arrays of objects with ids. */
  readonly path: JsonPath;
  /**
   * How the sides disagreed: both edited the place (`edit`), one removed an object or array the other edited inside
   * (`removed`), both added different elements under one key to an array whose match can renumber (`added`: the
   * result has the winner's element, and the other can be kept beside it under a new key), or both moved the elements of a keyed array or of a set into different orders (`order`), while the
   * elements themselves merged as usual: which elements the array has is not part of an `order` conflict, only the
   * order of those both sides have.
   */
  readonly kind: "edit" | "removed" | "order" | "added";
  /**
   * For `order` only: the property that keys the array's elements; absent for a set, whose elements are their own
   * keys. An `added` conflict names its key in the last segment of its path.
   */
  readonly key?: string;
  /** The side whose value the result has. */
  readonly winner: MergeSide;
}

/**
 * The result of a merge.
 *
 * @typeParam T - the content
 */
export interface MergeResult<T> {
  /** The merged content; `mine` or `theirs` itself when it equals one of them. */
  readonly value: T;
  /** The places both sides changed, in the order of the walk. */
  readonly conflicts: readonly MergeConflict[];
}

/**
 * Marks a property or an array element that does not exist on one side.
 */
const ABSENT: unique symbol = Symbol("absent");

/**
 * A value of one side, or its absence.
 */
type Side = unknown | typeof ABSENT;

/**
 * Merges two contents that both derive from a common base.
 *
 * @remarks
 * - Objects merge per property, unless `isOneValue` says that the object is one value; a property set to `undefined`
 *   counts as absent.
 * - Arrays whose elements are all objects with an `id`, a string or a number, merge per id. `matchArray` can name
 *   another key, merge an array element by element by position while it keeps its length, or keep it one value. An
 *   element only one side has (one it inserted, or one the other side removed and a conflict keeps) is placed after
 *   the elements that come before it on that side and before those that come after it, as far as the merged order
 *   allows, first those that side moved past it; where several places are equally good, right after its
 *   predecessor there. An element both sides inserted under the same key with different contents is never mixed: it
 *   is a conflict the preferred side wins whole. Where the match can renumber, that conflict is reported as `added`,
 *   because whoever decides it can keep both by giving one of them a new key; the merge itself never does, since it cannot tell two new things from one thing that
 *   reached it twice, as a stored save whose answer was lost does. When one side reordered the
 *   elements and the other did not, its order is kept; when both did, the preferred side's, reported as `order`.
 *   An element whose `together` properties both sides changed differently is a conflict the preferred side wins whole.
 *   An array in which a key repeats on any side, as it does for a moment while a view duplicates a row, is one value:
 *   a key then names more than one element, and no place could be written with it.
 * - Only own properties count: keys named like members of `Object.prototype`, `__proto__` included, merge like any
 *   other key.
 * - With `followMoves`, an element of an array matched by `id` that one side moved into another such array, such as a
 *   layer into a group, is merged once, where that side put it, with the other side's changes; both sides moving it to
 *   different arrays is an `order` conflict at the array the preferred side chose.
 * - Arrays of unique strings, numbers or booleans merge as ordered sets: every value is there or not on its own, and
 *   two different orders are an `order` conflict that puts no value at stake.
 * - Every other array is one value.
 * - A place only one side changed takes that side's value. A place both changed to the same value takes it without a
 *   conflict. A place both changed differently takes the preferred side's value and is reported.
 * - When one side removed an object or an array and the other edited inside it, the removal wins and is reported as
 *   `removed`, unless `removalWins` is `false`. A removed primitive property is an ordinary edit.
 *
 * The merge never modifies its inputs. Subtrees that are identical on two sides are taken without a walk.
 *
 * @example
 * ```ts
 * const result = merge({ a: 1, b: 1 }, { a: 2, b: 1 }, { a: 3, b: 4 }, { prefer: "mine" });
 * result.value;     // { a: 2, b: 4 }
 * result.conflicts; // [{ path: ["a"], kind: "edit", winner: "mine" }]
 * ```
 *
 * @typeParam T - the content
 * @param base - the content both sides started from
 * @param mine - the local content
 * @param theirs - the other content, usually the server's
 * @param options - the preferred side and the removal rule
 * @returns the merged content and the conflicts
 */
export function merge<T>(base: T, mine: T, theirs: T, options: MergeOptions): MergeResult<T> {
  const context: MergeContext = {
    prefer: options.prefer,
    removalWins: options.removalWins ?? true,
    conflicts: [],
    matchArray: options.matchArray,
    isOneValue: options.isOneValue,
  };
  // An element one side moved into another keyed array is merged once, where it went (see followMoves); a document
  // type that matches its arrays itself keeps its own rule.
  const sides = options.followMoves === true && options.matchArray === undefined ? followMoves(base, mine, theirs, options.prefer) : { base, mine, theirs, clashes: [] };
  for (const clash of sides.clashes) {
    context.conflicts.push({ path: [...clash.path], kind: "order", key: "id", winner: clash.winner });
  }
  const value = mergeValue(sides.base, sides.mine, sides.theirs, [], context);
  return { value: (value === ABSENT ? undefined : value) as T, conflicts: context.conflicts };
}

/**
 * The state of one merge run.
 */
interface MergeContext {
  /** The preferred side. */
  readonly prefer: MergeSide;
  /** Whether a removal of a container beats an edit inside it. */
  readonly removalWins: boolean;
  /** The conflicts found so far. */
  readonly conflicts: MergeConflict[];
  /** How arrays the default rule does not fit are matched. */
  readonly matchArray: MatchArray | undefined;
  /** Which objects are one value. */
  readonly isOneValue: IsOneValue | undefined;
}

/**
 * Merges one place.
 *
 * @param base - the base value, or `ABSENT`
 * @param mine - the local value, or `ABSENT`
 * @param theirs - the other value, or `ABSENT`
 * @param path - the place
 * @param context - the run
 * @returns the merged value, or `ABSENT` when the place is gone
 */
function mergeValue(base: Side, mine: Side, theirs: Side, path: JsonPathSegment[], context: MergeContext): Side {
  if (mine === theirs) {
    return mine;
  }
  if (mine === base) {
    return theirs;
  }
  if (theirs === base) {
    return mine;
  }
  if (mine === ABSENT || theirs === ABSENT) {
    return mergeRemoval(base, mine, theirs, path, context);
  }
  if (isJsonObject(mine) && isJsonObject(theirs)) {
    if (context.isOneValue?.(path, { base: base === ABSENT ? undefined : base, mine, theirs }) === true) {
      return mergeAtom(base, mine, theirs, path, context);
    }
    return mergeObjects(isJsonObject(base) ? base : {}, mine, theirs, path, context);
  }
  if (Array.isArray(mine) && Array.isArray(theirs)) {
    const baseArray: readonly unknown[] = Array.isArray(base) ? base : [];
    const match = context.matchArray?.(path, { base: baseArray, mine, theirs });
    if (match === "whole") {
      return mergeAtom(base, mine, theirs, path, context);
    }
    if (match === "index") {
      return baseArray.length === mine.length && mine.length === theirs.length
        ? mergeByIndex(baseArray, mine, theirs, path, context)
        : mergeAtom(base, mine, theirs, path, context);
    }
    if (match !== undefined) {
      return [baseArray, mine, theirs].every((array) => hasKey(array, match.key))
        ? mergeById(baseArray as readonly JsonObject[], mine as readonly JsonObject[], theirs as readonly JsonObject[], match.key, path, context, match.renumber !== undefined, match.shared === true, match.together)
        : mergeAtom(base, mine, theirs, path, context);
    }
    const name = sharedKeyOf([baseArray, mine, theirs]);
    if (name !== null) {
      return mergeById(baseArray as readonly JsonObject[], mine as readonly JsonObject[], theirs as readonly JsonObject[], name, path, context);
    }
    const kind = combinedKind([arrayKind(baseArray), arrayKind(mine), arrayKind(theirs)]);
    if (kind === "set") {
      return mergeSet(baseArray, mine, theirs, path, context);
    }
  }
  return mergeAtom(base, mine, theirs, path, context);
}

/**
 * Merges a place that one side does not have.
 *
 * @param base - the base value, or `ABSENT`
 * @param mine - the local value, or `ABSENT`
 * @param theirs - the other value, or `ABSENT`
 * @param path - the place
 * @param context - the run
 * @returns the merged value, or `ABSENT`
 */
function mergeRemoval(base: Side, mine: Side, theirs: Side, path: JsonPathSegment[], context: MergeContext): Side {
  if (base === ABSENT) {
    // Only one side inserted the place.
    return mine === ABSENT ? theirs : mine;
  }
  const remover: MergeSide = mine === ABSENT ? "mine" : "theirs";
  const kept = mine === ABSENT ? theirs : mine;
  if (deepEqual(kept, base)) {
    return ABSENT;
  }
  const container = typeof base === "object" && base !== null;
  if (container && context.removalWins) {
    context.conflicts.push({ path, kind: "removed", winner: remover });
    return ABSENT;
  }
  context.conflicts.push({ path, kind: "edit", winner: context.prefer });
  return context.prefer === "mine" ? mine : theirs;
}

/**
 * Merges a place that is one value: a primitive, an array or an object merged as a whole, or values of different
 * shapes.
 *
 * @param base - the base value, or `ABSENT`
 * @param mine - the local value
 * @param theirs - the other value
 * @param path - the place
 * @param context - the run
 * @returns the merged value
 */
function mergeAtom(base: Side, mine: unknown, theirs: unknown, path: JsonPathSegment[], context: MergeContext): unknown {
  if (base !== ABSENT && deepEqual(mine, base)) {
    return theirs;
  }
  if (base !== ABSENT && deepEqual(theirs, base)) {
    return mine;
  }
  if (deepEqual(mine, theirs)) {
    return mine;
  }
  context.conflicts.push({ path, kind: "edit", winner: context.prefer });
  return context.prefer === "mine" ? mine : theirs;
}

/**
 * Merges two objects property by property.
 *
 * @param base - the base object, empty when the base was not an object
 * @param mine - the local object
 * @param theirs - the other object
 * @param path - the place
 * @param context - the run
 * @returns the merged object; `mine` or `theirs` itself when the result equals it property by property
 */
function mergeObjects(base: JsonObject, mine: JsonObject, theirs: JsonObject, path: JsonPathSegment[], context: MergeContext): JsonObject {
  const result: Record<string, unknown> = {};
  let sameAsMine = true;
  let sameAsTheirs = true;
  const visit = (key: string): void => {
    const mineValue = present(ownValue(mine, key));
    const theirsValue = present(ownValue(theirs, key));
    const merged = mergeValue(present(ownValue(base, key)), mineValue, theirsValue, [...path, key], context);
    if (merged !== mineValue) {
      sameAsMine = false;
    }
    if (merged !== theirsValue) {
      sameAsTheirs = false;
    }
    if (merged !== ABSENT) {
      setOwnValue(result, key, merged);
    }
  };
  // Own keys only: content may have keys named like the members of Object.prototype.
  for (const key of Object.keys(mine)) {
    visit(key);
  }
  for (const key of Object.keys(theirs)) {
    if (!Object.hasOwn(mine, key)) {
      visit(key);
    }
  }
  for (const key of Object.keys(base)) {
    if (!Object.hasOwn(mine, key) && !Object.hasOwn(theirs, key)) {
      visit(key);
    }
  }
  if (sameAsMine) {
    return mine;
  }
  return sameAsTheirs ? theirs : result;
}

/**
 * Tells whether merging an element property by property could mix two sides' changes of properties that are one value
 * together.
 *
 * @param group - the properties
 * @param base - the base element, or `undefined` when there is none
 * @param mine - the local element, or `undefined` when it is gone
 * @param theirs - the other element, or `undefined` when it is gone
 * @returns whether both sides changed the group, differently
 */
function isTorn(group: readonly string[], base: unknown, mine: unknown, theirs: unknown): boolean {
  if (!isJsonObject(mine) || !isJsonObject(theirs)) {
    return false;
  }
  const same = (left: unknown, right: unknown): boolean =>
    group.every((key) => deepEqual(isJsonObject(left) ? ownValue(left, key) : undefined, isJsonObject(right) ? ownValue(right, key) : undefined));
  return !same(mine, theirs) && !same(mine, base) && !same(theirs, base);
}

/**
 * Turns `undefined` into `ABSENT`, so that a property set to `undefined` counts as absent.
 *
 * @param value - the property's value
 * @returns the value, or `ABSENT`
 */
function present(value: unknown): Side {
  return value === undefined ? ABSENT : value;
}

/**
 * Combines the kinds of the three arrays of a place into the kind they merge as.
 *
 * @param kinds - the kinds of base, mine and theirs
 * @returns `id` or `set` when every non-empty array has that kind, otherwise `plain`
 */
function combinedKind(kinds: readonly ArrayKind[]): ArrayKind {
  const present = kinds.filter((kind) => kind !== "empty");
  if (present.length === 0) {
    return "plain";
  }
  const first = present[0];
  return present.every((kind) => kind === first) ? (first as ArrayKind) : "plain";
}

/**
 * Merges keyed arrays of objects, per key.
 *
 * @param base - the base array
 * @param mine - the local array
 * @param theirs - the other array
 * @param name - the key property
 * @param path - the place
 * @param context - the run
 * @param renumbers - whether the match can give an element a new key, which makes two different elements both sides
 *   added under one key an `added` conflict instead of an `edit`
 * @param shared - whether two elements both sides added under one key are the same thing, whose fields merge
 * @param together - the groups of properties that are one value together
 * @returns the merged array; `mine` or `theirs` itself when the result equals it element by element
 */
function mergeById(
  base: readonly JsonObject[],
  mine: readonly JsonObject[],
  theirs: readonly JsonObject[],
  name: string,
  path: JsonPathSegment[],
  context: MergeContext,
  renumbers = false,
  shared = false,
  together: readonly (readonly string[])[] = [],
): readonly unknown[] {
  return mergeKeyed(base, mine, theirs, (array) => elementKeys(array, name), (key) => [...path, segmentOf(key as string, name)], path, context, renumbers, shared, name, together);
}

/**
 * Merges arrays of the same length element by element, by position.
 *
 * @param base - the base array
 * @param mine - the local array
 * @param theirs - the other array
 * @param path - the place
 * @param context - the run
 * @returns the merged array; `mine` or `theirs` itself when the result equals it element by element
 */
function mergeByIndex(base: readonly unknown[], mine: readonly unknown[], theirs: readonly unknown[], path: JsonPathSegment[], context: MergeContext): readonly unknown[] {
  const result = mine.map((element, index) => mergeValue(base[index], element, theirs[index], [...path, index], context));
  if (result.some((element) => element === ABSENT)) {
    // An element became undefined on one side: the array is taken as one value instead.
    return mergeAtom(base, mine, theirs, path, context) as readonly unknown[];
  }
  if (sameElements(result, mine)) {
    return mine;
  }
  return sameElements(result, theirs) ? theirs : result;
}

/**
 * Merges arrays of unique primitives as ordered sets.
 *
 * @param base - the base array
 * @param mine - the local array
 * @param theirs - the other array
 * @param path - the place
 * @param context - the run
 * @returns the merged array; `mine` or `theirs` itself when the result equals it element by element
 */
function mergeSet(base: readonly unknown[], mine: readonly unknown[], theirs: readonly unknown[], path: JsonPathSegment[], context: MergeContext): readonly unknown[] {
  return mergeKeyed(base, mine, theirs, (array) => [...array], () => path, path, context);
}

/**
 * Merges arrays whose elements are matched by a key, keeping the order rules of {@link merge}.
 *
 * @param base - the base array
 * @param mine - the local array
 * @param theirs - the other array
 * @param keysOf - the keys of an array's elements, unique and in the array's order
 * @param pathOf - the place of the element with a key
 * @param path - the place of the arrays
 * @param context - the run
 * @param renumbers - whether two different elements both sides added under one key are an `added` conflict
 * @param shared - whether two elements both sides added under one key are the same thing, whose fields merge
 * @param orderKey - the property that keys the elements of an array of objects, named in an `order` conflict;
 *   absent for a set
 * @param together - the groups of an element's properties that are one value together
 * @returns the merged array
 */
function mergeKeyed(
  base: readonly unknown[],
  mine: readonly unknown[],
  theirs: readonly unknown[],
  keysOf: (array: readonly never[]) => readonly unknown[],
  pathOf: (key: unknown) => JsonPathSegment[],
  path: JsonPathSegment[],
  context: MergeContext,
  renumbers = false,
  shared = false,
  orderKey?: string,
  together: readonly (readonly string[])[] = [],
): readonly unknown[] {
  const keyed = (array: readonly unknown[]): Map<unknown, unknown> => {
    const keys = keysOf(array as readonly never[]);
    return new Map<unknown, unknown>(array.map((element, index) => [keys[index], element]));
  };
  const baseMap = keyed(base);
  const mineMap = keyed(mine);
  const theirsMap = keyed(theirs);

  const merged = new Map<unknown, unknown>();
  const visit = (key: unknown): void => {
    if (merged.has(key)) {
      return;
    }
    if (!shared && !baseMap.has(key) && mineMap.has(key) && theirsMap.has(key) && !deepEqual(mineMap.get(key), theirsMap.get(key))) {
      // Both sides added an element under the same key: two different things, never mixed field by field.
      context.conflicts.push({ path: pathOf(key), kind: renumbers ? "added" : "edit", winner: context.prefer });
      merged.set(key, context.prefer === "mine" ? mineMap.get(key) : theirsMap.get(key));
      return;
    }
    if (together.some((group) => isTorn(group, baseMap.get(key), mineMap.get(key), theirsMap.get(key)))) {
      // The properties are valid only with each other, so one side's element stays whole.
      context.conflicts.push({ path: pathOf(key), kind: "edit", winner: context.prefer });
      merged.set(key, context.prefer === "mine" ? mineMap.get(key) : theirsMap.get(key));
      return;
    }
    const value = mergeValue(
      baseMap.has(key) ? baseMap.get(key) : ABSENT,
      mineMap.has(key) ? mineMap.get(key) : ABSENT,
      theirsMap.has(key) ? theirsMap.get(key) : ABSENT,
      pathOf(key),
      context,
    );
    merged.set(key, value);
  };
  for (const key of mineMap.keys()) {
    visit(key);
  }
  for (const key of theirsMap.keys()) {
    visit(key);
  }
  for (const key of baseMap.keys()) {
    visit(key);
  }

  const mineKeys = [...mineMap.keys()];
  const theirsKeys = [...theirsMap.keys()];
  // A side reordered when it moved elements all three have against each other. Moving an element the other side
  // removed says nothing about the rest, and counting it would make a second merge of the same contents differ.
  const everywhere = [...baseMap.keys()].filter((key) => mineMap.has(key) && theirsMap.has(key));
  const mineReordered = reordered(everywhere, mineKeys);
  const theirsReordered = reordered(everywhere, theirsKeys);
  let primaryIsMine: boolean;
  if (mineReordered && theirsReordered) {
    // Both sides moved elements: the preferred side's order wins, and differing orders are a conflict.
    primaryIsMine = context.prefer === "mine";
    if (!sameOrder(commonOrder(mineKeys, theirsKeys), commonOrder(theirsKeys, mineKeys))) {
      // Only the order is disputed: which elements the array has was merged element by element above.
      context.conflicts.push({ path, kind: "order", winner: context.prefer, ...(orderKey === undefined ? {} : { key: orderKey }) });
    }
  } else {
    // The side that moved elements gives the order; without moves, the other side's order is the reference.
    primaryIsMine = mineReordered;
  }
  const primary = primaryIsMine ? mineKeys : theirsKeys;
  const secondary = primaryIsMine ? theirsKeys : mineKeys;

  const order = primary.filter((key) => merged.get(key) !== ABSENT);
  const placed = new Set(order);
  const inBase = new Map([...baseMap.keys()].map((key, index) => [key, index]));
  const inSecondary = new Map(secondary.map((key, index) => [key, index]));
  for (const key of secondary) {
    if (placed.has(key) || merged.get(key) === ABSENT) {
      continue;
    }
    // A neighbor the side the element comes from moved past it, or it past them, against the base binds its place.
    const own = inBase.get(key);
    const moved = (neighbor: unknown): boolean => {
      const then = inBase.get(neighbor);
      return own !== undefined && then !== undefined && (then < own) !== ((inSecondary.get(neighbor) ?? 0) < (inSecondary.get(key) ?? 0));
    };
    order.splice(placeIn(order, secondary, key, { binding: moved }), 0, key);
    placed.add(key);
  }

  const result = order.map((key) => merged.get(key));
  if (sameElements(result, mine)) {
    return mine;
  }
  return sameElements(result, theirs) ? theirs : result;
}

/**
 * Finds the place for an element that an array lacks, by the order of another version of the array that has it.
 *
 * @remarks
 * The element goes where the fewest of its binding neighbors in the other version stand on the wrong side of it, then
 * the fewest of all its neighbors there: what comes before it there should stand before it, what comes after it,
 * after. Binding are the neighbors the other version moved past the element, or the element past them, against the
 * base: a move someone made is kept before a place something merely had. Of equally good places it takes the one
 * nearest to the place right after the nearest element that comes before it in the other version (the first place
 * where none does), and of two equally near, the earlier; or, with `last`, the last of the equally good places.
 *
 * @param order - the keys of the array, in order
 * @param from - the keys of the version the element comes from, in its order
 * @param key - the element's key
 * @param options - `binding` tells whether the order of the element and a neighbor was made by a move (none when
 *   omitted); `last` takes the last of equally good places, so that where elements are put back one at a time in any
 *   order, an element that went in beside one of the same key under a new key (which `from` does not know) ends up
 *   in the same place whichever went in first
 * @returns the index to insert the element at; the end of the array when `from` does not have the key
 */
export function placeIn(order: readonly unknown[], from: readonly unknown[], key: unknown, options: { readonly binding?: (neighbor: unknown) => boolean; readonly last?: boolean } = {}): number {
  const at = from.indexOf(key);
  if (at < 0) {
    return order.length;
  }
  const binding = options.binding ?? ((): boolean => false);
  const before = new Set(from.slice(0, at));
  const after = new Set(from.slice(at + 1));
  let nearest = 0;
  for (let back = at - 1; back >= 0; back--) {
    const predecessor = order.indexOf(from[back]);
    if (predecessor >= 0) {
      nearest = predecessor + 1;
      break;
    }
  }
  // Inserted first, every neighbor that comes before it stands on the wrong side.
  const ahead = order.filter((each) => before.has(each));
  let wrong = ahead.length;
  let wrongBinding = ahead.filter(binding).length;
  let best = 0;
  let fewest = wrong;
  let fewestBinding = wrongBinding;
  for (let index = 1; index <= order.length; index++) {
    const passed = order[index - 1];
    const step = before.has(passed) ? -1 : after.has(passed) ? 1 : 0;
    wrong += step;
    if (step !== 0 && binding(passed)) {
      wrongBinding += step;
    }
    const better = wrongBinding < fewestBinding || (wrongBinding === fewestBinding && wrong < fewest);
    const equal = wrongBinding === fewestBinding && wrong === fewest;
    if (better || (equal && (options.last === true || Math.abs(index - nearest) < Math.abs(best - nearest)))) {
      fewest = wrong;
      fewestBinding = wrongBinding;
      best = index;
    }
  }
  return best;
}

/**
 * Tells whether the elements two arrays have in common appear in a different order.
 *
 * @param base - the base keys
 * @param side - one side's keys
 * @returns `true` when the side moved an element the base also has
 */
function reordered(base: readonly unknown[], side: readonly unknown[]): boolean {
  return !sameOrder(commonOrder(base, side), commonOrder(side, base));
}

/**
 * Returns the keys of one list that the other list has too, in the first list's order.
 *
 * @param keys - the list whose order counts
 * @param other - the other list
 * @returns the common keys
 */
function commonOrder(keys: readonly unknown[], other: readonly unknown[]): unknown[] {
  const members = new Set(other);
  return keys.filter((key) => members.has(key));
}

/**
 * Tells whether two key lists are equal element by element.
 *
 * @param left - one list
 * @param right - the other list
 * @returns `true` when both have the same keys in the same order
 */
function sameOrder(left: readonly unknown[], right: readonly unknown[]): boolean {
  return left.length === right.length && left.every((key, index) => key === right[index]);
}

/**
 * Tells whether two arrays hold the identical elements in the same order.
 *
 * @param left - one array
 * @param right - the other array
 * @returns `true` when every element is the same object or value
 */
function sameElements(left: readonly unknown[], right: readonly unknown[]): boolean {
  return left.length === right.length && left.every((element, index) => element === right[index]);
}
