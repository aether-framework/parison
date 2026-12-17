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
 * What lies over the stage's picture at a moment of the preview: the fade, the flash and the black bars.
 *
 * @remarks
 * Pure, and worked out from the picture the clock gives and the step at the playhead only: the fade and the bars are
 * what the steps before the playhead left, so a jump or a scrub shows exactly what playing from the top shows. A flash
 * is never shown faster than the server's check allows (more than three flashes in a second over a fifth of the picture
 * or more), even when the scene stores it so, and flashes one right after the other are counted together: the later
 * one is calmed, down to one faint pulse below what the limit counts. With less motion each flash is one soft pulse
 * over its whole time, and those too keep the limit together.
 *
 * @packageDocumentation
 */

import type { SceneStepJson } from "../../api.ts";
import { stepOf } from "../../edit/place.ts";
import { isObject } from "../../scene/document.ts";
import { burstsOf, calmed } from "../../timeline/flashes.ts";
import type { Timeline } from "../../timeline/timeline.ts";
import type { Picture } from "../clock/clock.ts";
import type { Motion } from "./scenePicture.ts";

/** The type of a fade step. */
export const FADE = "core.cutscene:fade";

/** The type of a flash step. */
export const FLASH = "core.cutscene:flash";

/** The type of a black bars step. */
export const BARS = "core.cutscene:bars";

/** The share of the picture a flash may cover before the rate counts, as the server's check has it. */
export const FLASH_AREA = 0.2;

/** The most flashes in a second that are safe, as the server's check has it (six changes). */
export const MOST_FLASHES = 3;

/** How long a flash lasts when the timeline does not say, in milliseconds (the kind's own length). */
const FLASH_LENGTH = 300;

/** How much of the picture's height each black bar takes when fully shown. */
export const BAR_SHARE = 0.12;

/** The most a flash lights the picture when it has no room beside its neighbors: below what the limit counts. */
const FAINT = FLASH_AREA - 0.01;

/** The most a soft flash lights the picture. */
const SOFT_LIMIT = 0.5;

/** What a person without eyes on the picture is told, as keys of the strings. */
export type OverlayWord = "faded" | "bars" | "flash" | "flashSoft" | "flashSlowed";

/** What lies over the picture. */
export interface StageOverlay {
  /** The color the picture is faded to and how much, from 0 to 1; `null` when it is not. */
  readonly cover: { readonly color: string; readonly alpha: number } | null;
  /** The color the picture flashes in and how much it is lit, from 0 to 1; `null` between flashes. */
  readonly flash: { readonly color: string; readonly alpha: number } | null;
  /** How far the black bars are in, from 0 to 1; 0 when they are away. */
  readonly bars: number;
  /** What to tell somebody who cannot see it, in the order of the list. */
  readonly told: readonly OverlayWord[];
}

/** Nothing lies over the picture. */
export const CLEAR: StageOverlay = { cover: null, flash: null, bars: 0, told: [] };

/** A color the overlay may use as a CSS color. */
const COLOR = /^#(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{6})$/;

/**
 * Reads a color of a step.
 *
 * @param value - what the step stores
 * @param usual - the color when it stores none that is fit
 * @returns the color, as `#rgb` or `#rrggbb`
 */
function colorOf(value: unknown, usual: string): string {
  return typeof value === "string" && COLOR.test(value.trim()) ? value.trim() : usual;
}

/**
 * Returns how many times a flash of a length may flash without going over the limit.
 *
 * @param length - how long it lasts, in milliseconds
 * @returns the times; whatever is shorter than a second lies within one second
 */
export function safeTimes(length: number): number {
  return Math.floor((Math.max(1_000, length) / 1_000) * MOST_FLASHES);
}

/**
 * Works out the light of a flash.
 *
 * @param data - the flash's data
 * @param ms - how long it has run
 * @param length - how long it lasts
 * @param motion - what the person asked for about motion
 * @param allowed - how often it may flash beside the flashes around it, if the timeline places it; 0 for no room
 * @returns the color and light, and whether the stored times were slowed; `null` when it is not lit now
 */
function flashAt(data: Record<string, unknown>, ms: number, length: number, motion: Motion, allowed: number | undefined): { readonly flash: StageOverlay["flash"]; readonly slowed: boolean } {
  const strength = strengthOf(data);
  const stored = timesOf(data);
  const wanted = motion.reduced ? 1 : stored;
  const fit = allowed ?? (strength >= FLASH_AREA ? Math.min(wanted, safeTimes(length)) : wanted);
  // A flash with no room left beside its neighbors pulses once, too faint to count.
  const times = Math.max(1, fit);
  const top = fit === 0 ? Math.min(strength, FAINT) : motion.reduced ? Math.min(strength, SOFT_LIMIT) : strength;
  const cycle = length / times;
  const phase = ms >= length ? 0 : (ms % cycle) / cycle;
  const light = (1 - Math.abs(2 * phase - 1)) * top;
  const color = colorOf(data.color, "#ffffff");
  return { flash: ms >= length || light <= 0 ? null : { color, alpha: light }, slowed: fit < wanted };
}

/**
 * Reads how strong a flash is, from 0 to 1; what it covers of the picture.
 *
 * @param data - the flash's data
 * @returns the strength, 0.5 when it stores none that is fit
 */
function strengthOf(data: Record<string, unknown>): number {
  return typeof data.strength === "number" && Number.isFinite(data.strength) ? Math.min(1, Math.max(0, data.strength)) : 0.5;
}

/**
 * Reads how often a flash flashes.
 *
 * @param data - the flash's data
 * @returns the times, from 1 to 20
 */
function timesOf(data: Record<string, unknown>): number {
  return typeof data.times === "number" && Number.isFinite(data.times) ? Math.min(20, Math.max(1, Math.floor(data.times))) : 1;
}

/** The plans worked out last, by timeline: one for full motion and one for less. */
const PLANS = new WeakMap<Timeline, { readonly steps: readonly SceneStepJson[]; readonly reduced: boolean; readonly plan: ReadonlyMap<string, number> }>();

/**
 * Works out how often each flash on the timeline may be shown, so that flashes one after the other together never go
 * over the limit; kept for the timeline, since the stage asks for every frame.
 *
 * @param timeline - the timeline
 * @param steps - the scene's steps
 * @param reduced - whether the person asked for less motion, where every flash is one pulse
 * @returns the times to show, by step id, for the flashes that count; the others are not in it
 */
function planOf(timeline: Timeline, steps: readonly SceneStepJson[], reduced: boolean): ReadonlyMap<string, number> {
  const kept = PLANS.get(timeline);
  if (kept !== undefined && kept.steps === steps && kept.reduced === reduced) return kept.plan;
  const plan = calmed(burstsOf(timeline, steps, (data) => strengthOf(data) >= FLASH_AREA, (data) => (reduced ? 1 : timesOf(data))));
  PLANS.set(timeline, { steps, reduced, plan });
  return plan;
}

/**
 * Works out what lies over the picture at a moment.
 *
 * @param timeline - the timeline the picture belongs to
 * @param picture - the picture at the playhead
 * @param steps - the scene's steps, for what a step's data says
 * @param motion - what the person asked for about motion
 * @param at - the step at the playhead, where what the earlier steps left is read up to
 * @returns the overlay; the same for the same arguments, however the playhead got there
 */
export function overlayOf(timeline: Timeline, picture: Picture, steps: readonly SceneStepJson[], motion: Motion, at: string | null): StageOverlay {
  const running = new Map(picture.running.map((run) => [run.step, run]));
  const lastRunning = Math.max(-1, ...picture.running.map((run) => timeline.order.indexOf(run.step)));
  const upto = picture.over ? timeline.order.length - 1 : Math.max(lastRunning, at === null ? -1 : timeline.order.indexOf(at));
  let cover: { color: string; alpha: number } = { color: "#000000", alpha: 0 };
  let bars = 0;
  let flash: StageOverlay["flash"] = null;
  let slowed = false;
  let soft = false;
  const plan = planOf(timeline, steps, motion.reduced);
  for (const id of timeline.order.slice(0, upto + 1)) {
    const timed = timeline.steps[id];
    const step = stepOf(steps, id);
    const type = step?.step?.$payload;
    if (timed?.reached !== true || step === undefined || (type !== FADE && type !== FLASH && type !== BARS)) continue;
    const data = isObject(step.step?.data) ? step.step.data : {};
    const run = running.get(id);
    const length = run?.length ?? FLASH_LENGTH;
    const share = run === undefined || run.length === null || run.length <= 0 ? 1 : Math.min(1, Math.max(0, run.ms / run.length));
    const eased = motion.reduced ? 1 : share;
    if (type === FADE) {
      const color = colorOf(data.color, "#000000");
      cover = data.covers === false ? { color: cover.alpha > 0 ? cover.color : color, alpha: cover.alpha * (1 - eased) } : { color, alpha: cover.alpha + (1 - cover.alpha) * eased };
    } else if (type === BARS) {
      bars = data.shown === false ? bars * (1 - eased) : bars + (1 - bars) * eased;
    } else if (run !== undefined) {
      const lit = flashAt(data, run.ms, length, motion, plan.get(id));
      if (lit.flash !== null && (flash === null || lit.flash.alpha > flash.alpha)) {
        flash = lit.flash;
        slowed = lit.slowed;
        soft = motion.reduced;
      }
    }
  }
  const told: OverlayWord[] = [];
  if (cover.alpha > 0) told.push("faded");
  if (bars > 0) told.push("bars");
  if (flash !== null) told.push(soft ? "flashSoft" : slowed ? "flashSlowed" : "flash");
  return { cover: cover.alpha > 0 ? cover : null, flash, bars, told };
}
