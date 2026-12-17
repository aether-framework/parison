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
 * What is still open in a scene and what is broken. Pure: it knows only what it is given, and says nothing about what
 * could not be read.
 *
 * @packageDocumentation
 */

import type { SceneStepJson, StepKindJson } from "../../api.ts";
import { CHOICE } from "../../edit/answers.ts";
import { edit } from "../../edit/edit.ts";
import type { SceneEdit } from "../../edit/edit.ts";
import { stepsIn } from "../../edit/place.ts";
import { startOf, Starts } from "../../edit/start.ts";
import { isObject } from "../../scene/document.ts";
import type { SceneContent } from "../../scene/document.ts";
import type { Outline } from "../../scene/outline.ts";
import { characterOf, memberOf } from "../../start/cast.ts";
import { mapOfSpot } from "../../start/changeMap.ts";
import { changeSpots, peopleOf, renameInStep } from "../../start/people.ts";
import { openIn, triggerOf } from "../../start/trigger.ts";
import { sceneMap } from "../../start/useMaps.ts";
import { burstsOf, mostTimes, overLimit } from "../../timeline/flashes.ts";
import type { Timeline } from "../../timeline/timeline.ts";

/** The most flashes in a second that are safe for everybody. */
const SAFE_FLASHES = 3;

/** Something the person has not chosen yet. */
export interface Hole {
  /** The step, or `null` for what starts the scene. */
  readonly step: string | null;
  /** The field. */
  readonly field: string;
  /** What is asked: a question of its own, or the name of the field. */
  readonly asks: "who" | "where" | "what" | "field";
}

/** Something that is broken. One cause is one problem, however many steps it touches. */
export interface Problem {
  /** What tells it apart from the others. */
  readonly id: string;
  /** What it is. */
  readonly is: "character_missing" | "character_unreadable" | "stranger" | "twice" | "map" | "place" | "module" | "loose" | "start" | "flash" | "flashTogether";
  /** The steps it touches, in order. */
  readonly steps: readonly string[];
  /** Who or what it is about: somebody in the cast, or a module. */
  readonly about?: string;
  /** The one the first of two people is kept as. */
  readonly keep?: string;
  /** For a flash on the timeline: how often it may flash while the flashes around it keep theirs, at least once. */
  readonly times?: number;
}

/** What is known of the rest of the project. Whatever is not known is left out and makes no problem. */
export interface Known {
  /** Tells whether the kinds of other modules are all there, so that one that is missing is really not installed. */
  readonly allKinds: boolean;
  /** Returns what is known of a character: there, gone, damaged, or `null` while nobody knows. */
  readonly character: (document: string) => "ready" | "missing" | "unreadable" | null;
  /** Whether a map is there; `null` while nobody knows. */
  readonly map: (document: string) => boolean | null;
  /** Whether a place is there; `null` while nobody knows. */
  readonly place: (map: string, object: string) => boolean | null;
  /** When each step happens, so that flashes one after the other are counted together; without it each counts alone. */
  readonly timeline?: Timeline | null;
}

/** The kinds of steps by type. */
type Kinds = ReadonlyMap<string, StepKindJson>;

/**
 * Returns the fields a step stores.
 *
 * @param step - the step
 * @returns the fields
 */
function dataIn(step: SceneStepJson): Readonly<Record<string, unknown>> {
  return isObject(step.step?.data) ? step.step.data : {};
}

/**
 * Tells whether a field stands empty.
 *
 * @param value - what is stored
 * @returns whether nothing is chosen
 */
function empty(value: unknown): boolean {
  return value === undefined || value === null || value === "" || (Array.isArray(value) && value.length === 0);
}

/**
 * Lists what a person still has to choose, in reading order, with what starts the scene first.
 *
 * @param scene - the scene
 * @param kinds - the kinds of steps
 * @returns the holes
 */
export function holesOf(scene: SceneContent, kinds: Kinds): readonly Hole[] {
  const trigger = triggerOf(scene);
  const starts = trigger === null ? null : openIn(trigger);
  const found: Hole[] = starts === null ? [] : [{ step: null, field: starts, asks: starts === "who" ? "who" : starts === "place" ? "where" : "what" }];
  let away = false;
  for (const step of scene.steps) {
    if (!isObject(step)) continue;
    const type = step.step?.$payload;
    const kind = type === undefined ? undefined : kinds.get(type);
    const data = dataIn(step);
    if (type === "core.cutscene:camera") {
      // A camera without a target comes back; before it ever went away there is nothing to come back from.
      if (empty(data.to) && !away) found.push({ step: step.id, field: "to", asks: "where" });
      away = !empty(data.to) || data.zoom !== undefined || away;
      continue;
    }
    if (type === "core.cutscene:turn" && empty(data.facing) && empty(data.toward)) found.push({ step: step.id, field: "facing", asks: "where" });
    if (type === CHOICE || !isObject(kind?.schema) || !Array.isArray(kind.schema.fields)) continue;
    for (const field of (kind.schema.fields as unknown[]).filter(isObject)) {
      const name = String(field.id);
      if (field.mandatory !== true || !empty(data[name])) continue;
      const custom = isObject(field.type) ? field.type.custom : undefined;
      found.push({ step: step.id, field: name, asks: custom === "core.cutscene/cast-member" ? "who" : custom === "core.cutscene/spot" ? "where" : custom === "core.cutscene/action" ? "what" : "field" });
    }
  }
  return found;
}

/**
 * Lists what is broken.
 *
 * @param scene - the scene
 * @param outline - its steps in their places
 * @param kinds - the kinds of steps
 * @param known - what is known of the project
 * @returns the problems, those of the whole scene first
 */
export function problemsOf(scene: SceneContent, outline: Outline, kinds: Kinds, known: Known): readonly Problem[] {
  const found: Problem[] = [];
  const steps = scene.steps.filter((step) => isObject(step) && isObject(step.step));
  const people = steps.map((step) => ({ id: step.id, names: peopleOf(step, kinds) }));
  const naming = (member: string): readonly string[] => people.filter((each) => each.names.has(member)).map((each) => each.id);
  const map = sceneMap(scene);
  if (map !== null && known.map(map) === false) found.push({ id: "map", is: "map", steps: [] });
  const first = new Map<string, string>();
  for (const member of scene.cast) {
    if (!isObject(member) || typeof member.id !== "string") continue;
    const character = characterOf(member);
    const state = character === null ? null : known.character(character);
    if (state === "missing" || state === "unreadable") found.push({ id: `character:${member.id}`, is: `character_${state}`, steps: naming(member.id), about: member.id });
    const who = JSON.stringify(member.who);
    const keep = first.get(who);
    if (keep === undefined) first.set(who, member.id);
    else found.push({ id: `twice:${member.id}`, is: "twice", steps: naming(member.id), about: member.id, keep });
  }
  const strangers = new Set(people.flatMap((each) => [...each.names]).filter((name) => memberOf(scene, name) === undefined));
  for (const stranger of strangers) found.push({ id: `stranger:${stranger}`, is: "stranger", steps: naming(stranger), about: stranger });
  const places = new Map<string, string[]>();
  for (const step of steps) {
    changeSpots(step, kinds, (spot) => {
      const on = mapOfSpot(spot);
      const object = isObject(spot) && spot.at === "place" && isObject(spot.location) ? spot.location.object : undefined;
      // Every place of a map that is gone is one problem: the map.
      if (on !== null && typeof object === "string" && known.map(on) !== false && known.place(on, object) === false) places.set(`${on} ${object}`, [...(places.get(`${on} ${object}`) ?? []), step.id]);
      return spot;
    });
  }
  for (const [place, at] of places) found.push({ id: `place:${place}`, is: "place", steps: [...new Set(at)] });
  const modules = new Map<string, string[]>();
  for (const step of known.allKinds ? steps : []) {
    const type = step.step?.$payload ?? "";
    const module = type.split(":")[0] ?? type;
    if (!kinds.has(type)) modules.set(module, [...(modules.get(module) ?? []), step.id]);
  }
  for (const [module, at] of modules) found.push({ id: `module:${module}`, is: "module", steps: at, about: module });
  for (const { step } of outline.loose) found.push({ id: `loose:${step.id}`, is: "loose", steps: [step.id] });
  const starts = new Starts(scene.steps);
  const bursts = known.timeline === undefined || known.timeline === null ? [] : burstsOf(known.timeline, steps, () => true, (data) => (typeof data.times === "number" ? data.times : 1));
  const over = overLimit(bursts);
  for (const step of steps) {
    const start = startOf(step);
    const anchor = start?.with ?? start?.after;
    if (anchor !== undefined && !starts.holds(step, anchor)) found.push({ id: `start:${step.id}`, is: "start", steps: [step.id] });
    if (step.step?.$payload !== "core.cutscene:flash") continue;
    const alone = flashes(step) > safeFlashes(step);
    if (bursts.some((each) => each.step === step.id)) {
      if (over.has(step.id)) found.push({ id: `flash:${step.id}`, is: alone ? "flash" : "flashTogether", steps: [step.id], times: Math.max(1, mostTimes(bursts, step.id)) });
    } else if (alone) found.push({ id: `flash:${step.id}`, is: "flash", steps: [step.id] });
  }
  return found;
}

/**
 * Returns how often a flash flashes.
 *
 * @param step - the flash
 * @returns the times
 */
function flashes(step: SceneStepJson): number {
  const { times } = dataIn(step);
  return typeof times === "number" ? times : 1;
}

/**
 * Returns how often a flash may flash in its time.
 *
 * @param step - the flash
 * @returns the times
 */
export function safeFlashes(step: SceneStepJson): number {
  const { length } = step as SceneStepJson & { readonly length?: unknown };
  // Whatever is shorter than a second still lies within one second.
  return Math.floor((Math.max(1_000, typeof length === "number" ? length : 0) / 1_000) * SAFE_FLASHES);
}

/** The steps that tell a player that something changes. */
const SIGNS: ReadonlySet<unknown> = new Set(["core.cutscene:fade", "core.cutscene:flash", "core.cutscene:bars"]);

/**
 * Tells whether a memory begins without any sign, so that players may not notice that time changes.
 *
 * @param scene - the scene
 * @param step - the step
 * @returns whether it is a memory that nothing announces: no fade or flash around its beginning, and nothing that looks
 * different inside
 */
export function beginsUnseen(scene: SceneContent, step: SceneStepJson): boolean {
  if (step.step?.$payload !== "core.cutscene:memory") return false;
  const data = dataIn(step);
  if (["variant", "looks"].some((name) => isObject(data[name]) && Object.keys(data[name]).length > 0)) return false;
  const beside = stepsIn(scene.steps, step.in);
  const before = beside[beside.findIndex((each) => each.id === step.id) - 1];
  const [inside] = stepsIn(scene.steps, { step: step.id, outcome: "inside" });
  return ![before, inside].some((each) => SIGNS.has(each?.step?.$payload));
}

/**
 * Gives every step that names somebody who is not in the cast to somebody who is.
 *
 * @param stranger - the id the steps name
 * @param to - the id in the cast
 * @param kinds - the kinds of steps
 * @returns the edit; refused when the one who takes over has gone, or the stranger is in the cast again
 */
export function adoptStranger(stranger: string, to: string, kinds: Kinds): SceneEdit {
  return edit({ name: "changeCast" }, (scene) => {
    if (memberOf(scene, to) === undefined) return "nobody";
    if (memberOf(scene, stranger) !== undefined) return "changed";
    return { ...scene, steps: scene.steps.map((step) => (isObject(step) ? renameInStep(step, kinds, (member) => (member === stranger ? to : member)) : step)) };
  });
}
