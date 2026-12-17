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
 * Pure rules of a shot on an embedded stage: the camera that shows it, the size of its picture on screen, and how
 * camera moves become cuts for a person who asked for less motion.
 *
 * @packageDocumentation
 */

import type { Camera, WorldPoint, WorldRect } from "../../render/geometry.ts";
import type { StageShot } from "../../stage-api/camera.ts";
import { centerCamera, centerInside, clampZoom } from "../../view/canvas/camera.ts";
import type { Size } from "../../view/canvas/camera.ts";

/** How long a shot stands still before its last move counts as over, in milliseconds. */
export const REST_MS = 300;

/** How much larger or smaller the picture gets before a cut follows a zoom that goes on. */
const ZOOM_CUT = 1.5;

/**
 * Tells whether a point can be used.
 *
 * @param point - the point an embedder gave
 * @returns `true` for two finite numbers
 */
export function isPoint(point: WorldPoint | null | undefined): point is WorldPoint {
  return point !== null && point !== undefined && Number.isFinite(point.x) && Number.isFinite(point.y);
}

/**
 * Returns the picture of a shot that can be shown.
 *
 * @param shot - the shot
 * @returns its size in world pixels, or `null` for a shot without one or with one that has no size
 */
export function pictureOf(shot: StageShot): Size | null {
  const frame = shot.frame;
  return frame !== undefined && frame !== null && frame.width > 0 && frame.height > 0 && Number.isFinite(frame.width) && Number.isFinite(frame.height) ? frame : null;
}

/**
 * Tells whether a shot leaves the zoom to the person.
 *
 * @param shot - the shot
 * @returns `true` when it has neither a picture nor a zoom of its own
 */
export function leavesZoom(shot: StageShot): boolean {
  return pictureOf(shot) === null && !(typeof shot.zoom === "number" && shot.zoom > 0);
}

/**
 * Returns the camera that shows a shot.
 *
 * @param shot - the shot
 * @param view - the stage's size
 * @param bounds - the map's rectangle, or `null` for an infinite map
 * @param zoom - the zoom the stage shows now, for a shot that leaves it
 * @returns the camera
 */
export function cameraOfShot(shot: StageShot, view: Size, bounds: WorldRect | null, zoom: number): Camera {
  const picture = pictureOf(shot);
  if (picture !== null) {
    return centerCamera(centerInside(shot.center, picture, bounds), clampZoom(Math.min(view.width / picture.width, view.height / picture.height)), view);
  }
  return centerCamera(shot.center, typeof shot.zoom === "number" && shot.zoom > 0 ? shot.zoom : zoom, view);
}

/**
 * Tells whether two shots show the same, whatever shakes them.
 *
 * @param a - one shot
 * @param b - the other
 * @returns `true` when their middle, picture and zoom are equal
 */
function sameShot(a: StageShot, b: StageShot): boolean {
  return a.center.x === b.center.x && a.center.y === b.center.y && a.zoom === b.zoom && a.frame?.width === b.frame?.width && a.frame?.height === b.frame?.height;
}

/**
 * Returns by how much the size of what two shots show differs.
 *
 * @param a - one shot
 * @param b - the other
 * @returns the ratio, at least 1; infinite when only one has a picture or a zoom
 */
function zoomRatio(a: StageShot, b: StageShot): number {
  const from = pictureOf(a)?.width ?? (leavesZoom(a) ? null : (a.zoom as number));
  const to = pictureOf(b)?.width ?? (leavesZoom(b) ? null : (b.zoom as number));
  if ((pictureOf(a) === null) !== (pictureOf(b) === null) || (from === null) !== (to === null)) {
    return Number.POSITIVE_INFINITY;
  }
  return from === null || to === null ? 1 : Math.max(from / to, to / from);
}

/**
 * Turns the moves of a shot into cuts.
 *
 * @remarks
 * A change after a rest is shown at once, so a cut that is written as one stays exact. What changes again right after
 * is a move: the picture stands until the move ends, or until its middle has left the middle half of the view, when
 * the next picture is cut to. Thus a shot that follows someone walking turns page by page.
 */
export class MovesToCuts {
  /** The shot asked for last, or `null` before the first. */
  private asked: StageShot | null = null;
  /** The shot that is shown, or `null` before the first. */
  private shown: StageShot | null = null;
  /** When the asked shot last changed. */
  private changed = Number.NEGATIVE_INFINITY;

  /** Forgets every shot, so that the next one is shown at once. */
  reset(): void {
    this.asked = null;
    this.shown = null;
    this.changed = Number.NEGATIVE_INFINITY;
  }

  /**
   * Takes the shot of a frame.
   *
   * @param shot - the shot asked for
   * @param time - the time in milliseconds
   * @param view - the size of the view in world pixels
   * @returns the shot to show, and whether it is another than the one asked for and will follow
   */
  take(shot: StageShot, time: number, view: Size): { readonly shot: StageShot; readonly waiting: boolean } {
    const before = this.asked;
    const shown = this.shown;
    this.asked = shot;
    if (before === null || shown === null) {
      this.shown = shot;
    } else if (!sameShot(before, shot)) {
      const moving = time - this.changed < REST_MS;
      this.changed = time;
      const away = Math.abs(shot.center.x - shown.center.x) > view.width / 4 || Math.abs(shot.center.y - shown.center.y) > view.height / 4;
      if (!moving || away || zoomRatio(shown, shot) >= ZOOM_CUT) {
        this.shown = shot;
      }
    } else if (time - this.changed >= REST_MS) {
      this.shown = shot;
    }
    const next = this.shown ?? shot;
    return { shot: next, waiting: !sameShot(next, shot) };
  }
}
