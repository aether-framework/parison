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
 * The timeline of a module's scene: which layer shows when, where the pointer is, and the still frame, computed from
 * the shell's fixed presets without a DOM, so the player only hands the frames to the Web Animations API.
 *
 * @packageDocumentation
 */

import type { Illustration } from "../../api/types.ts";

/**
 * A point in the picture's own coordinates, the middle of a layer.
 */
export interface ScenePoint {
  /** The horizontal position. */
  readonly x: number;
  /** The vertical position. */
  readonly y: number;
}

/**
 * One key frame of a layer: its opacity at a moment of the pass.
 */
export interface LayerFrame {
  /** Where in the pass, from 0 to 1. */
  readonly offset: number;
  /** The opacity, 0 or 1. */
  readonly opacity: number;
}

/**
 * One key frame of the pointer: where it is, whether it shows, and whether it presses.
 */
export interface PointerFrame {
  /** Where in the pass, from 0 to 1. */
  readonly offset: number;
  /** The horizontal position of its tip. */
  readonly x: number;
  /** The vertical position of its tip. */
  readonly y: number;
  /** The opacity, 0 or 1. */
  readonly opacity: number;
  /** Its scale: 1 at rest, smaller while it presses. */
  readonly scale: number;
}

/**
 * One press of the pointer, drawn as a ring that opens where the pointer is.
 */
export interface ScenePress {
  /** Where in the pass it starts, from 0 to 1. */
  readonly start: number;
  /** Where in the pass it ends, from 0 to 1. */
  readonly end: number;
  /** Where it happens. */
  readonly at: ScenePoint;
}

/**
 * How a layer and the pointer stand in the still frame.
 */
export interface StillFrame {
  /** The opacity of each moved layer. */
  readonly layers: ReadonlyMap<string, number>;
  /** Where the pointer is, or `null` when it has not appeared yet. */
  readonly pointer: ScenePoint | null;
}

/**
 * The whole timeline of one pass of a scene.
 */
export interface SceneFrames {
  /** How long a pass lasts, in milliseconds. */
  readonly millis: number;
  /** The key frames of each moved layer, from offset 0 to offset 1. */
  readonly layers: ReadonlyMap<string, readonly LayerFrame[]>;
  /** The key frames of the pointer, or `null` when the scene never points. */
  readonly pointer: readonly PointerFrame[] | null;
  /** The presses of the pointer. */
  readonly presses: readonly ScenePress[];
  /** The still frame: the picture after the steps before `still`. */
  readonly still: StillFrame;
}

/**
 * How far the pointer starts from where it first points, in units of the picture's width.
 */
const POINTER_ENTRY = 0.12;

/**
 * How long the pointer takes to step aside after a press, at most the length of the step that follows it.
 */
const ASIDE_MILLIS = 300;

/**
 * How far a press shrinks the pointer.
 */
const PRESS_SCALE = 0.82;

/**
 * Computes the frames of a scene.
 *
 * @remarks
 * The presets, the same for every module:
 * - `layerIn` and `layerOut` fade a layer in or out over the step.
 * - `swap` fades `layer` out while `to` fades in.
 * - `pointTo` moves the pointer to the middle of a layer; the first one fades it in from a little below and to the
 *   right of its target.
 * - `click` presses the pointer where it is and opens a ring there; with the next step the pointer steps aside, down
 *   and to the right, so the effect it caused is not under it.
 * - `hold` and `still` move nothing; `still` marks the frame shown while the scene does not play, which is the
 *   result alone, without the pointer.
 * A layer that the scene names but whose middle is not known is pointed at in the middle of the picture. Steps that
 * name a layer the picture does not have move nothing.
 *
 * @example
 * ```ts
 * const frames = sceneFrames(illustration.scene, centers, { x: 80, y: 50 }, 160);
 * frames.layers.get("spawn-point"); // [{ offset: 0, opacity: 0 }, …, { offset: 1, opacity: 1 }]
 * ```
 *
 * @param scene - the scene as the server serves it
 * @param centers - the middle of each layer the scene names, in the picture's coordinates
 * @param middle - the middle of the picture
 * @param width - the width of the picture
 * @returns the frames
 */
export function sceneFrames(
  scene: NonNullable<Illustration["scene"]>,
  centers: ReadonlyMap<string, ScenePoint>,
  middle: ScenePoint,
  width: number,
): SceneFrames {
  const total = Math.max(1, scene.steps.reduce((sum, step) => sum + Math.max(0, step.millis), 0));
  const hidden = new Set(scene.hiddenAtStart);
  const named = new Set<string>();
  for (const step of scene.steps) {
    if (step.layer !== undefined && step.kind !== "pointTo") {
      named.add(step.layer);
    }
    if (step.to !== undefined) {
      named.add(step.to);
    }
  }
  for (const layer of hidden) {
    named.add(layer);
  }
  const layers = new Map<string, LayerFrame[]>();
  const visible = new Map<string, number>();
  for (const layer of named) {
    const start = hidden.has(layer) ? 0 : 1;
    visible.set(layer, start);
    layers.set(layer, [{ offset: 0, opacity: start }]);
  }
  const pointer: PointerFrame[] = [];
  const presses: ScenePress[] = [];
  let at: ScenePoint | null = null;
  let time = 0;
  let still: StillFrame | null = null;
  const fade = (layer: string, to: number, from: number, until: number): void => {
    const frames = layers.get(layer);
    if (frames === undefined) {
      return;
    }
    const current = visible.get(layer) ?? 1;
    frames.push({ offset: from / total, opacity: current }, { offset: until / total, opacity: to });
    visible.set(layer, to);
  };
  let pressed = false;
  for (const [index, step] of scene.steps.entries()) {
    if (index === scene.stillAfter && still === null) {
      // The still frame is the result alone: no pointer stands over what it shows.
      still = { layers: new Map(visible), pointer: null };
    }
    const end = time + Math.max(0, step.millis);
    if (pressed && at !== null && step.kind !== "pointTo" && step.kind !== "click") {
      // After a press the pointer steps aside, down and to the right, so the effect it caused is seen.
      const aside: ScenePoint = { x: at.x + width * POINTER_ENTRY, y: at.y + width * POINTER_ENTRY };
      pointer.push({ offset: time / total, x: at.x, y: at.y, opacity: 1, scale: 1 }, { offset: Math.min(end, time + ASIDE_MILLIS) / total, x: aside.x, y: aside.y, opacity: 1, scale: 1 });
      at = aside;
    }
    pressed = step.kind === "click" && at !== null;
    switch (step.kind) {
      case "layerIn":
        if (step.layer !== undefined) {
          fade(step.layer, 1, time, end);
        }
        break;
      case "layerOut":
        if (step.layer !== undefined) {
          fade(step.layer, 0, time, end);
        }
        break;
      case "swap":
        if (step.layer !== undefined) {
          fade(step.layer, 0, time, end);
        }
        if (step.to !== undefined) {
          fade(step.to, 1, time, end);
        }
        break;
      case "pointTo": {
        const target = (step.layer === undefined ? undefined : centers.get(step.layer)) ?? middle;
        if (at === null) {
          const entry = { x: target.x + width * POINTER_ENTRY, y: target.y + width * POINTER_ENTRY };
          pointer.push(
            { offset: 0, x: entry.x, y: entry.y, opacity: 0, scale: 1 },
            { offset: time / total, x: entry.x, y: entry.y, opacity: 0, scale: 1 },
          );
          pointer.push({ offset: end / total, x: target.x, y: target.y, opacity: 1, scale: 1 });
        } else {
          pointer.push({ offset: time / total, x: at.x, y: at.y, opacity: 1, scale: 1 }, { offset: end / total, x: target.x, y: target.y, opacity: 1, scale: 1 });
        }
        at = target;
        break;
      }
      case "click":
        if (at !== null) {
          const middleOfPress = (time + end) / 2;
          pointer.push(
            { offset: time / total, x: at.x, y: at.y, opacity: 1, scale: 1 },
            { offset: middleOfPress / total, x: at.x, y: at.y, opacity: 1, scale: PRESS_SCALE },
            { offset: end / total, x: at.x, y: at.y, opacity: 1, scale: 1 },
          );
          presses.push({ start: time / total, end: Math.min(1, (end + step.millis) / total), at });
        }
        break;
      default:
        break;
    }
    time = end;
  }
  const finalStill: StillFrame = still ?? { layers: new Map(visible), pointer: null };
  for (const frames of layers.values()) {
    const last = frames[frames.length - 1];
    if (last !== undefined && last.offset < 1) {
      frames.push({ offset: 1, opacity: last.opacity });
    }
  }
  if (pointer.length > 0) {
    const last = pointer[pointer.length - 1];
    if (last !== undefined && last.offset < 1) {
      pointer.push({ ...last, offset: 1 });
    }
  }
  return {
    millis: total,
    layers: new Map([...layers].map(([layer, frames]) => [layer, ascending(frames)])),
    pointer: pointer.length === 0 ? null : ascending(pointer),
    presses,
    still: finalStill,
  };
}

/**
 * Keeps the offsets of key frames ascending and within 0 to 1, as the Web Animations API requires: a frame that would
 * go back in time is moved to the time of the frame before it.
 *
 * @typeParam F - the kind of frame
 * @param frames - the frames in the order they were made
 * @returns the frames with ascending offsets
 */
function ascending<F extends { readonly offset: number }>(frames: readonly F[]): readonly F[] {
  let last = 0;
  return frames.map((frame) => {
    const offset = Math.min(1, Math.max(last, frame.offset));
    last = offset;
    return offset === frame.offset ? frame : { ...frame, offset };
  });
}
