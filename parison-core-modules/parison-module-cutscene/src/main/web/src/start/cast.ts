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
 * Changing who takes part in a scene, and what becomes of the steps of somebody who goes.
 *
 * @packageDocumentation
 */

import type { StepKindJson } from "../api.ts";
import { edit } from "../edit/edit.ts";
import type { SceneEdit } from "../edit/edit.ts";
import { removeSteps, withSteps } from "../edit/steps.ts";
import { without } from "../edit/without.ts";
import { isObject } from "../scene/document.ts";
import type { CastMemberJson, SceneContent } from "../scene/document.ts";
import { doersOf, peopleOf, renameInSpot, renameInStep } from "./people.ts";
import type { Renaming } from "./people.ts";

/** The kinds of steps by type. */
type Kinds = ReadonlyMap<string, StepKindJson>;

/**
 * Finds somebody in the cast.
 *
 * @param scene - the scene
 * @param id - the id in the cast
 * @returns who it is, or `undefined`
 */
export function memberOf(scene: SceneContent, id: unknown): CastMemberJson | undefined {
  return scene.cast.find((member) => isObject(member) && member.id === id);
}

/**
 * Returns the character somebody in the cast is.
 *
 * @param member - who takes part
 * @returns the id of the character's document, or `null` for anybody else
 */
export function characterOf(member: CastMemberJson | undefined): string | null {
  const who = member?.who;
  const reference = isObject(who) ? who.character : undefined;
  return isObject(reference) && typeof reference.document === "string" ? reference.document : null;
}

/**
 * Changes one thing about somebody in the cast.
 *
 * @param id - the id in the cast, which stays, so every step that names them means the new one
 * @param property - who it is, where they stand at first, how they look or where they go afterward
 * @param value - the value, which replaces the whole one; `undefined` takes it away
 * @returns the edit; refused when somebody took them out, or when the same one is in the cast already
 */
export function changeMember(id: string, property: "who" | "from" | "look" | "after", value: unknown): SceneEdit {
  return edit({ name: "changeCast", ...(property === "who" ? {} : { coalesce: `cast.${id}.${property}` }) }, (scene) => {
    const member = memberOf(scene, id);
    if (member === undefined) return "nobody";
    const before = (member as CastMemberJson & Readonly<Record<string, unknown>>)[property];
    if (JSON.stringify(before) === JSON.stringify(value)) return "nothing";
    const changed = value === undefined ? without(member, property) : { ...member, [property]: value };
    // What somebody wears belongs to the character they were.
    const next = property === "who" ? without(changed, "look") : changed;
    return { ...scene, cast: scene.cast.map((each) => (each === member ? (next as unknown as CastMemberJson) : each)) };
  });
}

/** What hangs on somebody in a scene. */
export interface CastUse {
  /** The steps that name them, in the order they are stored. */
  readonly steps: readonly string[];
  /** The steps in which they do something themselves and that hold no other steps. */
  readonly own: readonly string[];
  /** Whether the scene starts when the player talks to them or comes near them. */
  readonly starts: boolean;
  /** The others in the cast who stand beside them at first. */
  readonly beside: readonly string[];
}

/**
 * Says what hangs on somebody in a scene.
 *
 * @param scene - the scene
 * @param id - the id in the cast
 * @param kinds - the kinds of steps
 * @returns what it is
 */
export function usesOf(scene: SceneContent, id: string, kinds: Kinds): CastUse {
  const steps = scene.steps.filter((step) => isObject(step));
  const holders = new Set(steps.flatMap((step) => (step.in === undefined ? [] : [step.in.step])));
  const { trigger } = scene as SceneContent & { readonly trigger?: unknown };
  return {
    steps: steps.filter((step) => peopleOf(step, kinds).has(id)).map((step) => step.id),
    own: steps.filter((step) => !holders.has(step.id) && doersOf(step, kinds).includes(id)).map((step) => step.id),
    starts: isObject(trigger) && (trigger.who === id || renameInSpot(trigger.place, (member) => (member === id ? undefined : member)) !== trigger.place),
    beside: scene.cast.filter((member) => isObject(member) && member.id !== id && startsBeside(member, id)).map((member) => member.id),
  };
}

/**
 * Tells whether somebody stands beside another at first.
 *
 * @param member - who takes part
 * @param other - the other
 * @returns whether they do
 */
function startsBeside(member: CastMemberJson, other: string): boolean {
  const { from } = member as CastMemberJson & { readonly from?: unknown };
  return isObject(from) && from.at === "near" && from.who === other;
}

/**
 * What becomes of the steps of somebody who is taken out of the scene.
 *
 * @remarks
 * - `to`: somebody else in the cast does them
 * - `open`: the steps stay and ask who does them
 * - `delete`: the steps in which they do something go too; a step that only names them, or that holds others, stays open
 */
export type Leaving = { readonly steps: "to"; readonly to: string } | { readonly steps: "open" } | { readonly steps: "delete" };

/**
 * Takes somebody out of the scene. It looks at the scene at that moment, so a line a colleague gave them a moment ago is
 * treated like the others.
 *
 * @param id - the id in the cast
 * @param leaving - what becomes of their steps
 * @param kinds - the kinds of steps; steps of other kinds are not touched
 * @returns the edit; refused when they are gone already, or when the one who takes over is
 */
export function removeMember(id: string, leaving: Leaving, kinds: Kinds): SceneEdit {
  return edit({ name: "removeCast" }, (scene) => {
    if (memberOf(scene, id) === undefined) return "nobody";
    const to = leaving.steps === "to" ? leaving.to : undefined;
    if (to !== undefined && (to === id || memberOf(scene, to) === undefined)) return "nobody";
    const own = leaving.steps === "delete" ? usesOf(scene, id, kinds).own : [];
    const left = own.length === 0 ? scene : removeSteps(own).apply(scene);
    const rename: Renaming = (member) => (member === id ? to : member);
    const steps = left.steps.map((step) => (isObject(step) ? renameInStep(step, kinds, rename) : step));
    const cast = left.cast.filter((member) => !isObject(member) || member.id !== id).map((member) => renameStart(member, rename));
    return renameTrigger({ ...withSteps(left, steps), cast }, rename);
  });
}

/**
 * Changes whom somebody stands beside at first.
 *
 * @param member - who takes part
 * @param rename - the new ids
 * @returns the member, the same object when nothing changes
 */
function renameStart(member: CastMemberJson, rename: Renaming): CastMemberJson {
  if (!isObject(member)) return member;
  const { from } = member as CastMemberJson & { readonly from?: unknown };
  const next = renameInSpot(from, rename);
  // Nobody stands beside themselves.
  if (next === from) return member;
  const self = isObject(next) && next.who === member.id;
  return next === undefined || self ? (without(member, "from") as unknown as CastMemberJson) : ({ ...member, from: next } as CastMemberJson);
}

/**
 * Changes the people what starts the scene names.
 *
 * @param scene - the scene
 * @param rename - the new ids
 * @returns the scene, the same object when nothing changes
 */
function renameTrigger(scene: SceneContent, rename: Renaming): SceneContent {
  const { trigger } = scene as SceneContent & { readonly trigger?: unknown };
  if (!isObject(trigger)) return scene;
  let next = trigger;
  if (typeof trigger.who === "string") {
    const who = rename(trigger.who);
    if (who !== trigger.who) next = who === undefined ? without(next, "who") : { ...next, who };
  }
  const place = renameInSpot(trigger.place, rename);
  if (place !== trigger.place) next = place === undefined ? without(next, "place") : { ...next, place };
  return next === trigger ? scene : ({ ...scene, trigger: next } as SceneContent);
}
