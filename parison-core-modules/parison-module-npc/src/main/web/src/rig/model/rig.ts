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
 * The edits of the rig editor: pure functions from a rig to the next one.
 *
 * @remarks
 * Every edit keeps the rig storable: the server refuses a rig whose frame size, keys, timings or part slots are out of
 * order, so an edit that would make one answers the rig unchanged instead (see {@link violation}, which says what the
 * server would refuse). Every edit keeps the properties it does not know, on the rig and on each element, so a newer
 * module's data survives this editor.
 *
 * Keys are made once, from the name a person types, and never change afterwards: other documents and the game refer to
 * directions, animations and slots by key, and a rename only changes the name.
 *
 * ```ts
 * let rig = startStandard(fresh, NAMES);           // four directions, Idle and Walk
 * rig = addSlot(rig, "Hair", "Everyone");          // the first slot brings a body every part fits
 * rig = addPart(rig, "hair", { id: stableId(), name: "Long hair", sheet });
 * ```
 *
 * @packageDocumentation
 */

import type { AssetRefJson, PartJson, RigJson } from "../../appearance/compose/compose.ts";

/** The largest width or height of a frame, in pixels. */
export const MAX_FRAME_SIZE = 4096;

/** The most frames in one row of a sheet. */
export const MAX_COLUMNS = 256;

/** The frame after the last one an animation may use. */
export const MAX_FRAMES = 65_536;

/** The longest key. */
export const MAX_KEY_LENGTH = 64;

/** The longest time one frame shows, in milliseconds; a minute is far beyond any game's frame. */
export const MAX_DURATION = 60_000;

/** The time a new animation's frames show, in milliseconds. */
export const DEFAULT_DURATION = 150;

/** The frames of a new animation. */
export const DEFAULT_FRAMES = 4;

/** The directions most 2D games draw, with the keys engines expect. */
export const STANDARD_DIRECTIONS = ["down", "left", "right", "up"] as const;

/** The animations every walking character needs, with the keys engines expect. */
export const STANDARD_ANIMATIONS = ["idle", "walk"] as const;

/** The key of the body the editor makes when a rig has none. */
export const DEFAULT_BODY = "standard";

/** A direction of a rig. */
export type DirectionJson = RigJson["directions"][number];

/** An animation of a rig. */
export type AnimationJson = RigJson["animations"][number];

/** A slot of a rig. */
export type SlotJson = RigJson["slots"][number];

/** A drawing rule of a rig. */
export type RuleJson = RigJson["rules"][number];

/** Where a character stands in its frame. */
export type FootJson = RigJson["foot"];

/** The names the standard start gives, in the person's language. */
export interface StandardNames {
  /** The name of each standard direction. */
  readonly directions: Readonly<Record<(typeof STANDARD_DIRECTIONS)[number], string>>;
  /** The name of each standard animation. */
  readonly animations: Readonly<Record<(typeof STANDARD_ANIMATIONS)[number], string>>;
}

/** What a part is made of when it is added. */
export interface NewPart {
  /** Its stable id. */
  readonly id: string;
  /** Its name. */
  readonly name: string;
  /** Its sprite sheet. */
  readonly sheet: AssetRefJson;
}

/** A change to one animation; what is left out stays. */
export interface AnimationChange {
  /** The name. */
  readonly name?: string;
  /** The frame it starts at. */
  readonly first?: number;
  /** How many frames it has per direction. */
  readonly frames?: number;
  /** How long every frame shows, in milliseconds. */
  readonly duration?: number;
  /** Whether it starts over at the end. */
  readonly loop?: boolean;
}

/** The pattern of a key. */
const KEY = /^[a-z][a-z0-9_]*$/u;

/** The pattern of a stable id. */
const STABLE_ID = /^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/u;

/**
 * Says whether a text is a valid key: a lower-case letter, then lower-case letters, digits and underscores.
 *
 * @param text - the text
 * @returns whether it is a key
 */
export function isKey(text: string): boolean {
  return text.length <= MAX_KEY_LENGTH && KEY.test(text);
}

/**
 * Makes a key from a name: lower case, accents dropped, everything else an underscore, distinct from the taken ones.
 *
 * @remarks
 * A name without a single Latin letter, such as a Japanese one, gets the fallback and a number.
 *
 * @param name - the name the person typed
 * @param taken - the keys already in use
 * @param fallback - the key to number when the name gives none; a valid key
 * @returns a key not in `taken`
 */
export function keyFrom(name: string, taken: Iterable<string>, fallback: string): string {
  const used = new Set(taken);
  let base = name
    .normalize("NFKD")
    .replace(/[̀-ͯ]/gu, "")
    .toLowerCase()
    .replace(/ß/gu, "ss")
    .replace(/[^a-z0-9]+/gu, "_")
    .replace(/^[^a-z]+/u, "")
    .replace(/_+$/u, "");
  if (base === "") base = fallback;
  base = base.slice(0, MAX_KEY_LENGTH - 4).replace(/_+$/u, "");
  if (!used.has(base) && base !== fallback) return base;
  for (let n = base === fallback ? 1 : 2; ; n += 1) {
    const candidate = `${base}_${String(n)}`;
    if (!used.has(candidate)) return candidate;
  }
}

/**
 * Reads a whole number a person typed.
 *
 * @param text - the text
 * @param min - the smallest allowed
 * @param max - the largest allowed
 * @returns the number, or `undefined` when the text is not a whole number in the range
 */
export function wholeNumber(text: string, min: number, max: number): number | undefined {
  const trimmed = text.trim();
  if (!/^\d+$/u.test(trimmed)) return undefined;
  const value = Number(trimmed);
  return Number.isSafeInteger(value) && value >= min && value <= max ? value : undefined;
}

/**
 * Says what the server would refuse about a rig, in the order it checks.
 *
 * @param rig - the rig
 * @returns a short English reason, or `null` when the server stores it
 */
export function violation(rig: RigJson): string | null {
  const whole = (n: unknown): n is number => typeof n === "number" && Number.isSafeInteger(n);
  if (!whole(rig.frameWidth) || !whole(rig.frameHeight) || rig.frameWidth < 1 || rig.frameHeight < 1 || rig.frameWidth > MAX_FRAME_SIZE || rig.frameHeight > MAX_FRAME_SIZE) return "frame size";
  if (!whole(rig.columns) || rig.columns < 1 || rig.columns > MAX_COLUMNS) return "columns";
  const foot = rig.foot;
  if (!whole(foot.x) || !whole(foot.y) || !whole(foot.width) || !whole(foot.height) || foot.x < 0 || foot.y < 0 || foot.width < 1 || foot.height < 1) return "foot";
  const named = (each: { readonly name: string }): boolean => typeof each.name === "string" && each.name.trim() !== "";
  const distinct = (keys: readonly string[]): boolean => new Set(keys).size === keys.length;
  for (const direction of rig.directions) if (!isKey(direction.key) || !named(direction)) return `direction ${direction.key}`;
  if (!distinct(rig.directions.map((each) => each.key))) return "direction keys";
  for (const animation of rig.animations) {
    if (!isKey(animation.key) || !named(animation)) return `animation ${animation.key}`;
    if (!whole(animation.first) || !whole(animation.frames) || animation.first < 0 || animation.frames < 1) return `animation ${animation.key} frames`;
    if (animation.durations.length !== animation.frames || animation.durations.some((each) => !whole(each) || each < 1)) return `animation ${animation.key} durations`;
    if (animation.directions.length === 0 || !animation.directions.every(isKey) || !distinct(animation.directions)) return `animation ${animation.key} directions`;
    if (animation.first + animation.directions.length * animation.frames > MAX_FRAMES) return `animation ${animation.key} end`;
  }
  if (!distinct(rig.animations.map((each) => each.key))) return "animation keys";
  for (const body of rig.bodyTypes) {
    if (!isKey(body.key) || !named(body) || !body.drawOrder.every(isKey) || !distinct(body.drawOrder)) return `body ${body.key}`;
  }
  if (!distinct(rig.bodyTypes.map((each) => each.key))) return "body keys";
  for (const slot of rig.slots) if (!isKey(slot.key) || !named(slot)) return `slot ${slot.key}`;
  if (!distinct(rig.slots.map((each) => each.key))) return "slot keys";
  const slots = new Set(rig.slots.map((each) => each.key));
  for (const part of rig.parts) {
    if (!STABLE_ID.test(part.id) || !named(part) || !slots.has(part.slot)) return `part ${part.id}`;
    if (!part.bodyTypes.every(isKey) || !distinct(part.bodyTypes) || !part.palettes.every(isKey) || !distinct(part.palettes)) return `part ${part.id} lists`;
    if ((part.license !== undefined && part.license.trim() === "") || (part.credits !== undefined && part.credits.trim() === "")) return `part ${part.id} credits`;
  }
  if (!distinct(rig.parts.map((each) => each.id))) return "part ids";
  for (const rule of rig.rules) {
    if (!STABLE_ID.test(rule.id) || !named(rule) || !isKey(rule.slot) || !rule.parts.every((each) => STABLE_ID.test(each)) || !rule.hides.every(isKey)) return `rule ${rule.id}`;
    if (!Object.entries(rule.swaps).every(([from, to]) => STABLE_ID.test(from) && STABLE_ID.test(to))) return `rule ${rule.id} swaps`;
  }
  if (!distinct(rig.rules.map((each) => each.id))) return "rule ids";
  if (!distinct(rig.palettes.map((each) => each.key))) return "palette keys";
  return null;
}

/**
 * Returns the foot a frame gets by default: one pixel at the bottom center.
 *
 * @param width - the frame's width
 * @param height - the frame's height
 * @returns the foot
 */
export function bottomCenter(width: number, height: number): FootJson {
  return { x: Math.floor(width / 2), y: height - 1, width: 1, height: 1 };
}

/**
 * Says whether two feet are the same box.
 *
 * @param a - one foot
 * @param b - the other
 * @returns whether they match
 */
function sameFoot(a: FootJson, b: FootJson): boolean {
  return a.x === b.x && a.y === b.y && a.width === b.width && a.height === b.height;
}

/**
 * Sets the frame size. A foot still at the old frame's default place moves to the new one's.
 *
 * @param rig - the rig
 * @param width - the width in pixels, 1 to {@link MAX_FRAME_SIZE}
 * @param height - the height in pixels, 1 to {@link MAX_FRAME_SIZE}
 * @returns the rig with the size; unchanged when the size is out of range or the same
 */
export function setFrameSize(rig: RigJson, width: number, height: number): RigJson {
  if (!inRange(width, 1, MAX_FRAME_SIZE) || !inRange(height, 1, MAX_FRAME_SIZE)) return rig;
  if (width === rig.frameWidth && height === rig.frameHeight) return rig;
  const foot = sameFoot(rig.foot, bottomCenter(rig.frameWidth, rig.frameHeight)) ? { ...rig.foot, ...bottomCenter(width, height) } : rig.foot;
  return { ...rig, frameWidth: width, frameHeight: height, foot };
}

/**
 * Sets how many frames one row of a sheet holds.
 *
 * @param rig - the rig
 * @param columns - the columns, 1 to {@link MAX_COLUMNS}
 * @returns the rig with the columns; unchanged when they are out of range or the same
 */
export function setColumns(rig: RigJson, columns: number): RigJson {
  if (!inRange(columns, 1, MAX_COLUMNS) || columns === rig.columns) return rig;
  return { ...rig, columns };
}

/**
 * Changes the foot box.
 *
 * @param rig - the rig
 * @param change - the values to change
 * @returns the rig with the foot; unchanged when a value is out of range or nothing changes
 */
export function setFoot(rig: RigJson, change: Partial<Pick<FootJson, "x" | "y" | "width" | "height">>): RigJson {
  const foot = { ...rig.foot, ...change };
  if (!inRange(foot.x, 0, MAX_FRAME_SIZE) || !inRange(foot.y, 0, MAX_FRAME_SIZE) || !inRange(foot.width, 1, MAX_FRAME_SIZE) || !inRange(foot.height, 1, MAX_FRAME_SIZE)) return rig;
  return sameFoot(foot, rig.foot) ? rig : { ...rig, foot };
}

/**
 * Adds a direction.
 *
 * @param rig - the rig
 * @param name - its name
 * @param key - its key; made from the name when left out, and the edit is refused when it is taken or invalid
 * @returns the rig with the direction; unchanged when the name is blank or the key cannot be used
 */
export function addDirection(rig: RigJson, name: string, key?: string): RigJson {
  const trimmed = name.trim();
  const taken = rig.directions.map((each) => each.key);
  const chosen = key ?? keyFrom(trimmed, taken, "direction");
  if (trimmed === "" || !isKey(chosen) || taken.includes(chosen)) return rig;
  return { ...rig, directions: [...rig.directions, { key: chosen, name: trimmed }] };
}

/**
 * Renames a direction; its key stays.
 *
 * @param rig - the rig
 * @param key - the direction's key
 * @param name - the new name
 * @returns the rig with the name; unchanged when the name is blank or the direction is not there
 */
export function renameDirection(rig: RigJson, key: string, name: string): RigJson {
  return renameIn(rig, "directions", (each) => each.key === key, name);
}

/**
 * Removes a direction, from the rig and from every animation; an animation that faced only it goes with it.
 *
 * @param rig - the rig
 * @param key - the direction's key
 * @returns the rig without it
 */
export function removeDirection(rig: RigJson, key: string): RigJson {
  if (!rig.directions.some((each) => each.key === key) && !rig.animations.some((each) => each.directions.includes(key))) return rig;
  const animations = rig.animations
    .map((each) => (each.directions.includes(key) ? { ...each, directions: each.directions.filter((direction) => direction !== key) } : each))
    .filter((each) => each.directions.length > 0);
  return { ...rig, directions: rig.directions.filter((each) => each.key !== key), animations };
}

/**
 * Returns the frame after the last one an animation uses.
 *
 * @param animation - the animation
 * @returns its end
 */
export function animationEnd(animation: AnimationJson): number {
  return animation.first + animation.directions.length * animation.frames;
}

/**
 * Returns the first frame after every animation: where a new one starts.
 *
 * @param rig - the rig
 * @returns the frame
 */
export function nextFreeFrame(rig: RigJson): number {
  return rig.animations.reduce((end, each) => Math.max(end, animationEnd(each)), 0);
}

/**
 * Adds an animation after the others, facing every direction of the rig, with {@link DEFAULT_FRAMES} frames of
 * {@link DEFAULT_DURATION} milliseconds that start over at the end.
 *
 * @param rig - the rig
 * @param name - its name
 * @param key - its key; made from the name when left out, and the edit is refused when it is taken or invalid
 * @returns the rig with the animation; unchanged when the name is blank, the key cannot be used, the rig has no
 *   direction yet or the sheet has no room left
 */
export function addAnimation(rig: RigJson, name: string, key?: string): RigJson {
  const trimmed = name.trim();
  const taken = rig.animations.map((each) => each.key);
  const chosen = key ?? keyFrom(trimmed, taken, "animation");
  const directions = rig.directions.map((each) => each.key);
  const first = nextFreeFrame(rig);
  if (trimmed === "" || !isKey(chosen) || taken.includes(chosen) || directions.length === 0) return rig;
  if (first + directions.length * DEFAULT_FRAMES > MAX_FRAMES) return rig;
  const animation: AnimationJson = { key: chosen, name: trimmed, first, frames: DEFAULT_FRAMES, durations: new Array<number>(DEFAULT_FRAMES).fill(DEFAULT_DURATION), directions, loop: true };
  return { ...rig, animations: [...rig.animations, animation] };
}

/**
 * Changes an animation. A new frame count keeps the timings of the frames that stay and gives new frames the last
 * frame's timing; a duration sets every frame's.
 *
 * @param rig - the rig
 * @param key - the animation's key
 * @param change - what to change
 * @returns the rig with the change; unchanged when a value is out of range, the animation would end beyond
 *   {@link MAX_FRAMES} or nothing changes
 */
export function setAnimation(rig: RigJson, key: string, change: AnimationChange): RigJson {
  const old = rig.animations.find((each) => each.key === key);
  if (old === undefined) return rig;
  const name = change.name === undefined ? old.name : change.name.trim();
  const first = change.first ?? old.first;
  const frames = change.frames ?? old.frames;
  if (name === "" || !inRange(first, 0, MAX_FRAMES - 1) || !inRange(frames, 1, MAX_FRAMES)) return rig;
  if (change.duration !== undefined && !inRange(change.duration, 1, MAX_DURATION)) return rig;
  if (first + old.directions.length * frames > MAX_FRAMES) return rig;
  const last = old.durations.at(-1) ?? DEFAULT_DURATION;
  let durations = frames === old.frames ? old.durations : [...old.durations.slice(0, frames), ...new Array<number>(Math.max(0, frames - old.frames)).fill(last)];
  if (change.duration !== undefined) durations = new Array<number>(frames).fill(change.duration);
  const next: AnimationJson = { ...old, name, first, frames, durations, loop: change.loop ?? old.loop };
  if (next.name === old.name && next.first === old.first && next.frames === old.frames && next.loop === old.loop && sameNumbers(next.durations, old.durations)) return rig;
  return { ...rig, animations: rig.animations.map((each) => (each === old ? next : each)) };
}

/**
 * Turns a direction of an animation on or off. On adds it after the others, so the frames already drawn keep their
 * places; off is refused for the animation's last direction.
 *
 * @param rig - the rig
 * @param key - the animation's key
 * @param direction - the direction's key
 * @returns the rig with the change; unchanged when it is refused
 */
export function toggleAnimationDirection(rig: RigJson, key: string, direction: string): RigJson {
  const old = rig.animations.find((each) => each.key === key);
  if (old === undefined) return rig;
  let directions: readonly string[];
  if (old.directions.includes(direction)) {
    if (old.directions.length === 1) return rig;
    directions = old.directions.filter((each) => each !== direction);
  } else {
    if (!rig.directions.some((each) => each.key === direction)) return rig;
    if (old.first + (old.directions.length + 1) * old.frames > MAX_FRAMES) return rig;
    directions = [...old.directions, direction];
  }
  return { ...rig, animations: rig.animations.map((each) => (each === old ? { ...old, directions } : each)) };
}

/**
 * Removes an animation.
 *
 * @param rig - the rig
 * @param key - the animation's key
 * @returns the rig without it
 */
export function removeAnimation(rig: RigJson, key: string): RigJson {
  return rig.animations.some((each) => each.key === key) ? { ...rig, animations: rig.animations.filter((each) => each.key !== key) } : rig;
}

/**
 * Adds what a walking character needs and the rig lacks: the four standard directions, then Idle and Walk facing them.
 *
 * @param rig - the rig
 * @param names - the names in the person's language
 * @returns the rig with them
 */
export function startStandard(rig: RigJson, names: StandardNames): RigJson {
  let next = rig;
  for (const key of STANDARD_DIRECTIONS) {
    if (!next.directions.some((each) => each.key === key)) next = addDirection(next, names.directions[key], key);
  }
  for (const key of STANDARD_ANIMATIONS) {
    if (!next.animations.some((each) => each.key === key)) next = addAnimation(next, names.animations[key], key);
  }
  return next;
}

/**
 * Says whether the rig already has everything {@link startStandard} adds.
 *
 * @param rig - the rig
 * @returns whether it is complete
 */
export function hasStandard(rig: RigJson): boolean {
  return STANDARD_DIRECTIONS.every((key) => rig.directions.some((each) => each.key === key)) && STANDARD_ANIMATIONS.every((key) => rig.animations.some((each) => each.key === key));
}

/**
 * Adds a slot on top of the others. A rig without a body gets one every part fits, since a look is built on a body.
 *
 * @param rig - the rig
 * @param name - the slot's name
 * @param bodyName - the name of the body made when the rig has none
 * @returns the rig with the slot; unchanged when the name is blank
 */
export function addSlot(rig: RigJson, name: string, bodyName: string): RigJson {
  const trimmed = name.trim();
  if (trimmed === "") return rig;
  const key = keyFrom(trimmed, rig.slots.map((each) => each.key), "slot");
  const bodyTypes = rig.bodyTypes.length > 0 || bodyName.trim() === "" ? rig.bodyTypes : [{ key: DEFAULT_BODY, name: bodyName.trim(), drawOrder: [] }];
  return { ...rig, bodyTypes, slots: [...rig.slots, { key, name: trimmed, required: false }] };
}

/**
 * Renames a slot; its key stays.
 *
 * @param rig - the rig
 * @param key - the slot's key
 * @param name - the new name
 * @returns the rig with the name; unchanged when the name is blank or the slot is not there
 */
export function renameSlot(rig: RigJson, key: string, name: string): RigJson {
  return renameIn(rig, "slots", (each) => each.key === key, name);
}

/**
 * Sets whether every look must fill a slot.
 *
 * @param rig - the rig
 * @param key - the slot's key
 * @param required - whether it must be filled
 * @returns the rig with the change
 */
export function setSlotRequired(rig: RigJson, key: string, required: boolean): RigJson {
  const slot = rig.slots.find((each) => each.key === key);
  if (slot === undefined || slot.required === required) return rig;
  return { ...rig, slots: rig.slots.map((each) => (each === slot ? { ...slot, required } : each)) };
}

/**
 * Moves a slot one place up or down the drawing order; slots are drawn bottom first.
 *
 * @param rig - the rig
 * @param key - the slot's key
 * @param delta - `-1` to draw it earlier (further down), `1` to draw it later (on top)
 * @returns the rig with the order; unchanged at either end
 */
export function moveSlot(rig: RigJson, key: string, delta: -1 | 1): RigJson {
  const at = rig.slots.findIndex((each) => each.key === key);
  const to = at + delta;
  if (at < 0 || to < 0 || to >= rig.slots.length) return rig;
  const slots = rig.slots.map((each, index) => (index === at ? rig.slots[to] : index === to ? rig.slots[at] : each)).filter((each) => each !== undefined);
  return { ...rig, slots };
}

/**
 * Removes a slot with its parts, the rules it sets off and every mention of it: in the bodies' drawing orders and in
 * what other rules hide.
 *
 * @param rig - the rig
 * @param key - the slot's key
 * @returns the rig without it
 */
export function removeSlot(rig: RigJson, key: string): RigJson {
  if (!rig.slots.some((each) => each.key === key)) return rig;
  let next: RigJson = rig;
  for (const part of rig.parts.filter((each) => each.slot === key)) next = removePart(next, part.id);
  const rules = next.rules
    .filter((rule) => rule.slot !== key)
    .flatMap((rule) => {
      if (!rule.hides.includes(key)) return [rule];
      const hides = rule.hides.filter((each) => each !== key);
      return hides.length === 0 && Object.keys(rule.swaps).length === 0 ? [] : [{ ...rule, hides }];
    });
  const bodyTypes = next.bodyTypes.map((body) => (body.drawOrder.includes(key) ? { ...body, drawOrder: body.drawOrder.filter((each) => each !== key) } : body));
  return { ...next, slots: next.slots.filter((each) => each.key !== key), rules, bodyTypes };
}

/**
 * Returns the slots hidden while anything is worn in a slot: the rule the editor keeps for that slot.
 *
 * @param rig - the rig
 * @param key - the slot's key
 * @returns the hidden slots' keys, in the rule's order
 */
export function hiddenBy(rig: RigJson, key: string): readonly string[] {
  return slotRule(rig, key)?.hides ?? [];
}

/**
 * Finds the rule the editor keeps for a slot: one that any part in the slot sets off and that only hides.
 *
 * @param rig - the rig
 * @param key - the slot's key
 * @returns the rule, if there is one
 */
export function slotRule(rig: RigJson, key: string): RuleJson | undefined {
  return rig.rules.find((rule) => rule.slot === key && rule.parts.length === 0 && Object.keys(rule.swaps).length === 0);
}

/**
 * Sets which slots are hidden while anything is worn in a slot, such as a hat hiding the hair. The rule is made when
 * the first slot is hidden and removed with the last.
 *
 * @param rig - the rig
 * @param key - the slot's key
 * @param hides - the keys of the slots to hide; unknown ones and the slot itself are left out
 * @param ruleId - the stable id for the rule, when one has to be made
 * @param name - the rule's name, such as "Hat hides Hair"
 * @returns the rig with the rule
 */
export function setHides(rig: RigJson, key: string, hides: readonly string[], ruleId: string, name: string): RigJson {
  if (!rig.slots.some((each) => each.key === key)) return rig;
  const known = new Set(rig.slots.map((each) => each.key));
  const wanted = [...new Set(hides)].filter((each) => each !== key && known.has(each));
  const existing = slotRule(rig, key);
  if (existing === undefined) {
    if (wanted.length === 0 || !STABLE_ID.test(ruleId) || name.trim() === "" || rig.rules.some((each) => each.id === ruleId)) return rig;
    return { ...rig, rules: [...rig.rules, { id: ruleId, name: name.trim(), slot: key, parts: [], hides: wanted, swaps: {} }] };
  }
  if (wanted.length === 0) return { ...rig, rules: rig.rules.filter((each) => each !== existing) };
  if (sameStrings(wanted, existing.hides)) return rig;
  return { ...rig, rules: rig.rules.map((each) => (each === existing ? { ...existing, hides: wanted } : each)) };
}

/**
 * Adds a part to a slot.
 *
 * @param rig - the rig
 * @param slot - the slot's key
 * @param part - its id, name and sheet
 * @returns the rig with the part; unchanged when the slot is not there, the id is taken or not stable, or the name is
 *   blank
 */
export function addPart(rig: RigJson, slot: string, part: NewPart): RigJson {
  const name = part.name.trim();
  if (!rig.slots.some((each) => each.key === slot) || !STABLE_ID.test(part.id) || name === "" || rig.parts.some((each) => each.id === part.id)) return rig;
  const added: PartJson = { id: part.id, slot, name, sheet: part.sheet, bodyTypes: [], palettes: [] };
  return { ...rig, parts: [...rig.parts, added] };
}

/**
 * Renames a part.
 *
 * @param rig - the rig
 * @param id - the part's id
 * @param name - the new name
 * @returns the rig with the name; unchanged when the name is blank or the part is not there
 */
export function renamePart(rig: RigJson, id: string, name: string): RigJson {
  return renameIn(rig, "parts", (each) => each.id === id, name);
}

/**
 * Gives a part another sprite sheet.
 *
 * @param rig - the rig
 * @param id - the part's id
 * @param sheet - the sheet
 * @returns the rig with the sheet
 */
export function setPartSheet(rig: RigJson, id: string, sheet: AssetRefJson): RigJson {
  const part = rig.parts.find((each) => each.id === id);
  if (part === undefined || (part.sheet.asset === sheet.asset && part.sheet.revision === sheet.revision)) return rig;
  return { ...rig, parts: rig.parts.map((each) => (each === part ? { ...part, sheet } : each)) };
}

/**
 * Removes a part and every mention of it in the rules. A rule that only this part set off goes with it, since a rule
 * without parts is set off by any part.
 *
 * @param rig - the rig
 * @param id - the part's id
 * @returns the rig without it
 */
export function removePart(rig: RigJson, id: string): RigJson {
  if (!rig.parts.some((each) => each.id === id)) return rig;
  const rules = rig.rules.flatMap((rule) => {
    const mentions = rule.parts.includes(id) || Object.entries(rule.swaps).some(([from, to]) => from === id || to === id);
    if (!mentions) return [rule];
    if (rule.parts.length > 0 && rule.parts.every((each) => each === id)) return [];
    const swaps = Object.fromEntries(Object.entries(rule.swaps).filter(([from, to]) => from !== id && to !== id));
    const kept = { ...rule, parts: rule.parts.filter((each) => each !== id), swaps };
    return kept.hides.length === 0 && Object.keys(swaps).length === 0 ? [] : [kept];
  });
  return { ...rig, parts: rig.parts.filter((each) => each.id !== id), rules };
}

/**
 * Renames the element of a list of the rig.
 *
 * @param rig - the rig
 * @param list - the list
 * @param match - finds the element
 * @param name - the new name
 * @returns the rig with the name
 */
function renameIn<K extends "directions" | "slots" | "parts">(rig: RigJson, list: K, match: (each: RigJson[K][number]) => boolean, name: string): RigJson {
  const trimmed = name.trim();
  const items = rig[list] as readonly RigJson[K][number][];
  const found = items.find(match);
  if (found === undefined || trimmed === "" || found.name === trimmed) return rig;
  return { ...rig, [list]: items.map((each) => (each === found ? { ...found, name: trimmed } : each)) };
}

/**
 * Says whether a number is a whole number in a range.
 *
 * @param n - the number
 * @param min - the smallest allowed
 * @param max - the largest allowed
 * @returns whether it is
 */
function inRange(n: number, min: number, max: number): boolean {
  return Number.isSafeInteger(n) && n >= min && n <= max;
}

/**
 * Compares two lists of numbers.
 *
 * @param a - one list
 * @param b - the other
 * @returns whether they hold the same numbers in the same order
 */
function sameNumbers(a: readonly number[], b: readonly number[]): boolean {
  return a.length === b.length && a.every((each, index) => each === b[index]);
}

/**
 * Compares two lists of strings.
 *
 * @param a - one list
 * @param b - the other
 * @returns whether they hold the same strings in the same order
 */
function sameStrings(a: readonly string[], b: readonly string[]): boolean {
  return a.length === b.length && a.every((each, index) => each === b[index]);
}
