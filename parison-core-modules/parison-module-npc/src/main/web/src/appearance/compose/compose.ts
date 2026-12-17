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
 * Turns a character's look into what the preview draws, by the same rules the server's export bakes with: the
 * variant of the day, the look while it applies, the layers in drawing order, the frames of a sheet, and the pixel
 * arithmetic of laying recolored sheets over each other. Both sides run the same shared cases.
 *
 * Drawing never fails on a look that names what its rig does not have: such parts, slots, bodies, palettes and ramps
 * are passed over, and the document's checks report them.
 *
 * @packageDocumentation
 */

import type { FrameRect, Layer, LookJson, PartJson, RigJson, VariantPick } from "./types.ts";

export type { AssetRefJson, DocumentRefJson, FrameRect, Layer, LayeredJson, LookJson, PartChoiceJson, PartJson, RigJson, RigRefJson, SheetJson, VariantPick } from "./types.ts";

/**
 * Returns the number a character's day rolls: 32-bit FNV-1a over the UTF-8 of `"<character>/<day>"`, then the final
 * mix of MurmurHash3.
 *
 * @param character - the character's document id
 * @param day - the game day, an integer
 * @returns the roll, in `0..2^32-1`
 */
export function roll(character: string, day: number): number {
  let hash = 0x811c9dc5 | 0;
  for (const byte of new TextEncoder().encode(`${character}/${String(day)}`)) {
    hash = Math.imul(hash ^ byte, 0x01000193);
  }
  hash ^= hash >>> 16;
  hash = Math.imul(hash, 0x85ebca6b);
  hash ^= hash >>> 13;
  hash = Math.imul(hash, 0xc2b2ae35);
  hash ^= hash >>> 16;
  return hash >>> 0;
}

/**
 * Picks the variant a character wears on a day: of the variants that hold, those of the highest precedence compete in
 * the order of their ids, and the roll of the day modulo the sum of their weights falls into one's share.
 *
 * @param variants - the character's variants
 * @param holds - whether a variant's condition holds now
 * @param character - the character's document id
 * @param day - the game day
 * @returns the variant worn, or `undefined` when none holds
 */
export function pickVariant<V extends VariantPick>(
  variants: readonly V[],
  holds: (variant: V) => boolean,
  character: string,
  day: number,
): V | undefined {
  let competing: V[] = [];
  for (const variant of variants) {
    if (!holds(variant)) continue;
    const top = competing[0];
    if (top === undefined || variant.precedence > top.precedence) competing = [variant];
    else if (variant.precedence === top.precedence) competing.push(variant);
  }
  if (competing.length === 0) return undefined;
  competing.sort((a, b) => (a.id < b.id ? -1 : a.id > b.id ? 1 : 0));
  const total = competing.reduce((sum, variant) => sum + variant.weight, 0);
  let left = roll(character, day) % total;
  for (const variant of competing) {
    if (left < variant.weight) return variant;
    left -= variant.weight;
  }
  throw new Error("The roll lies within the sum of the weights");
}

/**
 * Returns the look worn while a variant applies. Two dressed looks on the same rig merge slot by slot: an open base
 * takes the variant's body (when it names one), parts and recolors, a locked base keeps its own and takes only what it leaves open. In
 * every other case the variant's look replaces an open base and leaves a locked one as it is.
 *
 * @param base - the base look
 * @param over - the variant's look, or `undefined` when none applies
 * @returns the look worn
 */
export function effectiveLook(base: LookJson, over: LookJson | undefined): LookJson {
  if (over === undefined) return base;
  const locked = "layered" in base && base.layered.locked;
  if (!("layered" in base) || !("layered" in over) || base.layered.rig.rig.document !== over.layered.rig.rig.document) {
    return locked ? base : over;
  }
  const below = base.layered;
  const above = over.layered;
  const body = locked ? below.bodyType : (above.bodyType ?? below.bodyType);
  return {
    layered: {
      rig: below.rig,
      ...(body === undefined ? {} : { bodyType: body }),
      parts: merge(below.parts, above.parts, locked),
      locked: below.locked,
      recolors: merge(below.recolors, above.recolors, locked),
    },
  };
}

/**
 * Lists the layers of a look in drawing order, bottom first, as the server's export does: a hand-drawn sheet is one
 * layer; a dressed look draws each slot's part if it is the rig's, goes into that slot and fits the body, lets the
 * rig's rules hide slots and swap parts, follows the body's draw order, and recolors each layer's palettes.
 *
 * @param rig - the content of the look's rig
 * @param look - the look
 * @returns the layers
 */
export function drawList(rig: RigJson, look: LookJson): Layer[] {
  if ("sheet" in look) {
    return [{ sheet: look.sheet.sheet, recolor: recolorOf(rig, look.sheet.recolors, Object.keys(look.sheet.recolors)) }];
  }
  const layered = look.layered;
  const parts = new Map(rig.parts.map((part) => [part.id, part]));
  const fits = (part: PartJson): boolean => fitsBody(part, layered.bodyType);
  const chosen = new Map<string, PartJson>();
  for (const [slot, choice] of Object.entries(layered.parts)) {
    if (choice.part.rig.document !== layered.rig.rig.document) continue;
    const part = parts.get(choice.part.part);
    if (part !== undefined && part.slot === slot && fits(part)) chosen.set(slot, part);
  }
  const hidden = new Set<string>();
  const swaps = new Map<string, string>();
  for (const rule of rig.rules) {
    const trigger = chosen.get(rule.slot);
    if (trigger === undefined || (rule.parts.length > 0 && !rule.parts.includes(trigger.id))) continue;
    for (const slot of rule.hides) hidden.add(slot);
    for (const [from, to] of Object.entries(rule.swaps)) if (!swaps.has(from)) swaps.set(from, to);
  }
  const layers: Layer[] = [];
  for (const slot of drawOrder(rig, layered.bodyType)) {
    const part = chosen.get(slot);
    if (part === undefined || hidden.has(slot)) continue;
    const to = swaps.get(part.id);
    const swap = to === undefined ? undefined : parts.get(to);
    const drawn = swap !== undefined && fits(swap) ? swap : part;
    layers.push({ slot, part: drawn.id, sheet: drawn.sheet, recolor: recolorOf(rig, layered.recolors, drawn.palettes) });
  }
  return layers;
}

/**
 * Tells whether a part fits a body: a part made for every body always does, a part made for some bodies only when the
 * look names one of them.
 *
 * @param part - the part
 * @param bodyType - the key of the look's body, or `undefined` when the look names none
 * @returns whether the part fits
 */
export function fitsBody(part: PartJson, bodyType: string | undefined): boolean {
  return part.bodyTypes.length === 0 || (bodyType !== undefined && part.bodyTypes.includes(bodyType));
}

/**
 * Returns the order a body's slots are drawn in: the slots its draw order names, then the rest in the rig's order. A
 * look that names no body draws them in the rig's order.
 *
 * @param rig - the rig
 * @param bodyType - the key of the body, or `undefined` when the look names none
 * @returns the slot keys, bottom first
 */
export function drawOrder(rig: RigJson, bodyType: string | undefined): string[] {
  const known = new Set(rig.slots.map((slot) => slot.key));
  const order = new Set<string>();
  for (const slot of rig.bodyTypes.find((body) => body.key === bodyType)?.drawOrder ?? []) {
    if (known.has(slot)) order.add(slot);
  }
  for (const slot of rig.slots) order.add(slot.key);
  return [...order];
}

/**
 * Returns the size of a whole sheet of the rig: its columns of frames, and as many rows as the animations need.
 *
 * @param rig - the rig
 * @returns the width and height in pixels
 */
export function sheetSize(rig: RigJson): { width: number; height: number } {
  let frames = 1;
  for (const animation of rig.animations) {
    frames = Math.max(frames, animation.first + animation.directions.length * animation.frames);
  }
  return { width: rig.columns * rig.frameWidth, height: Math.ceil(frames / rig.columns) * rig.frameHeight };
}

/**
 * Finds a frame of an animation on a sheet.
 *
 * @param rig - the rig
 * @param animation - the animation's key
 * @param direction - the direction's key
 * @param index - the frame within the animation, from 0
 * @returns the frame, or `undefined` if the rig has no such frame
 */
export function frameRect(rig: RigJson, animation: string, direction: string, index: number): FrameRect | undefined {
  const found = rig.animations.find((candidate) => candidate.key === animation);
  if (found === undefined) return undefined;
  const facing = found.directions.indexOf(direction);
  if (facing < 0 || index < 0 || index >= found.frames || !Number.isInteger(index)) return undefined;
  const number = found.first + facing * found.frames + index;
  return {
    x: (number % rig.columns) * rig.frameWidth,
    y: Math.floor(number / rig.columns) * rig.frameHeight,
    width: rig.frameWidth,
    height: rig.frameHeight,
  };
}

/**
 * Replaces colors in place: every pixel that is not fully transparent and whose color is a key of the recolor takes the
 * mapped color and keeps its alpha.
 *
 * @param pixels - ARGB pixels with straight alpha, as unsigned 32-bit numbers; changed in place
 * @param recolor - source `#rrggbb` to new `#rrggbb`
 */
export function recolorPixels(pixels: Uint32Array, recolor: Readonly<Record<string, string>>): void {
  const map = new Map<number, number>();
  for (const [from, to] of Object.entries(recolor)) map.set(rgb(from), rgb(to));
  if (map.size === 0) return;
  for (let index = 0; index < pixels.length; index++) {
    const pixel = pixels[index] ?? 0;
    if (pixel >>> 24 === 0) continue;
    const to = map.get(pixel & 0xffffff);
    if (to !== undefined) pixels[index] = ((pixel & 0xff000000) | to) >>> 0;
  }
}

/**
 * Lays one pixel over another in integers, as the server's bake does.
 *
 * @param below - the ARGB pixel below
 * @param above - the ARGB pixel laid over it
 * @returns the resulting ARGB pixel, unsigned
 */
export function overPixel(below: number, above: number): number {
  const sa = above >>> 24;
  if (sa === 255) return above >>> 0;
  const da = below >>> 24;
  const rest = da * (255 - sa);
  const total = sa * 255 + rest;
  if (total === 0) return 0;
  let result = Math.floor((total + 127) / 255) * 0x1000000;
  for (let shift = 16; shift >= 0; shift -= 8) {
    const channel = Math.floor((((above >>> shift) & 0xff) * sa * 255 + ((below >>> shift) & 0xff) * rest + Math.floor(total / 2)) / total);
    result += channel * (1 << shift);
  }
  return result;
}

/**
 * Lays pixels over others in place, pixel by pixel.
 *
 * @param below - the pixels below, changed in place
 * @param above - the pixels laid over them, as many as `below`
 */
export function overPixels(below: Uint32Array, above: Uint32Array): void {
  if (below.length !== above.length) throw new RangeError("Pixels are laid over as many pixels");
  for (let index = 0; index < below.length; index++) below[index] = overPixel(below[index] ?? 0, above[index] ?? 0);
}

/**
 * Reads a `#rrggbb` color.
 *
 * @param hex - the color
 * @returns its 24-bit value
 */
function rgb(hex: string): number {
  return Number.parseInt(hex.slice(1), 16);
}

/**
 * Collects the color replacements of some palettes; the first palette decides a shared source color.
 *
 * @param rig - the rig
 * @param recolors - the ramp key per palette key
 * @param palettes - the palettes to recolor, in order
 * @returns source color to new color, in lower case
 */
function recolorOf(rig: RigJson, recolors: Readonly<Record<string, string>>, palettes: readonly string[]): Record<string, string> {
  const result: Record<string, string> = {};
  for (const key of palettes) {
    const rampKey = Object.hasOwn(recolors, key) ? recolors[key] : undefined;
    const palette = rig.palettes.find((candidate) => candidate.key === key);
    const ramp = palette?.ramps.find((candidate) => candidate.key === rampKey);
    if (palette === undefined || ramp === undefined) continue;
    palette.source.forEach((source, index) => {
      const from = source.toLowerCase();
      const to = ramp.colors[index];
      if (!Object.hasOwn(result, from) && to !== undefined) result[from] = to.toLowerCase();
    });
  }
  return result;
}

/**
 * Merges two maps: the base's keys in order, then the variant's new ones; on a shared key the variant wins unless the
 * base is locked.
 *
 * @param base - the base's map
 * @param over - the variant's map
 * @param locked - whether the base wins on shared keys
 * @returns the merged map
 */
function merge<V>(base: Readonly<Record<string, V>>, over: Readonly<Record<string, V>>, locked: boolean): Record<string, V> {
  const merged: Record<string, V> = { ...base };
  for (const [key, value] of Object.entries(over)) {
    if (!locked || !Object.hasOwn(merged, key)) merged[key] = value;
  }
  return merged;
}
