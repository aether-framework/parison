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
 * Where the strip draws each step. The scene is played in legs, one per stretch on the ways taken; between two legs
 * the game waits for the player, and the strip draws a break of one width there, never a guessed reading time. Time
 * starts at 0 again behind it. A length nobody knows is drawn as an open block without a number.
 *
 * @packageDocumentation
 */

import type { SceneStepJson } from "../api.ts";
import type { SceneContent } from "../scene/document.ts";
import { isObject } from "../scene/document.ts";
import type { SceneLength, Timeline, Unknown } from "../timeline/timeline.ts";
import { trackOf } from "../preview/clock/clock.ts";

/** The width of a break, where the game waits for the player, in pixels. */
export const BREAK = 112;

/** The width of a block whose length nobody knows, in pixels. */
export const OPEN = 64;

/** The least width of a block, and of a step that takes no time: a target of 24 pixels. */
export const LEAST = 24;

/** The room before the first block of a leg and behind its last, in pixels. */
export const PAD = 12;

/** The reasons a length can be unknown that have words of their own; a newer one is told as `cannot-tell`. */
export const REASONS = ["player", "module-off", "not-set", "no-way", "no-map", "cannot-tell", "map-shape", "map-size", "too-long"] as const;

/** A leg: one stretch on the ways taken. */
export interface StripLeg {
  /** The stretch, an index of `Timeline.stretches`. */
  readonly stretch: number;
  /** The milliseconds of all legs before it: when it begins since the scene began. */
  readonly start: number;
  /** The milliseconds it is played, as far as they are known. */
  readonly millis: number;
  /** The step it waits for at its end, drawn as a break; `null` for the last. */
  readonly waits: string | null;
  /** Why nothing is known from its end on; absent while it is. */
  readonly unknown?: Unknown;
}

/** A mark of the ruler. */
export interface RulerMark {
  /** Where it stands in its leg, in milliseconds from the leg's 0. */
  readonly at: number;
  /** The time it tells, in milliseconds since the scene began. */
  readonly time: number;
}

/**
 * Lays out the marks of the ruler over one leg, so that time counts on across the breaks: the leg's start, then every
 * round time inside it. A round time closer to the start than half the space between marks is left out, so that two
 * labels never overlap.
 *
 * @param leg - when the leg begins since the scene began and how long it is played
 * @param space - the milliseconds between two round marks
 * @returns the marks, in order
 */
export function rulerMarks(leg: Pick<StripLeg, "start" | "millis">, space: number): readonly RulerMark[] {
  const marks: RulerMark[] = [{ at: 0, time: leg.start }];
  for (let time = Math.ceil(leg.start / space) * space; time <= leg.start + leg.millis; time += space) {
    if (time - leg.start >= space / 2) marks.push({ at: time - leg.start, time });
  }
  return marks;
}

/** A step in the strip. */
export interface StripBlock {
  /** Its id. */
  readonly step: string;
  /** Its row, from {@link laneOf}. */
  readonly lane: string;
  /** Its leg, an index of {@link StripLayout.legs}. */
  readonly leg: number;
  /** When it starts in its leg, in milliseconds; `null` where nobody knows. */
  readonly from: number | null;
  /** How long it takes; `null` until the server worked it out. */
  readonly length: SceneLength | null;
  /** Whether it is played along the ways taken; one that is not is drawn faint. */
  readonly reached: boolean;
}

/** The strip of a scene. */
export interface StripLayout {
  /** The legs, at least one. */
  readonly legs: readonly StripLeg[];
  /** The steps that are drawn, in the order of the scene. */
  readonly blocks: readonly StripBlock[];
  /** The rows in the order they are shown: the people in the order they appear, then camera, lines, sound, world. */
  readonly lanes: readonly string[];
  /** The steps that lie on ways not taken, so not drawn. */
  readonly elsewhere: readonly string[];
}

/** Where a block is drawn. */
export interface Placed {
  /** Its left edge in pixels. */
  readonly x: number;
  /** Its width in pixels. */
  readonly width: number;
  /** The line in its row, from 0, for steps of one row at the same time. */
  readonly level: number;
}

/** Where everything is drawn at a zoom. */
export interface PlacedStrip {
  /** Each leg: its left edge, where its 0 lies, and its width. */
  readonly legs: readonly { readonly x: number; readonly zero: number; readonly width: number }[];
  /** Each block by step. */
  readonly blocks: ReadonlyMap<string, Placed>;
  /** How many lines each row has. */
  readonly levels: ReadonlyMap<string, number>;
  /** The whole width. */
  readonly width: number;
}

/** The rows that are no person, in their order. */
const ROWS = ["camera", "lines", "sound", "world"] as const;

/**
 * Tells the row of a step: the person it moves, or what it is about.
 *
 * @param step - the step
 * @returns `person:<cast id>`, `camera`, `lines`, `sound` or `world`
 */
export function laneOf(step: SceneStepJson): string {
  const data = isObject(step.step?.data) ? step.step.data : {};
  if (typeof data.who === "string") return `person:${data.who}`;
  const name = step.step?.$payload.split(":")[1] ?? "";
  if (["camera", "fade", "flash", "shake", "bars"].includes(name)) return "camera";
  if (name === "line" || name === "choice") return "lines";
  return name.startsWith("sound-") ? "sound" : "world";
}

/**
 * Lays out the strip of a scene.
 *
 * @param timeline - when everything happens, or `null` while nobody worked it out; then every step is open
 * @param scene - the scene as it is now; a step the timeline does not know yet stands behind the one before it
 * @returns the layout
 */
export function layoutOf(timeline: Timeline | null, scene: SceneContent): StripLayout {
  const track = timeline === null ? null : trackOf(timeline);
  const legs: StripLeg[] = track === null ? [{ stretch: 0, start: 0, millis: 0, waits: null }] : track.legs.map((leg) => ({ stretch: leg.stretch, start: leg.start, millis: leg.length, waits: leg.stop.kind === "wait" ? leg.stop.step : null, ...(leg.unknown === undefined ? {} : { unknown: leg.unknown }) }));
  const legOf = new Map(legs.map((leg, index) => [leg.stretch, index]));
  const blocks: StripBlock[] = [];
  const elsewhere: string[] = [];
  const people: string[] = [];
  let last = 0;
  for (const step of scene.steps) {
    if (!isObject(step)) continue;
    const timed = timeline?.steps[step.id];
    const stretch = timed === undefined ? undefined : timed.from.stretch;
    const leg = timed === undefined ? last : stretch === undefined ? legs.length - 1 : legOf.get(stretch);
    if (leg === undefined) {
      elsewhere.push(step.id);
      continue;
    }
    last = leg;
    const lane = laneOf(step);
    if (lane.startsWith("person:") && !people.includes(lane)) people.push(lane);
    blocks.push({ step: step.id, lane, leg, from: timed?.from.known === true ? timed.from.millis : null, length: timed?.length ?? null, reached: timed?.reached ?? true });
  }
  const used = new Set(blocks.map((block) => block.lane));
  return { legs, blocks, lanes: [...people, ...ROWS.filter((row) => used.has(row) || row === "lines")], elsewhere };
}

/**
 * Places the blocks at a zoom. A block whose start is unknown follows the known part of its leg, one after another.
 *
 * @param layout - the layout
 * @param zoom - pixels per second
 * @returns where everything is drawn
 */
export function placeStrip(layout: StripLayout, zoom: number): PlacedStrip {
  const scale = zoom / 1_000;
  const blocks = new Map<string, Placed>();
  const ends = new Map<string, number[]>();
  const legs: { x: number; zero: number; width: number }[] = [];
  let x = 0;
  for (const [index, leg] of layout.legs.entries()) {
    const zero = x + PAD;
    let right = zero + leg.millis * scale;
    let open = right + PAD;
    for (const block of layout.blocks) {
      if (block.leg !== index || block.step === leg.waits) continue;
      const known = block.length?.known === true ? block.length.millis : null;
      const width = known === null ? OPEN : Math.max(LEAST, known * scale);
      let left = zero + (block.from ?? 0) * scale;
      if (block.from === null) {
        left = open;
        open += width + 4;
      }
      const lines = ends.get(block.lane) ?? [];
      let level = lines.findIndex((end) => end <= left);
      if (level === -1) level = lines.push(0) - 1;
      lines[level] = left + width;
      ends.set(block.lane, lines);
      blocks.set(block.step, { x: left, width, level });
      right = Math.max(right, left + width);
    }
    legs.push({ x, zero, width: right + PAD - x });
    x = right + PAD;
    if (leg.waits !== null) {
      blocks.set(leg.waits, { x, width: BREAK, level: 0 });
      x += BREAK;
    }
    for (const lines of ends.values()) lines.fill(x);
  }
  return { legs, blocks, levels: new Map([...ends].map(([lane, lines]) => [lane, Math.max(1, lines.length)])), width: x };
}

/**
 * Says how long a step takes, as a key below `time.` and its values. An unknown length never becomes a number.
 *
 * @param length - the length, or `null` until the server worked it out
 * @returns the key and, for a known length, its seconds
 */
export function lengthWords(length: SceneLength | null): { readonly key: string; readonly values?: { readonly seconds: number } } {
  if (length === null) return { key: "notYet" };
  if (length.known) return { key: "seconds", values: { seconds: Math.round(length.millis / 100) / 10 } };
  const why = (REASONS as readonly string[]).includes(length.why) ? length.why : "cannot-tell";
  return { key: `why.${why}` };
}
