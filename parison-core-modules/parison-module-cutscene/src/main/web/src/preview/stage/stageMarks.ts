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
 * The marks a marked step puts on the preview's stage, and what dropping one stores.
 *
 * @packageDocumentation
 */

import type { StageMark, StageTarget } from "@parison-api/core.map";

import type { SceneStepJson } from "../../api.ts";
import type { SceneEdit } from "../../edit/edit.ts";
import { changeField } from "../../edit/steps.ts";
import { isObject } from "../../scene/document.ts";
import type { ScenePoint, Timeline } from "../../timeline/timeline.ts";
import { momentAfter } from "./scenePicture.ts";

/** The kind of a walk step. */
const WALK = "core.cutscene:walk";

/** The kind of a camera step. */
const CAMERA = "core.cutscene:camera";

/** The words of the marks. */
export interface MarkWords {
  /** Names where somebody walks to, given their name. */
  readonly walks: (name: string) => string;
  /** Names where the camera looks. */
  readonly camera: string;
}

/**
 * Finds where a marked step takes somebody or the camera.
 *
 * @param timeline - the timeline
 * @param steps - the scene's steps
 * @param marked - the marked step's id
 * @param canEdit - whether the person may move the mark
 * @param words - the words of the marks
 * @param nameOf - gives a cast member's name
 * @returns the mark, or none for a step that takes nobody anywhere the stage can show
 */
export function marksOf(timeline: Timeline, steps: readonly SceneStepJson[], marked: string, canEdit: boolean, words: MarkWords, nameOf: (id: string) => string): StageMark[] {
  const step = steps.find((each) => each.id === marked)?.step;
  const after = momentAfter(timeline, marked);
  if (step === undefined || after === undefined) return [];
  const data = isObject(step.data) ? step.data : {};
  let at: ScenePoint | undefined;
  let label = "";
  if (step.$payload === WALK && typeof data.who === "string") {
    at = after.people[data.who]?.at;
    label = words.walks(nameOf(data.who));
  } else if (step.$payload === CAMERA) {
    at = after.camera.at;
    label = words.camera;
  }
  return at === undefined ? [] : [{ id: marked, at, label, kind: "target", movable: canEdit, selected: true, snap: "place" }];
}

/**
 * Stores where a mark was dropped as the step's spot: the place it settled on, else the cell under it on a map with a
 * grid, else the point on the map.
 *
 * @param marked - the step's id
 * @param target - where the mark was dropped
 * @param map - the id of the map the stage shows
 * @returns the edit, one undo step
 */
export function spotOf(marked: string, target: StageTarget, map: string): SceneEdit {
  if (target.place !== null) return changeField(marked, "to", { at: "place", location: target.place });
  if (target.cell !== null) return changeField(marked, "to", { at: "cell", map: { document: map }, x: target.cell.x, y: target.cell.y });
  return changeField(marked, "to", { at: "free", map: { document: map }, x: target.at.x, y: target.at.y });
}
