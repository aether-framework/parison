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
 * The scene document type in the browser and how its content is read.
 *
 * @packageDocumentation
 */

import { documentType } from "@parison/module-sdk";
import type { ArrayMatch, ContentContext, ContentProblem, DocumentTypeRef, JsonPath } from "@parison/module-sdk";

import type { SceneStepJson } from "../api.ts";
import { messages } from "../messages.ts";
import { describeScenePlace } from "./place.ts";

/** Somebody who takes part in a scene. */
export interface CastMemberJson {
  /** The id steps name them by. */
  readonly id: string;
  /** Who it is: a character, the player or somebody who only has a name. */
  readonly who?: unknown;
}

/** A scene as it is stored. */
export interface SceneContent {
  /** The key the game knows it by. */
  readonly key: string;
  /** Who takes part. */
  readonly cast: readonly CastMemberJson[];
  /** The steps. */
  readonly steps: readonly SceneStepJson[];
}

/**
 * Tells whether a value is a JSON object.
 *
 * @param value - the value
 * @returns whether it has fields
 */
export function isObject(value: unknown): value is Readonly<Record<string, unknown>> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * Reads the content of a scene, filling a list that is missing with an empty one and keeping every property it does not
 * know.
 *
 * @param content - the stored content
 * @returns the scene
 * @throws TypeError when the content is not an object
 */
export function parseScene(content: unknown): SceneContent {
  if (!isObject(content)) throw new TypeError("A scene is an object.");
  const list = (name: string): unknown[] => (Array.isArray(content[name]) ? (content[name] as unknown[]) : []);
  return { ...content, key: typeof content.key === "string" ? content.key : "", cast: list("cast"), steps: list("steps") } as SceneContent;
}

/**
 * Says how the lists of a scene are matched when two people's changes meet: steps and the cast by their id. Where a step
 * lies is one value, and so is when it starts, and where somebody stands at first: two people who moved one step to two
 * places are asked, and it never ends up in the answer one of them chose below the question the other chose.
 *
 * @param path - the place of the list
 * @param sides - the list before, the person's and the other
 * @returns how to match it, or `undefined` for the default, which matches answers by their id
 */
export function matchSceneArray(
  path: JsonPath,
  sides: { readonly base: readonly unknown[]; readonly mine: readonly unknown[]; readonly theirs: readonly unknown[] },
): ArrayMatch | undefined {
  const groups = path.length !== 1 ? undefined : path[0] === "steps" ? [["in"], ["start"]] : path[0] === "cast" ? [["who"], ["from"]] : undefined;
  // A list with an element without an id is left to the default, which keeps it in one piece.
  const named = [...sides.base, ...sides.mine, ...sides.theirs].every((element) => isObject(element) && typeof element.id === "string");
  return groups === undefined || !named ? undefined : { key: "id", together: groups };
}

/** The fields of a step's data that only make sense together: what the camera shows, and where somebody looks. */
const TOGETHER: readonly (readonly string[])[] = [
  ["to", "zoom"],
  ["facing", "toward"],
];

/** The fields of a step's data that hold one entry for each cast member, and the type of an entry. */
const BY_CAST_MEMBER: ReadonlyMap<unknown, "string" | "object"> = new Map([
  ["looks", "string"],
  ["places", "object"],
]);

/**
 * Writes a value as text that is the same for equal values, whatever the order of their fields.
 *
 * @param value - the value
 * @returns the text
 */
function textOf(value: unknown): string {
  return JSON.stringify(value, (_name, inner: unknown) => (isObject(inner) ? Object.fromEntries(Object.entries(inner).sort(([left], [right]) => (left < right ? -1 : 1))) : inner)) ?? "";
}

/**
 * Says whether what a step does is one value: when one person made it another kind of step, or when both changed fields
 * that only make sense together, differently.
 *
 * @param base - what the step did before, if anything
 * @param mine - what it does for the person
 * @param theirs - what it does for the other
 * @returns whether it merges as a whole
 */
function isOnePayload(base: unknown, mine: Readonly<Record<string, unknown>>, theirs: Readonly<Record<string, unknown>>): boolean {
  if (mine.$payload !== theirs.$payload || mine.version !== theirs.version) return true;
  const group = (side: unknown, names: readonly string[]): string => {
    const data = isObject(side) ? side.data : undefined;
    return textOf(isObject(data) ? names.map((name) => data[name]) : []);
  };
  return TOGETHER.some((names) => {
    const [before, here, there] = [group(base, names), group(mine, names), group(theirs, names)];
    return here !== before && there !== before && here !== there;
  });
}

/**
 * Says which objects of a scene are one value when two people's changes meet. The scene, its steps, what a step does,
 * its cast and the answers of a choice merge field by field, and so do the looks and the places of a memory, one for
 * each cast member. Every other object is one value: a place on a map with its map, x and y, a reference, a condition,
 * what starts the scene, the world it plays in. Two people who move a target from (5, 5), one to (8, 5) and the other
 * to (5, 9), are asked, and it never ends up at (8, 9), where nobody put it.
 *
 * @remarks
 * This holds for the steps of other modules as well: each field of a step's data merges on its own, and a field that is
 * an object is one value.
 *
 * @param path - the place of the object
 * @param sides - what was there before, the person's object and the other
 * @returns whether it merges as a whole
 */
export function isOneSceneValue(
  path: JsonPath,
  sides: { readonly base: unknown; readonly mine: Readonly<Record<string, unknown>>; readonly theirs: Readonly<Record<string, unknown>> },
): boolean {
  // The scene itself, or an element of a list that is matched by id.
  if (path.length === 0 || typeof path.at(-1) === "object") return false;
  if (path[0] !== "steps" || path[2] !== "step") return true;
  if (path.length === 3) return isOnePayload(sides.base, sides.mine, sides.theirs);
  if (path[3] !== "data") return true;
  if (path.length === 4) return false;
  const entry = path.length === 5 ? BY_CAST_MEMBER.get(path[4]) : undefined;
  return entry === undefined || ![sides.base ?? {}, sides.mine, sides.theirs].every((side) => isObject(side) && Object.values(side).every((each) => typeof each === entry));
}

/** The form of the id of a step, a cast member or an answer: 1 to 36 characters. */
const PART_ID = /^[a-z0-9][a-z0-9_-]{0,35}$/u;

/**
 * Tells whether a value can be the id of a step, a cast member or an answer: 1 to 36 lower-case letters, digits,
 * underscores and hyphens, starting with a letter or a digit. The server refuses a scene with any other id.
 *
 * @remarks
 * An editor never makes an id up and never counts one up: two people who are offline would pick the same one, and their
 * two steps would meet as one. It takes every new id from `stableId()` of `@parison/module-sdk`.
 *
 * @param id - the value
 * @returns whether it can be an id
 */
export function isPartId(id: unknown): id is string {
  return typeof id === "string" && PART_ID.test(id);
}

/**
 * Finds the ids the server would refuse, so the person reads where they are instead of seeing every later change stay
 * unsaved.
 *
 * @remarks
 * It accepts exactly what `SceneStep` accepts on the server, which `scene-ids.json` in the module's test resources
 * pins for both sides: an answer is only checked when its id is a text, and only in version 1 of the choice.
 *
 * @param content - the scene
 * @param context - the language to write in
 * @returns a problem for every step, cast member and answer whose id has another form
 */
export function sceneProblems(content: SceneContent, context: ContentContext): readonly ContentProblem[] {
  const problems: ContentProblem[] = [];
  const check = (path: JsonPath, list: unknown, key: "cast" | "step" | "answer", step = ""): void => {
    if (!Array.isArray(list)) return;
    for (const [index, each] of (list as readonly unknown[]).entries()) {
      const id = isObject(each) ? each.id : undefined;
      if (isPartId(id)) continue;
      // The server keeps an answer with no id, with an id that is no text, or that is no object at all.
      if (key === "answer" && typeof id !== "string") continue;
      const values = { number: String(index + 1), id: typeof id === "string" ? id : "", step };
      problems.push({ path: [...path, index], message: messages.translate(`badId.${key}`, values, context.language) });
    }
  };
  check(["cast"], content.cast, "cast");
  check(["steps"], content.steps, "step");
  for (const [index, step] of content.steps.entries()) {
    const payload = isObject(step) ? step.step : undefined;
    if (isObject(payload) && payload.$payload === "core.cutscene:choice" && payload.version === 1 && isObject(payload.data)) {
      check(["steps", index, "step", "data", "answers"], payload.data.answers, "answer", String(index + 1));
    }
  }
  return problems;
}

/** The scene document. */
export const SCENE_DOCUMENT: DocumentTypeRef<SceneContent> = documentType<SceneContent>("core.cutscene", "scene", {
  parse: parseScene,
  matchArray: matchSceneArray,
  isOneValue: isOneSceneValue,
  validate: sceneProblems,
  describe: describeScenePlace,
});
