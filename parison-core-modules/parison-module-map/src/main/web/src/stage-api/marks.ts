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
 * What a person does on an embedded stage, and what the embedder hears of it.
 *
 * @packageDocumentation
 */

import type { WorldPoint } from "../render/paintTypes.ts";
import type { CellPoint, LocationRef } from "../service/mapsTypes.ts";
import type { ObjectView } from "./objects.ts";

/** What a click on a stage with `interactive: "pick"` picked. */
export interface StagePick {
  /** The cell. */
  readonly cell: CellPoint;
  /** The point in world pixels. */
  readonly at: WorldPoint;
  /** The topmost object there, or `null`. */
  readonly object: ObjectView | null;
}

/**
 * A handle on the map, such as the target of a step, a point on the way or a starting place.
 *
 * @example
 * ```ts
 * const mark: StageMark = { id: step.id, at: step.target, label: t("walksHere", { name }), movable: true, snap: "place" };
 * ```
 */
export interface StageMark {
  /** Tells it from the others; the same for as long as it means the same thing. */
  readonly id: string;
  /** Where it is, in world pixels; for a figure, where its feet stand. */
  readonly at: WorldPoint;
  /** What it means, already translated, such as "Mira walks here": the name of its button. */
  readonly label: string;
  /**
   * What it stands for, which gives it its shape: where something goes, a point on the way there, or where it begins.
   *
   * @defaultValue `"target"`
   */
  readonly kind?: "target" | "via" | "start";
  /**
   * Whether the person may move it; without an `onMark` nobody can.
   *
   * @defaultValue `false`
   */
  readonly movable?: boolean;
  /**
   * Whether it is the one the person works on. It lies above the others, and a press where several overlap takes it.
   *
   * @defaultValue `false`
   */
  readonly selected?: boolean;
  /**
   * What it settles on while it is moved.
   *
   * - `"place"`: on a named place close by, else on a cell. Choose it for what should follow when the map is edited.
   * - `"cell"`: where feet stand on a cell, as `MapStageHandle.footOf` says.
   * - `"none"`: on whole map pixels, for a project that places freely.
   *
   * The person moves freely all the same by holding Ctrl while dragging, or Alt with the arrow keys.
   *
   * @defaultValue `"cell"`
   */
  readonly snap?: "place" | "cell" | "none";
}

/** Where a mark goes. */
export interface StageTarget {
  /** The point in world pixels. */
  readonly at: WorldPoint;
  /** The cell there, or `null` on a map without a grid. */
  readonly cell: CellPoint | null;
  /**
   * The place it settled on, or `null`. Store it beside the point: a place follows when the map is edited, a point and a
   * cell do not.
   */
  readonly place: LocationRef | null;
}

/**
 * What a person did to a mark.
 *
 * @remarks
 * - `select`: they clicked it, or pressed Enter or Space on it.
 * - `move`: it is under their hand and would go there. Show it only, and store nothing.
 * - `drop`: they set it down there. Store it, as one undo step.
 * - `cancel`: they took the move back, or it can't go on. Put it back where it was.
 *
 * After the first `move` there is always exactly one `drop` or one `cancel`, also when the stage ends, the map is
 * deleted or the mark is gone from `marks`. The `drop` names the same target as the last `move`.
 */
export type StageMarkEvent =
  | {
      /** What was done. */
      readonly type: "select" | "cancel";
      /** The mark's id. */
      readonly id: string;
    }
  | {
      /** What was done. */
      readonly type: "move" | "drop";
      /** The mark's id. */
      readonly id: string;
      /** Where it goes. */
      readonly to: StageTarget;
    };

/** The properties of an embedded stage that say what the person may do on it. */
export interface MapStageMarkProps {
  /**
   * What the person may do: only look, move the map, or pick a cell or object with a click or Enter.
   *
   * @defaultValue `"pan"`
   */
  readonly interactive?: "none" | "pan" | "pick";
  /**
   * Hears a pick.
   *
   * @param pick - what was picked
   */
  readonly onPick?: (pick: StagePick) => void;
  /**
   * Handles on the map, each a button the person reaches by pointer, touch and keyboard, in this order with Tab.
   *
   * @remarks
   * The stage shows the mark under the person's hand where the hand is, whatever `marks` says meanwhile, until it is
   * set down or put back; then `marks` counts again. So answering `move` is optional, and answering `drop` is not.
   * The view follows a mark that is moved or focused, also on a stage with `interactive: "none"`.
   *
   * @defaultValue none
   */
  readonly marks?: readonly StageMark[];
  /**
   * Hears what the person did to a mark.
   *
   * @example
   * ```tsx
   * onMark: (event) => {
   *   if (event.type === "drop") {
   *     store(event.id, event.to); // one undo step
   *   }
   * }
   * ```
   *
   * @param event - what was done
   */
  readonly onMark?: (event: StageMarkEvent) => void;
  /**
   * The ids of the object kinds marks with `snap: "place"` settle on; an empty list for none.
   *
   * @defaultValue every kind that is a location
   */
  readonly places?: readonly string[];
}
