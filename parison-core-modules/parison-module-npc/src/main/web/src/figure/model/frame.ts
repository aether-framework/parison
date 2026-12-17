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
 * Which frame of a rig's sheet a figure shows, and where it stands: the one way every view picks a frame.
 *
 * @packageDocumentation
 */

import { frameRect } from "../../appearance/compose/compose.ts";
import type { FrameRect, RigJson } from "../../appearance/compose/compose.ts";
import type { FigureStyle } from "../types.ts";

/** An animation of a rig. */
export type RigAnimation = RigJson["animations"][number];

/** An animation in a direction it has. */
export interface Pose {
  /** The animation. */
  readonly animation: RigAnimation;
  /** The direction's key. */
  readonly direction: string;
}

/** One frame, ready to draw. */
export interface Still {
  /** Its place on the composed sheet. */
  readonly frame: FrameRect;
  /** Its size and the point its feet stand on. */
  readonly style: FigureStyle;
}

/** How long a frame shows, in milliseconds, when its rig gives no duration. */
const FRAME_MS = 100;

/**
 * Turns an animation the wanted way, or the first way it has.
 *
 * @param animation - the animation
 * @param wanted - the direction's key, or `null` for the first
 * @returns the pose, or `null` for an animation without directions
 */
export function poseOf(animation: RigAnimation, wanted: string | null): Pose | null {
  const direction = animation.directions.find((each) => each === wanted) ?? animation.directions[0];
  return direction === undefined ? null : { animation, direction };
}

/**
 * Returns one frame of a pose.
 *
 * @param rig - the rig
 * @param pose - the pose
 * @param index - the frame, from 0
 * @returns the frame, or `null` when the sheet has none there
 */
export function stillOf(rig: RigJson, pose: Pose, index: number): Still | null {
  const frame = frameRect(rig, pose.animation.key, pose.direction, index);
  if (frame === undefined) return null;
  const anchor = { x: (rig.foot.x + rig.foot.width / 2) / rig.frameWidth, y: (rig.foot.y + rig.foot.height) / rig.frameHeight };
  return { frame, style: { width: rig.frameWidth, height: rig.frameHeight, anchor } };
}

/**
 * Says which frame an animation shows after some time, by each frame's own duration.
 *
 * @param animation - the animation
 * @param ms - the time since it began, in milliseconds; a time before its beginning shows the first frame
 * @returns the frame, from 0; a looping animation starts over, any other holds its last frame
 */
export function frameAt(animation: RigAnimation, ms: number): number {
  if (!(ms > 0) || animation.frames <= 1) return 0;
  if (ms === Infinity) return animation.loop ? 0 : animation.frames - 1;
  const durations = Array.from({ length: animation.frames }, (_, index) => Math.max(1, animation.durations[index] ?? animation.durations[0] ?? FRAME_MS));
  const whole = durations.reduce((sum, each) => sum + each, 0);
  if (!animation.loop && ms >= whole) return animation.frames - 1;
  let left = ms % whole;
  for (const [index, duration] of durations.entries()) {
    if (left < duration) return index;
    left -= duration;
  }
  return animation.frames - 1;
}
