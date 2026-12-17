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
 * Puts what the game remembers during a play-through into words: the clock as a time of day, a flag as set or not,
 * a number in the person's language, and the name of a flag, variable, input or fact without its kind in front.
 *
 * @packageDocumentation
 */

import type { PlayValue } from "./wire.ts";

/** The words the play tab says around the remembered values, in the person's language. */
export interface RememberedWords {
  /** The name of the clock, such as "Time of day". */
  readonly minute: string;
  /** The name of the day of the week. */
  readonly weekday: string;
  /** The name of the part of the day. */
  readonly period: string;
  /** A flag that is set. */
  readonly on: string;
  /** A flag that is not set. */
  readonly off: string;
}

/** One remembered value as a person reads it. */
export interface RememberedRow {
  /** What it is called. */
  readonly name: string;
  /** What it is. */
  readonly value: string;
}

/** The kinds the server puts in front of a name, with the colon. */
const KINDS = ["flag:", "variable:", "input:", "fact:"] as const;

/** Minutes in a day. */
const DAY = 24 * 60;

/**
 * Takes the plain value out of a value the server tagged with its type (`{"integer": 5}`, `{"text": "monday"}`).
 *
 * @param value - the value as the server sent it
 * @returns the plain value, or the value itself when it carries no known tag
 */
function plain(value: PlayValue | undefined): PlayValue | undefined {
  if (value === null || typeof value !== "object") return value;
  for (const tag of ["integer", "decimal", "text"] as const) {
    const inner = value[tag];
    if (typeof inner === "number" || typeof inner === "string") return inner;
  }
  return value;
}

/**
 * Writes a minute of the day as a clock time, such as `20:00`.
 *
 * @param minute - the minutes since midnight
 * @returns the time of day
 */
function clock(minute: number): string {
  const within = ((Math.trunc(minute) % DAY) + DAY) % DAY;
  return `${String(Math.floor(within / 60)).padStart(2, "0")}:${String(within % 60).padStart(2, "0")}`;
}

/**
 * Puts one remembered value into words.
 *
 * @example
 * ```ts
 * remembered("minute", { integer: 1200 }, "en", words); // { name: "Time of day", value: "20:00" }
 * remembered("flag:met_guard", { integer: 1 }, "en", words); // { name: "met_guard", value: "set" }
 * ```
 *
 * @param key - the name the server gave it, such as `minute`, `weekday` or `variable:gold`
 * @param value - the value, or `undefined` when there was none
 * @param language - the person's language, for numbers
 * @param words - the words around the values
 * @returns the name and the value as a person reads them
 */
export function remembered(key: string, value: PlayValue | undefined, language: string, words: RememberedWords): RememberedRow {
  const kind = KINDS.find((prefix) => key.startsWith(prefix));
  const name = key === "minute" || key === "weekday" || key === "period" ? words[key] : kind === undefined ? key : key.slice(kind.length);
  const inner = plain(value);
  if (inner === undefined || inner === null) return { name, value: "–" };
  if (key === "minute" && typeof inner === "number") return { name, value: clock(inner) };
  if (kind === "flag:" && typeof inner === "number") return { name, value: inner === 0 ? words.off : words.on };
  if (typeof inner === "number") return { name, value: new Intl.NumberFormat(language).format(inner) };
  if (typeof inner === "boolean") return { name, value: inner ? words.on : words.off };
  return { name, value: typeof inner === "string" ? inner : JSON.stringify(inner) };
}
