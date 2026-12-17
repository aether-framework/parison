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
 * Reads stored changes of the game without ever dropping one: what each entry is, what a new one starts as, and the
 * stable keys of the rows that show them.
 *
 * @packageDocumentation
 */

import type {
  EffectJson,
  FactEffectJson,
  FlagEffectJson,
  InputEffectJson,
  OtherEffectJson,
  TimeEffectJson,
  VariableEffectJson,
  VariableValueJson,
  WorldSettingsJson,
} from "../api.ts";
import { MINUTES_PER_DAY, onGameDay } from "./time.ts";
import { isVariableValue } from "./world.ts";

/** A stored entry as the field shows it. */
export type EffectReading =
  | { readonly kind: "flag"; readonly effect: FlagEffectJson }
  | { readonly kind: "variable"; readonly effect: VariableEffectJson }
  | { readonly kind: "input"; readonly effect: InputEffectJson }
  | { readonly kind: "time"; readonly effect: TimeEffectJson }
  | { readonly kind: "fact"; readonly effect: FactEffectJson }
  /** A kind this version does not know. */
  | { readonly kind: "other"; readonly effect: OtherEffectJson }
  /** An entry of a known kind whose values do not fit it, or no change at all. */
  | { readonly kind: "broken" };

/**
 * Tells whether a value is an object with fields.
 *
 * @param value - the value
 * @returns whether it has fields
 */
function isRecord(value: unknown): value is Readonly<Record<string, unknown>> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * Tells whether a value refers to a declaration of the world.
 *
 * @param value - the value
 * @param element - the field that holds the declaration's id
 * @returns whether it names a world document and a declaration
 */
function isRef(value: unknown, element: "flag" | "variable"): boolean {
  return isRecord(value) && typeof value[element] === "string" && isRecord(value.world) && typeof value.world.document === "string";
}

/**
 * Tells whether an entry says how its value is meant, and has one.
 *
 * @param entry - the entry
 * @returns whether both are there
 */
function hasAmount(entry: Readonly<Record<string, unknown>>): boolean {
  return (entry.change === "set" || entry.change === "add") && isVariableValue(entry.value);
}

/**
 * Tells whether an entry of a known kind has the values its kind needs.
 *
 * @param entry - the entry
 * @returns whether it fits, or `null` for a kind that is not known
 */
function fits(entry: Readonly<Record<string, unknown>>): boolean | null {
  switch (entry.set) {
    case "flag":
      return isRef(entry.flag, "flag") && typeof entry.value === "boolean";
    case "variable":
      return isRef(entry.variable, "variable") && hasAmount(entry);
    case "input":
      return typeof entry.input === "string" && typeof entry.value === "string";
    case "time":
      return Number.isInteger(entry.minute) && (entry.minute as number) >= 0 && (entry.minute as number) < 2 * MINUTES_PER_DAY;
    case "fact":
      return isRecord(entry.fact) && typeof entry.fact.kind === "string" && typeof entry.fact.subject === "string" && hasAmount(entry);
    default:
      return null;
  }
}

/**
 * Reads one stored entry.
 *
 * @param entry - the entry as stored
 * @returns what it is
 */
export function readEffect(entry: unknown): EffectReading {
  if (!isRecord(entry) || typeof entry.set !== "string") {
    return { kind: "broken" };
  }
  const fit = fits(entry);
  if (fit === null) {
    return { kind: "other", effect: entry as unknown as OtherEffectJson };
  }
  return fit ? ({ kind: entry.set, effect: entry } as unknown as EffectReading) : { kind: "broken" };
}

/**
 * Returns the type of a value.
 *
 * @param value - the value
 * @returns the variable type that holds it
 */
export function typeOf(value: VariableValueJson): "INTEGER" | "DECIMAL" | "TEXT" {
  return "integer" in value ? "INTEGER" : "decimal" in value ? "DECIMAL" : "TEXT";
}

/**
 * Returns the change a new row of a kind starts as, complete, so it is never stored half.
 *
 * @param kind - the kind
 * @param settings - the world settings
 * @param worldId - the world document's id, or `null` when there is none
 * @returns the change, or `null` when the world declares nothing it could change
 */
export function newEffect(kind: "flag" | "variable" | "time", settings: WorldSettingsJson, worldId: string | null): EffectJson | null {
  if (kind === "time") {
    return { set: "time", minute: onGameDay(settings.calendar.day, 18 * 60) };
  }
  if (worldId === null) {
    return null;
  }
  const world = { document: worldId };
  if (kind === "flag") {
    const flag = settings.flags[0];
    return flag === undefined ? null : { set: "flag", flag: { world, flag: flag.id }, value: true };
  }
  const variable = settings.variables[0];
  return variable === undefined ? null : { set: "variable", variable: { world, variable: variable.id }, change: "set", value: variable.start };
}

/** The keys of the rows: a row keeps its key while its change is edited and while other rows come and go. */
export interface EffectKeys {
  /**
   * Returns the keys of a list's entries, in order.
   *
   * @param entries - the entries
   * @returns one key per entry
   */
  readonly of: (entries: readonly unknown[]) => readonly string[];
  /**
   * Lets an edited entry keep its row.
   *
   * @param key - the row's key
   * @param entry - what the row shows now
   */
  readonly keep: (key: string, entry: object) => void;
}

/**
 * Creates the row keys of one field.
 *
 * @returns the keys
 */
export function createEffectKeys(): EffectKeys {
  const keys = new WeakMap<object, string>();
  let counter = 0;
  return {
    of: (entries) =>
      entries.map((entry, index) => {
        if (typeof entry !== "object" || entry === null) {
          return `place-${String(index)}`;
        }
        let key = keys.get(entry);
        if (key === undefined) {
          counter += 1;
          key = `change-${String(counter)}`;
          keys.set(entry, key);
        }
        return key;
      }),
    keep: (key, entry) => void keys.set(entry, key),
  };
}
