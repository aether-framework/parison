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
 * A character's figure for other modules: a composed look that answers any moment with a frame.
 *
 * @packageDocumentation
 */

import type { Figure, FigureDrawing, FigureGap } from "../types.ts";

import { frameAt, poseOf, stillOf } from "./frame.ts";
import type { FigureLook } from "./sprites.ts";

/** What a figure without a picture shows at every moment. */
const NOTHING: FigureDrawing = Object.freeze({ image: null, animation: null });

/**
 * Makes a figure from a composed look.
 *
 * @param look - the composed sheet and its rig
 * @param outfit - the outfit it wears, or `null` for the usual look
 * @returns the figure
 */
export function figureOf(look: FigureLook, outfit: string | null): Figure {
  const { rig } = look;
  // The composed sheet is always a canvas; the map's wider image type also allows states of bitmaps.
  const image = look.image as CanvasImageSource | null;
  return Object.freeze({
    outfit,
    gap: null,
    animations: Object.freeze(rig.animations.map(({ key, name }) => Object.freeze({ key, name }))),
    at: ({ animation, facing }, ms): FigureDrawing => {
      const playing = rig.animations.find((each) => each.key === animation);
      const shown = playing ?? rig.animations[0];
      const pose = shown === undefined ? null : poseOf(shown, facing.toLowerCase());
      const still = pose === null ? null : stillOf(rig, pose, playing === undefined ? 0 : frameAt(playing, ms));
      return still === null ? NOTHING : { image, frame: still.frame, style: still.style, animation: playing?.key ?? null };
    },
  } satisfies Figure);
}

/**
 * Makes the figure of a character that has no picture.
 *
 * @param gap - why
 * @param outfit - the outfit it wears, or `null` for the usual look
 * @returns the figure, which draws nothing at any moment
 */
export function withoutPicture(gap: FigureGap, outfit: string | null): Figure {
  return Object.freeze({ outfit, gap, animations: Object.freeze([]), at: () => NOTHING });
}
