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
 * Clock times of a game day as the schedule editor reads and writes them: minutes since the day's midnight, from 0 to
 * 2879, so a day that runs past midnight keeps its night hours on the same day.
 *
 * @packageDocumentation
 */

/** Minutes in a day. */
export const MINUTES_PER_DAY = 1440;

/** The first minute that is no stop time: stop times run over two days at most. */
export const MINUTE_LIMIT = 2 * MINUTES_PER_DAY;

/**
 * Writes a minute as a clock time, `HH:MM`, on the clock face: minute 1500 is `01:00` (of the next day).
 *
 * @param minute - the minute, 0 to 2879
 * @returns the clock time
 */
export function clockText(minute: number): string {
  const inDay = ((Math.floor(minute) % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY;
  const hours = Math.floor(inDay / 60);
  const minutes = inDay % 60;
  return `${String(hours).padStart(2, "0")}:${String(minutes).padStart(2, "0")}`;
}

/**
 * Tells whether a minute lies on the next day.
 *
 * @param minute - the minute, 0 to 2879
 * @returns whether it is 24:00 or later
 */
export function nextDay(minute: number): boolean {
  return minute >= MINUTES_PER_DAY;
}

/**
 * Reads a clock time typed by a person: `H:MM`, `HH:MM`, `HHMM` or `HH`, hours 0 to 23.
 *
 * @param text - what was typed
 * @returns the minute of the day, 0 to 1439, or `null` when the text is no clock time
 */
export function parseClock(text: string): number | null {
  const trimmed = text.trim();
  const match = /^(\d{1,2})(?::?(\d{2}))?$/.exec(trimmed);
  if (match === null) return null;
  const hours = Number(match[1]);
  const minutes = match[2] === undefined ? 0 : Number(match[2]);
  if (hours > 23 || minutes > 59) return null;
  return hours * 60 + minutes;
}
