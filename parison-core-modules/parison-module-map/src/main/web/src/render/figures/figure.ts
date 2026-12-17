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
 * What a figure on the map is: an actor another module stands between the map's layers.
 *
 * @remarks
 * Types only, as {@link StageFigure} is one of the map's public types.
 *
 * @packageDocumentation
 */

import type { ImageFrame, ImageStyle, PaintImage, WorldPoint, WorldRect } from "../paintTypes.ts";

/** A figure of another module on the map, such as an actor, drawn at its depth: above the ground, behind roofs. */
export interface StageFigure {
  /** Its id, the same from frame to frame and unique in the list. */
  readonly id: string;
  /** Where its feet stand, in world pixels. A figure whose feet are further down is drawn in front of the others. */
  readonly foot: WorldPoint;
  /**
   * Its picture: a bitmap, or the state of a referenced image as the SDK returns it. `null` while there is none; a dot
   * with the figure's name is drawn then.
   */
  readonly image: PaintImage;
  /**
   * The part of the picture to draw, in the picture's own pixels.
   *
   * @defaultValue the whole picture
   */
  readonly frame?: ImageFrame;
  /**
   * Its size, anchor, opacity and mirroring.
   *
   * @defaultValue the frame's own size, its bottom center on the foot
   */
  readonly style?: Omit<ImageStyle, "description">;
  /** What people call it, such as "Mira"; never empty. */
  readonly name: string;
  /**
   * The stable id of the layer it stands in, on a map with several levels: it is drawn directly above that layer. A
   * layer the map does not have counts as none.
   *
   * @defaultValue the layers figures stand among on this map
   */
  readonly layer?: string;
}

/**
 * Says which figures there are, asked once for every frame.
 *
 * @param view - the world rectangle in view; figures outside it may be left out
 * @param time - the wall time in milliseconds
 * @returns the figures, in any order
 */
export type FigureSource = (view: WorldRect, time: number) => readonly StageFigure[];
