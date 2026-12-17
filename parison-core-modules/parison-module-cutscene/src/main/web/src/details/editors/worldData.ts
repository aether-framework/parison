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
 * What is different in a memory, as the list of changes the World module's field edits, and back.
 *
 * @packageDocumentation
 */

import { without } from "../../edit/without.ts";
import { isObject } from "../../scene/document.ts";

/** The stored world of a memory. Fields nobody here knows stay in it. */
type World = Readonly<Record<string, unknown>>;

/** A change of the world, as the field of the World module stores it. */
type Effect = Readonly<Record<string, unknown>>;

/** The four fields the changes stand in. */
const LISTS = [
  ["flags", "flag"],
  ["variables", "variable"],
  ["facts", "fact"],
] as const;

/** Why a list of changes is no world: `half` for one not finished, `add`, `twice`, or `other` for one a memory cannot hold. */
export type WorldRefusal = "half" | "add" | "twice" | "other";

/**
 * Returns the entries of one of the lists.
 *
 * @param world - the world
 * @param name - the field
 * @returns the entries
 */
function entriesOf(world: World, name: string): readonly unknown[] {
  return Array.isArray(world[name]) ? (world[name] as unknown[]) : [];
}

/**
 * Lists what a world sets.
 *
 * @param world - the stored world
 * @returns the changes, in stored order
 */
export function effectsOf(world: unknown): readonly Effect[] {
  if (!isObject(world)) return [];
  return [
    ...(typeof world.minute === "number" ? [{ set: "time", minute: world.minute }] : []),
    ...LISTS.flatMap(([list, name]) => entriesOf(world, list).filter(isObject).map((entry) => ({ set: name, [name]: entry[name], ...(name === "flag" ? {} : { change: "set" }), value: entry.value }))),
    ...Object.entries(isObject(world.inputs) ? world.inputs : {}).map(([input, value]) => ({ set: "input", input, value })),
  ];
}

/**
 * Returns the world that sets what a list of changes sets.
 *
 * @param before - the stored world, whose calendar and unknown fields stay
 * @param effects - the changes
 * @returns the world, or why the changes are none; `undefined` as a world that sets nothing
 */
export function worldOf(before: unknown, effects: readonly unknown[]): { readonly world: World | undefined } | { readonly refused: WorldRefusal } {
  const next: Record<string, unknown> = { ...without(isObject(before) ? before : {}, "minute", "flags", "variables", "facts", "inputs") };
  const lists = new Map<string, Record<string, unknown>[]>();
  const inputs: Record<string, unknown> = {};
  const seen = new Set<string>();
  for (const effect of effects) {
    if (!isObject(effect)) return { refused: "half" };
    const known = LISTS.find(([, name]) => name === effect.set);
    const key = effect.set === "time" ? "time" : effect.set === "input" ? `input ${String(effect.input)}` : `${String(effect.set)} ${JSON.stringify(known === undefined ? null : effect[known[1]])}`;
    if (known !== undefined) {
      if (!isObject(effect[known[1]]) || effect.value === undefined || effect.value === null) return { refused: "half" };
      if (effect.change === "add") return { refused: "add" };
      lists.set(known[0], [...(lists.get(known[0]) ?? []), { [known[1]]: effect[known[1]], value: effect.value }]);
    } else if (effect.set === "time") {
      if (typeof effect.minute !== "number") return { refused: "half" };
      next.minute = effect.minute;
    } else if (effect.set === "input") {
      if (typeof effect.input !== "string" || effect.input === "" || typeof effect.value !== "string") return { refused: "half" };
      inputs[effect.input] = effect.value;
    } else return { refused: "other" };
    if (seen.has(key)) return { refused: "twice" };
    seen.add(key);
  }
  for (const [name, entries] of lists) next[name] = entries;
  if (Object.keys(inputs).length > 0) next.inputs = inputs;
  return { world: Object.keys(next).length === 0 ? undefined : next };
}
