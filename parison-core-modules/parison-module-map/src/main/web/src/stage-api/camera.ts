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
 * Where an embedded stage looks.
 *
 * @packageDocumentation
 */

import type { WorldPoint, WorldRect } from "../render/paintTypes.ts";
import type { CellPoint, CellRect } from "../service/mapsTypes.ts";
import type { StageDepthFound } from "./figures.ts";

/** Where an embedded stage looks first. */
export type MapStageCamera =
  | {
      /** Fit the whole map. */
      readonly fit: "map";
    }
  | {
      /** Fit an area of cells. */
      readonly fit: CellRect;
    }
  | {
      /** Center a point of the map, in world pixels. */
      readonly center: WorldPoint;
      /**
       * The zoom, 1 for one map pixel per screen pixel, or `"keep"` for the zoom the stage shows now, so a camera
       * that follows a moving point keeps the zoom the person chose with the wheel.
       *
       * @defaultValue 1
       */
      readonly zoom?: number | "keep";
    };

/** The moment a stage asks its embedder for. */
export interface StageFrame {
  /** The world rectangle the stage shows as it asks. */
  readonly view: WorldRect;
  /** The wall time in milliseconds, as `performance.now()` counts it; a scene with its own clock uses that clock. */
  readonly time: number;
  /**
   * Whether to show less motion. For a shot that means cuts instead of moves, and it is `false` once the person chose
   * to see camera moves all the same.
   */
  readonly reducedMotion: boolean;
}

/**
 * What the camera shows at a moment.
 *
 * @example
 * ```ts
 * const shot: StageShot = { center: { x: 640, y: 360 }, frame: { width: 480, height: 270 } };
 * ```
 */
export interface StageShot {
  /** The middle of the picture, in world pixels. */
  readonly center: WorldPoint;
  /**
   * The size of the game's picture in world pixels, such as 480 by 270. It is fitted whole into the stage, what lies
   * around it is dimmed, and it is kept inside a finite map; a map smaller than the picture is centered.
   *
   * @defaultValue no picture: the stage is filled
   */
  readonly frame?: {
    /** The width, above 0. */
    readonly width: number;
    /** The height, above 0. */
    readonly height: number;
  };
  /**
   * The zoom of a shot without a `frame`, 1 for one map pixel per screen pixel, or `"keep"` to leave it to the person,
   * who may then zoom without taking the camera.
   *
   * @defaultValue `"keep"`
   */
  readonly zoom?: number | "keep";
  /**
   * Moves the picture by so many world pixels, not the camera: points on screen, pinned elements and
   * {@link StageCameraState} do not follow it. It is left out for a person who asked for less motion.
   *
   * @defaultValue no shake
   */
  readonly shake?: WorldPoint;
}

/** Where the camera of a stage is, and who leads it. */
export interface StageCameraState {
  /** The middle of the stage, in world pixels. */
  readonly center: WorldPoint;
  /** The zoom, 1 for one map pixel per screen pixel. */
  readonly zoom: number;
  /** The world rectangle in view. */
  readonly view: WorldRect;
  /** `"person"` once the person moved the map, until the camera is given back; `"shot"` while the embedder leads. */
  readonly by: "shot" | "person";
}

/**
 * What an embedder may ask of a stage that is showing.
 *
 * @remarks
 * Points on screen are CSS pixels from the stage's top left corner. After the stage ended, or shows another map, the
 * handle does nothing and answers `null`; `onStage` hands over the new one.
 */
export interface MapStageHandle {
  /**
   * Returns where a point of the map shows, without the shake of a shot.
   *
   * @param point - the point in world pixels
   * @returns the point on screen, which may lie outside the stage, or `null` before the stage shows the map
   */
  readonly toScreen: (point: WorldPoint) => WorldPoint | null;
  /**
   * Returns the point of the map at a point on screen.
   *
   * @param point - the point on screen
   * @returns the point in world pixels, or `null` before the stage shows the map
   */
  readonly toWorld: (point: WorldPoint) => WorldPoint | null;
  /**
   * Returns where the feet of a figure stand that stands on a cell: the middle of its lower edge on an orthogonal map,
   * the middle of the cell on every other.
   *
   * @param cell - the cell
   * @returns the point in world pixels, or `null` before the stage shows the map
   */
  readonly footOf: (cell: CellPoint) => WorldPoint | null;
  /**
   * Keeps an element, such as a speech bubble, at a point of the map in every frame, without rendering React.
   *
   * @remarks
   * Place the element at the top left corner of a box that covers the stage (`absolute top-0 left-0`). The stage sets
   * its CSS `translate` and hides it with `visibility` while there is no point; `transform` stays yours, such as
   * `translate(-50%, -100%)` to have the bubble's lower middle at the point. An `at` that throws ends the pin.
   *
   * @example
   * ```ts
   * useEffect(() => (stage === null ? undefined : stage.pin(bubble.current, () => headOf("mira"))), [stage]);
   * ```
   *
   * @param element - the element
   * @param at - says where it is, in world pixels, or `null` to hide it; asked in every frame
   * @returns ends the pin and gives the element its own styles back
   */
  readonly pin: (element: HTMLElement, at: () => WorldPoint | null) => () => void;
  /** Gives the camera back to the shot, as the stage's own button does; nothing without a `shot`. */
  readonly returnToShot: () => void;
  /** Draws a frame when something outside the properties changed; only needed with `playing: false`. */
  readonly redraw: () => void;
  /**
   * The layers figures are sorted among now, and who says so. With `"none"` nothing covers figures, which is worth a hint
   * to the person.
   *
   * @remarks
   * It is `null` while it is not known: the stage has no `figures`, or does not show the map yet, or the handle ended.
   * The layers' roles are read with the map, so a role may be found after {@link MapStageCameraProps.onStage} was
   * called; show no hint for `null`, and hear of changes with {@link MapStageCameraProps.onDepth}.
   */
  readonly depth: StageDepthFound | null;
}

/** The properties of an embedded stage that say where it looks. */
export interface MapStageCameraProps {
  /**
   * Where it looks; changing it moves the camera. With a {@link MapStageCameraProps.shot} it only says where the stage
   * looks while the shot has nothing to show yet.
   *
   * @defaultValue the whole map
   */
  readonly camera?: MapStageCamera;
  /**
   * Leads the camera: says for each frame what to show, until the person moves the map.
   *
   * @remarks
   * Write it as a function of the scene's moment, so that playing, scrubbing and skipping all show the right picture.
   * Once the person drags the map or moves it with the keyboard, the camera is theirs and the shot is not asked any
   * more, whatever plays, until they press the stage's button or {@link MapStageHandle.returnToShot} is called.
   *
   * For a person who asked for less motion the stage turns camera moves into cuts and offers a remembered switch to
   * play them. A shot that reads {@link StageFrame.reducedMotion} and cuts by itself cuts at the exact moment.
   *
   * With `playing: false` it is asked when something changes; pass a new function, or call
   * {@link MapStageHandle.redraw}.
   *
   * @example
   * ```tsx
   * props={{ map, label, playing, shot: () => ({ center: cameraAt(clock.current), frame: { width: 480, height: 270 } }) }}
   * ```
   *
   * @param frame - the moment
   * @returns what to show, or `null` to leave the camera where it is
   */
  readonly shot?: (frame: StageFrame) => StageShot | null;
  /**
   * The words of the button that gives the camera back to the shot, already translated, such as "Follow Mira".
   *
   * @defaultValue "Back to the scene" in the interface language
   */
  readonly shotLabel?: string;
  /**
   * Hears where the camera is, after each frame in which it moved or changed hands.
   *
   * @param camera - the camera
   */
  readonly onCamera?: (camera: StageCameraState) => void;
  /**
   * Hears the handle of the stage once it runs, and `null` when it ends or shows another map.
   *
   * @param stage - the handle, or `null`
   */
  readonly onStage?: (stage: MapStageHandle | null) => void;
  /**
   * Hears what {@link MapStageHandle.depth} is whenever it changes, after the frame that shows it: `null` while it is
   * not known, and then what was found, such as when the layers' roles are read or the map changes.
   *
   * @param depth - the layers figures are sorted among, or `null`
   */
  readonly onDepth?: (depth: StageDepthFound | null) => void;
}
