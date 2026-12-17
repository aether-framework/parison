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
 * The world document as the browser reads it: its type, and a reading of its content that never guesses.
 *
 * @packageDocumentation
 */

import { documentType } from "@parison/module-sdk";
import type { ArrayMatch, ContentContext, ContentProblem, JsonPath } from "@parison/module-sdk";

import type {
  CalendarJson,
  FlagDeclarationJson,
  VariableDeclarationJson,
  VariableValueJson,
  VariantBindingJson,
  WorldSettingsJson,
} from "../api.ts";
import { messages } from "../messages.ts";
import { dayWindowProblem } from "./time.ts";

/** The world document type: one per project, holding the calendar, the flags and variables, and the variant bindings. */
export const WORLD = documentType<unknown>("core.world", "world", { matchArray: matchWorldArray, validate: worldProblems });

/**
 * Says how the lists of the world without ids are matched when two people's changes meet: weekdays, seasons and months
 * by their key, variants by their dimension. The flags and variables have ids, which is the default. A variable's type
 * and its start value are one value, and so is what a variant follows with its name: the server takes neither without
 * the other.
 *
 * @param path - the place of the list
 * @param sides - the list before and on both sides
 * @returns how to match it, or `undefined` for the default; a week that would lose its last day is one value, so one
 *   side's week stays whole and the conflict is shown
 */
export function matchWorldArray(
  path: JsonPath,
  sides: { readonly base: readonly unknown[]; readonly mine: readonly unknown[]; readonly theirs: readonly unknown[] },
): ArrayMatch | undefined {
  if (path.length === 1 && path[0] === "bindings") {
    return { key: "dimension", together: [["source", "name"]] };
  }
  if (path.length === 1 && path[0] === "variables") {
    return { key: "id", together: [["type", "start"]] };
  }
  if (path.length !== 2 || path[0] !== "calendar" || (path[1] !== "weekdays" && path[1] !== "periods")) {
    return undefined;
  }
  if (path[1] === "weekdays") {
    const keys = (side: readonly unknown[]): Set<unknown> => new Set(side.map((each) => (isRecord(each) ? each.key : undefined)));
    const [base, mine, theirs] = [keys(sides.base), keys(sides.mine), keys(sides.theirs)];
    const left = [...mine, ...theirs].some((key) => !base.has(key) || (mine.has(key) && theirs.has(key)));
    if (!left) {
      return "whole";
    }
  }
  return { key: "key" };
}

/**
 * Finds the first value that is there twice.
 *
 * @param values - the values
 * @returns the value, or `undefined`
 */
function firstRepeated(values: readonly string[]): string | undefined {
  return values.find((value, index) => values.indexOf(value) !== index);
}

/**
 * Finds what the server would refuse in settings two people changed at once, so the person is asked to decide instead
 * of every later change staying unsaved: two flags or variables with one name in code, two variants or two calendar
 * entries with one name, a start value that does not fit its variable's type, and a day that ends before it starts.
 *
 * @param content - the merged content
 * @param context - the language to write the problems in
 * @returns the problems; of content this module cannot read, only start values that do not fit
 */
export function worldProblems(content: unknown, context: ContentContext): readonly ContentProblem[] {
  const settings = readSettings(content);
  const problems: ContentProblem[] = startProblems(content, context);
  if (settings === null) {
    return problems;
  }
  const key = firstRepeated([...settings.flags, ...settings.variables].map((each) => each.key));
  if (key !== undefined) {
    problems.push({ path: [settings.flags.some((flag) => flag.key === key) ? "flags" : "variables"], message: messages.translate("settings.memory.sharedKey", { name: key }, context.language) });
  }
  const dimension = firstRepeated(settings.bindings.map((binding) => binding.dimension));
  if (dimension !== undefined) {
    problems.push({ path: ["bindings"], message: messages.translate("settings.variants.sharedDimension", { name: dimension }, context.language) });
  }
  for (const list of ["weekdays", "periods"] as const) {
    if (firstRepeated(settings.calendar[list].map((each) => each.key)) !== undefined) {
      problems.push({ path: ["calendar", list], message: messages.translate("settings.memory.sharedCalendarKey", undefined, context.language) });
    }
  }
  if (settings.calendar.weekdays.length === 0) {
    problems.push({ path: ["calendar", "weekdays"], message: messages.translate("settings.week.lastDay", undefined, context.language) });
  }
  if (dayWindowProblem(settings.calendar.day) !== null) {
    problems.push({ path: ["calendar", "day"], message: messages.translate("settings.day.badEnd", undefined, context.language) });
  }
  return problems;
}

/** The property a start value of each type holds. */
const START_OF: Readonly<Record<string, string>> = { INTEGER: "integer", DECIMAL: "decimal", TEXT: "text" };

/**
 * Finds the variables whose start value is not one of their type. It reads the content as it is, because such a value
 * can make the whole content unreadable.
 *
 * @param content - the content
 * @param context - the language to write the problems in
 * @returns a problem for each such variable
 */
function startProblems(content: unknown, context: ContentContext): ContentProblem[] {
  const variables: readonly unknown[] = isRecord(content) && Array.isArray(content.variables) ? content.variables : [];
  return variables.flatMap((variable): ContentProblem[] => {
    if (!isRecord(variable) || typeof variable.id !== "string" || typeof variable.type !== "string") return [];
    const holds = START_OF[variable.type];
    if (holds === undefined || (isVariableValue(variable.start) && Object.hasOwn(variable.start, holds))) return [];
    const name = typeof variable.key === "string" ? variable.key : variable.id;
    return [{ path: ["variables", { id: variable.id }, "start"], message: messages.translate("settings.memory.startMismatch", { name }, context.language) }];
  });
}

/**
 * Tells whether a value is a plain object.
 *
 * @param value - the value
 * @returns whether it is a plain object
 */
function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * Tells whether a value is an integer.
 *
 * @param value - the value
 * @returns whether it is one
 */
function isInt(value: unknown): value is number {
  return typeof value === "number" && Number.isInteger(value);
}

/**
 * Reads a calendar, or `null` when the value is not one.
 *
 * @param value - the stored value
 * @returns the calendar, or `null`
 */
export function readCalendar(value: unknown): CalendarJson | null {
  if (!isRecord(value) || !isRecord(value.day) || !Array.isArray(value.weekdays) || !Array.isArray(value.periods)) {
    return null;
  }
  const day = value.day;
  if (!isInt(day.start) || !isInt(day.end)) {
    return null;
  }
  if (value.periodKind !== "SEASONS" && value.periodKind !== "MONTHS") {
    return null;
  }
  const named = (entry: unknown): boolean => isRecord(entry) && typeof entry.key === "string" && typeof entry.name === "string";
  if (!value.weekdays.every(named) || !value.periods.every((entry) => named(entry) && isInt((entry as Record<string, unknown>).days))) {
    return null;
  }
  return value as unknown as CalendarJson;
}

/**
 * Tells whether a value is a stored variable value.
 *
 * @param value - the value
 * @returns whether it is one
 */
export function isVariableValue(value: unknown): value is VariableValueJson {
  if (!isRecord(value) || Object.keys(value).length !== 1) {
    return false;
  }
  return isInt(value.integer) || (typeof value.decimal === "number" && Number.isFinite(value.decimal)) || typeof value.text === "string";
}

/**
 * Reads the world settings, or `null` when the stored content is not in the form this editor knows; such content is
 * shown, never replaced, so nothing the server keeps is lost.
 *
 * @param value - the stored content
 * @returns the settings, or `null`
 */
export function readSettings(value: unknown): WorldSettingsJson | null {
  if (!isRecord(value) || readCalendar(value.calendar) === null) {
    return null;
  }
  const { flags, variables, bindings } = value;
  if (!Array.isArray(flags) || !Array.isArray(variables) || !Array.isArray(bindings)) {
    return null;
  }
  const flagOk = (flag: unknown): flag is FlagDeclarationJson =>
    isRecord(flag) && typeof flag.id === "string" && typeof flag.key === "string" && typeof flag.description === "string" && typeof flag.start === "boolean";
  const variableOk = (variable: unknown): variable is VariableDeclarationJson =>
    isRecord(variable)
    && typeof variable.id === "string"
    && typeof variable.key === "string"
    && typeof variable.description === "string"
    && (variable.type === "INTEGER" || variable.type === "DECIMAL" || variable.type === "TEXT")
    && isVariableValue(variable.start);
  const bindingOk = (binding: unknown): binding is VariantBindingJson =>
    isRecord(binding)
    && typeof binding.dimension === "string"
    && ["PERIOD", "WEEKDAY", "INPUT", "FLAG"].includes(binding.source as string)
    && (binding.name === undefined || typeof binding.name === "string");
  if (!flags.every(flagOk) || !variables.every(variableOk) || !bindings.every(bindingOk)) {
    return null;
  }
  return value as unknown as WorldSettingsJson;
}

/** What applying a calendar preset takes from it: the calendar and the variant bindings it brings. */
export interface PresetJson {
  /** The calendar, its clock rate included, which replaces the project's. */
  readonly calendar: CalendarJson;
  /** The bindings the preset brings; absent or empty for none. */
  readonly bindings?: readonly VariantBindingJson[];
}

/**
 * Applies a calendar preset: the calendar becomes the preset's, and each of the preset's bindings is added after the
 * project's own when the project binds its dimension not yet. The project's own bindings stay as they are, so a person
 * who bound a dimension differently never loses that choice; applying the same preset again changes nothing more.
 *
 * @param settings - the world settings
 * @param preset - the preset
 * @returns the new settings
 */
export function applyPreset(settings: WorldSettingsJson, preset: PresetJson): WorldSettingsJson {
  const taken = new Set(settings.bindings.map((binding) => binding.dimension));
  const added: VariantBindingJson[] = [];
  for (const binding of preset.bindings ?? []) {
    if (!taken.has(binding.dimension)) {
      taken.add(binding.dimension);
      added.push(binding);
    }
  }
  return { ...settings, calendar: preset.calendar, bindings: added.length === 0 ? settings.bindings : [...settings.bindings, ...added] };
}
