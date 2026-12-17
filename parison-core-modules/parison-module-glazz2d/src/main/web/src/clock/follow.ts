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
 * Turns the light preview's view settings and the world clock's moment into what the preview draws: the moment of the
 * day, the weather and the season. A setting set to follow the clock reads it; any other keeps its value.
 *
 * @packageDocumentation
 */

import { momentOf, SEASONS, WEATHERS } from "../shader.ts";
import type { Season, TimeOfDay, Weather } from "../shader.ts";
import type { MomentLike } from "./worldClock.ts";

/** The choice that follows the world clock, in each of the three settings. */
export const CLOCK = "clock";

/** The situation input of the clock that holds the weather Glazz2D assumes. */
export const WEATHER_INPUT = "core.glazz2d/weather";

/** The days of one season in the engine's calendar. */
const SEASON_DAYS = 28;

/** The minutes of a day on the clock face. */
const DAY_MINUTES = 1440;

/** The fewest game minutes between two redraws while the clock runs. */
const LEAST_STEP = 10;

/** The three settings, as chosen. */
export interface LightSettings {
  /** The time of day, `off` or `clock`. */
  readonly time: TimeOfDay | typeof CLOCK;
  /** The weather or `clock`. */
  readonly weather: Weather | typeof CLOCK;
  /** The season, `none` or `clock`. */
  readonly season: Season | "none" | typeof CLOCK;
}

/** What the preview draws. */
export interface Followed {
  /** The moment as a fraction of the day, or `null` for no light of the day. */
  readonly at: number | null;
  /** The weather. */
  readonly weather: Weather;
  /** The season whose colors show, or `null`. */
  readonly season: Season | null;
  /** Whether a setting follows the clock and there is none. */
  readonly missing: boolean;
}

/**
 * Computes what the preview draws.
 *
 * @param settings - the settings
 * @param moment - the clock's moment, or `null` without a clock
 * @param properties - the map's properties, for the moments the named times stand for
 * @returns what the preview draws
 */
export function followed(settings: LightSettings, moment: MomentLike | null, properties: Readonly<Record<string, string>> = {}): Followed {
  const follows = settings.time === CLOCK || settings.weather === CLOCK || settings.season === CLOCK;
  const at = settings.time === CLOCK ? (moment === null ? null : (moment.time.minute % DAY_MINUTES) / DAY_MINUTES) : momentOf(properties, settings.time);
  const input = moment?.inputs[WEATHER_INPUT];
  const weather: Weather =
    settings.weather !== CLOCK ? settings.weather : input !== undefined && (WEATHERS as readonly string[]).includes(input) ? (input as Weather) : "clear";
  const season: Season | null =
    settings.season === CLOCK
      ? moment === null
        ? null
        : (SEASONS[Math.floor(Math.max(0, moment.time.day) / SEASON_DAYS) % SEASONS.length] ?? null)
      : settings.season === "none"
        ? null
        : settings.season;
  return { at, weather, season, missing: follows && moment === null };
}

/**
 * Computes a key that changes only when what the preview draws can change: the clock's minute counts in steps, wider
 * while the clock runs fast, so a running clock redraws the map a few times a second at most.
 *
 * @param settings - the settings
 * @param moment - the clock's moment, or `null` without a clock
 * @returns the key
 */
export function redrawKey(settings: LightSettings, moment: MomentLike | null): string {
  if (moment === null) {
    return "none";
  }
  const step = Math.max(LEAST_STEP, Math.floor(moment.speed / 2));
  const minute = settings.time === CLOCK ? String(Math.floor((moment.time.minute % DAY_MINUTES) / step)) : "";
  const weather = settings.weather === CLOCK ? (moment.inputs[WEATHER_INPUT] ?? "") : "";
  const season = settings.season === CLOCK ? String(Math.floor(Math.max(0, moment.time.day) / SEASON_DAYS) % SEASONS.length) : "";
  return `${minute}|${weather}|${season}`;
}

/**
 * Moves a moment's minute back to the start of its redraw step, so the light drawn changes only when
 * {@link redrawKey} does.
 *
 * @param moment - the clock's moment
 * @returns the moment with its minute snapped
 */
export function snapped(moment: MomentLike): MomentLike {
  const step = Math.max(LEAST_STEP, Math.floor(moment.speed / 2));
  return { ...moment, time: { day: moment.time.day, minute: moment.time.minute - (moment.time.minute % step) } };
}
