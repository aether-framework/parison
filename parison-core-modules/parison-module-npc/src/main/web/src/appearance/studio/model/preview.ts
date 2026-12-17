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
 * What the studio's preview shows: the look being previewed, the frames of an animation with their durations, one
 * frame composed from the shared draw list, and the rig's rules that act on a look, in words.
 *
 * @remarks
 * The preview composes a frame with the same draw list and pixel arithmetic as the export's bake, so what the person
 * sees is what the game gets.
 *
 * @packageDocumentation
 */

import { drawList, effectiveLook, frameRect, overPixels, recolorPixels } from "../../compose/compose.ts";
import type { FrameRect, Layer, LayeredJson, LookJson, RigJson } from "../../compose/compose.ts";

import type { AppearanceJson } from "./appearance.ts";

import type { PreviewFrame } from "./previewTypes.ts";

export type { PreviewFrame } from "./previewTypes.ts";

/** A rule of the rig that acts on a look, in words. */
export interface RuleAtWork {
  /** The rule's id. */
  readonly id: string;
  /** The rule's name, as the rig's author wrote it. */
  readonly name: string;
  /** The name of the part that sets it off. */
  readonly by: string;
  /** The names of the slots it hides. */
  readonly hides: readonly string[];
  /** The parts it draws instead of others, by name. */
  readonly swaps: readonly { readonly from: string; readonly to: string }[];
}

/**
 * Returns the look a character has while a variant applies, or the usual look.
 *
 * @param appearance - the appearance
 * @param variant - the variant's id, or `null` for the usual look
 * @returns the look the preview draws
 */
export function previewLook(appearance: AppearanceJson, variant: string | null): LookJson {
  const over = variant === null ? undefined : appearance.variants.find((each) => each.id === variant)?.look;
  return effectiveLook(appearance.look, over);
}

/**
 * Returns the frames of an animation in one direction, each with its rectangle and duration.
 *
 * @param rig - the rig
 * @param animation - the animation's key
 * @param direction - the direction's key
 * @returns the frames, empty when the animation has no such direction
 */
export function framesOf(rig: RigJson, animation: string, direction: string): PreviewFrame[] {
  const found = rig.animations.find((each) => each.key === animation);
  if (found === undefined) return [];
  const frames: PreviewFrame[] = [];
  for (let index = 0; index < found.frames; index++) {
    const rect = frameRect(rig, animation, direction, index);
    if (rect !== undefined) frames.push({ index, rect, duration: found.durations[index] ?? found.durations[0] ?? 100 });
  }
  return frames;
}

/**
 * Composes one frame from a draw list: each layer's pixels read from its sheet, recolored, and laid over those below.
 *
 * @param rect - the frame's place on the sheets
 * @param layers - the layers, bottom first, as {@link drawList} returns them
 * @param read - reads a layer's pixels within the rectangle as `0xAARRGGBB`, or `undefined` while its sheet is missing
 * @returns the frame's pixels as `0xAARRGGBB`, row by row
 */
export function composeFrame(rect: FrameRect, layers: readonly Layer[], read: (layer: Layer, rect: FrameRect) => Uint32Array | undefined): Uint32Array {
  const frame = new Uint32Array(rect.width * rect.height);
  for (const layer of layers) {
    const pixels = read(layer, rect);
    if (pixels === undefined || pixels.length !== frame.length) continue;
    const copy = Uint32Array.from(pixels);
    recolorPixels(copy, layer.recolor);
    overPixels(frame, copy);
  }
  return frame;
}

/**
 * Returns the layers a look draws, bottom first; the preview's draw list.
 *
 * @param rig - the rig
 * @param look - the look
 * @returns the layers
 */
export function layersOf(rig: RigJson, look: LookJson): Layer[] {
  return drawList(rig, look);
}

/**
 * Returns the rules of the rig that act on a look of parts, in words: which part sets each off, which slots it hides
 * and which parts it draws instead.
 *
 * @param rig - the rig
 * @param look - the look of parts
 * @returns the rules at work, in the rig's order
 */
export function rulesAtWork(rig: RigJson, look: LayeredJson): RuleAtWork[] {
  const partName = (id: string): string => rig.parts.find((part) => part.id === id)?.name ?? id;
  const slotName = (key: string): string => rig.slots.find((slot) => slot.key === key)?.name ?? key;
  const result: RuleAtWork[] = [];
  for (const rule of rig.rules) {
    const choice = Object.hasOwn(look.parts, rule.slot) ? look.parts[rule.slot] : undefined;
    if (choice === undefined) continue;
    const part = rig.parts.find((each) => each.id === choice.part.part && each.slot === rule.slot);
    if (part === undefined || (rule.parts.length > 0 && !rule.parts.includes(part.id))) continue;
    const chosen = new Set(Object.values(look.parts).map((each) => each.part.part));
    const hides = rule.hides.filter((slot) => Object.hasOwn(look.parts, slot)).map(slotName);
    const swaps = Object.entries(rule.swaps)
      .filter(([from]) => chosen.has(from))
      .map(([from, to]) => ({ from: partName(from), to: partName(to) }));
    if (hides.length === 0 && swaps.length === 0) continue;
    result.push({ id: rule.id, name: rule.name, by: part.name, hides, swaps });
  }
  return result;
}

/**
 * Reads canvas bytes, red, green, blue and alpha per pixel, as the `0xAARRGGBB` words the compositor works on.
 *
 * @param bytes - the bytes of an image data, four per pixel
 * @returns one word per pixel
 */
export function argbOf(bytes: Uint8ClampedArray): Uint32Array {
  const words = new Uint32Array(bytes.length >>> 2);
  for (let index = 0; index < words.length; index++) {
    const at = index << 2;
    words[index] = (((bytes[at + 3] ?? 0) << 24) | ((bytes[at] ?? 0) << 16) | ((bytes[at + 1] ?? 0) << 8) | (bytes[at + 2] ?? 0)) >>> 0;
  }
  return words;
}

/**
 * Writes `0xAARRGGBB` words back as canvas bytes, red, green, blue and alpha per pixel.
 *
 * @param words - one word per pixel
 * @returns the bytes, four per pixel
 */
export function bytesOf(words: Uint32Array): Uint8ClampedArray<ArrayBuffer> {
  const bytes = new Uint8ClampedArray(words.length << 2);
  for (let index = 0; index < words.length; index++) {
    const word = words[index] ?? 0;
    const at = index << 2;
    bytes[at] = (word >>> 16) & 0xff;
    bytes[at + 1] = (word >>> 8) & 0xff;
    bytes[at + 2] = word & 0xff;
    bytes[at + 3] = word >>> 24;
  }
  return bytes;
}

/**
 * Cuts one frame out of a whole sheet's words.
 *
 * @param sheet - the sheet's words, row by row
 * @param width - the sheet's width in pixels
 * @param rect - the frame
 * @returns the frame's words, row by row; pixels outside the sheet are transparent
 */
export function cut(sheet: Uint32Array, width: number, rect: FrameRect): Uint32Array {
  const frame = new Uint32Array(rect.width * rect.height);
  const height = width === 0 ? 0 : Math.floor(sheet.length / width);
  for (let y = 0; y < rect.height; y++) {
    const sy = rect.y + y;
    if (sy < 0 || sy >= height) continue;
    for (let x = 0; x < rect.width; x++) {
      const sx = rect.x + x;
      if (sx >= 0 && sx < width) frame[y * rect.width + x] = sheet[sy * width + sx] ?? 0;
    }
  }
  return frame;
}
