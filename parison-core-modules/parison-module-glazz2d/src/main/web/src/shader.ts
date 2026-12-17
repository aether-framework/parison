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
 * The look of the game's shader over a map, as veils of color the map's painter lays over it: the season's grading,
 * the clouds of the weather, the glow of dusk and the dark of night, computed from the map's own `env.*` and
 * `weather.*` properties with the game's formulas.
 *
 * @remarks
 * The game's shader multiplies the scene by tints per channel. A painter only blends a color over the map, so each
 * effect becomes one veil whose color and opacity come closest to the shader's result on a mid-tone scene. The veils
 * are static per image tile, which the map draws once and keeps: the preview costs nothing per frame, also where the
 * browser draws in software. Night is capped so the map stays readable under it.
 *
 * @packageDocumentation
 */

/** A time of day the preview shows, or none. */
export type TimeOfDay = "off" | "morning" | "noon" | "evening" | "night";

/** The weather the preview shows. */
export type Weather = "clear" | "overcast" | "rain" | "snow";

/** A season whose grading the preview shows. */
export type Season = "spring" | "summer" | "fall" | "winter";

/** The times of day the setting offers. */
export const TIMES: readonly TimeOfDay[] = ["off", "morning", "noon", "evening", "night"];

/** The weathers the setting offers. */
export const WEATHERS: readonly Weather[] = ["clear", "overcast", "rain", "snow"];

/** The seasons the setting offers, besides none. */
export const SEASONS: readonly Season[] = ["spring", "summer", "fall", "winter"];

/** One veil of color over the map. */
export interface Veil {
  /** What the veil stands for, a key of the module's strings. */
  readonly effect: "grading" | "clouds" | "dusk" | "night";
  /** The color as CSS. */
  readonly css: string;
  /** The opacity, from 0 to 1. */
  readonly opacity: number;
}

/** What the preview draws: its veils from the bottom, and the falling particles of the weather, if any. */
export interface Look {
  /** The veils, bottom first. */
  readonly veils: readonly Veil[];
  /** The particles that fall, or `null` for none. */
  readonly particles: "rain" | "snow" | null;
  /** The color of the particles, the first of the map's `weather.<kind>.colors`, or the game's own. */
  readonly particleColor: string;
}

/** The most a night veil darkens, so the map stays readable under it. */
export const NIGHT_CAP = 0.62;

/** The time of day of each named stop when the map does not name them, as fractions of a day. */
const DEFAULT_STOPS: Readonly<Record<Exclude<TimeOfDay, "off">, number>> = {
  morning: 0.27,
  noon: 0.5,
  evening: 0.77,
  night: 1.0,
};

/**
 * Computes what the preview draws for the chosen settings.
 *
 * @param properties - the map's properties by name, as text
 * @param time - the time of day, or `off`
 * @param weather - the weather
 * @param season - the season whose grading shows, or `null` for none
 * @returns the veils and particles; no veil when nothing is chosen
 *
 * @example
 * ```ts
 * const look = lookOf({ "env.night.tint": "0.30,0.36,0.60" }, "night", "clear", null);
 * // look.veils: [{ effect: "night", css: "rgb(…)", opacity: 0.6… }]
 * ```
 */
export function lookOf(properties: Readonly<Record<string, string>>, time: TimeOfDay, weather: Weather, season: Season | null): Look {
  return lookAt(properties, momentOf(properties, time), weather, season);
}

/**
 * Finds the moment of the day a named time stands for: the map's own stop for it, or the game's default.
 *
 * @param properties - the map's properties by name, as text
 * @param time - the time of day, or `off`
 * @returns the moment as a fraction of the day, or `null` for `off`
 */
export function momentOf(properties: Readonly<Record<string, string>>, time: TimeOfDay): number | null {
  if (time === "off") {
    return null;
  }
  const stops = (properties["env.tod.stops"] ?? "").split(",").map(Number);
  const names = (properties["env.tod.names"] ?? "morning,noon,evening,night").split(",").map((name) => name.trim());
  const index = names.indexOf(time);
  return index >= 0 && Number.isFinite(stops[index]) ? (stops[index] as number) : DEFAULT_STOPS[time];
}

/**
 * Computes what the preview draws at a moment of the day, such as the world clock's: the light changes smoothly
 * through the day, as in the game.
 *
 * @param properties - the map's properties by name, as text
 * @param at - the moment as a fraction of the day, 0.5 being noon, or `null` for no light of the day
 * @param weather - the weather
 * @param season - the season whose grading shows, or `null` for none
 * @returns the veils and particles
 *
 * @example
 * ```ts
 * const look = lookAt({}, 18.5 / 24, "clear", null);
 * // the evening glow, as at half past six
 * ```
 */
export function lookAt(properties: Readonly<Record<string, string>>, at: number | null, weather: Weather, season: Season | null): Look {
  const veils: Veil[] = [];
  if (season !== null) {
    const mul = vec3(properties[`env.grade.${season}.mul`], [1, 1, 1]);
    const strongest = Math.max(...mul);
    const spread = strongest - Math.min(...mul);
    if (strongest > 0 && spread > 0.001) {
      veils.push({ effect: "grading", css: rgb(mul.map((channel) => channel / strongest)), opacity: clamp(spread * 1.5, 0, 0.14) });
    }
  }
  const overcast = weather === "clear" ? 0 : weather === "overcast" ? 0.8 : number(properties[`weather.${weather}.overcast`], weather === "rain" ? 1 : 0.65);
  if (overcast > 0) {
    const tint = vec3(properties["weather.overcast.tint"], [0.82, 0.85, 0.9]);
    const mix = number(properties["weather.overcast.mix"], 0.85);
    veils.push({ effect: "clouds", css: rgb(tint.map((channel) => channel * 0.62)), opacity: clamp(overcast * mix * 0.32, 0, 0.4) });
  }
  if (at !== null) {
    const sun = Math.cos((at - 0.5) * 2 * Math.PI);
    const daylight = smoothstep(number(properties["env.daylight.sun_lo"], -0.3), number(properties["env.daylight.sun_hi"], 0.35), sun);
    const width = number(properties["env.dusk.width"], 0.5);
    const glow = number(properties["env.dusk.strength"], 0.55) * (1 - smoothstep(0, width, Math.abs(sun - number(properties["env.dusk.center"], 0.05))));
    const dusk = glow * (1 - overcast * number(properties["env.dusk.overcast_damp"], 0.6));
    if (dusk > 0.01) {
      const tint = vec3(properties["env.dusk.tint"], [1.1, 0.9, 0.74]);
      const strongest = Math.max(...tint);
      veils.push({ effect: "dusk", css: rgb(tint.map((channel) => (strongest > 0 ? channel / strongest : channel))), opacity: clamp(dusk * 0.3, 0, 0.3) });
    }
    const darkness = 1 - daylight;
    if (darkness > 0.01) {
      const tint = vec3(properties["env.night.tint"], [0.3, 0.36, 0.6]);
      const lift = vec3(properties["env.night.lift"], [0.01, 0.014, 0.035]);
      const mean = (tint[0] + tint[1] + tint[2]) / 3;
      veils.push({
        effect: "night",
        css: rgb(tint.map((channel, at2) => channel * 0.35 + (lift[at2] ?? 0))),
        opacity: clamp(darkness * (1 - mean) * 1.08, 0, NIGHT_CAP),
      });
    }
  }
  const falling = weather === "rain" || weather === "snow" ? weather : null;
  const first = (properties[`weather.${weather}.colors`] ?? "").split(",")[0]?.trim() ?? "";
  const particleColor = /^#[0-9a-fA-F]{6}$/.test(first) ? first : weather === "snow" ? "#fafcff" : "#b4c8eb";
  return { veils, particles: falling, particleColor };
}

/**
 * Places the falling particles of a frame inside an area: a fixed number per area, each moving on its own
 * line, so the same time always gives the same picture.
 *
 * @param kind - rain or snow
 * @param area - the world rectangle in view
 * @param time - the wall time in milliseconds
 * @param most - the most particles drawn, which keeps a frame cheap
 * @param scale - how many world pixels stand for one of the game's screen pixels, at least 1; streaks and flakes
 *   grow with it so they stay visible when the map is zoomed out
 * @returns the particles, each as the point it starts at and the point it ends at
 */
export function particlesOf(
  kind: "rain" | "snow",
  area: { readonly x: number; readonly y: number; readonly width: number; readonly height: number },
  time: number,
  most = 80,
  scale = 1,
): readonly { readonly from: { readonly x: number; readonly y: number }; readonly to: { readonly x: number; readonly y: number } }[] {
  const out: { from: { x: number; y: number }; to: { x: number; y: number } }[] = [];
  if (area.width <= 0 || area.height <= 0) {
    return out;
  }
  const seconds = time / 1000;
  const fall = kind === "rain" ? 420 : 24;
  const length = (kind === "rain" ? 5 : 1) * Math.max(1, scale);
  for (let index = 0; index < most; index++) {
    const seedX = fraction(Math.sin(index * 12.9898) * 43758.5453);
    const seedY = fraction(Math.sin(index * 78.233) * 12345.6789);
    const speed = 0.6 + 0.8 * fraction(seedX * 7.13);
    const x = area.x + seedX * area.width + (kind === "snow" ? Math.sin(seconds * 1.3 + index) * 10 : -0.21 * fall * speed * seconds);
    const y = area.y + fraction(seedY + (fall * speed * seconds) / Math.max(1, area.height)) * area.height;
    const wrappedX = area.x + positive(x - area.x, area.width);
    out.push({ from: { x: wrappedX, y }, to: { x: wrappedX + (kind === "rain" ? -0.21 * length : 0), y: y + length } });
  }
  return out;
}

/**
 * Reads a number property, with a default when it is absent or no number.
 *
 * @param text - the property's text
 * @param fallback - the default
 * @returns the number
 */
function number(text: string | undefined, fallback: number): number {
  const value = text === undefined ? Number.NaN : Number(text);
  return Number.isFinite(value) ? value : fallback;
}

/**
 * Reads a vector of three numbers written as `"r,g,b"`, with a default when it is absent or not three numbers.
 *
 * @param text - the property's text
 * @param fallback - the default
 * @returns the three numbers
 */
function vec3(text: string | undefined, fallback: readonly [number, number, number]): [number, number, number] {
  const parts = (text ?? "").split(",").map(Number);
  return parts.length === 3 && parts.every(Number.isFinite) ? [parts[0] as number, parts[1] as number, parts[2] as number] : [...fallback];
}

/**
 * Writes three channels from 0 to 1 as a CSS color.
 *
 * @param channels - the channels
 * @returns the color, such as `rgb(26 31 54)`
 */
function rgb(channels: readonly number[]): string {
  const [red, green, blue] = channels.map((channel) => Math.round(clamp(channel, 0, 1) * 255));
  return `rgb(${String(red)} ${String(green)} ${String(blue)})`;
}

/**
 * Hermite interpolation between two edges, as GLSL's `smoothstep`.
 *
 * @param low - the lower edge
 * @param high - the upper edge
 * @param value - the value
 * @returns 0 below the lower edge, 1 above the upper, smooth between
 */
function smoothstep(low: number, high: number, value: number): number {
  const t = clamp((value - low) / (high - low || 1), 0, 1);
  return t * t * (3 - 2 * t);
}

/**
 * Keeps a value in a range.
 *
 * @param value - the value
 * @param low - the lowest
 * @param high - the highest
 * @returns the value in the range
 */
function clamp(value: number, low: number, high: number): number {
  return Math.min(high, Math.max(low, value));
}

/**
 * Returns the fractional part of a number, from 0 up to 1.
 *
 * @param value - the number
 * @returns its fractional part
 */
function fraction(value: number): number {
  return value - Math.floor(value);
}

/**
 * Returns the remainder of a division, never negative.
 *
 * @param value - the dividend
 * @param size - the divisor, above 0
 * @returns the remainder
 */
function positive(value: number, size: number): number {
  return ((value % size) + size) % size;
}
