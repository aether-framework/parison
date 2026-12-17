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
 * What the rig editor says is wrong with a rig, next to the field it concerns.
 *
 * @remarks
 * The rig's own check on the server reports the same faults (a foot outside its frame, an animation facing a direction
 * the rig does not have, a body, part or rule naming what the rig lacks); the editor finds them as the person types,
 * in the person's language, and places each at its element. It adds what only the editor can see: a required slot
 * without parts, two animations sharing frames, and a part's sheet that is too small for the rig's frames.
 *
 * @packageDocumentation
 */

import type { PartJson, RigJson } from "../../appearance/compose/compose.ts";
import { sheetSize } from "../../appearance/compose/compose.ts";

import { animationEnd, MAX_COLUMNS } from "./rig.ts";

/** Where a problem shows: the frame, the foot, an animation, a slot, a part or the rules. */
export type RigPlace = "frame" | "foot" | "directions" | "rules" | `animation:${string}` | `slot:${string}` | `part:${string}`;

/** What is wrong. */
export type RigProblemCode =
  | "footOutside"
  | "unknownDirection"
  | "sharedFrames"
  | "requiredEmpty"
  | "bodyUnknownSlot"
  | "partUnknownBody"
  | "partUnknownPalette"
  | "ruleUnknown"
  | "sheetMissing"
  | "sheetSmall"
  | "sheetLayout"
  | "sheetUneven";

/** A problem at a place. */
export interface RigProblem {
  /** Where it shows. */
  readonly place: RigPlace;
  /** What it is; the editor's strings say it in words. */
  readonly code: RigProblemCode;
  /** `problem` blocks what the rig is for; `notice` is worth a look but may be meant. */
  readonly severity: "problem" | "notice";
  /** The values the words need, such as names and sizes. */
  readonly params: Readonly<Record<string, string | number>>;
}

/**
 * Finds the problems of a rig that its content alone shows.
 *
 * @param rig - the rig
 * @returns the problems, frame first, then animations, slots, parts and rules
 */
export function rigProblems(rig: RigJson): RigProblem[] {
  const found: RigProblem[] = [];
  const foot = rig.foot;
  if (foot.x + foot.width > rig.frameWidth || foot.y + foot.height > rig.frameHeight) {
    found.push({ place: "foot", code: "footOutside", severity: "problem", params: { width: rig.frameWidth, height: rig.frameHeight } });
  }
  const directions = new Set(rig.directions.map((each) => each.key));
  for (const animation of rig.animations) {
    const place = `animation:${animation.key}` as const;
    for (const direction of animation.directions) {
      if (!directions.has(direction)) found.push({ place, code: "unknownDirection", severity: "problem", params: { direction } });
    }
    for (const other of rig.animations) {
      if (other === animation) continue;
      const from = Math.max(animation.first, other.first);
      const to = Math.min(animationEnd(animation), animationEnd(other)) - 1;
      if (from <= to) found.push({ place, code: "sharedFrames", severity: "notice", params: { other: other.name, from: from + 1, to: to + 1 } });
    }
  }
  const slots = new Set(rig.slots.map((each) => each.key));
  for (const slot of rig.slots) {
    if (slot.required && !rig.parts.some((part) => part.slot === slot.key)) found.push({ place: `slot:${slot.key}`, code: "requiredEmpty", severity: "problem", params: {} });
  }
  for (const body of rig.bodyTypes) {
    for (const slot of body.drawOrder) {
      if (!slots.has(slot)) found.push({ place: "rules", code: "bodyUnknownSlot", severity: "notice", params: { body: body.name, slot } });
    }
  }
  const bodies = new Set(rig.bodyTypes.map((each) => each.key));
  const palettes = new Set(rig.palettes.map((each) => each.key));
  for (const part of rig.parts) {
    for (const body of part.bodyTypes) {
      if (!bodies.has(body)) found.push({ place: `part:${part.id}`, code: "partUnknownBody", severity: "notice", params: { body } });
    }
    for (const palette of part.palettes) {
      if (!palettes.has(palette)) found.push({ place: `part:${part.id}`, code: "partUnknownPalette", severity: "notice", params: { palette } });
    }
  }
  const parts = new Set(rig.parts.map((each) => each.id));
  for (const rule of rig.rules) {
    const unknown =
      !slots.has(rule.slot) ||
      rule.parts.some((each) => !parts.has(each)) ||
      rule.hides.some((each) => !slots.has(each)) ||
      Object.entries(rule.swaps).some(([from, to]) => !parts.has(from) || !parts.has(to));
    if (unknown) found.push({ place: slots.has(rule.slot) ? `slot:${rule.slot}` : "rules", code: "ruleUnknown", severity: "notice", params: { rule: rule.name } });
  }
  return found;
}

/**
 * Reads how many frames a sheet holds across, when that differs from the rig's frames per row and every frame the
 * animations use fits that way.
 *
 * @remarks
 * A sheet drawn four frames wide for a rig that reads one per row is too short for the rig, but holds every frame
 * once it is read four per row. The editor offers that number instead of only calling the sheet too small.
 *
 * @param rig - the rig
 * @param size - the sheet's size in pixels
 * @returns the frames per row the sheet is drawn with, or `undefined` when it is the rig's, is no whole number of
 *   frames, or still leaves frames out
 */
export function sheetColumns(rig: RigJson, size: { readonly width: number; readonly height: number }): number | undefined {
  if (rig.frameWidth < 1 || rig.frameHeight < 1 || size.width % rig.frameWidth !== 0) return undefined;
  const columns = size.width / rig.frameWidth;
  if (columns < 1 || columns > MAX_COLUMNS || columns === rig.columns) return undefined;
  const needed = sheetSize({ ...rig, columns });
  return size.width >= needed.width && size.height >= needed.height ? columns : undefined;
}

/**
 * Checks a part's sheet against the rig: it must be there, hold whole frames across, be large enough for every
 * frame the animations use, and be read with as many frames per row as it is drawn with.
 *
 * @remarks
 * A sheet that holds every frame only when read with another number of frames per row is a `sheetLayout` problem
 * whose `columns` parameter names that number, so the editor can offer it; a sheet that fits either way but is drawn
 * wider than the rig reads it is the same code as a notice.
 *
 * @param rig - the rig
 * @param part - the part
 * @param size - the sheet's size in pixels; `null` when the sheet is missing or not an image; `undefined` while it
 *   is still being read
 * @returns the problem, or `undefined` when the sheet fits
 */
export function sheetProblem(rig: RigJson, part: PartJson, size: { readonly width: number; readonly height: number } | null | undefined): RigProblem | undefined {
  if (size === undefined) return undefined;
  const place = `part:${part.id}` as const;
  if (size === null) return { place, code: "sheetMissing", severity: "problem", params: {} };
  const needed = sheetSize(rig);
  const small = size.width < needed.width || size.height < needed.height;
  const columns = sheetColumns(rig, size);
  if (columns !== undefined && (small || columns > rig.columns)) {
    const rows = size.height / rig.frameHeight;
    return {
      place,
      code: "sheetLayout",
      severity: small ? "problem" : "notice",
      params: { width: size.width, height: size.height, columns, rows: Number.isInteger(rows) ? rows : Math.floor(rows), current: rig.columns },
    };
  }
  if (small) {
    return {
      place,
      code: "sheetSmall",
      severity: "problem",
      params: { width: size.width, height: size.height, neededWidth: needed.width, neededHeight: needed.height, columns: rig.columns, frameWidth: rig.frameWidth, frameHeight: rig.frameHeight },
    };
  }
  if (size.width % rig.frameWidth !== 0 || size.height % rig.frameHeight !== 0) {
    return { place, code: "sheetUneven", severity: "notice", params: { width: size.width, height: size.height, frameWidth: rig.frameWidth, frameHeight: rig.frameHeight } };
  }
  return undefined;
}

/**
 * Returns the problems at one place.
 *
 * @param problems - every problem
 * @param place - the place
 * @returns the problems there, in their order
 */
export function problemsAt(problems: readonly RigProblem[], place: RigPlace): RigProblem[] {
  return problems.filter((each) => each.place === place);
}

/**
 * Finds where a problem the server reported belongs, by the path of the place it names.
 *
 * @param path - the path, such as `/parts/{0190…}/sheet` or `/foot`
 * @returns the place, or `undefined` when the editor has no field for it
 */
export function placeOfPath(path: string): RigPlace | undefined {
  if (path === "/foot" || path.startsWith("/foot/")) return "foot";
  if (path === "/frameWidth" || path === "/frameHeight" || path === "/columns") return "frame";
  const part = /^\/parts\/\{([^}]+)\}/u.exec(path);
  if (part?.[1] !== undefined) return `part:${part[1].replace(/~1/gu, "/").replace(/~0/gu, "~")}`;
  if (path.startsWith("/directions")) return "directions";
  if (path.startsWith("/rules") || path.startsWith("/bodyTypes")) return "rules";
  return undefined;
}
