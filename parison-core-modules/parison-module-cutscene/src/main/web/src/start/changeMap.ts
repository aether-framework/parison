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
 * Moving a scene to another map: places with the same name go along, the rest is asked for again.
 *
 * @packageDocumentation
 */

import type { StepKindJson } from "../api.ts";
import { edit } from "../edit/edit.ts";
import type { SceneEdit } from "../edit/edit.ts";
import { changeSetting } from "../edit/scene.ts";
import { isObject } from "../scene/document.ts";
import type { CastMemberJson, SceneContent } from "../scene/document.ts";
import { changeSpots } from "./people.ts";
import { triggerOf } from "./trigger.ts";
import { documentOf, mapAt, sceneMap } from "./useMaps.ts";
import { without } from "../edit/without.ts";

/** The kinds of steps by type. */
type Kinds = ReadonlyMap<string, StepKindJson>;

/** Says what becomes of a spot on the map the scene leaves. */
type Moving = (spot: unknown) => unknown;

/** What on the old map does not go along by itself. */
export interface Leftover {
  /** The steps with such a spot, in order. */
  readonly steps: readonly string[];
  /** Who of the cast starts at one. */
  readonly cast: readonly string[];
  /** Whether what starts the scene has one. */
  readonly trigger: boolean;
}

/**
 * Returns the map a spot lies on.
 *
 * @param spot - the stored spot
 * @returns the map's document, or `null` for a spot beside somebody or none
 */
export function mapOfSpot(spot: unknown): string | null {
  if (!isObject(spot)) return null;
  return spot.at === "place" ? (isObject(spot.location) ? documentOf(spot.location.map) : null) : documentOf(spot.map);
}

/**
 * Returns the object a named place is.
 *
 * @param spot - the stored spot
 * @returns the object's id, or `null` for any other spot
 */
function objectOf(spot: unknown): string | null {
  return isObject(spot) && spot.at === "place" && isObject(spot.location) && typeof spot.location.object === "string" ? spot.location.object : null;
}

/**
 * Pairs the named places of two maps by their names. A name two places have names neither.
 *
 * @param from - the places of the old map, their names by id
 * @param to - the places of the new map, their names by id
 * @returns the new places by the old ones
 */
export function pairsOf(from: ReadonlyMap<string, string>, to: ReadonlyMap<string, string>): ReadonlyMap<string, string> {
  const byName = new Map<string, string | null>();
  for (const [object, name] of to) if (name !== "") byName.set(name, byName.has(name) ? null : object);
  const seen = new Set<string>();
  const doubled = new Set<string>();
  for (const name of from.values()) (seen.has(name) ? doubled : seen).add(name);
  const pairs = new Map<string, string>();
  for (const [object, name] of from) {
    const other = byName.get(name);
    if (other != null && !doubled.has(name)) pairs.set(object, other);
  }
  return pairs;
}

/**
 * Changes every spot of a scene that lies on the scene's map.
 *
 * @param scene - the scene
 * @param kinds - the kinds of steps
 * @param moving - the new spots; `undefined` leaves one open
 * @param touched - told of every spot that changes: of a step, of somebody, or of what starts the scene
 * @returns the scene
 */
function moved(scene: SceneContent, kinds: Kinds, moving: Moving, touched: (of: "steps" | "cast" | "trigger", id: string) => void = () => undefined): SceneContent {
  const old = sceneMap(scene);
  if (old === null) return scene;
  const go = (of: "steps" | "cast" | "trigger", id: string, spot: unknown): unknown => {
    if (mapOfSpot(spot) !== old) return spot;
    const next = moving(spot);
    if (next === undefined) touched(of, id);
    return next;
  };
  // Where a step took the scene to this map by itself, its spots still lie there.
  const steps = scene.steps.map((step) => (isObject(step) && onSceneMap(scene, step.id) ? changeSpots(step, kinds, (spot) => go("steps", step.id, spot)) : step));
  const cast = scene.cast.map((member) => {
    if (!isObject(member)) return member;
    const { from } = member as CastMemberJson & { readonly from?: unknown };
    const next = go("cast", member.id, from);
    return next === from ? member : next === undefined ? (without(member, "from") as unknown as CastMemberJson) : ({ ...member, from: next } as CastMemberJson);
  });
  const trigger = triggerOf(scene);
  const place = trigger === null ? undefined : go("trigger", "", trigger.place);
  const starts = trigger === null || place === trigger.place ? {} : { trigger: place === undefined ? without(trigger as never, "place") : { ...trigger, place } };
  return { ...scene, steps, cast, ...starts } as SceneContent;
}

/**
 * Tells whether a step plays on the scene's own map and not on one a step before it went to.
 *
 * @param scene - the scene
 * @param id - the step
 * @returns whether it does
 */
function onSceneMap(scene: SceneContent, id: string): boolean {
  return mapAt({ ...scene, map: { document: "" } } as unknown as SceneContent, id) === "";
}

/**
 * Lists what is asked for again when a scene moves.
 *
 * @param scene - the scene
 * @param kinds - the kinds of steps
 * @param pairs - the places that go along, from {@link pairsOf}
 * @returns what does not go along
 */
export function leftOver(scene: SceneContent, kinds: Kinds, pairs: ReadonlyMap<string, string>): Leftover {
  const steps = new Set<string>();
  const cast: string[] = [];
  let trigger = false;
  moved(
    scene,
    kinds,
    (spot) => (pairs.has(objectOf(spot) ?? "") ? spot : undefined),
    (of, id) => {
      if (of === "steps") steps.add(id);
      else if (of === "cast") cast.push(id);
      else trigger = true;
    },
  );
  return { steps: [...steps], cast, trigger };
}

/**
 * Chooses where a scene plays.
 *
 * @param from - the map the person saw, or `null` for none
 * @param to - the other map, or `null` for none
 * @param kinds - the kinds of steps
 * @param pairs - the places that go along; `null` leaves every spot where it is
 * @returns the edit; refused when somebody else chose another map meanwhile
 */
export function changeMap(from: string | null, to: string | null, kinds: Kinds, pairs: ReadonlyMap<string, string> | null): SceneEdit {
  return edit({ name: "map" }, (scene) => {
    if (from === to) return "nothing";
    if (sceneMap(scene) !== from) return "changed";
    const along =
      pairs === null || to === null
        ? scene
        : moved(scene, kinds, (spot) => {
            const other = pairs.get(objectOf(spot) ?? "");
            return other === undefined || !isObject(spot) ? undefined : { ...spot, location: { map: { document: to }, object: other } };
          });
    return changeSetting("map", to === null ? undefined : { document: to }).apply(along);
  });
}
