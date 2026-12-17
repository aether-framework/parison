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
 * Times and language names in the language of the interface.
 *
 * @packageDocumentation
 */

/** The steps of a relative time, from the smallest unit up: how many of one unit make the next. */
const STEPS: readonly (readonly [Intl.RelativeTimeFormatUnit, number])[] = [
  ["second", 60],
  ["minute", 60],
  ["hour", 24],
  ["day", 7],
  ["week", 4.35],
  ["month", 12],
  ["year", Number.POSITIVE_INFINITY],
];

/**
 * Describes a moment relative to now, for example "3 hours ago" or "vor 3 Stunden".
 *
 * @remarks
 * The unit is the largest one in which the distance is at least one: seconds below a minute, minutes below an hour,
 * and so on up to years. Yesterday and tomorrow are named as such where the language has words for them.
 *
 * @example
 * ```ts
 * relativeTime("2026-11-25T10:00:00Z", "en", Date.parse("2026-11-25T13:00:00Z")); // "3 hours ago"
 * ```
 *
 * @param iso - the moment as an ISO 8601 string
 * @param language - the language tag of the interface
 * @param now - the current time in milliseconds since the epoch; defaults to `Date.now()`
 * @returns the description
 */
export function relativeTime(iso: string, language: string, now: number = Date.now()): string {
  const format = new Intl.RelativeTimeFormat(language, { numeric: "auto" });
  let amount = (new Date(iso).getTime() - now) / 1000;
  for (const [unit, size] of STEPS) {
    if (Math.abs(amount) < size) {
      return format.format(Math.round(amount), unit);
    }
    amount /= size;
  }
  return format.format(Math.round(amount), "year");
}

/**
 * Formats a moment as a medium date and a short time, for example "Nov 25, 2026, 2:02 PM".
 *
 * @remarks
 * Meant for the tooltip beside a {@link relativeTime}, so the exact moment is one hover away.
 *
 * @param iso - the moment as an ISO 8601 string
 * @param language - the language tag of the interface
 * @returns the formatted moment
 */
export function absoluteTime(iso: string, language: string): string {
  return new Intl.DateTimeFormat(language, { dateStyle: "medium", timeStyle: "short" }).format(new Date(iso));
}

/**
 * Names a language in the language of the interface, falling back to its code.
 *
 * @remarks
 * The server accepts every well-formed language tag, also ones the browser cannot name (`en-US-x1`, `abc-12`), and
 * `Intl.DisplayNames` throws on those rather than returning the code; this function returns the code then.
 *
 * @example
 * ```ts
 * languageName("de", "en"); // "German"
 * languageName("en-US-x1", "en"); // "en-US-x1"
 * ```
 *
 * @param code - the language tag
 * @param uiLanguage - the language of the interface
 * @returns the language's name, or `code` if it has none
 */
export function languageName(code: string, uiLanguage: string): string {
  try {
    return new Intl.DisplayNames([uiLanguage], { type: "language", fallback: "code" }).of(code) ?? code;
  } catch {
    return code;
  }
}
