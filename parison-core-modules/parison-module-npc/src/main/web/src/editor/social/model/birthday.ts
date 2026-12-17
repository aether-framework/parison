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
 * A birthday read against the world's calendar: the seasons or months to choose from, the days the chosen one has,
 * and whether the stored birthday still fits a calendar that changed since.
 *
 * @remarks
 * A stored birthday is never changed or dropped because the calendar changed: a season that is gone, or a day past
 * the end of a shortened month, stays stored and shown with a sentence saying it no longer fits, until the person
 * picks another.
 *
 * @packageDocumentation
 */

import type { CalendarJson, PeriodJson, PeriodKindJson } from "@parison-api/core.world";

import type { BirthdayJson } from "./social.ts";

/** A season or month as the picker offers it. */
export interface PeriodChoice {
  /** The key the birthday stores. */
  readonly key: string;
  /** How it reads for the person, or the stored key when the calendar no longer has it. */
  readonly name: string;
  /** How many days it lasts; `null` when the calendar no longer has it. */
  readonly days: number | null;
  /** Whether the calendar has it; `false` only for the stored one the calendar dropped. */
  readonly inCalendar: boolean;
}

/** How a birthday is picked. */
export type BirthdayPicker =
  | {
      /** No calendar with seasons or months: the season or month is typed. */
      readonly kind: "free";
    }
  | {
      /** Chosen from the calendar. */
      readonly kind: "calendar";
      /** Whether the calendar's periods are seasons or months. */
      readonly periodKind: PeriodKindJson;
      /** The choices in the calendar's order, then the stored period when the calendar no longer has it. */
      readonly periods: readonly PeriodChoice[];
      /** The stored period, as a choice; `null` while no birthday is stored. */
      readonly period: PeriodChoice | null;
      /** What no longer fits the calendar; `null` when everything does. */
      readonly misfit: BirthdayMisfit | null;
    };

/** What of a stored birthday the calendar no longer has. */
export type BirthdayMisfit =
  | {
      /** The season or month is not in the calendar. */
      readonly kind: "period";
      /** The stored key. */
      readonly key: string;
    }
  | {
      /** The day is past the end of the season or month. */
      readonly kind: "day";
      /** The period's name. */
      readonly name: string;
      /** The stored day. */
      readonly day: number;
      /** How many days the period has. */
      readonly days: number;
    };

/** Why a typed day is not stored. */
export type DayRefusal = "notDay" | "pastEnd" | "tooLarge";

/** Why a typed season or month is not stored: nothing was typed, or it cannot be a key of a calendar. */
export type PeriodRefusal = "missing" | "notKey";

/** The form of a calendar's keys, as the server checks it. */
const PERIOD_KEY = /^[a-z][a-z0-9-]{0,31}$/u;

/** The last day a birthday may have while no calendar bounds it. */
export const LAST_DAY = 9999;

/**
 * Reads how a birthday is picked.
 *
 * @param calendar - the world's calendar, or `null` when the project has none
 * @param birthday - the stored birthday, if any
 * @param nameOf - how a season or month reads for the person; its name in the calendar by default
 * @returns the picker
 */
export function birthdayPicker(calendar: CalendarJson | null, birthday: BirthdayJson | undefined, nameOf: (period: PeriodJson) => string = (period) => period.name): BirthdayPicker {
  if (calendar === null || calendar.periods.length === 0) return { kind: "free" };
  const periods: PeriodChoice[] = calendar.periods.map((period) => ({ key: period.key, name: nameOf(period), days: period.days, inCalendar: true }));
  let period: PeriodChoice | null = null;
  let misfit: BirthdayMisfit | null = null;
  if (birthday !== undefined) {
    const found = periods.find((choice) => choice.key === birthday.period);
    if (found === undefined) {
      period = { key: birthday.period, name: birthday.period, days: null, inCalendar: false };
      periods.push(period);
      misfit = { kind: "period", key: birthday.period };
    } else {
      period = found;
      if (found.days !== null && birthday.day > found.days) misfit = { kind: "day", name: found.name, day: birthday.day, days: found.days };
    }
  }
  return { kind: "calendar", periodKind: calendar.periodKind, periods, period, misfit };
}

/**
 * The birthday a new one starts as: the first day of the calendar's first season or month.
 *
 * @param calendar - the world's calendar, or `null`
 * @returns the birthday, or `null` when there is no season or month to choose from: the person names one first, and a
 *   birthday without one is never stored
 */
export function firstBirthday(calendar: CalendarJson | null): BirthdayJson | null {
  const first = calendar?.periods[0];
  return first === undefined ? null : { period: first.key, day: 1 };
}

/**
 * Reads a typed season or month as the key a calendar would give it: lower case, hyphens for spaces, and plain
 * letters for accented ones, so "Early Spring" is stored as `early-spring` and "Frühling" as `fruehling`.
 *
 * @param text - what the person typed
 * @returns the key, or why it is refused
 */
export function readPeriod(text: string): { readonly key: string } | PeriodRefusal {
  if (text.trim() === "") return "missing";
  const key = text
    .trim()
    .toLowerCase()
    .normalize("NFC")
    .replaceAll("ä", "ae")
    .replaceAll("ö", "oe")
    .replaceAll("ü", "ue")
    .replaceAll("ß", "ss")
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/gu, "")
    .replace(/[\s_]+/gu, "-");
  return PERIOD_KEY.test(key) ? { key } : "notKey";
}

/**
 * Reads a typed day, refusing what is no day of the period; a refused day is never stored.
 *
 * @param text - what the person typed
 * @param period - the chosen period; its `days` bound the day when the calendar has it
 * @returns the day, or why it is refused
 */
export function readDay(text: string, period: PeriodChoice | null): number | DayRefusal {
  const trimmed = text.trim();
  if (!/^[0-9]+$/u.test(trimmed)) return "notDay";
  const day = Number.parseInt(trimmed, 10);
  if (day < 1) return "notDay";
  if (period?.days !== undefined && period.days !== null && day > period.days) return "pastEnd";
  return day > LAST_DAY ? "tooLarge" : day;
}
