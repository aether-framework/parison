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
 * What an embedder draws on an embedded stage.
 *
 * @packageDocumentation
 */

import type { StageFigure } from "../render/figures/figure.ts";
import type { MapPainter, WorldRect } from "../render/paintTypes.ts";
import type { StageFrame } from "./camera.ts";

/** Which layers figures are sorted among that name no layer themselves. */
export interface StageDepth {
  /**
   * The stable ids of the layers. Figures are sorted among the objects of those that are object layers drawn from the
   * top down, and stand directly above the highest one named. Ids the map does not have are passed over.
   */
  readonly sorted: readonly string[];
}

/** The layers figures are sorted among on the shown map, and who says so. */
export interface StageDepthFound extends StageDepth {
  /**
   * Who says so: the embedder with {@link MapStageFigureProps.depth}, the role of the layers, a guess from the order of
   * the layers, or nobody. With `"none"` figures stand above every layer and nothing covers them.
   */
  readonly from: "caller" | "role" | "guess" | "none";
}

/** The properties of an embedded stage that draw the embedder's own things on it. */
export interface MapStageFigureProps {
  /**
   * Stands figures, such as actors, in the map: covered by the trees and roofs in front of them, and covering what is
   * behind.
   *
   * @remarks
   * While {@link MapStageFigureProps.playing} is `true` it is called for every frame the screen shows, so it should be
   * quick and only look things up. Otherwise it is called when something changes; pass a new function, or call
   * `redraw` of the stage's handle. A function that throws is reported and not asked again until another one is given;
   * the map stays.
   *
   * A figure whose feet are further up than the lower edge of a tree is behind the tree. For that the trees must be
   * objects of a layer drawn from the top down, or lie in a layer above the figures. Trees that are tiles of the same
   * layer as the ground cannot be told from it, and figures are always in front of them.
   *
   * A mark with the id of a figure can be dragged by the figure's picture as well as by its handle.
   *
   * @example
   * ```tsx
   * props={{ map, label, playing, figures: ({ time }) => actors.map((actor) => ({ id: actor.id, name: actor.name, foot: actor.footAt(time), image: actor.sheet, frame: actor.frameAt(time) })) }}
   * ```
   *
   * @param frame - the moment
   * @returns the figures, in any order; those outside `frame.view` may be left out
   */
  readonly figures?: (frame: StageFrame) => readonly StageFigure[];
  /**
   * Which layers figures without a `layer` are sorted among.
   *
   * @defaultValue the layers whose role says so, such as the `ysort` layer of a game's maps; else a guess
   */
  readonly depth?: StageDepth;
  /**
   * Draws the embedder's own things above the map with every frame, such as the path of an actor.
   *
   * @remarks
   * While {@link MapStageFigureProps.playing} is `true`, that is every frame the screen shows. Otherwise a frame is
   * drawn only when something changes; pass a new function to have it drawn.
   *
   * @param painter - the painter
   * @param view - the world rectangle in view
   * @param time - the wall time in milliseconds
   */
  readonly drawLive?: (painter: MapPainter, view: WorldRect, time: number) => void;
  /**
   * Whether time runs on the stage. `false` stands still: the map's animated tiles stop, and a frame is drawn only when
   * something changes, such as the camera, the map, `figures` or `drawLive`. A stage that stands still costs no frames, so set it
   * whenever nothing moves, as while a scene is paused.
   *
   * @defaultValue `true`
   */
  readonly playing?: boolean;
}
