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
 * Who leads the camera of an embedded stage: the embedder's shot, or the person once they moved the map.
 *
 * @packageDocumentation
 */

import type { Camera } from "../../render/geometry.ts";
import type { MapStageCameraProps, StageShot } from "../../stage-api/camera.ts";
import { betweenCameras, fitCamera, viewRect } from "../../view/canvas/camera.ts";
import type { Size } from "../../view/canvas/camera.ts";
import type { DirectedFrame, MapStage, StageDirector } from "../../view/canvas/stage.ts";
import { cameraOfShot, isPoint, leavesZoom, MovesToCuts, pictureOf } from "./cameraShot.ts";

/** How long the camera takes on its way back to the shot, in milliseconds. */
export const RETURN_MS = 250;

/** What the embedder and the person ask of a camera. */
export interface CameraAsks extends Pick<MapStageCameraProps, "shot" | "onCamera"> {
  /** Whether time runs on the stage, so that the shot is asked frame after frame. */
  readonly playing: boolean;
  /** Whether the person asked for less motion. */
  readonly reducedMotion: boolean;
  /** Whether the person wants to see camera moves all the same. */
  readonly playMoves: boolean;
}

/** What the interface over a stage shows of its camera; the same object until something in it changes. */
export interface LeadState {
  /** Who leads. */
  readonly by: "shot" | "person";
  /** The size of the game's picture on screen in CSS pixels, or `null` while none is shown. */
  readonly picture: Size | null;
}

/** Nothing shown between the frames. */
const STILL: DirectedFrame = { shake: null, again: false };

/**
 * Leads the camera of an embedded stage.
 *
 * @remarks
 * The person wins: once they moved the map, no shot, play, saved map or changed property moves the camera until it is
 * given back. The shot is asked right before each frame, so the picture and what the embedder draws are of one moment.
 */
export class CameraLead implements StageDirector {
  /** The stage. */
  private readonly stage: MapStage;
  /** Returns the time in milliseconds, as the renderer counts it. */
  private readonly now: () => number;
  /** What is asked. */
  private asks: CameraAsks = { playing: true, reducedMotion: false, playMoves: false };
  /** The state. */
  private snapshot: LeadState = { by: "shot", picture: null };
  /** Who hears of a new state. */
  private readonly listeners = new Set<() => void>();
  /** What runs after each frame. */
  private readonly drawn = new Set<() => void>();
  /** The last shot that was shown, or `null` while there is none. */
  private last: StageShot | null = null;
  /** Turns moves into cuts. */
  private readonly cuts = new MovesToCuts();
  /** The way back to the shot, or `null` while the camera is on none. */
  private way: { readonly from: Camera; readonly since: number } | null = null;
  /** The camera the embedder heard of last. */
  private told = "";

  /**
   * Makes the lead of a stage's camera.
   *
   * @param stage - the stage
   * @param now - returns the time in milliseconds
   */
  constructor(stage: MapStage, now: () => number = () => performance.now()) {
    this.stage = stage;
    this.now = now;
  }

  /**
   * Returns the state.
   *
   * @returns the state
   */
  readonly state = (): LeadState => this.snapshot;

  /**
   * Listens for a new state.
   *
   * @param listener - called after each change
   * @returns stops listening
   */
  readonly subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  };

  /**
   * Runs something after each frame; while time runs on the stage, it draws frame after frame for it.
   *
   * @param listener - what runs
   * @returns ends it
   */
  afterFrames(listener: () => void): () => void {
    this.drawn.add(listener);
    this.stage.request();
    return () => this.drawn.delete(listener);
  }

  /**
   * Takes what is asked now.
   *
   * @param asks - what is asked
   */
  ask(asks: CameraAsks): void {
    if (less(asks) !== less(this.asks)) {
      this.cuts.reset();
    }
    if (asks.shot === undefined) {
      this.last = null;
      this.way = null;
    }
    this.asks = asks;
    this.stage.request();
  }

  /**
   * Points the camera at the shot before the first frame, so that only what it shows is read.
   *
   * @returns whether the embedder's `camera` property must leave the camera alone: a shot leads it, or the person took
   *   it from one
   */
  place(): boolean {
    if (this.asks.shot === undefined) {
      return false;
    }
    if (this.snapshot.by === "person") {
      return true;
    }
    this.before();
    return this.last !== null;
  }

  /** Takes note that the embedder moved the camera without a shot. */
  pointed(): void {
    this.publish({ by: "shot", picture: this.snapshot.picture });
  }

  /** Gives the camera to the person, who moves the map. */
  moved(): void {
    this.way = null;
    this.publish({ by: "person", picture: null });
    this.stage.request();
  }

  /** Takes note that the person zooms, which takes the camera unless the shot leaves the zoom to them. */
  zoomed(): void {
    if (this.asks.shot !== undefined && this.snapshot.by === "shot" && (this.last === null || leavesZoom(this.last))) {
      this.way = null;
      return;
    }
    this.moved();
  }

  /** Gives the camera back to the shot: a short way back, or a cut for less motion. */
  returnToShot(): void {
    if (this.asks.shot === undefined || this.snapshot.by === "shot") {
      return;
    }
    const from = this.stage.camera;
    this.cuts.reset();
    this.way = from === null || less(this.asks) ? null : { from, since: this.now() };
    this.publish({ by: "shot", picture: null });
    this.stage.request();
  }

  /**
   * Points the camera for the frame that is drawn next.
   *
   * @returns how the picture shakes, and whether another frame is needed
   */
  before(): DirectedFrame {
    const { playing, reducedMotion, shot } = this.asks;
    const again = playing && this.drawn.size > 0;
    const size = this.stage.viewSize;
    if (shot === undefined || this.snapshot.by === "person" || size.width <= 0 || size.height <= 0) {
      if (this.snapshot.picture !== null) {
        this.publish({ by: this.snapshot.by, picture: null });
      }
      return again ? { shake: null, again } : STILL;
    }
    const time = this.now();
    const bounds = this.stage.bounds;
    const camera = this.stage.camera;
    // Before the first camera the stage is about to show the whole map.
    const view = viewRect(camera ?? (bounds === null ? { x: 0, y: 0, zoom: 1 } : fitCamera(bounds, size)), size);
    const asked = shot(Object.freeze({ view: Object.freeze(view), time, reducedMotion: less(this.asks) }));
    // A shot that throws is reported by the SDK and answers nothing; like `null`, it leaves the camera.
    if (asked === null || asked === undefined || !isPoint(asked.center)) {
      this.last = null;
      this.way = null;
      this.cuts.reset();
      this.publish({ by: "shot", picture: null });
      return { shake: null, again: playing };
    }
    const taken = less(this.asks) ? this.cuts.take(asked, time, pictureOf(asked) ?? view) : { shot: asked, waiting: false };
    this.last = taken.shot;
    const target = cameraOfShot(taken.shot, size, bounds, camera?.zoom ?? 1);
    const along = this.way === null ? 1 : Math.min(1, Math.max(0, (time - this.way.since) / RETURN_MS));
    this.stage.setCamera(this.way === null ? target : betweenCameras(this.way.from, target, 1 - (1 - along) ** 3, size));
    if (along >= 1) {
      this.way = null;
    }
    const picture = this.way === null ? pictureOf(taken.shot) : null;
    this.publish({ by: "shot", picture: picture === null ? null : { width: picture.width * target.zoom, height: picture.height * target.zoom } });
    return { shake: !reducedMotion && isPoint(asked.shake) ? asked.shake : null, again: playing || taken.waiting || this.way !== null };
  }

  /** Runs what follows a frame, and tells the embedder of a camera that moved or changed hands. */
  after(): void {
    for (const listener of [...this.drawn]) {
      listener();
    }
    const camera = this.stage.camera;
    const { onCamera } = this.asks;
    if (camera === null || onCamera === undefined) {
      return;
    }
    const view = viewRect(camera, this.stage.viewSize);
    const { by } = this.snapshot;
    const key = [view.x, view.y, view.width, view.height, camera.zoom, by].join();
    if (key === this.told) {
      return;
    }
    this.told = key;
    onCamera(Object.freeze({ center: Object.freeze({ x: view.x + view.width / 2, y: view.y + view.height / 2 }), zoom: camera.zoom, view: Object.freeze(view), by }));
  }

  /**
   * Tells the listeners of a state that differs from the last.
   *
   * @param next - the state
   */
  private publish(next: LeadState): void {
    const { by, picture } = this.snapshot;
    if (next.by === by && next.picture?.width === picture?.width && next.picture?.height === picture?.height) {
      return;
    }
    this.snapshot = next;
    for (const listener of [...this.listeners]) {
      listener();
    }
  }
}

/**
 * Tells whether camera moves are to be cuts.
 *
 * @param asks - what is asked
 * @returns `true` for a person who asked for less motion and did not choose to see camera moves
 */
function less(asks: CameraAsks): boolean {
  return asks.reducedMotion && !asks.playMoves;
}
