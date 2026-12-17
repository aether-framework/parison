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
 * What an edit of a scene is: a pure function over the document, its name in the undo history and the steps to mark
 * afterward.
 *
 * @packageDocumentation
 */

import type { SceneStepJson } from "../api.ts";
import type { SceneContent } from "../scene/document.ts";

/** The place inside a step: the step, and which way through it. */
export type Inside = NonNullable<SceneStepJson["in"]>;

/**
 * A place for a step. It names neighbors and not numbers, so it still means the same when a colleague adds a step above
 * in the meantime.
 */
export interface Spot {
  /** The step and the way through it; absent for the scene itself. */
  readonly in?: Inside | undefined;
  /** The step before it in the same place; `null` for the first place, absent for the last. */
  readonly after?: string | null;
}

/**
 * Why an edit is not done.
 *
 * @remarks
 * - `gone`: a step it means is no longer there.
 * - `into-itself`: a step would lie in itself.
 * - `too-deep`, `too-many-steps`, `too-many-answers`: the scene would pass a limit.
 * - `not-together`: only steps in the same place, one after the other, can start together.
 * - `nobody`: somebody it means is no longer in the cast.
 * - `changed`: what it means is something else by now, such as a step that became another kind.
 * - `nothing`: there is nothing to do, such as a step that already stands there.
 */
export type Refusal = "gone" | "into-itself" | "too-deep" | "too-many-steps" | "too-many-answers" | "not-together" | "nobody" | "changed" | "nothing";

/** The words under `edit.refused` that say why an edit was not done; nothing is said when it would change nothing. */
export const REFUSED = {
  gone: "gone",
  "into-itself": "intoItself",
  "too-deep": "tooDeep",
  "too-many-steps": "tooManySteps",
  "too-many-answers": "tooManyAnswers",
  "not-together": "notTogether",
  nobody: "nobody",
  changed: "changed",
} as const satisfies Record<Exclude<Refusal, "nothing">, string>;

/** What an edit is called in the undo history: a key below `edit.` in the module's strings. */
export type EditName =
  | "add"
  | "addLine"
  | "change"
  | "note"
  | "move"
  | "together"
  | "apart"
  | "remove"
  | "dissolve"
  | "paste"
  | "cut"
  | "addAnswer"
  | "removeAnswer"
  | "moveAnswer"
  | "cast"
  | "changeCast"
  | "removeCast"
  | "moment"
  | "trigger"
  | "map"
  | "settings";

/** An edit. The frame applies it in one change, so it is one entry of the undo history. */
export interface SceneEdit {
  /** Its name. */
  readonly name: EditName;
  /** How many steps it means; the name says "3 steps" for more than one. */
  readonly count?: number;
  /** Edits with the same text that follow one another within a moment are undone together, such as typing in a field. */
  readonly coalesce?: string;
  /** The steps to mark afterward; absent to leave the marks alone. */
  readonly mark?: readonly string[];
  /**
   * Tells whether it can be done.
   *
   * @param scene - the scene as it is now
   * @returns why not, or `null`
   */
  readonly refused: (scene: SceneContent) => Refusal | null;
  /**
   * Does it. Calling it again with the same scene gives the same result: new ids are made before.
   *
   * @param scene - the scene as it is now; not changed
   * @returns the new scene, or the same object when it is refused
   */
  readonly apply: (scene: SceneContent) => SceneContent;
}

/** The deepest a step can lie: so many steps around it. */
export const MOST_DEPTH = 8;

/** The most steps of a scene. */
export const MOST_STEPS = 2_000;

/** The most answers of a choice. */
export const MOST_ANSWERS = 8;

/**
 * Makes an edit from a function that either does it or says why not.
 *
 * @param about - the name and what belongs to it
 * @param work - returns the new scene or the reason
 * @returns the edit
 */
export function edit(about: Omit<SceneEdit, "refused" | "apply">, work: (scene: SceneContent) => SceneContent | Refusal): SceneEdit {
  return {
    ...about,
    refused: (scene) => {
      const done = work(scene);
      return typeof done === "string" ? done : done === scene ? "nothing" : null;
    },
    apply: (scene) => {
      const done = work(scene);
      return typeof done === "string" ? scene : done;
    },
  };
}
