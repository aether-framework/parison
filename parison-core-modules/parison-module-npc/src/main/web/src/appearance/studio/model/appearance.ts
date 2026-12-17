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
 * What the appearance studio does to a character's appearance, as plain functions over the stored JSON: choosing parts,
 * body types and colors, trying another look while keeping what the person locked, switching between parts and one
 * drawn sheet without losing the other, and adding, changing and removing variants.
 *
 * @remarks
 * Every change goes through {@link applyStudio}, which the studio's components call and the seeded tests drive, so
 * what the tests prove about stored part choices holds for the interface. A change touches only what it names: a part
 * choice of a slot the change does not name, also one for a slot the rig no longer has, is kept as it is.
 *
 * @packageDocumentation
 */

import type { ConditionJson } from "@parison-api/core.world";

import { fitsBody } from "../../compose/compose.ts";
import type { AssetRefJson, LayeredJson, LookJson, PartJson, RigJson } from "../../compose/compose.ts";

/** A variant as stored: another look a character takes on while its condition holds. */
export interface VariantJson {
  /** The variant's stable id. */
  readonly id: string;
  /** The name people read, such as "Winter". */
  readonly name: string;
  /** When the variant applies. */
  readonly when: ConditionJson;
  /** Its rank against other variants that apply at the same time; the highest wins. */
  readonly precedence: number;
  /** Its share among variants of the same rank, at least 1. */
  readonly weight: number;
  /** The look while it applies. */
  readonly look: LookJson;
}

/** A character's appearance as stored: the usual look and its variants. */
export interface AppearanceJson {
  /** The usual look. */
  readonly look: LookJson;
  /** The variants, in the order the person added them. */
  readonly variants: readonly VariantJson[];
}

/** Which look a change is for: `null` for the usual look, else a variant's id. */
export type LookTarget = string | null;

/**
 * What the studio keeps besides the stored appearance: the looks the person switched away from in this session, so
 * switching back restores them, and the locks "Try another look" respects.
 */
export interface StudioState {
  /** The appearance as it would be stored. */
  readonly appearance: AppearanceJson;
  /** The looks switched away from, by {@link memoryKey}. */
  readonly memory: Readonly<Record<string, LookJson>>;
  /** The locks, each made by {@link lockKey}. */
  readonly locks: readonly string[];
}

/** What a change needs to know beyond the state: the rigs and a source of chance. */
export interface StudioEnv {
  /**
   * Returns a rig's content.
   *
   * @param id - the rig document's id
   * @returns the content, or `undefined` while it is unknown
   */
  readonly rig: (id: string) => RigJson | undefined;
  /**
   * Returns a number in [0, 1), for "Try another look".
   *
   * @returns the number
   */
  readonly random: () => number;
}

/** What a lock holds: the body type, a slot's part, or a palette's ramp. */
export type LockSubject = "body" | `slot:${string}` | `palette:${string}`;

/** A change the person makes in the studio. */
export type StudioAction =
  | { readonly kind: "body"; readonly target: LookTarget; readonly body: string }
  | { readonly kind: "part"; readonly target: LookTarget; readonly slot: string; readonly part: string | null }
  | { readonly kind: "recolor"; readonly target: LookTarget; readonly palette: string; readonly ramp: string | null }
  | { readonly kind: "lock"; readonly target: LookTarget; readonly subject: LockSubject }
  | { readonly kind: "another"; readonly target: LookTarget }
  | { readonly kind: "toSheet"; readonly target: LookTarget; readonly sheet: AssetRefJson | null }
  | { readonly kind: "toLayered"; readonly target: LookTarget }
  | { readonly kind: "rig"; readonly target: LookTarget; readonly rig: string }
  | { readonly kind: "sheet"; readonly target: LookTarget; readonly sheet: AssetRefJson }
  | { readonly kind: "keepUnderVariants"; readonly locked: boolean }
  | { readonly kind: "addVariant"; readonly variant: VariantJson }
  | {
      readonly kind: "variant";
      readonly id: string;
      readonly name?: string;
      readonly when?: ConditionJson;
      readonly precedence?: number;
      readonly weight?: number;
    }
  | { readonly kind: "removeVariant"; readonly id: string };

/** The condition that always holds. */
export const ALWAYS: ConditionJson = { all: [] };

/**
 * Starts the studio's state from a stored appearance, with nothing remembered and nothing locked.
 *
 * @param appearance - the stored appearance
 * @returns the state
 */
export function studioState(appearance: AppearanceJson): StudioState {
  return { appearance, memory: {}, locks: [] };
}

/**
 * Makes a first appearance: a look built from parts of the rig, with every required slot filled by its first part that
 * fits the first body type, and no variants.
 *
 * @param rigId - the rig document's id
 * @param rig - the rig's content, or `undefined` while it is unknown
 * @returns the appearance
 */
export function startAppearance(rigId: string, rig: RigJson | undefined): AppearanceJson {
  return { look: freshLayered(rigId, rig, true, false), variants: [] };
}

/**
 * Makes a new variant over the usual look: one that changes nothing yet, over the same rig and body type for a look of
 * parts, or the same sheet for a drawn sheet.
 *
 * @param appearance - the appearance
 * @param id - the new variant's stable id
 * @param name - its name
 * @returns the variant, not yet added
 */
export function draftVariant(appearance: AppearanceJson, id: string, name: string): VariantJson {
  const base = appearance.look;
  const look: LookJson =
    "layered" in base
      ? { layered: { rig: base.layered.rig, ...bodyOf(base.layered.bodyType), parts: {}, locked: false, recolors: {} } }
      : { sheet: { ...base.sheet, recolors: {} } };
  return { id, name, when: ALWAYS, precedence: 0, weight: 1, look };
}

/**
 * Returns the look a change for the target edits.
 *
 * @param appearance - the appearance
 * @param target - the usual look or a variant
 * @returns the look, or `undefined` when the variant does not exist
 */
export function lookOf(appearance: AppearanceJson, target: LookTarget): LookJson | undefined {
  return target === null ? appearance.look : appearance.variants.find((variant) => variant.id === target)?.look;
}

/**
 * Returns the rig document id of a look.
 *
 * @param look - the look
 * @returns the id
 */
export function rigIdOf(look: LookJson): string {
  return "layered" in look ? look.layered.rig.rig.document : look.sheet.rig.rig.document;
}

/**
 * Names a lock of one look.
 *
 * @param target - the look
 * @param subject - what is locked
 * @returns the lock's key
 */
export function lockKey(target: LookTarget, subject: LockSubject): string {
  return `${target ?? ""}\u0000${subject}`;
}

/**
 * Tells whether something of a look is locked.
 *
 * @param state - the state
 * @param target - the look
 * @param subject - what may be locked
 * @returns whether it is
 */
export function isLocked(state: StudioState, target: LookTarget, subject: LockSubject): boolean {
  return state.locks.includes(lockKey(target, subject));
}

/**
 * Names a remembered look: for a look of parts per rig, for a drawn sheet one per look.
 *
 * @param target - the look
 * @param kind - which kind of look
 * @param rigId - the rig, for a look of parts
 * @returns the key
 */
export function memoryKey(target: LookTarget, kind: "layered" | "sheet", rigId: string): string {
  return kind === "layered" ? `${target ?? ""}\u0000layered\u0000${rigId}` : `${target ?? ""}\u0000sheet`;
}

/**
 * Tells whether a part fits a body type: the part names none, or names this one. A look that names no body, as on a
 * rig without bodies, fits only parts made for every body.
 *
 * @param part - the part
 * @param body - the body type's key, or `undefined` when the look names none
 * @returns whether it fits
 */
export function fits(part: PartJson, body: string | undefined): boolean {
  return fitsBody(part, body);
}

/**
 * Spreads a body type into a look of parts: the key when there is one, nothing otherwise, because the server refuses
 * a look whose body key is empty.
 *
 * @param body - the body type's key, or `undefined`
 * @returns the property to spread
 */
export function bodyOf(body: string | undefined): { readonly bodyType?: string } {
  return body === undefined || !isKey(body) ? {} : { bodyType: body };
}

/**
 * Tells whether a text is a key the server accepts: a lower-case letter followed by lower-case letters, digits and
 * underscores, at most 64 characters.
 *
 * @param key - the text
 * @returns whether it is a key
 */
export function isKey(key: string): boolean {
  return key.length <= 64 && /^[a-z][a-z0-9_]*$/.test(key);
}

/**
 * Repairs a look an earlier editor wrote with an empty body key, which the server refuses: the key is left out, as
 * for a look on a rig that has no bodies. Everything else stays as it is, also properties this editor does not know.
 *
 * @param look - the stored look
 * @returns the look, the same object when there was nothing to repair
 */
export function repairLook(look: LookJson): LookJson {
  if (!("layered" in look) || !("bodyType" in look.layered)) return look;
  const body: unknown = look.layered.bodyType;
  if (typeof body === "string" && isKey(body)) return look;
  const rest: Record<string, unknown> = { ...look.layered };
  Reflect.deleteProperty(rest, "bodyType");
  return { ...look, layered: rest as unknown as LayeredJson };
}

/**
 * Repairs every look of an appearance with {@link repairLook}.
 *
 * @param appearance - the stored appearance
 * @returns the appearance, the same object when there was nothing to repair
 */
export function repairAppearance(appearance: AppearanceJson): AppearanceJson {
  const look = repairLook(appearance.look);
  let changed = look !== appearance.look;
  const variants = appearance.variants.map((variant) => {
    const repaired = repairLook(variant.look);
    if (repaired === variant.look) return variant;
    changed = true;
    return { ...variant, look: repaired };
  });
  return changed ? { ...appearance, look, variants } : appearance;
}

/**
 * Returns the parts of a slot that fit a body type, in the rig's order.
 *
 * @param rig - the rig
 * @param slot - the slot's key
 * @param body - the body type's key
 * @returns the parts
 */
export function fittingParts(rig: RigJson, slot: string, body: string | undefined): PartJson[] {
  return rig.parts.filter((part) => part.slot === slot && fits(part, body));
}

/**
 * Returns which slots "Try another look" changes: for the usual look every slot of the rig, for a variant only the
 * slots it changes, so a winter variant stays a coat and does not become a whole other person.
 *
 * @param rig - the rig
 * @param look - the look of parts
 * @param target - the look's place
 * @returns the slot keys, in the rig's order
 */
export function slotsTried(rig: RigJson, look: LayeredJson, target: LookTarget): string[] {
  return rig.slots.map((slot) => slot.key).filter((slot) => target === null || Object.hasOwn(look.parts, slot));
}

/**
 * Tells whether "Try another look" can change anything of a look.
 *
 * @param state - the state
 * @param target - the look
 * @param env - the rigs
 * @returns whether it can
 */
export function canTryAnother(state: StudioState, target: LookTarget, env: Pick<StudioEnv, "rig">): boolean {
  const look = lookOf(state.appearance, target);
  if (look === undefined || !("layered" in look)) return false;
  const rig = env.rig(rigIdOf(look));
  if (rig === undefined) return false;
  return slotsTried(rig, look.layered, target).some((slot) => !isLocked(state, target, `slot:${slot}`));
}

/**
 * Applies one change. A change that names a look, slot, part, body type or ramp that does not exist, or a value out
 * of range, leaves the state as it is.
 *
 * @param state - the state
 * @param action - the change
 * @param env - the rigs and chance
 * @returns the new state, or the same object when nothing changed
 */
export function applyStudio(state: StudioState, action: StudioAction, env: StudioEnv): StudioState {
  switch (action.kind) {
    case "lock": {
      const key = lockKey(action.target, action.subject);
      const locks = state.locks.includes(key) ? state.locks.filter((each) => each !== key) : [...state.locks, key];
      return { ...state, locks };
    }
    case "keepUnderVariants": {
      const look = state.appearance.look;
      if (!("layered" in look) || look.layered.locked === action.locked) return state;
      return withLook(state, null, { layered: { ...look.layered, locked: action.locked } });
    }
    case "addVariant": {
      if (state.appearance.variants.some((variant) => variant.id === action.variant.id) || !validVariant(action.variant)) return state;
      return { ...state, appearance: { ...state.appearance, variants: [...state.appearance.variants, action.variant] } };
    }
    case "removeVariant": {
      if (!state.appearance.variants.some((variant) => variant.id === action.id)) return state;
      return { ...state, appearance: { ...state.appearance, variants: state.appearance.variants.filter((variant) => variant.id !== action.id) } };
    }
    case "variant":
      return changeVariant(state, action);
    default:
      return changeLook(state, action, env);
  }
}

/**
 * Applies a change to one look.
 *
 * @param state - the state
 * @param action - the change, one that names a look
 * @param env - the rigs and chance
 * @returns the new state, or the same object when nothing changed
 */
function changeLook(
  state: StudioState,
  action: Extract<StudioAction, { readonly target: LookTarget }>,
  env: StudioEnv,
): StudioState {
  const look = lookOf(state.appearance, action.target);
  if (look === undefined) return state;
  const target = action.target;
  switch (action.kind) {
    case "toSheet": {
      if ("sheet" in look) return state;
      const remembered = state.memory[memoryKey(target, "sheet", "")];
      const sheet: LookJson | undefined =
        action.sheet !== null
          ? { sheet: { rig: look.layered.rig, sheet: action.sheet, recolors: remembered !== undefined && "sheet" in remembered ? remembered.sheet.recolors : {} } }
          : remembered;
      if (sheet === undefined) return state;
      return remember(withLook(state, target, sheet), memoryKey(target, "layered", rigIdOf(look)), look);
    }
    case "toLayered": {
      if ("layered" in look) return state;
      const rigId = rigIdOf(look);
      const back = state.memory[memoryKey(target, "layered", rigId)] ?? freshLayered(rigId, env.rig(rigId), target === null, false);
      return remember(withLook(state, target, back), memoryKey(target, "sheet", ""), look);
    }
    case "rig": {
      if (rigIdOf(look) === action.rig) return state;
      if ("sheet" in look) return withLook(state, target, { sheet: { ...look.sheet, rig: { rig: { document: action.rig } } } });
      const back = state.memory[memoryKey(target, "layered", action.rig)] ?? freshLayered(action.rig, env.rig(action.rig), target === null, look.layered.locked);
      return remember(withLook(state, target, back), memoryKey(target, "layered", rigIdOf(look)), look);
    }
    case "sheet":
      return "sheet" in look ? withLook(state, target, { sheet: { ...look.sheet, sheet: action.sheet } }) : state;
    case "recolor":
      return withLook(state, target, recolor(look, env.rig(rigIdOf(look)), action.palette, action.ramp) ?? look);
    default:
      break;
  }
  if (!("layered" in look)) return state;
  const layered = look.layered;
  const rig = env.rig(layered.rig.rig.document);
  if (rig === undefined) return state;
  switch (action.kind) {
    case "body":
      if (layered.bodyType === action.body || !rig.bodyTypes.some((body) => body.key === action.body)) return state;
      return withLook(state, target, { layered: { ...layered, bodyType: action.body } });
    case "part": {
      const parts = choose(rig, layered, action.slot, action.part, target);
      return parts === undefined ? state : withLook(state, target, { layered: { ...layered, parts } });
    }
    default:
      return withLook(state, target, { layered: another(state, target, rig, layered, env.random) });
  }
}

/**
 * Chooses a slot's part. For the usual look `null` means no part; for a variant it means the slot looks as usual.
 *
 * @param rig - the rig
 * @param look - the look of parts
 * @param slot - the slot's key
 * @param part - the part's id, or `null`
 * @param target - the look's place
 * @returns the new part choices, or `undefined` when the choice is not one the rig offers
 */
function choose(
  rig: RigJson,
  look: LayeredJson,
  slot: string,
  part: string | null,
  target: LookTarget,
): Readonly<Record<string, { readonly part: { readonly rig: { readonly document: string }; readonly part: string } }>> | undefined {
  if (!rig.slots.some((each) => each.key === slot)) return undefined;
  if (part === null) {
    if (!Object.hasOwn(look.parts, slot)) return undefined;
    const rest = { ...look.parts };
    Reflect.deleteProperty(rest, slot);
    return rest;
  }
  const found = rig.parts.find((each) => each.id === part);
  if (found === undefined || found.slot !== slot) return undefined;
  if (target === null && !fits(found, look.bodyType)) return undefined;
  const current = Object.hasOwn(look.parts, slot) ? look.parts[slot] : undefined;
  if (current !== undefined && current.part.part === part && current.part.rig.document === look.rig.rig.document) return undefined;
  return { ...look.parts, [slot]: { part: { rig: { document: look.rig.rig.document }, part } } };
}

/**
 * Tries another look: a random body type, part per slot and ramp per palette, wherever nothing is locked.
 *
 * @remarks
 * A locked part keeps its slot; the body type, when it is not locked, is drawn among those every locked part fits. A
 * required slot always gets a part that fits, where one exists; an open slot may stay empty. Part choices of slots the
 * rig does not know are kept.
 *
 * @param state - the state, for its locks
 * @param target - the look's place
 * @param rig - the rig
 * @param look - the look of parts
 * @param random - the source of chance
 * @returns the new look
 */
function another(state: StudioState, target: LookTarget, rig: RigJson, look: LayeredJson, random: () => number): LayeredJson {
  const slots = slotsTried(rig, look, target);
  const keptPart = (slot: string): PartJson | undefined => {
    const choice = Object.hasOwn(look.parts, slot) ? look.parts[slot] : undefined;
    return choice === undefined ? undefined : rig.parts.find((part) => part.id === choice.part.part);
  };
  const kept = rig.slots.map((slot) => slot.key).filter((slot) => !slots.includes(slot) || isLocked(state, target, `slot:${slot}`));
  let body = look.bodyType;
  if (!isLocked(state, target, "body") && target === null) {
    const bodies = rig.bodyTypes.filter((each) => kept.every((slot) => {
      const part = keptPart(slot);
      return part === undefined || fits(part, each.key);
    }));
    body = pick(bodies, random)?.key ?? body;
  }
  const parts = { ...look.parts };
  for (const slot of slots) {
    if (isLocked(state, target, `slot:${slot}`)) continue;
    const required = rig.slots.find((each) => each.key === slot)?.required === true;
    const options = fittingParts(rig, slot, body);
    if (options.length === 0) continue;
    const roll = Math.floor(random() * (options.length + (required || target !== null ? 0 : 1)));
    const chosen = options[Math.min(roll, options.length)];
    if (chosen === undefined) Reflect.deleteProperty(parts, slot);
    else parts[slot] = { part: { rig: { document: look.rig.rig.document }, part: chosen.id } };
  }
  const recolors = { ...look.recolors };
  for (const palette of rig.palettes) {
    if (isLocked(state, target, `palette:${palette.key}`)) continue;
    const used = Object.entries(parts).some(([slot, choice]) =>
      rig.parts.some((part) => part.id === choice.part.part && part.slot === slot && part.palettes.includes(palette.key)),
    );
    if (!used || (target !== null && !Object.hasOwn(look.recolors, palette.key))) continue;
    const ramp = pick([undefined, ...palette.ramps], random);
    if (ramp === undefined) Reflect.deleteProperty(recolors, palette.key);
    else recolors[palette.key] = ramp.key;
  }
  return { ...look, ...bodyOf(body), parts, recolors };
}

/**
 * Picks one item at random.
 *
 * @typeParam T - the items' type
 * @param items - the items
 * @param random - the source of chance
 * @returns the item, or `undefined` for none
 */
function pick<T>(items: readonly T[], random: () => number): T | undefined {
  return items[Math.min(items.length - 1, Math.floor(random() * items.length))];
}

/**
 * Sets or clears a palette's ramp.
 *
 * @param look - the look
 * @param rig - the rig, or `undefined` while it is unknown
 * @param palette - the palette's key
 * @param ramp - the ramp's key, or `null` for the drawn colors
 * @returns the new look, or `undefined` when nothing changes
 */
function recolor(look: LookJson, rig: RigJson | undefined, palette: string, ramp: string | null): LookJson | undefined {
  const recolors = "layered" in look ? look.layered.recolors : look.sheet.recolors;
  const found = rig?.palettes.find((each) => each.key === palette);
  if (found === undefined) return undefined;
  if (ramp !== null && !found.ramps.some((each) => each.key === ramp)) return undefined;
  const current = Object.hasOwn(recolors, palette) ? recolors[palette] : undefined;
  if ((current ?? null) === ramp) return undefined;
  const next: Record<string, string> = { ...recolors };
  if (ramp === null) Reflect.deleteProperty(next, palette);
  else next[palette] = ramp;
  return "layered" in look ? { layered: { ...look.layered, recolors: next } } : { sheet: { ...look.sheet, recolors: next } };
}

/**
 * Changes a variant's name, condition, rank or share; a blank name or a share below 1 is refused.
 *
 * @param state - the state
 * @param action - the change
 * @returns the new state, or the same object when nothing changed
 */
function changeVariant(state: StudioState, action: Extract<StudioAction, { readonly kind: "variant" }>): StudioState {
  const variant = state.appearance.variants.find((each) => each.id === action.id);
  if (variant === undefined) return state;
  const next: VariantJson = {
    ...variant,
    ...(action.name === undefined ? {} : { name: action.name }),
    ...(action.when === undefined ? {} : { when: action.when }),
    ...(action.precedence === undefined ? {} : { precedence: action.precedence }),
    ...(action.weight === undefined ? {} : { weight: action.weight }),
  };
  if (!validVariant(next)) return state;
  return { ...state, appearance: { ...state.appearance, variants: state.appearance.variants.map((each) => (each.id === action.id ? next : each)) } };
}

/**
 * Tells whether a variant may be stored: a name that is not blank, a whole rank and a whole share of at least 1.
 *
 * @param variant - the variant
 * @returns whether it may
 */
export function validVariant(variant: VariantJson): boolean {
  return variant.name.trim().length > 0 && Number.isSafeInteger(variant.precedence) && Number.isSafeInteger(variant.weight) && variant.weight >= 1;
}

/**
 * Replaces one look.
 *
 * @param state - the state
 * @param target - the look's place
 * @param given - the new look
 * @returns the new state, or the same object when the look is the same object
 */
function withLook(state: StudioState, target: LookTarget, given: LookJson): StudioState {
  if (lookOf(state.appearance, target) === given) return state;
  // A look carried over from an earlier editor may hold an empty body key; whatever this change keeps of it, the
  // stored look never does.
  const look = repairLook(given);
  const appearance =
    target === null
      ? { ...state.appearance, look }
      : { ...state.appearance, variants: state.appearance.variants.map((variant) => (variant.id === target ? { ...variant, look } : variant)) };
  return { ...state, appearance };
}

/**
 * Remembers a look switched away from.
 *
 * @param state - the state
 * @param key - the memory key
 * @param look - the look
 * @returns the new state
 */
function remember(state: StudioState, key: string, look: LookJson): StudioState {
  return { ...state, memory: { ...state.memory, [key]: look } };
}

/**
 * Makes a fresh look of parts; for the usual look with every required slot filled by its first fitting part.
 *
 * @param rigId - the rig document's id
 * @param rig - the rig's content, or `undefined` while it is unknown
 * @param fill - whether to fill the required slots
 * @param locked - whether variants may only add to it
 * @returns the look
 */
function freshLayered(rigId: string, rig: RigJson | undefined, fill: boolean, locked: boolean): LookJson {
  const body = rig?.bodyTypes[0]?.key;
  const parts: Record<string, { readonly part: { readonly rig: { readonly document: string }; readonly part: string } }> = {};
  if (fill && rig !== undefined) {
    for (const slot of rig.slots) {
      const first = slot.required ? fittingParts(rig, slot.key, body)[0] : undefined;
      if (first !== undefined) parts[slot.key] = { part: { rig: { document: rigId }, part: first.id } };
    }
  }
  return { layered: { rig: { rig: { document: rigId } }, ...bodyOf(body), parts, locked, recolors: {} } };
}
