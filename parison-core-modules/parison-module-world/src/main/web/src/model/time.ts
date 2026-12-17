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
 * The game calendar's arithmetic in the browser, the same as the server's: game days that may run past midnight,
 * clock texts, and the date of a day.
 *
 * @remarks
 * A game time keeps the minute since the midnight of its day's date, from 0 to 2879, so a day from 05:00 to 29:00
 * keeps 02:00 at night on the same game day (minute 1560). Every move goes through the absolute minute
 * (`day * 1440 + minute`) and back through the day window, so no move can drop or double a minute.
 *
 * @packageDocumentation
 */

import type { CalendarJson, DayWindowJson, GameTimeJson, WorldSettingsJson } from "../api.ts";

/** Minutes in a clock day. */
export const MINUTES_PER_DAY = 1440;

/** The last minute a game time may hold, exclusive. */
export const GAME_DAY_MINUTES = 2 * MINUTES_PER_DAY;

/** The plain calendar: a day from 00:00 to 24:00, a seven-day week, no seasons. */
export const PLAIN_CALENDAR: CalendarJson = {
  day: { start: 0, end: MINUTES_PER_DAY },
  weekdays: [
    { key: "monday", name: "Monday" },
    { key: "tuesday", name: "Tuesday" },
    { key: "wednesday", name: "Wednesday" },
    { key: "thursday", name: "Thursday" },
    { key: "friday", name: "Friday" },
    { key: "saturday", name: "Saturday" },
    { key: "sunday", name: "Sunday" },
  ],
  periodKind: "SEASONS",
  periods: [],
};

/** The stock weekday names by key, in English, German and Japanese. */
const STOCK_WEEKDAYS: Readonly<Record<string, readonly [string, string, string]>> = {
  monday: ["Monday", "Montag", "月曜日"],
  mon: ["Monday", "Montag", "月曜日"],
  tuesday: ["Tuesday", "Dienstag", "火曜日"],
  tue: ["Tuesday", "Dienstag", "火曜日"],
  wednesday: ["Wednesday", "Mittwoch", "水曜日"],
  wed: ["Wednesday", "Mittwoch", "水曜日"],
  thursday: ["Thursday", "Donnerstag", "木曜日"],
  thu: ["Thursday", "Donnerstag", "木曜日"],
  friday: ["Friday", "Freitag", "金曜日"],
  fri: ["Friday", "Freitag", "金曜日"],
  saturday: ["Saturday", "Samstag", "土曜日"],
  sat: ["Saturday", "Samstag", "土曜日"],
  sunday: ["Sunday", "Sonntag", "日曜日"],
  sun: ["Sunday", "Sonntag", "日曜日"],
};

/** The stock season names by key, in English, German and Japanese. */
const STOCK_SEASONS: Readonly<Record<string, readonly [string, string, string]>> = {
  spring: ["Spring", "Frühling", "春"],
  summer: ["Summer", "Sommer", "夏"],
  fall: ["Fall", "Herbst", "秋"],
  autumn: ["Autumn", "Herbst", "秋"],
  winter: ["Winter", "Winter", "冬"],
};

/**
 * Returns how a weekday or season reads in a language. Calendars start with English stock names; while a day keeps
 * the English stock name of its key it reads in the person's language, and a name the author set stays as it is. The
 * stored calendar is never rewritten. The server's calendar names follow the same table.
 *
 * @param stock - the stock names by key
 * @param entry - the weekday or period
 * @param language - the language tag, such as `de` or `de-CH`
 * @returns the name to show
 */
function shownName(stock: Readonly<Record<string, readonly [string, string, string]>>, entry: { key: string; name: string }, language: string): string {
  const names = Object.hasOwn(stock, entry.key) ? stock[entry.key] : undefined;
  if (names === undefined || names[0] !== entry.name) {
    return entry.name;
  }
  const primary = language.toLowerCase().split(/[-_]/, 1)[0];
  return primary === "de" ? names[1] : primary === "ja" ? names[2] : entry.name;
}

/**
 * Returns how a weekday reads in a language: its stock name in that language while it keeps the English stock name
 * of its key, otherwise its own name.
 *
 * @param weekday - the weekday
 * @param language - the language tag
 * @returns the name to show
 */
export function weekdayName(weekday: { key: string; name: string }, language: string): string {
  return shownName(STOCK_WEEKDAYS, weekday, language);
}

/**
 * Returns how a period reads in a language: a season that keeps the English stock name of its key reads in that
 * language; months and renamed periods keep their names.
 *
 * @param period - the period
 * @param language - the language tag
 * @returns the name to show
 */
export function periodName(period: { key: string; name: string }, language: string): string {
  return shownName(STOCK_SEASONS, period, language);
}

/** The world settings of a project without a world document. */
export const EMPTY_SETTINGS: WorldSettingsJson = { calendar: PLAIN_CALENDAR, flags: [], variables: [], bindings: [] };

/** The pattern of calendar keys: weekdays and periods. */
export const CALENDAR_KEY = /^[a-z][a-z0-9-]{0,31}$/;

/** The pattern of flag and variable keys. */
export const DECLARATION_KEY = /^[a-z][a-z0-9_]{0,63}$/;

/**
 * Returns the game time of a clock moment: before the day window's start the moment belongs to the previous game day.
 *
 * @param window - the game day
 * @param clockDay - the day of the date, which may be negative
 * @param clockMinute - the clock minute, 0 to 1439
 * @returns the game time
 * @throws Error if the clock minute is out of range or not whole
 */
export function gameTimeOf(window: DayWindowJson, clockDay: number, clockMinute: number): GameTimeJson {
  if (!Number.isInteger(clockMinute) || clockMinute < 0 || clockMinute >= MINUTES_PER_DAY || !Number.isInteger(clockDay)) {
    throw new Error(`A clock moment is a whole day and a minute from 0 to 1439, not ${clockDay}/${clockMinute}`);
  }
  return clockMinute < window.start ? { day: clockDay - 1, minute: clockMinute + MINUTES_PER_DAY } : { day: clockDay, minute: clockMinute };
}

/**
 * Returns the absolute minute of a game time: minutes since the midnight of day 0.
 *
 * @param time - the game time
 * @returns the absolute minute
 */
export function absoluteMinute(time: GameTimeJson): number {
  return time.day * MINUTES_PER_DAY + time.minute;
}

/**
 * Returns the game time of an absolute minute in a calendar's day window.
 *
 * @param window - the game day
 * @param absolute - minutes since the midnight of day 0, whole
 * @returns the game time
 */
export function timeAt(window: DayWindowJson, absolute: number): GameTimeJson {
  const clockDay = Math.floor(absolute / MINUTES_PER_DAY);
  return gameTimeOf(window, clockDay, absolute - clockDay * MINUTES_PER_DAY);
}

/**
 * Tells whether a value is a game time: a whole day and a whole minute from 0 to 2879.
 *
 * @param value - the value
 * @returns `true` for a game time
 */
export function isGameTime(value: unknown): value is GameTimeJson {
  if (typeof value !== "object" || value === null) {
    return false;
  }
  const { day, minute } = value as { readonly day?: unknown; readonly minute?: unknown };
  return Number.isSafeInteger(day) && Number.isInteger(minute) && (minute as number) >= 0 && (minute as number) < GAME_DAY_MINUTES;
}

/**
 * Writes a clock minute as text, `18:40`; a minute of the game-day axis past midnight shows its clock time.
 *
 * @param minute - minutes since midnight, any whole number
 * @returns the text
 */
export function clockText(minute: number): string {
  const clock = ((minute % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY;
  return `${String(Math.floor(clock / 60)).padStart(2, "0")}:${String(clock % 60).padStart(2, "0")}`;
}

/**
 * Reads a clock text such as `18:40`, `6:05`, `1840` or `18`, as people type it.
 *
 * @param text - the text
 * @returns the clock minute from 0 to 1439, or `null` when the text is not a time
 */
export function parseClock(text: string): number | null {
  const trimmed = text.trim();
  const match = /^(\d{1,2})(?:[:.h]?(\d{2}))?$/.exec(trimmed);
  if (match === null) {
    return null;
  }
  const hours = Number(match[1]);
  const minutes = match[2] === undefined ? 0 : Number(match[2]);
  if (hours > 23 || minutes > 59) {
    return null;
  }
  return hours * 60 + minutes;
}

/**
 * Places a clock minute on the game-day axis of a window: before the day starts it is the night after it.
 *
 * @param window - the game day
 * @param clockMinute - the clock minute, 0 to 1439
 * @returns the minute on the game-day axis, `window.start` to `window.start + 1439`
 */
export function onGameDay(window: DayWindowJson, clockMinute: number): number {
  return clockMinute < window.start ? clockMinute + MINUTES_PER_DAY : clockMinute;
}

/** A date of the game calendar. */
export interface GameDateView {
  /** The game day. */
  readonly day: number;
  /** The weekday's index in the week. */
  readonly weekday: number;
  /** The period's index in the year, or `null` without periods. */
  readonly period: number | null;
  /** The day of the period, from 1; 1 without periods. */
  readonly dayOfPeriod: number;
  /** The year, from 1; 1 without periods. */
  readonly year: number;
}

/**
 * Returns the date of a game day, as the server's calendar does.
 *
 * @param calendar - the calendar
 * @param day - the game day
 * @returns the date
 */
export function dateOf(calendar: CalendarJson, day: number): GameDateView {
  const weeks = Math.max(1, calendar.weekdays.length);
  const weekday = ((day % weeks) + weeks) % weeks;
  const year = calendar.periods.reduce((sum, period) => sum + period.days, 0);
  if (calendar.periods.length === 0 || year <= 0) {
    return { day, weekday, period: null, dayOfPeriod: 1, year: 1 };
  }
  let rest = ((day % year) + year) % year;
  for (let index = 0; index < calendar.periods.length; index++) {
    const period = calendar.periods[index];
    if (period !== undefined && rest < period.days) {
      return { day, weekday, period: index, dayOfPeriod: rest + 1, year: Math.floor(day / year) + 1 };
    }
    rest -= period?.days ?? 0;
  }
  return { day, weekday, period: null, dayOfPeriod: 1, year: 1 };
}

/**
 * Returns the first game day of a period in a year, for jumping to "Summer 1".
 *
 * @param calendar - the calendar
 * @param period - the period's index
 * @param year - the year, from 1
 * @returns the game day
 */
export function firstDayOf(calendar: CalendarJson, period: number, year: number): number {
  const length = calendar.periods.reduce((sum, each) => sum + each.days, 0);
  const before = calendar.periods.slice(0, Math.max(0, period)).reduce((sum, each) => sum + each.days, 0);
  return (Math.max(1, year) - 1) * length + before;
}

/**
 * Tells what is wrong with a day window, or `null` when it is a valid game day.
 *
 * @param window - the window
 * @returns `"start"` for a start outside 00:00 to 23:59, `"end"` for an end not after the start or more than a day
 *   after it, else `null`
 */
export function dayWindowProblem(window: DayWindowJson): "start" | "end" | null {
  if (!Number.isInteger(window.start) || window.start < 0 || window.start >= MINUTES_PER_DAY) {
    return "start";
  }
  if (!Number.isInteger(window.end) || window.end <= window.start || window.end - window.start > MINUTES_PER_DAY) {
    return "end";
  }
  return null;
}
