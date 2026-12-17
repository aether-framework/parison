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
 * The shader preview as an overlay of the map: the veils of the chosen time of day, weather and season over every
 * image tile, and the falling rain or snow in view.
 *
 * @packageDocumentation
 */

import { useMemo, useSyncExternalStore } from "react";
import type { MapInfo, MapOverlayImplementation } from "@parison-api/core.map";

import { useService } from "@parison/module-sdk";

import { CLOCK, followed, redrawKey, snapped } from "./clock/follow.ts";
import type { LightSettings } from "./clock/follow.ts";
import "./clock/worldClock.ts";
import { messages } from "./messages.ts";
import { lookAt, particlesOf, SEASONS, TIMES, WEATHERS } from "./shader.ts";
import type { Look, Season, TimeOfDay, Weather } from "./shader.ts";

/** What the overlay draws: the look, the words of each veil, and whether particles may move. */
export interface PreviewData {
  /** The veils and particles. */
  readonly look: Look;
  /** The words read out for each veil, in the veils' order. */
  readonly words: readonly string[];
  /** Whether the person asked for reduced motion, which keeps the particles away. */
  readonly still: boolean;
  /** The map's area in pixels, which the veils keep to, or `null` for a map without fixed bounds. */
  readonly bounds: Area | null;
  /** The word read out for a falling particle, such as "Rain". */
  readonly fallingWord: string;
  /** The sentence read out when a setting follows the world clock and there is none, otherwise `null`. */
  readonly note: string | null;
}

/** A rectangle in map pixels. */
interface Area {
  /** The left edge. */
  readonly x: number;
  /** The top edge. */
  readonly y: number;
  /** The width. */
  readonly width: number;
  /** The height. */
  readonly height: number;
}

/**
 * Returns the overlap of two rectangles.
 *
 * @param a - one rectangle
 * @param b - the other
 * @returns the overlap, or `null` when they do not overlap
 */
function intersection(a: Area, b: Area): Area | null {
  const x = Math.max(a.x, b.x);
  const y = Math.max(a.y, b.y);
  const right = Math.min(a.x + a.width, b.x + b.width);
  const bottom = Math.min(a.y + a.height, b.y + b.height);
  return right > x && bottom > y ? { x, y, width: right - x, height: bottom - y } : null;
}

/**
 * The width in world pixels at which a streak of rain is drawn at its game size; a wider view, the map zoomed out,
 * draws longer streaks and larger flakes so the weather stays visible.
 */
const VIEW_WIDTH = 480;

/** The most particles one frame draws: enough to read as rain on a whole screen, few enough for software drawing. */
const MOST = 140;

/** The media query of reduced motion. */
const REDUCED = "(prefers-reduced-motion: reduce)";

/**
 * Subscribes to changes of the reduced-motion preference.
 *
 * @param notify - called when it changes
 * @returns the unsubscription
 */
function subscribeMotion(notify: () => void): () => void {
  if (typeof window === "undefined" || typeof window.matchMedia !== "function") {
    return () => undefined;
  }
  const query = window.matchMedia(REDUCED);
  query.addEventListener("change", notify);
  return () => query.removeEventListener("change", notify);
}

/**
 * Listens to nothing; used while no setting follows the world clock.
 *
 * @returns stops listening
 */
function subscribeNothing(): () => void {
  return () => undefined;
}

/**
 * Tells whether the person asked for reduced motion.
 *
 * @returns whether motion is reduced
 */
function reducedMotion(): boolean {
  return typeof window !== "undefined" && typeof window.matchMedia === "function" && window.matchMedia(REDUCED).matches;
}

/**
 * Reads one of the module's settings, keeping only the values it offers.
 *
 * @param map - the map with the module's settings
 * @param id - the setting's id
 * @param allowed - the values it offers
 * @param fallback - the value when it holds another
 * @returns the value
 */
function setting<T extends string>(map: MapInfo, id: string, allowed: readonly T[], fallback: T): T {
  const value = map.settings[id];
  return typeof value === "string" && (allowed as readonly string[]).includes(value) ? (value as T) : fallback;
}

/** The shader preview. */
export const preview: MapOverlayImplementation<PreviewData> = {
  useData(map) {
    const t = messages.useT();
    const still = useSyncExternalStore(subscribeMotion, reducedMotion, () => false);
    const time = setting<TimeOfDay | typeof CLOCK>(map, "time", [...TIMES, CLOCK], "off");
    const weatherValue = setting<Weather | typeof CLOCK>(map, "weather", [...WEATHERS, CLOCK], "clear");
    const seasonValue = setting<Season | "none" | typeof CLOCK>(map, "season", [...SEASONS, "none", CLOCK], "none");
    const settings: LightSettings = { time, weather: weatherValue, season: seasonValue };
    const properties = map.properties;
    // The clock is only read: the view re-renders when the redraw key changes, which is at most a few times a second
    // while it runs, and the look is recomputed only when the snapped moment draws different light.
    const clock = useService("core.world/clock@1");
    const follows = time === CLOCK || weatherValue === CLOCK || seasonValue === CLOCK;
    useSyncExternalStore(
      follows && clock !== null ? clock.subscribe : subscribeNothing,
      () => (follows && clock !== null ? redrawKey(settings, clock.moment()) : "none"),
      () => "none",
    );
    const shown = followed(settings, follows && clock !== null ? snapped(clock.moment()) : null, properties);
    const { at, weather, season, missing } = shown;
    const fixed = !map.infinite && map.orientation === "orthogonal";
    const width = fixed ? map.width * map.tileWidth : 0;
    const height = fixed ? map.height * map.tileHeight : 0;
    return useMemo(() => {
      const look = lookAt(properties, at, weather, season);
      const bounds = width > 0 && height > 0 ? { x: 0, y: 0, width, height } : null;
      const fallingWord = t(`preview.${look.particles ?? "clear"}`);
      const note = missing ? t("clock.missing") : null;
      return { look, words: look.veils.map((veil) => t(`preview.effect.${veil.effect}`)), still, bounds, fallingWord, note };
    }, [properties, at, weather, season, missing, still, t, width, height]);
  },
  drawChunk(painter, chunk, data) {
    const area = data.bounds === null ? chunk : intersection(chunk, data.bounds);
    if (area === null) {
      return;
    }
    data.look.veils.forEach((veil, index) => {
      painter.rect(area, { fill: { css: veil.css }, opacity: veil.opacity, description: data.words[index] ?? veil.effect });
    });
  },
  drawLive(painter, view, data, time) {
    const kind = data.look.particles;
    if (kind === null || data.still) {
      return;
    }
    const scale = Math.max(1, view.width / VIEW_WIDTH);
    for (const particle of particlesOf(kind, view, time, MOST, scale)) {
      if (kind === "rain") {
        painter.path([particle.from, particle.to], { stroke: { css: data.look.particleColor }, opacity: 0.8, description: data.fallingWord });
      } else {
        painter.circle(particle.from, 0.8 * scale, { fill: { css: data.look.particleColor }, opacity: 0.9, description: data.fallingWord });
      }
    }
  },
  hit(_at, data) {
    const words = data.note === null ? data.words : [...data.words, data.note];
    return words.length === 0 ? null : { label: words.join(" · ") };
  },
};
