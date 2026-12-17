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
 * The changes of the world settings, each made to the settings as they are when the change arrives.
 *
 * @remarks
 * A change names what it changes by its key, its id or its dimension, never by its place in a list as it was drawn, so
 * what someone else changed meanwhile stays. A change the server would refuse returns the settings as they were; the
 * field then still holds what the person typed, with the reason.
 *
 * @packageDocumentation
 */

import { stableId } from "@parison/module-sdk";

import type { CalendarJson, DayWindowJson, VariantBindingJson, WorldSettingsJson } from "../api.ts";
import { dayWindowProblem } from "../model/time.ts";

/** A season or month of the calendar. */
type Period = CalendarJson["periods"][number];

/** A flag the game remembers. */
type Flag = WorldSettingsJson["flags"][number];

/** A variable the game remembers. */
type Variable = WorldSettingsJson["variables"][number];

/**
 * Makes a name in code for something new. It ends in random digits instead of a count, so two people adding at once
 * never get the same one, and the name of something removed is never given again to mean something else.
 *
 * @param prefix - what it is, with the separator, such as `flag_`
 * @returns the name
 */
export function newKey(prefix: string): string {
  return `${prefix}${stableId().replaceAll("-", "").slice(-6)}`;
}

/**
 * Changes the calendar.
 *
 * @param settings - the settings
 * @param change - the parts that change
 * @returns the new settings
 */
function withCalendar(settings: WorldSettingsJson, change: Partial<CalendarJson>): WorldSettingsJson {
  return { ...settings, calendar: { ...settings.calendar, ...change } };
}

/**
 * Changes the start or the end of the day and keeps the other.
 *
 * @param settings - the settings
 * @param change - the new start or end
 * @returns the new settings, or the same when the day would not be a valid one
 */
export function changeDay(settings: WorldSettingsJson, change: Partial<DayWindowJson>): WorldSettingsJson {
  const day = { ...settings.calendar.day, ...change };
  return dayWindowProblem(day) === null ? withCalendar(settings, { day }) : settings;
}

/**
 * Adds a weekday at the end of the week.
 *
 * @param settings - the settings
 * @param key - its key, from {@link newKey}
 * @param name - its name
 * @returns the new settings
 */
export function addWeekday(settings: WorldSettingsJson, key: string, name: string): WorldSettingsJson {
  return withCalendar(settings, { weekdays: [...settings.calendar.weekdays, { key, name }] });
}

/**
 * Renames a weekday.
 *
 * @param settings - the settings
 * @param key - the weekday's key
 * @param name - the new name
 * @returns the new settings
 */
export function renameWeekday(settings: WorldSettingsJson, key: string, name: string): WorldSettingsJson {
  return withCalendar(settings, { weekdays: settings.calendar.weekdays.map((day) => (day.key === key ? { ...day, name } : day)) });
}

/**
 * Removes a weekday.
 *
 * @param settings - the settings
 * @param key - the weekday's key
 * @returns the new settings, or the same when it is the week's only day
 */
export function removeWeekday(settings: WorldSettingsJson, key: string): WorldSettingsJson {
  const weekdays = settings.calendar.weekdays.filter((day) => day.key !== key);
  return weekdays.length === 0 ? settings : withCalendar(settings, { weekdays });
}

/**
 * Chooses whether the year has seasons or months. A year without either gets a first one.
 *
 * @param settings - the settings
 * @param periodKind - seasons or months
 * @param first - the season or month a year without any starts with
 * @returns the new settings
 */
export function choosePeriodKind(settings: WorldSettingsJson, periodKind: CalendarJson["periodKind"], first: Period): WorldSettingsJson {
  return withCalendar(settings, settings.calendar.periods.length === 0 ? { periodKind, periods: [first] } : { periodKind });
}

/**
 * Adds a season or month at the end of the year.
 *
 * @param settings - the settings
 * @param period - the season or month, with a key from {@link newKey}
 * @returns the new settings
 */
export function addPeriod(settings: WorldSettingsJson, period: Period): WorldSettingsJson {
  return withCalendar(settings, { periods: [...settings.calendar.periods, period] });
}

/**
 * Changes a season's or month's name or length.
 *
 * @param settings - the settings
 * @param key - its key
 * @param change - what changes
 * @returns the new settings
 */
export function changePeriod(settings: WorldSettingsJson, key: string, change: Partial<Omit<Period, "key">>): WorldSettingsJson {
  return withCalendar(settings, { periods: settings.calendar.periods.map((period) => (period.key === key ? { ...period, ...change } : period)) });
}

/**
 * Removes a season or month.
 *
 * @param settings - the settings
 * @param key - its key
 * @returns the new settings, or the same when it is the year's only one
 */
export function removePeriod(settings: WorldSettingsJson, key: string): WorldSettingsJson {
  const periods = settings.calendar.periods.filter((period) => period.key !== key);
  return periods.length === 0 ? settings : withCalendar(settings, { periods });
}

/**
 * Tells whether another flag or variable has a name in code.
 *
 * @param settings - the settings
 * @param id - the id of the flag or variable being named
 * @param key - the name in code
 * @returns whether it is taken
 */
export function isKeyTaken(settings: WorldSettingsJson, id: string, key: string): boolean {
  return [...settings.flags, ...settings.variables].some((each) => each.id !== id && each.key === key);
}

/**
 * Changes a flag.
 *
 * @param settings - the settings
 * @param id - the flag's id
 * @param change - what changes
 * @returns the new settings, or the same when its new name in code is taken
 */
export function changeFlag(settings: WorldSettingsJson, id: string, change: Partial<Omit<Flag, "id">>): WorldSettingsJson {
  if (change.key !== undefined && isKeyTaken(settings, id, change.key)) return settings;
  return { ...settings, flags: settings.flags.map((flag) => (flag.id === id ? { ...flag, ...change } : flag)) };
}

/**
 * Changes a variable.
 *
 * @param settings - the settings
 * @param id - the variable's id
 * @param change - what changes
 * @returns the new settings, or the same when its new name in code is taken
 */
export function changeVariable(settings: WorldSettingsJson, id: string, change: Partial<Omit<Variable, "id">>): WorldSettingsJson {
  if (change.key !== undefined && isKeyTaken(settings, id, change.key)) return settings;
  return { ...settings, variables: settings.variables.map((variable) => (variable.id === id ? { ...variable, ...change } : variable)) };
}

/**
 * Adds a variant that follows the season or month. The person gives it the name the maps use.
 *
 * @param settings - the settings
 * @param dimension - its first name, from {@link newKey}, made once for the change and not in it: the change may run again
 * @returns the new settings, or the same when a variant has the name
 */
export function addBinding(settings: WorldSettingsJson, dimension: string): WorldSettingsJson {
  if (settings.bindings.some((binding) => binding.dimension === dimension)) return settings;
  return { ...settings, bindings: [...settings.bindings, { dimension, source: "PERIOD" }] };
}

/**
 * Gives a variant another dimension and keeps what it follows.
 *
 * @param settings - the settings
 * @param dimension - the variant's dimension
 * @param next - the new one
 * @returns the new settings, or the same when another variant has the new one
 */
export function renameBinding(settings: WorldSettingsJson, dimension: string, next: string): WorldSettingsJson {
  if (next !== dimension && settings.bindings.some((binding) => binding.dimension === next)) return settings;
  return { ...settings, bindings: settings.bindings.map((binding) => (binding.dimension === dimension ? { ...binding, dimension: next } : binding)) };
}

/**
 * Changes what a variant follows.
 *
 * @param settings - the settings
 * @param dimension - the variant's dimension
 * @param follows - what it follows; a flag or a choice with its name, as the server takes no other
 * @returns the new settings
 */
export function followBinding(settings: WorldSettingsJson, dimension: string, follows: Omit<VariantBindingJson, "dimension">): WorldSettingsJson {
  return { ...settings, bindings: settings.bindings.map((binding) => (binding.dimension === dimension ? { dimension, ...follows } : binding)) };
}

/**
 * Removes a variant.
 *
 * @param settings - the settings
 * @param dimension - the variant's dimension
 * @returns the new settings
 */
export function removeBinding(settings: WorldSettingsJson, dimension: string): WorldSettingsJson {
  return { ...settings, bindings: settings.bindings.filter((binding) => binding.dimension !== dimension) };
}
